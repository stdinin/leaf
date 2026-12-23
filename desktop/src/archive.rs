//! Leaf-3 backups. No ZIP path is ever used as a filesystem path.
use anyhow::{ensure, Context, Result};
use rusqlite::{params, Connection, OptionalExtension};
use std::collections::BTreeMap;
use std::fs::File;
use std::io::{BufReader, Read, Seek, SeekFrom, Write};
use std::path::Path;
use tempfile::NamedTempFile;
use zip::{write::SimpleFileOptions, CompressionMethod, ZipArchive, ZipWriter};

const MAX_ENTRIES: usize = 250_000;
const MAX_TOTAL: u64 = 8 << 30;
const MAX_FILE: u64 = 64 << 20;
const MAX_META: u64 = 16 << 20;

fn digits(s: &str, max: usize) -> bool {
    (1..=max).contains(&s.len()) && s.bytes().all(|b| b.is_ascii_digit())
}

fn attachment(name: &str) -> bool {
    matches!(name, "original" | "snapshot" | "links")
        || name.strip_prefix('i').is_some_and(|s| digits(s, 5))
}

fn charge(remaining: &mut u64, name: &str, size: u64) -> Result<()> {
    let limit = if name == "meta" { MAX_META } else { MAX_FILE };
    ensure!(size <= limit, "{name} exceeds {limit} bytes");
    ensure!(size <= *remaining, "Leaf-3 backup exceeds 8 GiB");
    *remaining -= size;
    Ok(())
}

fn validate_json(id: &str, key: &str, text: &str) -> Result<()> {
    // Bound allocations in Value for dense arrays/objects. Android's marks
    // are JSON inside a string, so ignore punctuation within strings.
    let mut quoted = false;
    let mut bytes = text.bytes();
    let mut tokens = 0;
    while let Some(byte) = bytes.next() {
        match byte {
            b'\\' if quoted => {
                bytes.next();
            }
            b'"' => quoted = !quoted,
            b'[' | b'{' | b',' if !quoted => {
                tokens += 1;
                ensure!(tokens <= 250_000, "Excessive JSON complexity in {id}/{key}");
            }
            _ => {}
        }
    }
    let value: serde_json::Value =
        serde_json::from_str(text).with_context(|| format!("Invalid JSON in {id}/{key}"))?;
    ensure!(value.is_object(), "Expected a JSON object in {id}/{key}");
    if key == "prefs" {
        for key in ["marks", "outline", "spot"] {
            let Some(raw) = value.get(key) else { continue };
            let raw = raw.as_str().context("文章状态类型错误")?;
            if raw.is_empty() {
                continue;
            }
            ensure!(
                raw.encode_utf16().count() <= 2_000_000,
                "文章状态过长 {id}/{key}"
            );
            let field: serde_json::Value = serde_json::from_str(raw)
                .with_context(|| format!("文章状态无法读取 {id}/{key}"))?;
            if key == "marks" {
                ensure!(
                    field
                        .as_array()
                        .is_some_and(|v| v.iter().all(serde_json::Value::is_object)),
                    "标注格式错误 {id}"
                );
            } else {
                ensure!(field.is_object(), "文章状态格式错误 {id}/{key}");
            }
        }
    }
    Ok(())
}

// zip 2.x indexes by name, silently collapsing duplicate entries. Check the
// physical directory count before it allocates, then compare with its index.
fn directory(file: &mut File) -> Result<(usize, u64)> {
    let len = file.metadata()?.len();
    ensure!((22..=9 << 30).contains(&len), "Invalid Leaf-3 ZIP size");
    let mut tail = vec![0; len.min(22 + 65535) as usize];
    file.seek(SeekFrom::End(-(tail.len() as i64)))?;
    file.read_exact(&mut tail)?;
    let pos = (0..=tail.len() - 22)
        .rev()
        .find(|&i| {
            tail[i..].starts_with(b"PK\x05\x06")
                && i + 22 + u16::from_le_bytes([tail[i + 20], tail[i + 21]]) as usize == tail.len()
        })
        .context("Missing ZIP end record")?;
    let end = &tail[pos..];
    let mut count = u16::from_le_bytes([end[10], end[11]]) as u64;
    let mut size = u32::from_le_bytes(end[12..16].try_into()?) as u64;
    let mut offset = u32::from_le_bytes(end[16..20].try_into()?) as u64;
    let mut boundary = len - end.len() as u64;
    // Exactly 65,535 records can also be a classic ZIP with no ZIP64 locator.
    if offset + size != boundary {
        let mut locator = [0; 20];
        file.seek(SeekFrom::Start(
            boundary.checked_sub(20).context("Missing ZIP64 locator")?,
        ))?;
        file.read_exact(&mut locator)?;
        ensure!(locator.starts_with(b"PK\x06\x07"), "Invalid ZIP64 locator");
        boundary = u64::from_le_bytes(locator[8..16].try_into()?);
        let mut record = [0; 56];
        file.seek(SeekFrom::Start(boundary))?;
        file.read_exact(&mut record)?;
        ensure!(
            record.starts_with(b"PK\x06\x06"),
            "Invalid ZIP64 end record"
        );
        count = u64::from_le_bytes(record[32..40].try_into()?);
        size = u64::from_le_bytes(record[40..48].try_into()?);
        offset = u64::from_le_bytes(record[48..56].try_into()?);
    }
    ensure!(
        (2..=MAX_ENTRIES as u64).contains(&count),
        "Invalid ZIP entry count"
    );
    ensure!(
        size <= 64 << 20 && offset.checked_add(size) == Some(boundary),
        "Invalid or oversized ZIP directory"
    );
    file.rewind()?;
    Ok((count as usize, offset))
}

type Backup = ZipArchive<BufReader<File>>;

// Always read through EOF for CRC checking. One extra byte detects false sizes
// without trusting the decompressor to stop at the directory's declared size.
fn read_entry(zip: &mut Backup, key: &str, limit: u64) -> Result<Vec<u8>> {
    let entry = zip
        .by_name(key)
        .with_context(|| format!("Missing or unreadable {key}"))?;
    let size = entry.size();
    ensure!(size <= limit, "Oversized {key}");
    let mut data = Vec::with_capacity(size as usize);
    entry
        .take(size + 1)
        .read_to_end(&mut data)
        .with_context(|| format!("Cannot read {key}"))?;
    ensure!(data.len() as u64 == size, "Incorrect size for {key}");
    Ok(data)
}

fn read_text(zip: &mut Backup, id: &str, name: &str) -> Result<String> {
    let key = format!("{id}/{name}");
    let mut text = String::from_utf8(read_entry(zip, &key, MAX_FILE)?)
        .with_context(|| format!("Invalid UTF-8 in {key}"))?;
    if name != "body" {
        // Android accepts a leading BOM. SQLite JSON functions and serde_json
        // expect the stored text to start with the JSON document itself.
        if text.starts_with('\u{feff}') {
            text.remove(0);
        }
        validate_json(id, name, &text)?;
    }
    Ok(text)
}

pub fn import(conn: &mut Connection, path: &Path) -> Result<usize> {
    let mut file = File::open(path)?;
    let (entries, directory_start) = directory(&mut file)?;
    let mut zip = ZipArchive::new(BufReader::new(file))?;
    ensure!(
        zip.len() == entries,
        "Duplicate ZIP entries or incorrect count"
    );
    let mut remaining = MAX_TOTAL;
    let mut previous_end = 0;
    // Android writes all prefs last. Keep only IDs and attachment names here.
    let mut articles = BTreeMap::<String, Vec<String>>::new();
    for i in 0..entries {
        let entry = zip.by_index_raw(i)?;
        ensure!(
            entry.is_file() && entry.name_raw() == entry.name().as_bytes(),
            "Invalid ZIP entry at index {i}"
        );
        ensure!(
            matches!(
                entry.compression(),
                CompressionMethod::Stored | CompressionMethod::Deflated
            ),
            "Unsupported ZIP compression"
        );
        // A streaming ZIP may leave a data descriptor between entries.
        let gap = entry.header_start().checked_sub(previous_end);
        ensure!(
            matches!(gap, Some(0 | 12 | 16 | 20 | 24)),
            "Invalid ZIP entry order or spacing"
        );
        previous_end = entry
            .data_start()
            .checked_add(entry.compressed_size())
            .context("ZIP size overflow")?;
        ensure!(previous_end <= directory_start, "Invalid ZIP data range");
        let key = entry.name();
        if i == 0 {
            ensure!(key == "Leaf-3", "Expected Leaf-3 header");
        } else if i == entries - 1 {
            ensure!(key == "Complete", "Missing final Complete entry");
        } else {
            let (id, name) = key.split_once('/').context("Invalid Leaf-3 entry")?;
            ensure!(digits(id, 17), "Invalid article ID at index {i}");
            let files = articles.entry(id.to_owned()).or_default();
            if attachment(name) {
                files.push(name.to_owned());
            } else {
                ensure!(
                    matches!(name, "meta" | "body" | "prefs"),
                    "Invalid entry for {id}"
                );
            }
            charge(&mut remaining, name, entry.size())?;
        }
    }
    ensure!(
        matches!(directory_start - previous_end, 0 | 12 | 16 | 20 | 24),
        "Unexpected data after Complete"
    );
    let header = read_entry(&mut zip, "Leaf-3", 8)?;
    let count = std::str::from_utf8(&header)?;
    ensure!(
        digits(count, 8) && count.parse::<usize>()? == articles.len(),
        "Leaf-3 article count mismatch"
    );
    ensure!(
        read_entry(&mut zip, "Complete", 1)? == [1],
        "Invalid Complete marker"
    );

    crate::schema(conn)?;
    let tx = conn.transaction()?;
    let mut added = 0;
    for (id, files) in articles {
        let meta = read_text(&mut zip, &id, "meta")?;
        let body = read_text(&mut zip, &id, "body")?;
        let prefs = read_text(&mut zip, &id, "prefs")?;
        // Trashed IDs stay reserved. An identical reimport must neither
        // resurrect an article nor overwrite its local edits and attachments.
        let existing: Option<bool> = tx
            .query_row(
                "SELECT meta = ?2 AND body = ?3 FROM articles WHERE id = ?1",
                params![id, meta, body],
                |row| row.get(0),
            )
            .optional()?;
        ensure!(
            existing != Some(false),
            "Conflicting article ID {id}: meta or body differs"
        );
        if existing.is_none() {
            tx.execute(
                "INSERT INTO articles(id,meta,body,prefs) VALUES (?1,?2,?3,?4)",
                params![id, meta, body, prefs],
            )?;
            added += 1;
        }
        drop((meta, body, prefs));
        for name in files {
            let data = read_entry(&mut zip, &format!("{id}/{name}"), MAX_FILE)?;
            if existing.is_none() {
                tx.execute(
                    "INSERT INTO files(article_id,name,data) VALUES (?1,?2,?3)",
                    params![id, name, data],
                )?;
            }
        }
    }
    tx.commit()?;
    Ok(added)
}

fn put(zip: &mut ZipWriter<&mut File>, key: &str, data: &[u8]) -> Result<()> {
    let options = SimpleFileOptions::default()
        .compression_method(CompressionMethod::Deflated)
        .compression_level(Some(2));
    zip.start_file(key, options)?;
    zip.write_all(data)?;
    Ok(())
}

pub fn export(conn: &Connection, path: &Path) -> Result<()> {
    crate::schema(conn)?;
    let tx = conn.unchecked_transaction()?;
    let count: usize = tx.query_row("SELECT count(*) FROM active_articles", [], |row| row.get(0))?;
    let files: usize = tx.query_row(
        "SELECT count(*) FROM files WHERE article_id NOT IN (SELECT id FROM trash)",
        [],
        |row| row.get(0),
    )?;
    ensure!(
        count <= (MAX_ENTRIES - 2) / 3 && files <= MAX_ENTRIES - 2 - 3 * count,
        "Too many Leaf-3 entries"
    );
    let mut remaining = MAX_TOTAL;
    let mut written = 0;
    let mut tmp = NamedTempFile::new_in(path.parent().context("Missing export directory")?)?;
    {
        let mut zip = ZipWriter::new(tmp.as_file_mut());
        put(&mut zip, "Leaf-3", count.to_string().as_bytes())?;
        let mut articles = tx.prepare("SELECT id,meta,body,prefs FROM active_articles ORDER BY id")?;
        let mut attachments =
            tx.prepare("SELECT name,data FROM files WHERE article_id = ?1 ORDER BY name")?;
        let mut rows = articles.query([])?;
        while let Some(row) = rows.next()? {
            let id = row.get_ref(0)?.as_str()?;
            ensure!(digits(id, 17), "Invalid Leaf-3 article ID");
            for name in ["body", "meta", "prefs"] {
                let text = row.get_ref(name)?.as_str()?;
                charge(&mut remaining, name, text.len() as u64)?;
                if name != "body" {
                    validate_json(id, name, text)?;
                }
                put(&mut zip, &format!("{id}/{name}"), text.as_bytes())?;
            }
            let mut parts = attachments.query([id])?;
            while let Some(part) = parts.next()? {
                let name = part.get_ref(0)?.as_str()?;
                ensure!(attachment(name), "Invalid attachment for {id}");
                let data = part.get_ref(1)?.as_blob()?;
                charge(&mut remaining, name, data.len() as u64)?;
                put(&mut zip, &format!("{id}/{name}"), data)?;
                written += 1;
            }
        }
        ensure!(written == files, "Orphaned Leaf-3 attachments");
        put(&mut zip, "Complete", &[1])?;
        zip.finish()?;
    }
    tx.commit()?;
    tmp.as_file().sync_all()?;
    tmp.persist(path)?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs;
    use std::io::Cursor;

    const HTML: &[u8] = b"<p onclick='raw()'>one</p>\r\n<script>1</script>";
    const META: &[u8] = b"\xef\xbb\xbf{ \"title\": \"A\" }";
    const PARTS: &[(&str, &[u8])] = &[
        ("Leaf-3", b"2"),
        ("01/body", HTML),
        ("01/i99999", &[0, 255, 1]),
        ("01/links", b"[]"),
        ("01/meta", META),
        ("2/meta", b"{}"),
        ("2/body", b""),
        ("2/snapshot", b"snapshot"),
        ("2/original", b"original"),
        ("01/prefs", br#"{"star":false}"#),
        ("2/prefs", b"{}"),
        ("Complete", &[1]),
    ];

    fn fixture(parts: &[(&str, &[u8])]) -> Result<Vec<u8>> {
        let mut zip = ZipWriter::new(Cursor::new(Vec::new()));
        for &(key, bytes) in parts {
            zip.start_file(
                key,
                SimpleFileOptions::default().compression_method(CompressionMethod::Stored),
            )?;
            zip.write_all(bytes)?;
        }
        Ok(zip.finish()?.into_inner())
    }

    fn db() -> Result<Connection> {
        let conn = Connection::open_in_memory()?;
        crate::schema(&conn)?;
        Ok(conn)
    }

    #[test]
    fn android_layout_round_trip_and_local_edits() -> Result<()> {
        let dir = tempfile::tempdir()?;
        let path = dir.path().join("leaf.zip");
        fs::write(&path, fixture(PARTS)?)?;
        let mut conn = db()?;
        assert_eq!(import(&mut conn, &path)?, 2);
        let output = dir.path().join("export.zip");
        export(&conn, &output)?;
        let mut zip = ZipArchive::new(BufReader::new(File::open(&output)?))?;
        assert_eq!(zip.len(), PARTS.len());
        for &(name, bytes) in PARTS {
            let expected = if name == "01/meta" { &META[3..] } else { bytes };
            assert_eq!(read_entry(&mut zip, name, MAX_FILE)?, expected);
        }
        let mut second = db()?;
        assert_eq!(import(&mut second, &output)?, 2);
        second.execute_batch(
            r#"UPDATE articles SET prefs='{"star":true}' WHERE id='01';
            UPDATE files SET data=x'07' WHERE name='i99999';"#,
        )?;
        assert_eq!(import(&mut second, &path)?, 0);
        let prefs: String =
            second.query_row("SELECT prefs FROM articles WHERE id='01'", [], |r| r.get(0))?;
        let image: Vec<u8> =
            second.query_row("SELECT data FROM files WHERE name='i99999'", [], |r| {
                r.get(0)
            })?;
        assert_eq!(prefs, r#"{"star":true}"#);
        assert_eq!(image, [7]);
        Ok(())
    }

    #[test]
    fn conflict_rolls_back_articles_and_blobs() -> Result<()> {
        let mut conn = db()?;
        conn.execute(
            "INSERT INTO articles(id,meta,body,prefs) VALUES ('2','{}','local','{}')",
            [],
        )?;
        let path = NamedTempFile::new()?;
        fs::write(path.path(), fixture(PARTS)?)?;
        let err = import(&mut conn, path.path()).unwrap_err();
        assert!(err.to_string().contains("Conflicting article ID 2"));
        let counts: (i64, i64) = conn.query_row(
            "SELECT (SELECT count(*) FROM articles), (SELECT count(*) FROM files)",
            [],
            |r| Ok((r.get(0)?, r.get(1)?)),
        )?;
        assert_eq!(counts, (1, 0));
        Ok(())
    }

    #[test]
    fn malformed_backups_are_atomic() -> Result<()> {
        let mut conn = db()?;
        let path = NamedTempFile::new()?;
        let cases: &[(usize, &str, &[u8])] = &[
            (0, "Leaf-3", b"1"),
            (0, "Leaf-2", b"2"),
            (2, "../i0", b""),
            (2, "01/i123456", b""),
            (2, "01/../meta", b""),
            (2, "01\\i0", b""),
            (4, "01/meta", b"[]"),
            (6, "2/body", &[255]),
            (10, "2/prefs", b"{"),
            (10, "2/i1", b""),
            (11, "Complete", b"1"),
            (11, "Complete", &[1, 0]),
        ];
        for &(index, name, bytes) in cases {
            let mut parts = PARTS.to_vec();
            parts[index] = (name, bytes);
            fs::write(path.path(), fixture(&parts)?)?;
            assert!(import(&mut conn, path.path()).is_err(), "{name}");
        }
        let mut parts = PARTS.to_vec();
        parts.swap(10, 11);
        fs::write(path.path(), fixture(&parts)?)?;
        assert!(import(&mut conn, path.path()).is_err());
        assert_eq!(
            conn.query_row("SELECT count(*) FROM articles", [], |r| r.get::<_, i64>(0))?,
            0
        );
        Ok(())
    }

    #[test]
    fn duplicate_names_crc_and_truncation() -> Result<()> {
        let path = NamedTempFile::new()?;
        let mut conn = db()?;
        let bytes = fixture(PARTS)?;
        fs::write(path.path(), &bytes[..bytes.len() - 1])?;
        assert!(import(&mut conn, path.path()).is_err());
        let mut duplicate = bytes.clone();
        for i in 0..duplicate.len() {
            if duplicate[i..].starts_with(b"2/snapshot") {
                duplicate[i..i + 10].copy_from_slice(b"2/original");
            }
        }
        fs::write(path.path(), duplicate)?;
        assert!(import(&mut conn, path.path()).is_err());
        fs::write(path.path(), &bytes)?;
        assert_eq!(import(&mut conn, path.path())?, 2);
        let mut damaged = bytes;
        let pos = damaged.windows(3).position(|w| w == [0, 255, 1]).unwrap();
        damaged[pos + 1] ^= 1;
        fs::write(path.path(), damaged)?;
        assert!(import(&mut conn, path.path()).is_err());
        Ok(())
    }

    #[test]
    fn limits_and_failed_export_preserve_empty_backup() -> Result<()> {
        let mut budget = MAX_TOTAL;
        assert!(charge(&mut budget, "meta", MAX_META + 1).is_err());
        assert!(charge(&mut budget, "body", MAX_FILE + 1).is_err());
        for _ in 0..128 {
            charge(&mut budget, "i0", MAX_FILE)?;
        }
        assert!(charge(&mut budget, "i0", 1).is_err());
        let dir = tempfile::tempdir()?;
        let path = dir.path().join("backup.zip");
        let mut conn = db()?;
        export(&conn, &path)?;
        assert_eq!(import(&mut conn, &path)?, 0);
        let original = fs::read(&path)?;
        conn.execute(
            "INSERT INTO articles(id,meta,body,prefs) VALUES ('../1','{}','','{}')",
            [],
        )?;
        assert!(export(&conn, &path).is_err());
        assert_eq!(fs::read(&path)?, original);
        Ok(())
    }
}
