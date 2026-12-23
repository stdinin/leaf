//! Merge a staged Leaf-3 shelf. IDs are device-local, not article identities.
use anyhow::{ensure, Context, Result};
use regex::Regex;
use rusqlite::{params, Connection, OptionalExtension};
use serde_json::{json, Value};
use sha2::{Digest, Sha256};
use std::collections::{HashMap, HashSet};
use std::sync::LazyLock;
use url::Url;

const MAX_NOTES: usize = 2_000_000;
const EDITED: [&str; 3] = ["name", "summary", "outline"];
static ACTIVE_HTML: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(
        r"(?i)<\s*(iframe|script|object|style|form|input|video|audio|link|meta|base|svg|embed)\b",
    )
    .unwrap()
});

fn string<'a>(v: &'a Value, key: &str) -> &'a str {
    v[key].as_str().unwrap_or_default()
}

fn number(v: &Value, key: &str) -> i64 {
    v[key].as_i64().unwrap_or_default()
}

fn notes(raw: &str) -> Result<Vec<Value>> {
    if raw.is_empty() {
        return Ok(Vec::new());
    }
    let list: Vec<Value> = serde_json::from_str(raw)?;
    ensure!(list.iter().all(Value::is_object), "标注格式异常");
    Ok(list)
}

fn check_prefs(prefs: &Value) -> Result<()> {
    for (key, value) in prefs.as_object().context("文章属性格式异常")? {
        let valid = match key.as_str() {
            "star" | "done" | "favorite" | "collectDay" | "collectApprox" => value.is_boolean(),
            "seen" | "progressAt" | "collectAt" | "scroll" | "pct" => {
                value.as_i64().is_some_and(|n| n >= 0)
            }
            "cat" | "tag" | "name" | "summary" => value.is_string(),
            "marks" | "outline" | "spot" => {
                let raw = value.as_str().context("文章状态格式异常")?;
                ensure!(raw.encode_utf16().count() <= MAX_NOTES, "文章状态过长");
                if key == "marks" {
                    notes(raw)?;
                    true
                } else {
                    raw.is_empty() || serde_json::from_str::<Value>(raw)?.is_object()
                }
            }
            _ => true,
        };
        ensure!(valid, "文章属性格式异常 {key}");
    }
    Ok(())
}

fn link_count(conn: &Connection, id: &str) -> Result<Option<usize>> {
    let mut stmt =
        conn.prepare_cached("SELECT data FROM files WHERE article_id=?1 AND name='links'")?;
    let mut rows = stmt.query([id])?;
    let Some(row) = rows.next()? else {
        return Ok(None);
    };
    let bytes = row.get_ref(0)?.as_blob()?;
    let urls: Vec<String> =
        serde_json::from_slice(bytes.strip_prefix(b"\xef\xbb\xbf").unwrap_or(bytes))?;
    Ok(Some(urls.len()))
}

struct Incoming<'a> {
    id: &'a str,
    meta: Value,
    body: &'a str,
    prefs: Value,
    links: Option<usize>,
}

// Validate even records that would be skipped as duplicates. Borrow the body
// from SQLite so a large backup doesn't have to fit in memory.
fn visit(remote: &Connection, mut accept: impl FnMut(Incoming<'_>) -> Result<()>) -> Result<()> {
    let mut stmt = remote.prepare("SELECT id,meta,body,prefs FROM active_articles ORDER BY id")?;
    let mut rows = stmt.query([])?;
    while let Some(row) = rows.next()? {
        let id = row.get_ref(0)?.as_str()?;
        ensure!(
            (1..=17).contains(&id.len()) && id.bytes().all(|b| b.is_ascii_digit()),
            "文章编号异常"
        );
        let meta: Value = serde_json::from_str(row.get_ref(1)?.as_str()?)?;
        ensure!(meta["title"].is_string(), "文章标题格式异常 {id}");
        ensure!(
            meta.get("url").is_none_or(Value::is_string),
            "文章链接格式异常 {id}"
        );
        let body = row.get_ref(2)?.as_str()?;
        ensure!(
            body.len() <= 32 << 20 && !ACTIVE_HTML.is_match(body),
            "正文格式异常 {id}"
        );
        let prefs = serde_json::from_str(row.get_ref(3)?.as_str()?)?;
        check_prefs(&prefs).with_context(|| format!("文章属性异常 {id}"))?;
        let links = link_count(remote, id).with_context(|| format!("图片链接异常 {id}"))?;
        accept(Incoming {
            id,
            meta,
            body,
            prefs,
            links,
        })?;
    }
    Ok(())
}

pub fn validate(remote: &Connection) -> Result<()> {
    visit(remote, |_| Ok(()))
}

// Main.linkKey recognizes these site-specific aliases. Other URLs retain
// their full query, which can distinguish different articles.
fn link_key(raw: &str) -> String {
    static ZHIHU: LazyLock<Regex> = LazyLock::new(|| {
        Regex::new(r"^/(question/[0-9]+/answer|question|pin|p|tardis/zm/art)/([0-9]+)$").unwrap()
    });
    static RED: LazyLock<Regex> =
        LazyLock::new(|| Regex::new(r"^/(?:discovery/item|explore)/([a-zA-Z0-9_-]+)$").unwrap());
    if let Ok(url) = Url::parse(raw) {
        let host = url.host_str().unwrap_or_default();
        let path = url.path().trim_end_matches('/');
        if matches!(host, "www.zhihu.com" | "zhihu.com" | "zhuanlan.zhihu.com") {
            if let Some(c) = ZHIHU.captures(path) {
                let kind = match &c[1] {
                    "tardis/zm/art" => "p",
                    s if s.ends_with("/answer") => "answer",
                    s => s,
                };
                return format!("zhihu/{kind}/{}", &c[2]);
            }
        } else if host == "xiaohongshu.com" || host.ends_with(".xiaohongshu.com") {
            if let Some(c) = RED.captures(path) {
                return format!("xhs/{}", &c[1]);
            }
        }
    }
    raw.to_owned()
}

type Hash = [u8; 32];

fn identity(meta: &Value, body: &str) -> (Hash, Hash) {
    let digest: Hash = Sha256::digest(body).into();
    let url = string(meta, "url").trim();
    let mut key = Sha256::new();
    if url.is_empty() {
        key.update(b"local:");
        key.update(digest);
        key.update(string(meta, "title"));
    } else {
        key.update(b"url:");
        key.update(link_key(url));
    }
    (key.finalize().into(), digest)
}

fn has_position(p: &Value) -> bool {
    p.get("spot").is_some() || number(p, "scroll") > 0 || number(p, "pct") > 0
}

pub(crate) fn append_names(current: &str, incoming: &str) -> String {
    let mut seen = HashSet::new();
    [current, incoming]
        .into_iter()
        .flat_map(|s| s.split([',', '，']))
        .map(str::trim)
        .filter(|s| !s.is_empty() && seen.insert(*s))
        .collect::<Vec<_>>()
        .join("，")
}

fn merge_prefs(local: &mut Value, remote: &Value) -> Result<()> {
    for k in EDITED {
        if string(local, k).is_empty() && !string(remote, k).is_empty() {
            local[k] = remote[k].clone();
        }
    }
    for k in ["cat", "tag"] {
        let names = append_names(string(local, k), string(remote, k));
        if !names.is_empty() {
            local[k] = Value::String(names);
        }
    }
    for k in ["star", "done", "favorite"] {
        if remote[k] == true {
            local[k] = Value::Bool(true);
        }
    }
    let left = string(local, "marks");
    let right = string(remote, "marks");
    if !left.is_empty() || !right.is_empty() {
        let merged = merge_marks(left, right)?;
        if merged != left && !(left.is_empty() && merged == "[]") {
            local["marks"] = Value::String(merged);
        }
    }
    let position_time = |p: &Value| {
        p["progressAt"]
            .as_i64()
            .unwrap_or_else(|| number(p, "seen"))
    };
    if has_position(remote)
        && (!has_position(local) || position_time(remote) > position_time(local))
    {
        let map = local.as_object_mut().context("本机文章属性异常")?;
        for k in ["spot", "pct", "scroll", "progressAt"] {
            if let Some(value) = remote.get(k) {
                map.insert(k.to_owned(), value.clone());
            } else {
                map.remove(k);
            }
        }
    }
    if number(remote, "seen") > number(local, "seen") {
        local["seen"] = remote["seen"].clone();
    }
    let (a, b) = (number(local, "collectAt"), number(remote, "collectAt"));
    let exact = a > 0 && local["collectApprox"] != true;
    if b > 0 && remote["collectApprox"] != true {
        if !exact
            || b > a
            || (b == a && local["collectDay"] == true && remote["collectDay"] != true)
        {
            local["collectAt"] = json!(b);
            local["collectDay"] = json!(remote["collectDay"] == true);
            local.as_object_mut().unwrap().remove("collectApprox");
        }
    } else if !exact && b > a {
        local["collectAt"] = json!(b);
        local["collectDay"] = json!(false);
        local["collectApprox"] = json!(true);
    }
    Ok(())
}

fn note_time(note: &Value) -> i64 {
    let key = if note["deleted"] == true {
        "deletedAt"
    } else {
        "updatedAt"
    };
    note[key].as_i64().unwrap_or_else(|| number(note, "time"))
}

fn note_keys(note: &Value) -> Vec<String> {
    let mut keys = Vec::with_capacity(2);
    for (field, prefix) in [("id", ""), ("manduId", "m:")] {
        let id = &note[field];
        if id.is_number() {
            keys.push(format!("{prefix}{id}"));
        } else if let Some(s) = id.as_str().map(str::trim).filter(|s| !s.is_empty()) {
            keys.push(format!("{prefix}{s}"));
        }
    }
    // serde_json's default object map sorts keys recursively.
    if keys.is_empty() {
        keys.push(format!("\0{note}"));
    }
    keys
}

fn absorb(winner: &mut Value, mut candidate: Value) -> bool {
    // At the same time Android favors a live note, then the richer record.
    let rank = |v: &Value| (note_time(v), v["deleted"] != true);
    let richer =
        || candidate.to_string().encode_utf16().count() > winner.to_string().encode_utf16().count();
    let replace = rank(&candidate) > rank(winner) || (rank(&candidate) == rank(winner) && richer());
    if replace {
        std::mem::swap(winner, &mut candidate);
    }
    let mandu = string(&candidate, "manduId").trim();
    if winner["deleted"] == true
        && string(winner, "manduId").trim().is_empty()
        && !mandu.is_empty()
        && string(winner, "id").trim() != format!("m:{mandu}")
    {
        winner["manduId"] = json!(mandu);
        return true;
    }
    replace
}

// A record with both IDs can bridge two earlier slots. Redirect all aliases
// of the absorbed slot without scanning the entire key map on each bridge.
fn root(parents: &mut [usize], mut i: usize) -> usize {
    while parents[i] != i {
        parents[i] = parents[parents[i]];
        i = parents[i];
    }
    i
}

fn merge_marks(left: &str, right: &str) -> Result<String> {
    let mut slots: Vec<Value> = Vec::new();
    let mut parents = Vec::new();
    let mut index = HashMap::new();
    let mut changed = false;
    for (raw, incoming) in [(left, false), (right, true)] {
        for note in notes(raw)? {
            let keys = note_keys(&note);
            let mut hits = keys.iter().filter_map(|k| index.get(k).copied());
            let target = if let Some(first) = hits.next() {
                let first = root(&mut parents, first);
                if let Some(second) = hits.next() {
                    let second = root(&mut parents, second);
                    if first != second {
                        parents[second] = first;
                        let other = slots[second].take();
                        absorb(&mut slots[first], other);
                        changed = true;
                    }
                }
                changed |= absorb(&mut slots[first], note) || !incoming;
                first
            } else {
                let i = slots.len();
                parents.push(i);
                slots.push(note);
                changed |= incoming;
                i
            };
            for key in keys {
                index.insert(key, target);
            }
        }
    }
    if !changed && left.encode_utf16().count() <= MAX_NOTES {
        return Ok(if left.is_empty() { "[]" } else { left }.to_owned());
    }
    slots.retain(|v| !v.is_null());
    prune(&mut slots, MAX_NOTES);
    Ok(serde_json::to_string(&slots)?)
}

fn prune(slots: &mut Vec<Value>, limit: usize) {
    let lengths: Vec<_> = slots
        .iter()
        .map(|v| v.to_string().encode_utf16().count() + 1)
        .collect();
    let mut total = 1 + lengths.iter().sum::<usize>();
    if total <= limit {
        return;
    }
    // Old tombstones first. On equal times discard later live notes first.
    let mut order: Vec<_> = (0..slots.len()).collect();
    order.sort_unstable_by_key(|&i| {
        let active = slots[i]["deleted"] != true;
        (
            active,
            note_time(&slots[i]),
            if active { usize::MAX - i } else { i },
        )
    });
    for i in order {
        if total <= limit {
            break;
        }
        total -= lengths[i];
        slots[i] = Value::Null;
    }
    slots.retain(|v| !v.is_null());
}

fn compatible_files(local: &Connection, id: &str, remote: &Connection, src: &str) -> Result<bool> {
    let mut files = remote.prepare_cached("SELECT name,data FROM files WHERE article_id=?1")?;
    let mut rows = files.query([src])?;
    let mut compare =
        local.prepare_cached("SELECT data=?3 FROM files WHERE article_id=?1 AND name=?2")?;
    while let Some(row) = rows.next()? {
        let name = row.get_ref(0)?.as_str()?;
        let bytes = row.get_ref(1)?.as_blob()?;
        let same: Option<bool> = compare
            .query_row(params![id, name, bytes], |r| r.get(0))
            .optional()?;
        if same == Some(false) {
            return Ok(false);
        }
    }
    Ok(true)
}

fn copy_files(
    local: &Connection,
    id: &str,
    remote: &Connection,
    item: &Incoming<'_>,
    meta: &mut Value,
) -> Result<bool> {
    let mut names = local.prepare_cached("SELECT name FROM files WHERE article_id=?1")?;
    let mut present = names
        .query_map([id], |r| r.get::<_, String>(0))?
        .collect::<rusqlite::Result<HashSet<_>>>()?;
    // The comparison already read all common blobs. Only fetch missing ones.
    let mut files = remote.prepare_cached("SELECT name FROM files WHERE article_id=?1")?;
    let mut rows = files.query([item.id])?;
    let mut read =
        remote.prepare_cached("SELECT data FROM files WHERE article_id=?1 AND name=?2")?;
    let mut insert =
        local.prepare_cached("INSERT INTO files(article_id,name,data) VALUES(?1,?2,?3)")?;
    let mut added = false;
    while let Some(row) = rows.next()? {
        let name = row.get_ref(0)?.as_str()?;
        if present.insert(name.to_owned()) {
            read.query_row(params![item.id, name], |blob| {
                insert.execute(params![id, name, blob.get_ref(0)?.as_blob()?])
            })?;
            added = true;
        }
    }
    if added && present.contains("links") {
        let count = match item.links {
            Some(n) => n,
            None => link_count(local, id)?.context("缺少图片链接")?,
        };
        let missing = (0..count)
            .filter(|i| !present.contains(&format!("i{i}")))
            .count();
        meta["missing"] = json!(missing);
    }
    Ok(added)
}

struct Version {
    id: String,
    body: Hash,
    counted: bool,
}

fn merge_into(
    local: &Connection,
    id: &str,
    remote: &Connection,
    item: &Incoming<'_>,
) -> Result<Option<bool>> {
    let (meta, prefs): (String, String) =
        local.query_row("SELECT meta,prefs FROM articles WHERE id=?1", [id], |r| {
            Ok((r.get(0)?, r.get(1)?))
        })?;
    let mut prefs: Value = serde_json::from_str(&prefs)?;
    check_prefs(&prefs)?;
    for k in EDITED {
        let (a, b) = (string(&prefs, k), string(&item.prefs, k));
        if !a.is_empty() && !b.is_empty() && a != b {
            return Ok(None);
        }
    }
    if !compatible_files(local, id, remote, item.id)? {
        return Ok(None);
    }
    let before = prefs.to_string();
    merge_prefs(&mut prefs, &item.prefs)?;
    let prefs = prefs.to_string();
    let mut metadata = serde_json::from_str(&meta)?;
    let added = copy_files(local, id, remote, item, &mut metadata)?;
    if added || before != prefs {
        let meta = if added { metadata.to_string() } else { meta };
        local.execute(
            "UPDATE articles SET meta=?1,prefs=?2 WHERE id=?3",
            params![meta, prefs, id],
        )?;
        return Ok(Some(true));
    }
    Ok(Some(false))
}

pub fn merge(local: &mut Connection, remote: &Connection) -> Result<String> {
    let source = remote.unchecked_transaction()?;
    let tx = local.transaction()?;
    let mut index: HashMap<Hash, Vec<Version>> = HashMap::new();
    let mut trash: HashMap<Hash, HashSet<Hash>> = HashMap::new();
    let mut taken = HashSet::new();
    {
        let mut stmt = tx.prepare(
            "SELECT id,meta,body,id IN (SELECT id FROM trash) FROM articles ORDER BY id",
        )?;
        let mut rows = stmt.query([])?;
        while let Some(row) = rows.next()? {
            let id: String = row.get(0)?;
            let meta = serde_json::from_str(row.get_ref(1)?.as_str()?)?;
            let (key, body) = identity(&meta, row.get_ref(2)?.as_str()?);
            taken.insert(id.clone());
            if row.get::<_, bool>(3)? {
                trash.entry(key).or_default().insert(body);
            } else {
                index.entry(key).or_default().push(Version {
                    id,
                    body,
                    counted: false,
                });
            }
        }
    }
    let (mut added, mut merged, mut conflicts, mut skipped) = (0, 0, 0, 0);
    let mut next = chrono::Utc::now().timestamp_millis();
    visit(&source, |mut item| {
        let (key, body) = identity(&item.meta, item.body);
        let versions = index.entry(key).or_default();
        for version in versions.iter_mut().filter(|v| v.body == body) {
            if let Some(changed) = merge_into(&tx, &version.id, &source, &item)? {
                if changed && !version.counted {
                    version.counted = true;
                    merged += 1;
                }
                return Ok(());
            }
        }
        // An active conflict version at the same URL must not revive a
        // different body the user explicitly moved to the trash.
        if trash
            .get(&key)
            .is_some_and(|bodies| versions.is_empty() || bodies.contains(&body))
        {
            skipped += 1;
            return Ok(());
        }
        let mut id = item.id.to_owned();
        while !taken.insert(id.clone()) {
            id = next.to_string();
            next += 1;
        }
        let mut meta = item.meta.take();
        if meta.get("importedAt").is_none() && item.id != "1" {
            meta["importedAt"] = json!(item.id.parse::<i64>()?);
        }
        if !versions.is_empty() {
            meta["syncVariant"] = json!(true);
            meta["syncAt"] = json!(chrono::Utc::now().timestamp_millis());
            conflicts += 1;
        }
        let initial = meta.to_string();
        tx.execute(
            "INSERT INTO articles(id,meta,body,prefs) VALUES(?1,?2,?3,?4)",
            params![id, initial, item.body, item.prefs.to_string()],
        )?;
        copy_files(&tx, &id, &source, &item, &mut meta)?;
        if item.links.is_some() && meta.to_string() != initial {
            tx.execute(
                "UPDATE articles SET meta=?1 WHERE id=?2",
                params![meta.to_string(), id],
            )?;
        }
        versions.push(Version {
            id,
            body,
            counted: true,
        });
        added += 1;
        Ok(())
    })?;
    source.commit()?;
    tx.commit()?;
    let mut report = format!("新增 {added} 篇，合并 {merged} 篇");
    if conflicts > 0 {
        report.push_str(&format!("，其中 {conflicts} 篇为冲突版本"));
    }
    if skipped > 0 {
        report.push_str(&format!("，保留本机回收站 {skipped} 篇"));
    }
    Ok(report)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn db() -> Result<Connection> {
        let conn = Connection::open_in_memory()?;
        crate::schema(&conn)?;
        Ok(conn)
    }

    fn add(db: &Connection, id: &str, url: &str, body: &str, prefs: Value) -> Result<()> {
        let meta = json!({"title":"标题", "url":url});
        db.execute(
            "INSERT INTO articles(id,meta,body,prefs) VALUES(?1,?2,?3,?4)",
            params![id, meta.to_string(), body, prefs.to_string()],
        )?;
        Ok(())
    }

    fn file(db: &Connection, id: &str, name: &str, data: &[u8]) -> Result<()> {
        db.execute(
            "INSERT INTO files(article_id,name,data) VALUES(?1,?2,?3)",
            params![id, name, data],
        )?;
        Ok(())
    }

    #[test]
    fn repeated_merge_preserves_versions_and_completes_photos() -> Result<()> {
        let mut local = db()?;
        let remote = db()?;
        let url = "https://www.zhihu.com/question/7/answer/123";
        add(
            &local,
            "10",
            url,
            "a",
            json!({"tag":"甲,乙","name":"本机","star":true}),
        )?;
        file(&local, "10", "i0", b"old")?;
        add(
            &remote,
            "1",
            "https://zhihu.com/question/9/answer/123/?src=1",
            "a",
            json!({"tag":"乙，丙","summary":"摘要","done":true}),
        )?;
        file(&remote, "1", "i1", b"new")?;
        file(&remote, "1", "links", br#"["0","1","2"]"#)?;
        add(&remote, "2", url, "a", json!({"name":"对端"}))?;
        add(&remote, "3", url, "b", json!({}))?;
        add(&remote, "4", url, "a", json!({"name":"本机"}))?;
        file(&remote, "4", "i0", b"other")?;
        add(&remote, "10", "", "collision", json!({}))?;
        add(&remote, "11", "", "collision", json!({"favorite":true}))?;
        assert_eq!(
            merge(&mut local, &remote)?,
            "新增 4 篇，合并 1 篇，其中 3 篇为冲突版本"
        );
        let a = crate::article(&local, "10")?;
        assert_eq!(
            a["prefs"],
            json!({"tag":"甲，乙，丙","name":"本机","summary":"摘要","star":true,"done":true})
        );
        assert_eq!(a["meta"]["missing"], 1);
        assert_eq!(crate::image(&local, "10", "i0")?, b"old");
        assert_eq!(crate::image(&local, "10", "i1")?, b"new");
        assert_eq!(crate::image(&local, "4", "i0")?, b"other");
        for id in ["2", "3", "4"] {
            let variant = crate::article(&local, id)?;
            assert_eq!(variant["meta"]["syncVariant"], true);
            assert!(number(&variant["meta"], "syncAt") > 0);
        }
        let id: String =
            local.query_row("SELECT id FROM articles WHERE body='collision'", [], |r| {
                r.get(0)
            })?;
        let new = crate::article(&local, &id)?;
        assert_eq!(new["meta"]["importedAt"], 10);
        assert_eq!(new["prefs"]["favorite"], true);
        assert_eq!(merge(&mut local, &remote)?, "新增 0 篇，合并 0 篇");
        Ok(())
    }

    #[test]
    fn positions_move_as_a_group_and_exact_dates_win() -> Result<()> {
        let mut p = json!({"spot":"{}","pct":90,"seen":300,"progressAt":100,
            "collectAt":200,"collectApprox":true,"outline":"{}"});
        merge_prefs(
            &mut p,
            &json!({"scroll":12,"seen":200,"collectAt":100,"collectDay":true}),
        )?;
        assert_eq!(
            p,
            json!({"scroll":12,"seen":300,"collectAt":100,"collectDay":true,"outline":"{}"})
        );
        merge_prefs(
            &mut p,
            &json!({"pct":5,"progressAt":250,"seen":400,"collectAt":100}),
        )?;
        assert_eq!(p["scroll"], 12);
        assert_eq!(p["seen"], 400);
        assert_eq!(p["collectDay"], false);
        merge_prefs(&mut p, &json!({"collectAt":500,"collectApprox":true}))?;
        assert_eq!(p["collectAt"], 100);
        Ok(())
    }

    #[test]
    fn edits_tombstones_aliases_and_revival() -> Result<()> {
        let old = r#"[{"id":"x","time":1},{"manduId":"m","time":2},{"text":"a","memo":"b"}]"#;
        let del =
            r#"[{"id":"x","manduId":"m","deleted":true,"deletedAt":3},{"memo":"b","text":"a"}]"#;
        for (a, b) in [(old, del), (del, old)] {
            let combined = merge_marks(a, b)?;
            let list = notes(&combined)?;
            assert_eq!(list.len(), 2);
            assert_eq!(list[0]["deleted"], true);
            assert_eq!(merge_marks(&combined, old)?, combined);
            for time in [3, 4] {
                let edit = json!([{"id":"m:m","updatedAt":time,"memo":"新"}]).to_string();
                assert_eq!(notes(&merge_marks(&combined, &edit)?)?[0]["memo"], "新");
            }
        }
        let edit = r#"[{"id":"x","updatedAt":8,"memo":"新"}]"#;
        let tomb = r#"[{"id":"x","deleted":true,"deletedAt":9}]"#;
        let both = merge_marks(r#"[{"id":"x","manduId":"old","time":1}]"#, tomb)?;
        assert_eq!(notes(&both)?[0]["manduId"], "old");
        assert_eq!(merge_marks(&both, edit)?, both);
        Ok(())
    }

    #[test]
    fn prune_oldest_deletions_before_live_notes() {
        let mut list = vec![
            json!({"id":"a","time":1,"memo":"😀"}),
            json!({"id":"b","deleted":true,"deletedAt":4}),
            json!({"id":"c","deleted":true,"deletedAt":3}),
        ];
        let limit = serde_json::to_string(&list).unwrap().encode_utf16().count() - 1;
        prune(&mut list, limit);
        assert_eq!(list.len(), 2);
        assert_eq!(list[1]["id"], "b");
        prune(&mut list, limit / 2);
        assert_eq!(list.len(), 1);
        assert_eq!(list[0]["id"], "a");
    }

    #[test]
    fn validation_and_late_failure_roll_back_the_whole_batch() -> Result<()> {
        let mut local = db()?;
        let remote = db()?;
        add(&local, "1", "", "a", json!({}))?;
        add(&remote, "1", "", "a", json!({"star":true}))?;
        file(&remote, "1", "i0", b"photo")?;
        add(&remote, "2", "", "<ScRiPt>bad</script>", json!({}))?;
        assert!(validate(&remote).is_err());
        assert!(merge(&mut local, &remote).is_err());
        assert_eq!(crate::article(&local, "1")?["prefs"], json!({}));
        assert!(crate::image(&local, "1", "i0").is_err());
        for prefs in [
            json!({"done":1}),
            json!({"seen":-1}),
            json!({"spot":"[]"}),
            json!({"marks":"[null]"}),
            json!({"outline":{}}),
        ] {
            remote.execute(
                "UPDATE articles SET body='b',prefs=?1 WHERE id='2'",
                [prefs.to_string()],
            )?;
            assert!(validate(&remote).is_err());
        }
        remote.execute("UPDATE articles SET prefs='{}' WHERE id='2'", [])?;
        file(&remote, "2", "links", b"[1]")?;
        assert!(validate(&remote).is_err());
        remote.execute("DELETE FROM files WHERE name='links'", [])?;
        validate(&remote)?;
        local.execute_batch(
            "CREATE TRIGGER fail BEFORE INSERT ON articles BEGIN SELECT RAISE(ABORT,'fail'); END;",
        )?;
        assert!(merge(&mut local, &remote).is_err());
        assert_eq!(crate::article(&local, "1")?["prefs"], json!({}));
        assert!(crate::image(&local, "1", "i0").is_err());
        Ok(())
    }
}
