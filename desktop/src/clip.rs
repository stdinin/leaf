//! Boundary between untrusted WebView content and the offline library.
use anyhow::{ensure, Context, Result};
use base64::{engine::general_purpose::STANDARD, Engine};
use rusqlite::{params, Connection};
use serde_json::{json, Value};
use std::{borrow::Cow, collections::HashMap};
use url::Url;

fn canonical(raw: &str) -> Result<String> {
    ensure!(raw.len() <= 8192, "链接过长");
    let mut u = Url::parse(raw)?;
    ensure!(
        u.scheme() == "https"
            && u.host_str().is_some()
            && u.username().is_empty()
            && u.password().is_none(),
        "仅支持 HTTPS 网页"
    );
    if matches!(
        u.host_str(),
        Some("www.zhihu.com" | "zhuanlan.zhihu.com" | "zhihu.com")
    ) {
        u.set_query(None);
    }
    u.set_fragment(None);
    Ok(u.to_string())
}
fn known(db: &Connection) -> Result<HashMap<String, String>> {
    let mut stmt = db.prepare("SELECT id,json_extract(meta,'$.url') FROM articles")?;
    let mut rows = stmt.query([])?;
    let mut map = HashMap::new();
    while let Some(row) = rows.next()? {
        if let Ok(url) = canonical(row.get_ref(1)?.as_str().unwrap_or("")) {
            map.insert(url, row.get(0)?);
        }
    }
    Ok(map)
}
pub fn existing(db: &Connection, data: Value) -> Result<Value> {
    let urls = data["urls"].as_array().context("需要链接列表")?;
    ensure!(urls.len() <= 10000, "链接过多");
    let map = known(db)?;
    Ok(Value::Array(
        urls.iter()
            .map(|s| {
                json!(canonical(s.as_str().unwrap_or(""))
                    .ok()
                    .and_then(|k| map.get(&k)))
            })
            .collect(),
    ))
}
fn clean(html: &str) -> String {
    ammonia::Builder::default()
        .add_tags(["section", "figure", "figcaption", "mark"])
        .add_generic_attributes(["id", "class"])
        .add_tag_attributes("sup", ["data-note"])
        .url_relative(ammonia::UrlRelative::PassThrough)
        .url_schemes(["https", "http"].into_iter().collect())
        .attribute_filter(|_, attr, v| {
            let ok = match attr {
                "src" => v.strip_prefix('i').is_some_and(|n| {
                    (1..=5).contains(&n.len()) && n.bytes().all(|c| c.is_ascii_digit())
                }),
                "href" => {
                    v.starts_with("#ref-") || v.starts_with("https://") || v.starts_with("http://")
                }
                "id" => v.starts_with("ref-"),
                "class" => matches!(v, "footnotes" | "formula" | "note-link"),
                _ => true,
            };
            ok.then_some(Cow::Borrowed(v))
        })
        .clean(html)
        .to_string()
}
pub fn save(db: &mut Connection, data: Value) -> Result<Value> {
    let get = |k: &str| data[k].as_str().unwrap_or_default().trim();
    let url = canonical(get("url"))?;
    if let Some(id) = known(db)?.get(&url) {
        return Ok(json!({"id":id,"duplicate":true}));
    }
    let html = get("html");
    ensure!(
        !html.is_empty() && html.len() <= 8 << 20 && get("blocked").is_empty(),
        "未提取到有效正文"
    );
    let body = clean(html);
    ensure!(
        !body.trim().is_empty() && body.len() <= 32 << 20,
        "正文为空或过长"
    );
    let title = if get("title").is_empty() {
        &url
    } else {
        get("title")
    };
    let now = chrono::Utc::now().timestamp_millis();
    let meta = json!({"url":url,"title":title.chars().take(300).collect::<String>(),
       "source":get("source").chars().take(100).collect::<String>(),
       "preview":get("preview").chars().take(140).collect::<String>(),
       "length":data["length"].as_u64().unwrap_or(0),"importedAt":now});
    let mut prefs = json!({});
    if let Some(ms) = data["collectAt"]
        .as_i64()
        .filter(|v| (1262304000000..=now + 86400000).contains(v))
    {
        prefs["collectAt"] = json!(ms);
        prefs["collectDay"] = json!(data["collectDay"] == true);
    }
    let urls = data["images"]
        .as_array()
        .map(Vec::as_slice)
        .unwrap_or_default();
    ensure!(urls.len() <= 2000, "图片过多");
    let links: Vec<_> = urls
        .iter()
        .map(|s| {
            s.as_str()
                .filter(|u| u.starts_with("https://") && u.len() <= 8192)
                .unwrap_or("")
        })
        .collect();
    let tx = db.transaction()?;
    let id = crate::new_id(&tx)?;
    tx.execute(
        "INSERT INTO articles(id,meta,body,prefs) VALUES(?1,?2,?3,?4)",
        params![id, meta.to_string(), body, prefs.to_string()],
    )?;
    let mut bytes = 0;
    let mut saved = 0;
    if !links.is_empty() {
        tx.execute(
            "INSERT INTO files VALUES(?1,'links',?2)",
            params![id, serde_json::to_vec(&links)?],
        )?;
        for i in 0..links.len() {
            let Some(s) = data["photos"][i]
                .as_str()
                .filter(|s| !s.is_empty() && s.len() <= 12 << 20)
            else {
                continue;
            };
            let Ok(b) = STANDARD.decode(s) else { continue };
            if !(b.starts_with(b"\x89PNG\r\n\x1a\n")
                || b.starts_with(b"\xff\xd8\xff")
                || b.starts_with(b"GIF8")
                || b.get(8..12) == Some(b"WEBP")
                || b.get(4..12) == Some(b"ftypavif"))
            {
                continue;
            }
            bytes += b.len();
            ensure!(bytes <= 48 << 20, "离线图片超过 48 MiB");
            tx.execute(
                "INSERT INTO files VALUES(?1,?2,?3)",
                params![id, format!("i{i}"), b],
            )?;
            saved += 1;
        }
    }
    tx.commit()?;
    Ok(json!({"id":id,"saved":saved,"total":urls.len()}))
}

#[test]
fn captured_content_is_inert_and_idempotent() -> Result<()> {
    let mut db = Connection::open_in_memory()?;
    crate::schema(&db)?;
    let input = json!({"url":"https://zhuanlan.zhihu.com/p/42?x=1","title":"标题","html":"<script>alert(1)</script><p onclick='a()'>内容</p><img src=i0><img src='https://evil.org'><a href='javascript:evil()'>link</a><sup data-note='说明'>1</sup>","images":["https://img.example/a"],"photos":["iVBORw0KGgo="],"collectAt":1680100051000_i64});
    let result = save(&mut db, input.clone())?;
    let id = result["id"].as_str().unwrap();
    let a = crate::article(&db, id)?;
    let body = a["body"].as_str().unwrap();
    for bad in ["script", "onclick", "evil"] {
        assert!(!body.contains(bad));
    }
    assert!(body.contains("data-note") && body.contains("i0"));
    assert_eq!(result["saved"], 1);
    assert_eq!(a["prefs"]["collectAt"], 1680100051000_i64);
    assert_eq!(save(&mut db, input)?["duplicate"], true);
    assert!(save(&mut db, json!({"url":"file:///etc","html":"fake"})).is_err());
    assert_eq!(crate::shelf(&db, "")?.len(), 1);
    Ok(())
}
