//! 慢读 LEAF-MARK-V1 exports. Keep Android's article key separate from its
//! older note-id key: changing the latter would duplicate existing marks.
use anyhow::{ensure, Context, Result};
use base64::{engine::general_purpose::URL_SAFE_NO_PAD, Engine};
use chrono::{Datelike, FixedOffset, NaiveDate, NaiveDateTime, Timelike, Utc};
use regex::Regex;
use rusqlite::{params, Connection};
use serde_json::{json, Value};
use sha2::{Digest, Sha256};
use std::collections::{HashMap, HashSet};
use std::sync::LazyLock;
use url::Url;

const START: &str = "[[LEAF-MARK-V1]]\n";
static EDGE: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?m)^\[\[LEAF-MARK-V1\]\]\n[A-Z]+=|^\[\[END-LEAF-MARK\]\][ \t]*$").unwrap()
});
static FIELD: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?m)^(TITLE|LINK|CREATED|YEAR|MONTH|DAY|HOUR|MINUTE|SECOND|COLOR|BGCOLOR|TEXTCOLOR|UNDERLINE)=").unwrap()
});

fn records(raw: &str) -> Result<(Vec<&str>, usize)> {
    let edges: Vec<_> = EDGE.find_iter(raw).collect();
    let mut gaps = HashMap::new();
    let mut separator = "";
    let mut most = 0;
    for pair in edges.windows(2) {
        if !pair[0].as_str().starts_with(START) && pair[1].as_str().starts_with(START) {
            let gap = raw[pair[0].end()..pair[1].start()].trim();
            let count = gaps.entry(gap).or_insert(0);
            *count += 1;
            if !gap.is_empty() && *count > most {
                most = *count;
                separator = gap;
            }
        }
    }
    let mut open = None;
    let mut rows = Vec::new();
    for edge in edges {
        let start = edge.as_str().starts_with(START);
        if let Some(begin) = open.take() {
            let mut row = &raw[begin..edge.start()];
            // A following start can rescue an unclosed row. A truncated EOF cannot.
            if start && !separator.is_empty() {
                while let Some(rest) = row.trim_end().strip_suffix(separator) {
                    row = rest;
                }
            }
            rows.push(row);
        }
        if start {
            open = Some(edge.start() + START.len());
        }
    }
    ensure!(
        !rows.is_empty() || open.is_some(),
        "没有识别到 LEAF-MARK-V1 标注记录"
    );
    Ok((rows, usize::from(open.is_some())))
}

fn link(raw: &str) -> Option<String> {
    let (scheme, rest) = raw.split_once("://")?;
    let authority = rest.split(['/', '?', '#']).next()?;
    if !matches!(scheme.to_ascii_lowercase().as_str(), "http" | "https")
        || authority.is_empty()
        || authority.contains('@')
        || authority.contains('\\')
    {
        return None;
    }
    let mut fixed = raw.to_owned();
    if needs_repair(raw) {
        fixed.clear();
        for (i, &b) in raw.as_bytes().iter().enumerate() {
            if b.is_ascii_alphanumeric()
                || b"._~:/?#[]@!$&'()*+,;=-".contains(&b)
                || (b == b'%' && escaped(raw, i))
            {
                fixed.push(b as char);
            } else {
                fixed.push_str(&format!("%{b:02X}"));
            }
        }
    }
    Url::parse(&fixed).ok()?.host_str()?;
    Some(format!("https://{}", &fixed[scheme.len() + 3..]))
}

fn escaped(s: &str, i: usize) -> bool {
    s.as_bytes()
        .get(i + 1..i + 3)
        .is_some_and(|v| v.iter().all(u8::is_ascii_hexdigit))
}

fn needs_repair(s: &str) -> bool {
    s.bytes().enumerate().any(|(i, b)| {
        b <= 32 || b == 127 || b"\"<>\\^\x60{}|".contains(&b) || (b == b'%' && !escaped(s, i))
    })
}

static TRACKING: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?i)^(utm_[a-z0-9_]+|spm|spm_id_from|fbclid|gclid|yclid|msclkid|_hsenc|_hsmi|mc_cid|mc_eid|igshid|is_copy_url|vd_source|share_source|share_medium|share_plat|share_session_id|share_tag)$").unwrap()
});
static OLD_TRACKING: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"(?i)^(utm_[a-z_]+|spm|fbclid|gclid)$").unwrap());
static ZHIHU: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"^/(?:((?:question/[0-9]+/)?answers?)|(p|tardis/zm/art)|(pin|question))/([0-9]+)")
        .unwrap()
});
static RED: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"^/(?:explore|discovery/item)/([a-zA-Z0-9_-]+)").unwrap());
static SHORT: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"^/s/[a-zA-Z0-9_-]+$").unwrap());

fn key(raw: &str, legacy: bool) -> String {
    let Ok(url) = Url::parse(raw) else {
        return raw.to_owned();
    };
    let Some(host) = url.host_str() else {
        return raw.to_owned();
    };
    let Some((_, rest)) = raw.split_once("://") else {
        return raw.to_owned();
    };
    let authority = rest.split(['/', '?', '#']).next().unwrap_or("");
    if authority.is_empty()
        || authority.contains('@')
        || needs_repair(raw)
        || (!legacy && !matches!(url.scheme(), "http" | "https"))
    {
        return raw.to_owned();
    }
    // java.net.URI retains raw escapes, Unicode and explicit default ports.
    let port = authority
        .rsplit_once(':')
        .and_then(|(_, s)| s.parse::<u16>().ok());
    let suffix = rest[authority.len()..].split('#').next().unwrap_or("");
    let (path, query) = suffix
        .split_once('?')
        .map_or((suffix, None), |(p, q)| (p, Some(q)));
    let path = path.trim_end_matches('/');
    let site = if legacy {
        host
    } else {
        host.strip_prefix("www.").unwrap_or(host)
    };
    if site == "zhihu.com" || site.ends_with(".zhihu.com") {
        if let Some(c) = ZHIHU.captures(path) {
            let old_host = port.is_none()
                && matches!(host, "zhihu.com" | "www.zhihu.com" | "zhuanlan.zhihu.com");
            let old_path = &c[0] == path
                && (c.get(1).is_none()
                    || c[1].starts_with("question/") && c[1].ends_with("/answer"));
            if !legacy || old_host && old_path {
                let id = &c[4];
                if c.get(1).is_some() {
                    return format!("zhihu/answer/{id}");
                }
                if c.get(2).is_some() {
                    return if legacy {
                        format!("zhihu/p/{id}")
                    } else {
                        format!("zhihu/p{id}")
                    };
                }
                return format!("zhihu/{}/{id}", &c[3]);
            }
        }
    } else if !legacy && site == "xiaohongshu.com" {
        if let Some(c) = RED.captures(path) {
            return format!("{site}/{}", &c[1]);
        }
    }
    let ignore = if legacy { &OLD_TRACKING } else { &TRACKING };
    let mut params: Vec<_> = query
        .into_iter()
        .flat_map(|q| q.split('&'))
        .filter(|p| !ignore.is_match(p.split('=').next().unwrap_or("")))
        .collect();
    if host == "mp.weixin.qq.com" {
        if path == "/s" {
            let fields: HashMap<_, _> = params.iter().filter_map(|s| s.split_once('=')).collect();
            if let (Some(biz), Some(mid), Some(idx)) =
                (fields.get("__biz"), fields.get("mid"), fields.get("idx"))
            {
                return format!("{host}/s?__biz={biz}&mid={mid}&idx={idx}");
            }
        } else if SHORT.is_match(path) {
            params.clear();
        }
    }
    params.sort_unstable_by(|a, b| a.encode_utf16().cmp(b.encode_utf16()));
    let port = port.map_or_else(String::new, |n| format!(":{n}"));
    let query = if params.is_empty() {
        String::new()
    } else {
        format!("?{}", params.join("&"))
    };
    format!("{site}{port}{path}{query}")
}

fn shanghai(dt: NaiveDateTime) -> i64 {
    // Asia/Shanghai's only daylight-saving periods after 1970. Java moves
    // times in the spring gap forward and uses the earlier offset in autumn.
    let daylight = match dt.year() {
        1986 => 50403..91402,
        1987 => 41203..91302,
        1988 => 41703..91102,
        1989 => 41603..91702,
        1990 => 41503..91602,
        1991 => 41403..91502,
        _ => 0..0,
    };
    let hour = dt.month() * 10000 + dt.day() * 100 + dt.hour();
    let offset = if daylight.contains(&hour) { 9 } else { 8 };
    dt.and_utc().timestamp_millis() - offset * 3_600_000
}

fn date(parts: &[u32]) -> Option<NaiveDateTime> {
    NaiveDate::from_ymd_opt(*parts.first()? as i32, *parts.get(1)?, *parts.get(2)?)?.and_hms_opt(
        *parts.get(3).unwrap_or(&0),
        *parts.get(4).unwrap_or(&0),
        *parts.get(5).unwrap_or(&0),
    )
}

fn timestamp(created: &str, fields: &HashMap<&str, &str>) -> Option<i64> {
    static NUMBER: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"[0-9]{1,16}").unwrap());
    const NAMES: [&str; 6] = ["YEAR", "MONTH", "DAY", "HOUR", "MINUTE", "SECOND"];
    if created.len() == 19 {
        if let Ok(dt) = NaiveDateTime::parse_from_str(created, "%Y-%m-%d %H:%M:%S") {
            return Some(shanghai(dt));
        }
    }
    let exact: Option<Vec<u32>> = NAMES
        .iter()
        .map(|name| fields.get(name)?.parse().ok())
        .collect();
    if let Some(dt) = exact.as_deref().and_then(date) {
        return Some(shanghai(dt));
    }
    let numbers: Vec<_> = NUMBER
        .find_iter(created)
        .take(6)
        .map(|m| m.as_str())
        .collect();
    if let [n] = numbers.as_slice() {
        let n = n.parse::<i64>().ok()?;
        if n >= 100_000_000_000
            || created.len() == 10 && created.bytes().all(|b| b.is_ascii_digit())
        {
            let ms = if n >= 100_000_000_000 { n } else { n * 1000 };
            return (ms < 4_102_444_800_000).then_some(ms);
        }
    }
    let parts: Vec<u32> = if numbers.len() >= 3 {
        numbers
            .iter()
            .map(|s| s.parse().ok())
            .collect::<Option<_>>()?
    } else {
        NAMES
            .iter()
            .map_while(|name| {
                fields
                    .get(name)?
                    .chars()
                    .filter(char::is_ascii_digit)
                    .collect::<String>()
                    .parse()
                    .ok()
            })
            .collect()
    };
    if !(1990..=2100).contains(parts.first()?) {
        return None;
    }
    date(&parts).map(shanghai)
}

fn color(value: &str) -> String {
    let s = value.trim();
    let s = s.strip_prefix('#').unwrap_or(s).to_ascii_lowercase();
    if !s.bytes().all(|b| b.is_ascii_hexdigit()) {
        return String::new();
    }
    match s.len() {
        3 | 4 => s.chars().flat_map(|c| [c, c]).collect(),
        6 | 8 => s,
        _ => String::new(),
    }
}

fn palette(rgb: &str) -> u8 {
    if rgb.is_empty() {
        return 0;
    }
    let n = i32::from_str_radix(&rgb[..6], 16).unwrap();
    let (r, g, b) = (n >> 16, n >> 8 & 255, n & 255);
    let high = r.max(g).max(b);
    let span = (high - r.min(g).min(b)) as f32;
    if span < 38.0 {
        return 0;
    }
    let hue = if high == r {
        (g - b) as f32 * 60.0 / span
    } else if high == g {
        120.0 + (b - r) as f32 * 60.0 / span
    } else {
        240.0 + (r - g) as f32 * 60.0 / span
    };
    if !(15.0..270.0).contains(&hue) {
        3
    } else if hue < 34.0 {
        4
    } else if hue < 75.0 {
        0
    } else if hue < 165.0 {
        1
    } else if hue < 199.0 {
        5
    } else {
        2
    }
}

struct Group {
    title: String,
    url: String,
    notes: Vec<Value>,
}

fn digest(value: Value) -> String {
    // org.json quotes a slash immediately following '<'.
    URL_SAFE_NO_PAD.encode(Sha256::digest(
        value.to_string().replace("</", "<\\/").as_bytes(),
    ))
}

fn parse(row: &str, last: &mut Option<i64>, now: i64) -> Option<(String, Group)> {
    let (header, body) = row.split_once("\n[[TEXT]]\n")?;
    let body = body.strip_suffix('\n').unwrap_or(body);
    let (text, memo) = if let Some(note) = body.strip_prefix("[[NOTE]]\n") {
        ("", note)
    } else if let Some((text, memo)) = body.split_once("\n[[NOTE]]\n") {
        (text, memo)
    } else {
        (body.strip_suffix("\n[[NOTE]]").unwrap_or(body), "")
    };
    if text.trim().is_empty() && memo.trim().is_empty() {
        return None;
    }
    let mut fields = HashMap::new();
    let mut matches = FIELD.find_iter(header).peekable();
    while let Some(m) = matches.next() {
        let end = matches.peek().map_or(header.len(), |next| next.start() - 1);
        fields
            .entry(m.as_str().trim_end_matches('='))
            .or_insert(&header[m.end()..end]);
    }
    let field = |name: &str| fields.get(name).copied().unwrap_or("").trim();
    let raw = field("LINK");
    let title = field("TITLE");
    let url = link(raw).unwrap_or_default();
    let created = field("CREATED");
    if let Some(ms) = timestamp(created, &fields).filter(|&ms| ms >= 0) {
        *last = Some(ms);
    }
    let time = last.unwrap_or(now);
    let rgb = color(field("COLOR"));
    let bg = color(field("BGCOLOR"));
    let fg = color(field("TEXTCOLOR"));
    let line = field("UNDERLINE");
    let swatch = if !rgb.is_empty() {
        &rgb
    } else if !bg.is_empty() {
        &bg
    } else {
        &fg
    };
    // An import-time fallback must not put the wall clock in the dedup key.
    let id = digest(json!([
        key(raw, true),
        last.unwrap_or(0),
        text,
        memo,
        rgb,
        bg,
        fg,
        line
    ]));
    let group = if !url.is_empty() {
        key(&url, false)
    } else if !title.is_empty() {
        format!("text:{title}")
    } else {
        format!("untitled:{id}")
    };
    let note = json!({
        "text":text, "memo":memo, "time":time, "color":palette(swatch), "under":!line.is_empty(),
        "manduId":id, "manduCreated":created, "manduTitle":title, "manduUrl":raw,
        "sourceColor":rgb, "bgColor":bg, "textColor":fg, "underline":line
    });
    let title = if title.is_empty() {
        Url::parse(&url)
            .ok()
            .and_then(|u| u.host_str().map(str::to_owned))
            .unwrap_or_else(|| "未命名文章".into())
    } else {
        title.to_owned()
    };
    Some((
        group,
        Group {
            title,
            url,
            notes: vec![note],
        },
    ))
}

fn string<'a>(value: &'a Value, field: &str) -> &'a str {
    value[field].as_str().unwrap_or("")
}

fn catalog(conn: &Connection) -> Result<HashMap<String, String>> {
    let mut index = HashMap::new();
    let mut stmt = conn.prepare("SELECT id,meta FROM articles ORDER BY id")?;
    let mut rows = stmt.query([])?;
    while let Some(row) = rows.next()? {
        let id: String = row.get(0)?;
        let meta: Value = serde_json::from_str(&row.get::<_, String>(1)?)?;
        let url = string(&meta, "url").trim();
        let excerpt = meta["manduExcerpts"] == true;
        if !url.is_empty() {
            let k = key(url, false);
            if excerpt {
                index.entry(k).or_insert(id);
            } else {
                index.insert(k, id);
            }
        } else if excerpt {
            let k = meta["manduGroup"]
                .as_str()
                .map(str::to_owned)
                .unwrap_or_else(|| format!("text:{}", string(&meta, "title")));
            index.entry(k).or_insert(id);
        }
    }
    Ok(index)
}

fn create(conn: &Connection, k: &str, group: &Group) -> Result<String> {
    let id = crate::new_id(conn)?;
    let date = Utc::now().with_timezone(&FixedOffset::east_opt(8 * 3600).unwrap());
    let mut meta = json!({
        "title":group.title, "url":group.url, "source":"慢读标注", "strategy":"慢读标注",
        "manduExcerpts":true, "date":date.format("%m月%d日").to_string()
    });
    let mut body = String::from("<p>这篇文章只有摘录，点击「标注」查看摘录和笔记。</p>");
    if group.url.is_empty() {
        meta["manduGroup"] = json!(k);
    } else {
        let href = group
            .url
            .replace('&', "&amp;")
            .replace('"', "&quot;")
            .replace('<', "&lt;")
            .replace('>', "&gt;")
            .replace('\'', "&#39;");
        body.push_str(&format!("<p><a href=\"{href}\">原文链接</a></p>"));
    }
    conn.execute(
        "INSERT INTO articles(id,meta,body,prefs) VALUES(?1,?2,?3,'{}')",
        params![id, meta.to_string(), body],
    )?;
    Ok(id)
}

fn signature(note: &Value) -> (String, i64, String, String) {
    (
        key(string(note, "manduUrl"), false),
        note["time"].as_i64().unwrap_or(0),
        string(note, "text").to_owned(),
        string(note, "memo").to_owned(),
    )
}

fn append(conn: &Connection, id: &str, notes: Vec<Value>) -> Result<usize> {
    let raw: String =
        conn.query_row("SELECT prefs FROM articles WHERE id=?1", [id], |r| r.get(0))?;
    let mut prefs: Value = serde_json::from_str(&raw)?;
    ensure!(prefs.is_object(), "文章 {id} 的 prefs 格式错误");
    let mut marks: Vec<Value> = match prefs.get("marks") {
        None | Some(Value::Null) => Vec::new(),
        Some(Value::String(s)) if s.is_empty() => Vec::new(),
        Some(Value::String(s)) => serde_json::from_str(s).context("无法读取已有标注")?,
        Some(Value::Array(a)) => a.clone(),
        _ => anyhow::bail!("文章 {id} 的 marks 格式错误"),
    };
    let before = marks.len();
    let mut ids = HashSet::new();
    let mut seen = HashSet::new();
    for n in &marks {
        if let Some(old) = n["manduId"].as_str() {
            ids.insert(old.to_owned());
            seen.insert(signature(n));
        }
    }
    for n in notes {
        if ids.insert(string(&n, "manduId").to_owned()) && seen.insert(signature(&n)) {
            marks.push(n);
        }
    }
    let added = marks.len() - before;
    if added > 0 {
        let encoded = serde_json::to_string(&marks)?;
        ensure!(
            encoded.encode_utf16().count() <= 2_000_000,
            "单篇文章标注超过拾页的存储上限"
        );
        prefs["marks"] = Value::String(encoded);
        conn.execute(
            "UPDATE articles SET prefs=?1 WHERE id=?2",
            params![prefs.to_string(), id],
        )?;
    }
    Ok(added)
}

pub fn import(conn: &mut Connection, content: &str) -> Result<Value> {
    ensure!(content.len() <= 16 << 20, "标注文件超过 16 MiB");
    let raw = content
        .trim_start_matches('\u{feff}')
        .replace("\r\n", "\n")
        .replace('\r', "\n");
    let (rows, mut invalid) = records(&raw)?;
    let now = Utc::now().timestamp_millis();
    let mut last = None;
    let mut groups: Vec<(String, Group)> = Vec::new();
    let mut positions = HashMap::<String, usize>::new();
    for row in rows {
        if let Some((k, group)) = parse(row, &mut last, now) {
            if let Some(&i) = positions.get(&k) {
                groups[i].1.notes.extend(group.notes);
            } else {
                positions.insert(k.clone(), groups.len());
                groups.push((k, group));
            }
        } else {
            invalid += 1;
        }
    }
    crate::schema(conn)?;
    let tx = conn.transaction()?;
    let index = catalog(&tx)?;
    let (mut added, mut skipped) = (0, 0);
    for (k, group) in groups {
        let id = match index.get(&k) {
            Some(id) => id.clone(),
            None => create(&tx, &k, &group)?,
        };
        let total = group.notes.len();
        let count = append(&tx, &id, group.notes)?;
        added += count;
        skipped += total - count;
    }
    tx.commit()?;
    Ok(json!({"added":added, "skipped":skipped, "invalid":invalid}))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn stored(conn: &Connection) -> Result<Vec<Value>> {
        let mut stmt = conn.prepare("SELECT prefs FROM articles ORDER BY rowid")?;
        let mut rows = stmt.query([])?;
        let mut all = Vec::new();
        while let Some(row) = rows.next()? {
            let prefs: Value = serde_json::from_str(&row.get::<_, String>(0)?)?;
            let marks: Vec<Value> = serde_json::from_str(prefs["marks"].as_str().unwrap())?;
            all.extend(marks);
        }
        Ok(all)
    }

    #[test]
    fn android_golden_ids_and_fields() -> Result<()> {
        let input = include_str!("../../tests/mandu-golden.md");
        let mut db = Connection::open_in_memory()?;
        assert_eq!(
            import(&mut db, input)?,
            json!({"added":8,"skipped":0,"invalid":0})
        );
        let notes = stored(&db)?;
        let ids = [
            "2r4_hL7Yb7MeXISu3YW-XmqvKCAFvOrtlej20SKSjr8",
            "sNuK_7JXTqSYXFWikLVRu6SlU_zTtlLryrY2RDdaQSk",
            "DjrY9g6AORx4qQXvSd37I3jWvR8hWIFaLeCLz5FztWU",
            "WhwIA-3KruzlUg1iP2OvswpnUkFZIlqbIRQszBDGRtU",
            "3RM-Tl0ST8aQ4EqBMwjArE0bPzcZmZe6VJpCoRyZ3d8",
            "wilTW57CK8UptuxYI_90YV-kT-7h0N2hdJGeZ_IPYuU",
            "ONAZjgQ4S0LWVjL2E51-hQ44jkZXygadjsGexC3BJYs",
            "6DXkyvDPUi77PhxWTwXp_rU8F1XXz0jvRApxjOI6pcU",
        ];
        assert_eq!(notes.len(), ids.len());
        for (n, id) in notes.iter().zip(ids) {
            assert_eq!(n["manduId"], id);
        }
        assert_eq!(
            notes[0],
            json!({
                "text":"第一行 \n第二行\n\n","memo":"笔记一\n\n笔记二","time":1722668638000_i64,
                "color":4,"under":true,"underline":"wavy","manduId":ids[0],"manduTitle":"示例",
                "manduCreated":"2024-08-03 15:03:58","sourceColor":"ff9922","bgColor":"ff992210",
                "textColor":"335577aa","manduUrl":"https://mp.weixin.qq.com/s?idx=1&mid=17&__biz=foo"
            })
        );
        assert_eq!(notes[2]["color"], 3);
        assert_eq!(
            import(&mut db, input)?,
            json!({"added":0,"skipped":8,"invalid":0})
        );
        Ok(())
    }

    #[test]
    fn device_fixture_merges_with_existing_bodies() -> Result<()> {
        let mut db = Connection::open_in_memory()?;
        crate::schema(&db)?;
        let expected: Value =
            serde_json::from_str(include_str!("../../tests/ManduDevice.expected.json"))?;
        let input = include_str!("../../tests/ManduDevice.fixture.md");
        for (i, article) in expected["bodies"].as_array().unwrap().iter().enumerate() {
            db.execute(
                "INSERT INTO articles(id,meta,body,prefs) VALUES(?1,?2,?3,?4)",
                params![
                    i.to_string(),
                    article.to_string(),
                    article["html"].as_str().unwrap(),
                    json!({"star":true,"marks":"[]"}).to_string()
                ],
            )?;
        }
        assert_eq!(
            import(&mut db, input)?,
            json!({"added":expected["total"],"skipped":0,"invalid":1})
        );
        let count: i64 = db.query_row("SELECT count(*) FROM articles", [], |r| r.get(0))?;
        assert_eq!(expected["articles"], count);
        for (i, article) in expected["existing"].as_array().unwrap().iter().enumerate() {
            let (body, prefs): (String, String) = db.query_row(
                "SELECT body,prefs FROM articles WHERE id=?1",
                [i.to_string()],
                |r| Ok((r.get(0)?, r.get(1)?)),
            )?;
            assert_eq!(expected["bodies"][i]["html"], body);
            let prefs: Value = serde_json::from_str(&prefs)?;
            assert_eq!(prefs["star"], true);
            let marks: Vec<Value> = serde_json::from_str(prefs["marks"].as_str().unwrap())?;
            assert_eq!(article["marks"], marks.len());
        }
        let notes = stored(&db)?;
        assert_eq!(
            expected["withNote"],
            notes.iter().filter(|n| n["memo"] != "").count()
        );
        assert_eq!(
            import(&mut db, input)?,
            json!({"added":0,"skipped":118,"invalid":1})
        );
        Ok(())
    }

    #[test]
    fn unlinked_and_undated_survive_reimport() -> Result<()> {
        let mut db = Connection::open_in_memory()?;
        let input = "[[LEAF-MARK-V1]]\nTITLE=离线\n[[TEXT]]\nx\n[[END-LEAF-MARK]]\n\
            [[LEAF-MARK-V1]]\nTITLE=离线\nLINK=javascript:alert(1)\n[[TEXT]]\n\n[[NOTE]]\ny\n[[END-LEAF-MARK]]\n\
            [[LEAF-MARK-V1]]\nTITLE=\n[[TEXT]]\nz\n[[END-LEAF-MARK]]\n\
            [[LEAF-MARK-V1]]\nTITLE=截断\n[[TEXT]]\ntruncated";
        assert_eq!(
            import(&mut db, input)?,
            json!({"added":3,"skipped":0,"invalid":1})
        );
        let before = stored(&db)?;
        assert_eq!(before[1]["manduUrl"], "javascript:alert(1)");
        assert_eq!(before[1]["memo"], "y");
        let count: i64 = db.query_row(
            "SELECT count(*) FROM articles WHERE body NOT LIKE '%href=%'",
            [],
            |r| r.get(0),
        )?;
        assert_eq!(count, 2);
        assert_eq!(
            import(&mut db, input)?,
            json!({"added":0,"skipped":3,"invalid":1})
        );
        assert_eq!(stored(&db)?, before);
        Ok(())
    }

    #[test]
    fn preserves_local_marks_and_recognizes_older_ids() -> Result<()> {
        let mut db = Connection::open_in_memory()?;
        crate::schema(&db)?;
        let local = json!({"text":"x","custom":{"position":42}});
        let old = json!({"manduId":"old","manduUrl":"http://www.zhihu.com/answer/7",
            "text":"x","memo":"","time":1712345678000_i64});
        let prefs = json!({"marks":json!([local,old]).to_string(),"tag":"a"});
        db.execute(
            "INSERT INTO articles VALUES('1',?1,'original',?2)",
            params![
                json!({"url":"https://www.zhihu.com/question/1/answer/7"}).to_string(),
                prefs.to_string()
            ],
        )?;
        let row = "[[LEAF-MARK-V1]]\nLINK=https://oia.zhihu.com/answers/7\nCREATED=1712345678\n[[TEXT]]\nx\n[[END-LEAF-MARK]]\n";
        let input = format!("{row}{}", row.replace("1712345678", "1712345679"));
        assert_eq!(
            import(&mut db, &input)?,
            json!({"added":1,"skipped":1,"invalid":0})
        );
        let notes = stored(&db)?;
        assert_eq!(notes[0], local);
        assert_eq!(notes[1], old);
        assert_eq!(notes[2]["time"], 1712345679000_i64);
        Ok(())
    }

    #[test]
    fn corrupt_existing_marks_roll_back_the_batch() -> Result<()> {
        let mut db = Connection::open_in_memory()?;
        crate::schema(&db)?;
        db.execute(
            "INSERT INTO articles VALUES('1',?1,'body',?2)",
            params![
                json!({"url":"https://zhuanlan.zhihu.com/p/26377629"}).to_string(),
                json!({"marks":"["}).to_string()
            ],
        )?;
        assert!(import(&mut db, include_str!("../../tests/mandu-golden.md")).is_err());
        let count: i64 = db.query_row("SELECT count(*) FROM articles", [], |r| r.get(0))?;
        assert_eq!(count, 1);
        Ok(())
    }
}
