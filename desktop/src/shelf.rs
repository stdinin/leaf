use crate::{library, merge};
use anyhow::{ensure, Context, Result};
use rusqlite::{params, Connection};
use serde_json::{json, Value};
use std::collections::HashSet;

// Keep large reader state and image blobs out of both the result set and IPC.
pub fn list(db: &Connection, query: &str, trash: bool) -> Result<Vec<Value>> {
    let query = query.trim();
    library::search(db, query)?;
    let mut stmt = db.prepare(
        "SELECT id,title,time,meta,json_remove(prefs,'$.marks','$.spot','$.outline'),
           (SELECT count(*) FROM json_each(nullif(json_extract(prefs,'$.marks'),''))
             WHERE json_type(value,'$.deleted') IS NOT 'true'),
           (SELECT name FROM files WHERE article_id=s.id AND name GLOB 'i[0-9]*'
              AND length(name)<=6 AND substr(name,2) NOT GLOB '*[^0-9]*'
              ORDER BY cast(substr(name,2) AS INTEGER),name LIMIT 1)
         FROM shelf_entries AS s
         WHERE (id IN (SELECT id FROM trash))=?1
           AND (?2 OR id IN (SELECT id FROM temp.search_hits))
         ORDER BY time DESC,id DESC",
    )?;
    let mut rows = stmt.query(params![trash, query.is_empty()])?;
    let mut list = Vec::new();
    while let Some(row) = rows.next()? {
        let m: Value = serde_json::from_str(row.get_ref(3)?.as_str()?)?;
        let p: Value = serde_json::from_str(row.get_ref(4)?.as_str()?)?;
        let preview = p["summary"]
            .as_str()
            .filter(|s| !s.is_empty())
            .or_else(|| m["preview"].as_str())
            .unwrap_or("");
        list.push(json!({
            "id":row.get_ref(0)?.as_str()?, "title":row.get_ref(1)?.as_str()?,
            "time":row.get::<_,i64>(2)?, "source":m["source"],
            "preview":preview.chars().take(100).collect::<String>(),
            "marks":row.get::<_,usize>(5)?, "thumb":row.get::<_,Option<String>>(6)?,
            "star":p["star"], "done":p["done"], "pct":p["pct"], "tag":p["tag"], "cat":p["cat"]
        }));
    }
    Ok(list)
}

pub fn annotations(db: &Connection) -> Result<Vec<Value>> {
    let mut stmt = db.prepare(
        "SELECT id,title,json_extract(prefs,'$.marks') AS raw_marks FROM shelf_entries
         WHERE id NOT IN (SELECT id FROM trash)
           AND nullif(raw_marks,'') IS NOT NULL
         ORDER BY time DESC,id DESC",
    )?;
    let mut rows = stmt.query([])?;
    let mut items = Vec::new();
    while let Some(row) = rows.next()? {
        let marks = library::notes(row.get_ref(2)?.as_str()?)?;
        if !marks.is_empty() {
            let mut item = json!({
                "id":row.get_ref(0)?.as_str()?, "title":row.get_ref(1)?.as_str()?
            });
            item["marks"] = Value::Array(marks);
            items.push(item);
        }
    }
    Ok(items)
}

pub fn batch(db: &mut Connection, data: &Value) -> Result<usize> {
    let ids = data["ids"].as_array().context("请选择文章")?;
    ensure!(!ids.is_empty(), "请选择文章");
    let op = data["op"].as_str().context("无效批量操作")?;
    let value = &data["value"];
    let names = match op {
        "star" | "done" if value.is_boolean() => None,
        "cat" | "tag" => {
            let raw = value.as_str().context("分类或标签应为文本")?;
            ensure!(raw.len() <= 16384, "分类或标签过长");
            let names = merge::append_names("", raw);
            ensure!(!names.is_empty(), "请输入分类或标签");
            Some(names)
        }
        "trash" | "restore" => None,
        _ => anyhow::bail!("无效批量操作或参数"),
    };

    let tx = db.transaction()?;
    let mut seen = HashSet::new();
    for id in ids {
        let id = id
            .as_str()
            .filter(|s| !s.is_empty())
            .context("无效文章编号")?;
        if !seen.insert(id) {
            continue;
        }
        let changed = match op {
            "trash" => tx
                .prepare_cached("INSERT INTO trash SELECT id FROM active_articles WHERE id=?1")?
                .execute([id])?,
            "restore" => tx
                .prepare_cached("DELETE FROM trash WHERE id=?1")?
                .execute([id])?,
            _ => {
                let raw: String = tx
                    .prepare_cached("SELECT prefs FROM active_articles WHERE id=?1")?
                    .query_row([id], |r| r.get(0))
                    .context("文章不在书架中")?;
                let mut prefs: Value = serde_json::from_str(&raw)?;
                ensure!(prefs.is_object(), "无效文章属性");
                prefs[op] = if let Some(names) = &names {
                    let joined = merge::append_names(prefs[op].as_str().unwrap_or(""), names);
                    ensure!(joined.len() <= 16384, "分类或标签过长");
                    Value::String(joined)
                } else {
                    value.clone()
                };
                tx.prepare_cached("UPDATE articles SET prefs=?1 WHERE id=?2")?
                    .execute(params![prefs.to_string(), id])?
            }
        };
        ensure!(changed == 1, "文章不存在或状态已改变");
    }
    tx.commit()?;
    Ok(seen.len())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{archive, article, image, save, schema, shelf};

    fn db() -> Result<Connection> {
        let db = Connection::open_in_memory()?;
        schema(&db)?;
        db.execute_batch(
            r#"INSERT INTO articles VALUES
            ('1','{"title":"甲","importedAt":100}','正文甲','{"collectAt":300,"tag":"甲,乙"}'),
            ('2','{"title":"乙","importedAt":200}','正文乙','{"collectAt":0}');
            INSERT INTO files VALUES ('1','i10',x'01'),('1','i2',x'02'),('1','original',x'03');"#,
        )?;
        Ok(db)
    }

    #[test]
    fn summaries_and_ordered_live_annotations() -> Result<()> {
        let mut db = db()?;
        let marks = json!([
            {"id":9,"text":"第一条","memo":"批注"},
            {"id":3,"deleted":true},
            {"id":2,"text":"第二条","color":4}
        ]);
        save(
            &mut db,
            "1",
            json!({"name":"新标题","marks":marks.to_string()}),
        )?;
        save(&mut db, "2", json!({"marks":r#"[{"deleted":true}]"#}))?;
        let items = shelf(&db, "")?;
        assert_eq!(items[0]["time"], 300);
        assert_eq!(items[0]["title"], "新标题");
        assert_eq!(items[0]["thumb"], "i2");
        assert_eq!(items[0]["marks"], 2);
        assert_eq!(items[1]["marks"], 0);
        assert_eq!(items[1]["time"], 200);
        assert_eq!(items[1].get("thumb"), Some(&Value::Null));
        assert_eq!(
            annotations(&db)?,
            vec![json!({"id":"1","title":"新标题","marks":[marks[0],marks[2]]})]
        );
        Ok(())
    }

    #[test]
    fn batch_is_atomic_and_deduplicates_ids_and_names() -> Result<()> {
        let mut db = db()?;
        for (op, value) in [
            ("star", json!(true)),
            ("done", json!(true)),
            ("cat", json!(" 甲，乙,甲 ")),
            ("tag", json!("乙，丙, 乙")),
        ] {
            assert_eq!(
                batch(&mut db, &json!({"ids":["1","2","1"],"op":op,"value":value}))?,
                2
            );
        }
        assert_eq!(shelf(&db, "丙")?.len(), 2);
        let before = article(&db, "1")?;
        assert_eq!(before["prefs"]["tag"], "甲，乙，丙");
        assert_eq!(before["prefs"]["cat"], "甲，乙");
        assert_eq!(before["prefs"]["star"], true);
        assert_eq!(before["prefs"]["done"], true);
        for request in [
            json!({"ids":["1","missing"],"op":"done","value":false}),
            json!({"ids":["1",2],"op":"trash"}),
            json!({"ids":["1"],"op":"star","value":"false"}),
            json!({"ids":["1"],"op":"cat","value":"， ,"}),
            json!({"ids":["1"],"op":"purge"}),
        ] {
            assert!(batch(&mut db, &request).is_err());
            assert_eq!(article(&db, "1")?, before);
        }
        batch(&mut db, &json!({"ids":["1","2"],"op":"star","value":false}))?;
        assert_eq!(article(&db, "2")?["prefs"]["star"], false);
        Ok(())
    }

    #[test]
    fn trash_is_searchable_local_and_reversible() -> Result<()> {
        let mut db = db()?;
        let dir = tempfile::tempdir()?;
        let full = dir.path().join("full.zip");
        archive::export(&db, &full)?;
        save(&mut db, "1", json!({"marks":r#"[{"text":"摘录"}]"#}))?;
        let before = article(&db, "1")?;
        batch(&mut db, &json!({"ids":["1"],"op":"trash"}))?;
        assert_eq!(archive::import(&mut db, &full)?, 0);
        assert!(article(&db, "1").is_err());
        assert!(save(&mut db, "1", json!({"done":true})).is_err());
        assert!(shelf(&db, "摘录")?.is_empty());
        assert_eq!(list(&db, "摘录", true)?[0]["thumb"], "i2");
        assert!(annotations(&db)?.is_empty());
        assert_eq!(image(&db, "1", "i2")?, [2]);
        assert_eq!(library::export(&db, dir.path())?, 1);

        let active = dir.path().join("active.zip");
        archive::export(&db, &active)?;
        let mut other = Connection::open_in_memory()?;
        assert_eq!(archive::import(&mut other, &active)?, 1);
        assert_eq!(shelf(&other, "")?[0]["id"], "2");
        assert!(image(&other, "1", "i2").is_err());

        assert!(batch(&mut db, &json!({"ids":["1","2"],"op":"restore"})).is_err());
        assert_eq!(list(&db, "", true)?.len(), 1);
        batch(&mut db, &json!({"ids":["1"],"op":"restore"}))?;
        assert_eq!(article(&db, "1")?, before);
        assert_eq!(shelf(&db, "摘录")?[0]["id"], "1");
        assert_eq!(image(&db, "1", "i10")?, [1]);
        Ok(())
    }

    #[test]
    fn sync_skips_trashed_identity_and_reserves_its_id() -> Result<()> {
        let mut local = db()?;
        let mut remote = db()?;
        batch(&mut local, &json!({"ids":["1"],"op":"trash"}))?;
        batch(&mut remote, &json!({"ids":["2"],"op":"trash"}))?;
        remote.execute_batch(
            "INSERT INTO articles SELECT '3',meta,body,prefs FROM articles WHERE id='1';
             UPDATE articles SET body='新正文' WHERE id='1';",
        )?;
        assert_eq!(
            merge::merge(&mut local, &remote)?,
            "新增 1 篇，合并 0 篇，保留本机回收站 1 篇"
        );
        assert_ne!(shelf(&local, "新正文")?[0]["id"], "1");
        assert_eq!(list(&local, "正文甲", true)?[0]["id"], "1");
        let mut empty = Connection::open_in_memory()?;
        schema(&empty)?;
        merge::merge(&mut empty, &remote)?;
        assert!(shelf(&empty, "正文乙")?.is_empty());
        Ok(())
    }

    #[test]
    fn sync_does_not_revive_a_trashed_variant_at_the_same_url() -> Result<()> {
        let mut local = db()?;
        let remote = db()?;
        for conn in [&local, &remote] {
            conn.execute_batch(
                r#"UPDATE articles SET meta='{"title":"标题","url":"https://example.org/a"}';"#,
            )?;
        }
        batch(&mut local, &json!({"ids":["1"],"op":"trash"}))?;
        merge::merge(&mut local, &remote)?;
        assert_eq!(shelf(&local, "")?.len(), 1);
        assert_eq!(list(&local, "", true)?.len(), 1);
        Ok(())
    }
}
