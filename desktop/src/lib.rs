pub mod archive;
pub mod clip;
pub mod library;
pub mod mandu;
pub mod merge;
pub mod sync;
pub mod wire;

use anyhow::{ensure, Result};
use rusqlite::{params, Connection};
use serde_json::{json, Value};

pub fn schema(conn: &Connection) -> Result<()> {
    conn.execute_batch(
        "PRAGMA foreign_keys=ON;
    CREATE TABLE IF NOT EXISTS articles(
        id TEXT PRIMARY KEY, meta TEXT NOT NULL, body TEXT NOT NULL, prefs TEXT NOT NULL
    );
    CREATE TABLE IF NOT EXISTS files(
        article_id TEXT REFERENCES articles(id) ON DELETE CASCADE,
        name TEXT, data BLOB, PRIMARY KEY(article_id,name)
    );",
    )?;
    library::setup(conn)
}

pub fn new_id(conn: &Connection) -> Result<String> {
    let mut id = chrono::Utc::now().timestamp_millis();
    while conn.query_row(
        "SELECT EXISTS(SELECT 1 FROM articles WHERE id=?1)",
        [id.to_string()],
        |r| r.get::<_, bool>(0),
    )? {
        id += 1;
    }
    Ok(id.to_string())
}

pub fn create(conn: &mut Connection, title: &str, text: &str, markdown: bool) -> Result<String> {
    ensure!(
        !text.trim().is_empty() && text.len() <= 8 << 20,
        "正文为空或超过 8 MiB"
    );
    let mut body = String::new();
    if markdown {
        use pulldown_cmark::{html, Event, Options, Parser};
        let parser = Parser::new_ext(text, Options::ENABLE_TABLES | Options::ENABLE_STRIKETHROUGH)
            .map(|e| match e {
                Event::Html(s) | Event::InlineHtml(s) => Event::Text(s),
                other => other,
            });
        html::push_html(&mut body, parser);
    } else {
        for line in text.lines().filter(|s| !s.trim().is_empty()) {
            let safe = line
                .replace('&', "&amp;")
                .replace('<', "&lt;")
                .replace('>', "&gt;");
            body.push_str(&format!("<p>{safe}</p>"));
        }
    }
    ensure!(body.len() <= 32 << 20, "排版后正文超过 32 MiB");
    let name = if title.trim().is_empty() {
        text.trim()
            .lines()
            .next()
            .unwrap()
            .trim_start_matches('#')
            .trim()
    } else {
        title.trim()
    };
    let tx = conn.transaction()?;
    let id = new_id(&tx)?;
    let meta = json!({"title":name.chars().take(300).collect::<String>(),"source":"本地文稿",
        "preview":text.split_whitespace().take(50).collect::<Vec<_>>().join(" ").chars().take(140).collect::<String>(),
        "length":text.chars().count(),"importedAt":chrono::Utc::now().timestamp_millis()});
    tx.execute(
        "INSERT INTO articles(id,meta,body,prefs) VALUES(?1,?2,?3,'{}')",
        params![id, meta.to_string(), body],
    )?;
    tx.commit()?;
    Ok(id)
}

// Return small summaries. Never send the entire offline archive with the list.
pub fn shelf(conn: &Connection, query: &str) -> Result<Vec<Value>> {
    library::search(conn, query.trim())?;
    let mut stmt=conn.prepare("SELECT id,meta,prefs FROM articles
        WHERE ?1 OR id IN (SELECT id FROM temp.search_hits)
        ORDER BY coalesce(nullif(json_extract(prefs,'$.collectAt'),0),json_extract(meta,'$.importedAt'),cast(id AS integer)) DESC")?;
    let mut rows = stmt.query([query.trim().is_empty()])?;
    let mut list = vec![];
    while let Some(row) = rows.next()? {
        let m: Value = serde_json::from_str(&row.get::<_, String>(1)?)?;
        let p: Value = serde_json::from_str(&row.get::<_, String>(2)?)?;
        let n = if let Some(raw) = p["marks"].as_str().filter(|s| !s.is_empty()) {
            let marks: Vec<Value> = serde_json::from_str(raw).unwrap_or_default();
            marks.iter().filter(|m| m["deleted"] != true).count()
        } else {
            0
        };
        let title = p["name"]
            .as_str()
            .filter(|s| !s.is_empty())
            .or_else(|| m["title"].as_str())
            .unwrap_or("无标题");
        let preview = p["summary"]
            .as_str()
            .filter(|s| !s.is_empty())
            .or_else(|| m["preview"].as_str())
            .unwrap_or("");
        list.push(json!({"id":row.get::<_,String>(0)?,"title":title,"source":m["source"],"preview":preview.chars().take(100).collect::<String>(),
          "marks":n,"star":p["star"],"done":p["done"],"pct":p["pct"],"tag":p["tag"],"cat":p["cat"]}));
    }
    Ok(list)
}

pub fn article(conn: &Connection, id: &str) -> Result<Value> {
    let (meta, body, prefs): (String, String, String) = conn.query_row(
        "SELECT meta,body,prefs FROM articles WHERE id=?1",
        [id],
        |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?)),
    )?;
    Ok(
        json!({"id":id,"meta":serde_json::from_str::<Value>(&meta)?,"body":body,"prefs":serde_json::from_str::<Value>(&prefs)?}),
    )
}

pub fn save(conn: &mut Connection, id: &str, patch: Value) -> Result<()> {
    let tx = conn.transaction()?;
    let raw: String = tx.query_row("SELECT prefs FROM articles WHERE id=?1", [id], |r| r.get(0))?;
    let mut prefs: Value = serde_json::from_str(&raw)?;
    ensure!(prefs.is_object(), "无效文章属性");
    for (key, v) in patch
        .as_object()
        .ok_or_else(|| anyhow::anyhow!("无效操作"))?
    {
        let valid = match key.as_str() {
            "star" | "done" => v.is_boolean(),
            "name" | "tag" | "cat" | "summary" => v.as_str().is_some_and(|s| s.len() <= 16384),
            "pct" => v.as_u64().is_some_and(|n| n <= 100),
            "spot" | "outline" | "marks" => {
                let s = v.as_str().unwrap_or_default();
                ensure!(s.encode_utf16().count() <= 2_000_000, "标注或目录过长");
                let data: Value = serde_json::from_str(s)?;
                if key == "marks" {
                    data.as_array()
                        .is_some_and(|a| a.iter().all(Value::is_object))
                } else {
                    data.is_object()
                }
            }
            _ => false,
        };
        ensure!(valid, "无效字段 {key}");
        prefs[key] = v.clone();
    }
    if patch.get("spot").is_some() {
        prefs["progressAt"] = json!(chrono::Utc::now().timestamp_millis());
    }
    tx.execute(
        "UPDATE articles SET prefs=?1 WHERE id=?2",
        params![prefs.to_string(), id],
    )?;
    tx.commit()?;
    Ok(())
}

pub fn image(conn: &Connection, id: &str, name: &str) -> Result<Vec<u8>> {
    ensure!(
        (2..=6).contains(&name.len())
            && name.starts_with('i')
            && name[1..].bytes().all(|c| c.is_ascii_digit()),
        "无效图片编号"
    );
    Ok(conn.query_row(
        "SELECT data FROM files WHERE article_id=?1 AND name=?2",
        params![id, name],
        |r| r.get(0),
    )?)
}
