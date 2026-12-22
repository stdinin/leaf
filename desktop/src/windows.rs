use anyhow::{ensure, Result};
use leaf_desktop as leaf;
use rusqlite::Connection;
use serde_json::{json, Value};
use std::{fs, sync::Mutex};
use tauri::Manager;

type Shelf = Mutex<Connection>;

#[tauri::command]
async fn request(app: tauri::AppHandle, action: String, data: Value) -> Result<Value, String> {
    tauri::async_runtime::spawn_blocking(move || {
        let shelf = app.state::<Shelf>();
        handle(&shelf, &action, data).map_err(|e| format!("{e:#}"))
    })
    .await
    .map_err(|e| e.to_string())?
}

fn handle(shelf: &Shelf, action: &str, data: Value) -> Result<Value> {
    let lock = || {
        shelf
            .lock()
            .map_err(|_| anyhow::anyhow!("书架已锁定，请重启拾页"))
    };
    let field = |key: &str| data[key].as_str().unwrap_or_default();
    let id = field("id");
    match action {
        "list" => leaf::shelf(&*lock()?, field("query")).map(Value::Array),
        "get" => leaf::article(&*lock()?, id),
        "save" => {
            leaf::save(&mut *lock()?, id, data["patch"].clone())?;
            Ok(Value::Null)
        }
        "create" => Ok(json!(leaf::create(
            &mut *lock()?,
            field("title"),
            field("text"),
            true
        )?)),
        "mandu" => leaf::mandu::import(&mut *lock()?, field("text")),
        "import" => {
            let Some(path) = rfd::FileDialog::new()
                .add_filter("拾页完整备份", &["zip"])
                .pick_file()
            else {
                return Ok(Value::Null);
            };
            Ok(json!(leaf::archive::import(&mut *lock()?, &path)?))
        }
        "backup" => {
            let name = chrono::Local::now()
                .format("Leaf-%Y%m%d-%H%M%S.zip")
                .to_string();
            let Some(path) = rfd::FileDialog::new()
                .add_filter("拾页完整备份", &["zip"])
                .set_file_name(name)
                .save_file()
            else {
                return Ok(Value::Null);
            };
            ensure!(
                path.extension()
                    .is_some_and(|ext| ext.eq_ignore_ascii_case("zip")),
                "请选择 .zip 文件"
            );
            leaf::archive::export(&*lock()?, &path)?;
            Ok(json!(true))
        }
        "markdown" => {
            let Some(path) = rfd::FileDialog::new()
                .add_filter("Markdown", &["md"])
                .set_file_name("Leaf-标注.md")
                .save_file()
            else {
                return Ok(Value::Null);
            };
            ensure!(
                path.extension()
                    .is_some_and(|e| e.eq_ignore_ascii_case("md")),
                "请选择 .md 文件"
            );
            fs::write(path, field("text"))?;
            Ok(json!(true))
        }
        "image_save" => {
            let bytes = leaf::image(&*lock()?, id, field("name"))?;
            let ext = if bytes.starts_with(b"\x89PNG") {
                "png"
            } else if bytes.starts_with(b"\xff\xd8") {
                "jpg"
            } else if bytes.starts_with(b"GIF") {
                "gif"
            } else if bytes.get(8..12) == Some(b"WEBP") {
                "webp"
            } else {
                anyhow::bail!("暂不支持另存该图片格式")
            };
            if let Some(path) = rfd::FileDialog::new()
                .add_filter("图片", &[ext])
                .set_file_name(format!("Leaf-{id}.{ext}"))
                .save_file()
            {
                ensure!(
                    path.extension()
                        .is_some_and(|e| e.eq_ignore_ascii_case(ext)),
                    "图片扩展名不匹配"
                );
                fs::write(path, bytes)?;
            }
            Ok(Value::Null)
        }
        "file" => Ok(json!(leaf::create(
            &mut *lock()?,
            field("title"),
            field("text"),
            data["markdown"] == true
        )?)),
        _ => anyhow::bail!("未知操作"),
    }
}

#[tauri::command]
async fn image(
    app: tauri::AppHandle,
    id: String,
    name: String,
) -> Result<tauri::ipc::Response, String> {
    tauri::async_runtime::spawn_blocking(move || {
        let state = app.state::<Shelf>();
        let db = state.lock().map_err(|_| "书架已锁定".to_string())?;
        leaf::image(&db, &id, &name)
            .map(tauri::ipc::Response::new)
            .map_err(|e| e.to_string())
    })
    .await
    .map_err(|e| e.to_string())?
}

pub fn run() {
    tauri::Builder::default()
        .setup(|app| {
            let dir = app.path().app_data_dir()?;
            fs::create_dir_all(&dir)?;
            let db = Connection::open(dir.join("shelf.sqlite3"))?;
            leaf::schema(&db)?;
            app.manage(Mutex::new(db));
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![request, image])
        .run(tauri::generate_context!())
        .expect("拾页启动失败");
}
