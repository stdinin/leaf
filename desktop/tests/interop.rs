use anyhow::{ensure, Result};
use leaf_desktop::{archive, article, create, image, save, schema, shelf};
use rusqlite::Connection;
use serde_json::json;
use std::process::Command;

#[test]
#[ignore = "requires JDK 12 or newer"]
fn android_archive_round_trip() -> Result<()> {
    let dir = tempfile::tempdir()?;
    let tmp = dir.path();
    ensure!(Command::new("java")
        .args([
            "-m",
            "jdk.compiler/com.sun.tools.javac.Main",
            "-encoding",
            "UTF-8",
            "-d"
        ])
        .arg(tmp)
        .args(["../Archive.java", "tests/Bridge.java"])
        .status()?
        .success());
    let java = |mode: &str| {
        Command::new("java")
            .arg("-cp")
            .arg(tmp)
            .args(["studio.leaf.reader.Bridge", mode])
            .arg(tmp)
            .status()
    };
    ensure!(java("write")?.success());
    let mut db = Connection::open_in_memory()?;
    assert_eq!(archive::import(&mut db, &tmp.join("android.zip"))?, 1);
    assert_eq!(image(&db, "73", "i0")?, [1, 3, 5, 7]);
    let notes = json!([{"id":"id1","text":"测试正文","memo":"电脑批注","time":123,"color":2}]);
    save(
        &mut db,
        "73",
        json!({"marks":notes.to_string(),"star":true}),
    )?;
    assert_eq!(shelf(&db, "电脑批注")?[0]["marks"], 1);
    archive::export(&db, &tmp.join("desktop.zip"))?;
    ensure!(java("read")?.success());
    Ok(())
}

#[test]
fn reopen_and_preserve_after_invalid_patch() -> Result<()> {
    let tmp = tempfile::tempdir()?;
    let path = tmp.path().join("test.db");
    let mut db = Connection::open(&path)?;
    schema(&db)?;
    let id = create(
        &mut db,
        "标题",
        "## 章节\n\n正文\n\n<script>bad()</script>",
        true,
    )?;
    save(
        &mut db,
        &id,
        json!({"done":true,"pct":48,"spot":"{\"ratio\":0.48}"}),
    )?;
    assert!(save(&mut db, &id, json!({"done":false,"marks":"broken"})).is_err());
    drop(db);
    let db = Connection::open(&path)?;
    let item = article(&db, &id)?;
    assert_eq!(item["prefs"]["done"], true);
    assert_eq!(item["prefs"]["pct"], 48);
    assert!(item["body"].as_str().unwrap().contains("<h2>章节</h2>"));
    assert!(!item["body"].as_str().unwrap().contains("<script>"));
    assert_eq!(shelf(&db, "正文")?.len(), 1);
    assert!(shelf(&db, "无结果")?.is_empty());
    Ok(())
}
