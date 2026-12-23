use anyhow::{ensure, Result};
use rusqlite::{params, Connection};
use serde_json::Value;
use std::{fs, io::Write, path::Path};

pub fn setup(db: &Connection) -> Result<()> {
    db.execute_batch(
        "CREATE VIEW IF NOT EXISTS shelf_entries AS
        SELECT id,meta,prefs,
          coalesce(case when json_type(prefs,'$.name')='text'
                        then nullif(json_extract(prefs,'$.name'),'') end,
                   case when json_type(meta,'$.title')='text'
                        then json_extract(meta,'$.title') end,'无标题') AS title,
          coalesce(nullif(cast(json_extract(prefs,'$.collectAt') AS INTEGER),0),
                   nullif(cast(json_extract(meta,'$.importedAt') AS INTEGER),0),
                   cast(id AS INTEGER)) AS time
        FROM articles;
    CREATE TABLE IF NOT EXISTS pending(id TEXT PRIMARY KEY);
    CREATE VIRTUAL TABLE IF NOT EXISTS pages USING fts5(id UNINDEXED, content,tokenize='trigram');
    CREATE TRIGGER IF NOT EXISTS queue_insert AFTER INSERT ON articles BEGIN
      INSERT OR IGNORE INTO pending VALUES(new.id); END;
    CREATE TRIGGER IF NOT EXISTS queue_edit AFTER UPDATE ON articles
      WHEN old.body!=new.body OR old.meta!=new.meta OR
       json_extract(old.prefs,'$.marks','$.name','$.cat','$.tag','$.summary')
       IS NOT json_extract(new.prefs,'$.marks','$.name','$.cat','$.tag','$.summary')
      BEGIN INSERT OR IGNORE INTO pending VALUES(new.id); END;
    CREATE TRIGGER IF NOT EXISTS remove_index AFTER DELETE ON articles BEGIN
      DELETE FROM pending WHERE id=old.id; DELETE FROM pages WHERE rowid=old.rowid; END;",
    )?;
    if db.pragma_query_value(None, "user_version", |row| row.get::<_, i64>(0))? == 0 {
        db.execute_batch(
            "INSERT OR IGNORE INTO pending SELECT id FROM articles; PRAGMA user_version=1;",
        )?;
    }
    Ok(())
}

pub(crate) fn notes(raw: &str) -> Result<Vec<Value>> {
    if raw.is_empty() {
        return Ok(Vec::new());
    }
    let mut list: Vec<Value> = serde_json::from_str(raw)?;
    list.retain(|v| v["deleted"] != true);
    Ok(list)
}
fn string<'a>(v: &'a Value, k: &str) -> &'a str {
    v[k].as_str().unwrap_or("")
}

pub fn search(db: &Connection, query: &str) -> Result<()> {
    db.execute_batch(
        "CREATE TEMP TABLE IF NOT EXISTS search_hits(id TEXT PRIMARY KEY);DELETE FROM search_hits;",
    )?;
    if query.is_empty() {
        return Ok(());
    }
    ensure!(query.len() <= 1024, "搜索词过长");
    let tx = db.unchecked_transaction()?;
    {
        let mut q = tx.prepare(
            "SELECT id,body,meta,prefs,articles.rowid FROM articles JOIN pending USING(id)",
        )?;
        let mut rows = q.query([])?;
        let mut insert =
            tx.prepare("INSERT OR REPLACE INTO pages(rowid,id,content) VALUES(?1,?2,?3)")?;
        while let Some(row) = rows.next()? {
            let id = row.get_ref(0)?.as_str()?;
            let body = scraper::Html::parse_fragment(row.get_ref(1)?.as_str()?);
            let m: Value = serde_json::from_str(row.get_ref(2)?.as_str()?)?;
            let p: Value = serde_json::from_str(row.get_ref(3)?.as_str()?)?;
            let mut text = body.root_element().text().collect::<String>();
            for (v, keys) in [
                (&m, &["title", "source", "author", "url"][..]),
                (&p, &["name", "summary", "tag", "cat"][..]),
            ] {
                for key in keys {
                    text.push('\n');
                    text.push_str(string(v, key));
                }
            }
            for n in notes(string(&p, "marks"))? {
                for key in ["text", "memo"] {
                    text.push('\n');
                    text.push_str(string(&n, key));
                }
            }
            insert.execute(params![row.get::<_, i64>(4)?, id, text.to_lowercase()])?;
        }
    }
    tx.execute_batch("DELETE FROM pending;")?;
    for (i, word) in query.split_whitespace().take(32).enumerate() {
        let term = word.to_lowercase();
        let mut sql = if i > 0 {
            "DELETE FROM search_hits WHERE id NOT IN (SELECT id FROM pages WHERE ".to_owned()
        } else {
            "INSERT INTO search_hits SELECT id FROM pages WHERE ".to_owned()
        };
        let param = if term.chars().count() >= 3 {
            sql.push_str("pages MATCH ?1");
            format!("\"{}\"", term.replace('"', "\"\""))
        } else {
            sql.push_str("instr(content,?1)>0");
            term
        };
        if i > 0 {
            sql.push(')');
        }
        tx.execute(&sql, [param])?;
    }
    tx.commit()?;
    Ok(())
}

pub fn export(db: &Connection, dir: &Path) -> Result<usize> {
    let stage = tempfile::Builder::new().prefix("Leaf-").tempdir_in(dir)?;
    let media = stage.path().join("media");
    fs::create_dir(&media)?;
    let mut count = 0;
    let mut stmt = db.prepare("SELECT id,meta,prefs,body FROM active_articles ORDER BY id")?;
    let mut files =
        db.prepare("SELECT name,data FROM files WHERE article_id=?1 AND name GLOB 'i[0-9]*'")?;
    let mut rows = stmt.query([])?;
    while let Some(r) = rows.next()? {
        let id = r.get_ref(0)?.as_str()?;
        ensure!(
            !id.is_empty() && id.bytes().all(|c| c.is_ascii_digit()),
            "文章编号异常"
        );
        let m: Value = serde_json::from_str(r.get_ref(1)?.as_str()?)?;
        let p: Value = serde_json::from_str(r.get_ref(2)?.as_str()?)?;
        let title = p["name"]
            .as_str()
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| string(&m, "title"));
        let stem: String = title
            .chars()
            .filter(|c| c.is_alphanumeric() || " -_".contains(*c))
            .take(48)
            .collect();
        let mut out = fs::File::create(stage.path().join(format!("{id}-{stem}.md")))?;
        writeln!(
            out,
            "---\ntitle: {}\nsource: {}\nleaf_tags: {}\ncategory: {}\n---\n\n# {}\n",
            serde_json::to_string(title)?,
            m["url"],
            p["tag"],
            p["cat"],
            title
        )?;
        let mut html = ammonia::Builder::default()
            .url_relative(ammonia::UrlRelative::PassThrough)
            .url_schemes(["http", "https"].into_iter().collect())
            .clean(r.get_ref(3)?.as_str()?)
            .to_string();
        let mut images = files.query([id])?;
        while let Some(row) = images.next()? {
            let name = row.get_ref(0)?.as_str()?;
            ensure!(
                name[1..].bytes().all(|c| c.is_ascii_digit()),
                "图片编号异常"
            );
            let b = row.get_ref(1)?.as_blob()?;
            let ext = if b.starts_with(b"\x89PNG") {
                "png"
            } else if b.starts_with(b"\xff\xd8") {
                "jpg"
            } else if b.starts_with(b"GIF") {
                "gif"
            } else if b.get(8..12) == Some(b"WEBP") {
                "webp"
            } else if b.get(4..12) == Some(b"ftypavif") {
                "avif"
            } else {
                continue;
            };
            let file = format!("{id}-{name}.{ext}");
            fs::write(media.join(&file), b)?;
            html = html.replace(&format!("src=\"{name}\""), &format!("src=\"media/{file}\""));
        }
        writeln!(out, "{}\n", html2md::parse_html(&html))?;
        let marks = notes(string(&p, "marks"))?;
        if !marks.is_empty() {
            writeln!(out, "## 标注\n")?;
        }
        for n in marks {
            writeln!(
                out,
                "> {}\n\n{}\n",
                string(&n, "text").replace('\n', "\n> "),
                string(&n, "memo")
            )?;
        }
        out.sync_all()?;
        count += 1;
    }
    ensure!(count > 0, "书架暂无文章");
    let _ = stage.keep();
    Ok(count)
}

#[test]
fn chinese_and_vault() -> Result<()> {
    let mut db = Connection::open_in_memory()?;
    crate::schema(&db)?;
    let id = crate::create(&mut db, "../../标题", "一段**中文**阅读文字", true)?;
    assert_eq!(crate::shelf(&db, "中文阅 标题")?.len(), 1);
    crate::save(
        &mut db,
        &id,
        serde_json::json!({"marks":"[{\"text\":\"摘录\",\"memo\":\"我的想法\"},{\"deleted\":true,\"text\":\"隐藏\"}]"}),
    )?;
    assert_eq!(crate::shelf(&db, "想法")?.len(), 1);
    assert!(crate::shelf(&db, "隐藏")?.is_empty());
    let tmp = tempfile::tempdir()?;
    assert_eq!(export(&db, tmp.path())?, 1);
    let path = fs::read_dir(tmp.path())?
        .next()
        .unwrap()?
        .path()
        .join(format!("{id}-标题.md"));
    let md = fs::read_to_string(path)?;
    assert!(md.contains("我的想法") && !md.contains("隐藏"));
    Ok(())
}
