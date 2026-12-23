use anyhow::{ensure, Result};
use leaf::sync::Job;
use leaf_desktop as leaf;
use rusqlite::Connection;
use serde_json::{json, Value};
use std::{fs, sync::Mutex};
use tauri::Manager;
use tauri_plugin_updater::UpdaterExt;

type Shelf = Mutex<Connection>;

#[tauri::command]
async fn request(
    window: tauri::WebviewWindow,
    app: tauri::AppHandle,
    action: String,
    data: Value,
) -> Result<Value, String> {
    if window.label() != "main" {
        return Err("仅限本机书架调用".into());
    }
    tauri::async_runtime::spawn_blocking(move || {
        let shelf = app.state::<Shelf>();
        handle(&app, &shelf, &action, data).map_err(|e| format!("{e:#}"))
    })
    .await
    .map_err(|e| e.to_string())?
}

fn handle(app: &tauri::AppHandle, shelf: &Shelf, action: &str, data: Value) -> Result<Value> {
    let job = app.state::<Job>();
    let dir = app.path().app_data_dir()?.join("sync");
    if job.busy() && !matches!(action, "sync_status" | "sync_cancel" | "get" | "list") {
        anyhow::bail!("请等待书架同步完成");
    }
    let lock = || {
        shelf
            .lock()
            .map_err(|_| anyhow::anyhow!("书架已锁定，请重启拾页"))
    };
    let field = |key: &str| data[key].as_str().unwrap_or_default();
    let id = field("id");
    match action {
        "sync_discover" => leaf::sync::discover(),
        "sync_status" => Ok(job.status()),
        "sync_cancel" => {
            job.cancel()?;
            Ok(Value::Null)
        }
        "sync_start" => {
            let ip = field("ip")
                .parse()
                .map_err(|_| anyhow::anyhow!("请填写手机的 IPv4 地址"))?;
            job.begin()?;
            let worker = app.clone();
            if let Err(e) = std::thread::Builder::new()
                .name("leaf-sync".into())
                .spawn(move || {
                    let job = worker.state::<Job>();
                    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
                        let shelf = worker.state::<Shelf>();
                        let mut db = shelf.lock().map_err(|_| anyhow::anyhow!("请重启拾页"))?;
                        leaf::sync::exchange(&job, &mut db, &dir, ip)
                    }))
                    .unwrap_or_else(|_| Err(anyhow::anyhow!("同步线程异常，请重启拾页检查书架")));
                    job.finish(result);
                })
            {
                job.finish(Err(anyhow::anyhow!("无法创建同步任务")));
                return Err(e.into());
            }
            Ok(Value::Null)
        }
        "previous" => {
            let list = leaf::sync::backups(&dir)?;
            let Some(src) = list.first() else {
                anyhow::bail!("暂无同步前备份")
            };
            let Some(dst) = rfd::FileDialog::new()
                .add_filter("同步前的书架", &["zip"])
                .set_file_name("Leaf-before-sync.zip")
                .save_file()
            else {
                return Ok(Value::Null);
            };
            ensure!(
                dst.extension()
                    .is_some_and(|ext| ext.eq_ignore_ascii_case("zip")),
                "请选择 ZIP 文件"
            );
            let mut tmp = tempfile::NamedTempFile::new_in(dst.parent().unwrap())?;
            std::io::copy(&mut fs::File::open(src)?, &mut tmp)?;
            tmp.persist(dst)?;
            Ok(json!(true))
        }
        "vault" => {
            let Some(folder) = rfd::FileDialog::new()
                .set_title("选择 Markdown 资料库的存放目录")
                .pick_folder()
            else {
                return Ok(Value::Null);
            };
            Ok(json!(leaf::library::export(&*lock()?, &folder)?))
        }
        "update" => {
            let (Some(key), Some(url)) = (
                option_env!("LEAF_UPDATE_PUBLIC_KEY"),
                option_env!("LEAF_UPDATE_URL"),
            ) else {
                anyhow::bail!("本版本尚未配置签名更新源，请通过安装包手动升级。")
            };
            let endpoint = url.parse::<url::Url>()?;
            ensure!(
                endpoint.scheme() == "https" && !key.is_empty(),
                "签名更新源配置不正确"
            );
            let updater = app
                .updater_builder()
                .pubkey(key)
                .endpoints(vec![endpoint])?
                .build()?;
            tauri::async_runtime::block_on(async {
                let Some(update) = updater.check().await? else {
                    return Ok(Value::Null);
                };
                if field("version") == update.version {
                    update.download_and_install(|_, _| {}, || {}).await?;
                }
                Ok(json!(update.version))
            })
        }
        "capture_save" => crate::clip::save(&mut *lock()?, data),
        "capture_existing" => crate::clip::existing(&*lock()?, data),
        _ if action.starts_with("capture_") => crate::capture::handle(app, action, data),
        "list" => leaf::list(&*lock()?, field("query"), data["trash"] == true).map(Value::Array),
        "annotations" => leaf::annotations(&*lock()?).map(Value::Array),
        "batch" => Ok(json!(leaf::batch(&mut *lock()?, &data)?)),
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
    window: tauri::WebviewWindow,
    app: tauri::AppHandle,
    id: String,
    name: String,
) -> Result<tauri::ipc::Response, String> {
    if window.label() != "main" {
        return Err("仅限本机书架调用".into());
    }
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

// Coordinates are physical pixels. Store the logical size so a DPI change
// cannot turn a previously normal window into an oversized one.
fn remember_window(w: &tauri::Window) -> Result<()> {
    if w.is_minimized()? {
        return Ok(());
    }
    let path = w.path().app_data_dir()?.join("window.json");
    let state = if w.is_maximized()? {
        let mut state = fs::read(&path)
            .ok()
            .and_then(|b| serde_json::from_slice::<Value>(&b).ok())
            .filter(Value::is_object)
            .unwrap_or_else(|| json!({}));
        state["maximized"] = json!(true);
        state
    } else {
        let pos = w.outer_position()?;
        let size = w.inner_size()?.to_logical::<f64>(w.scale_factor()?);
        json!({"width": size.width, "height": size.height,
               "x": pos.x, "y": pos.y, "maximized": false})
    };
    fs::write(path, serde_json::to_vec(&state)?)?;
    Ok(())
}

fn restore_window(w: &tauri::WebviewWindow, dir: &std::path::Path) -> Result<()> {
    let state: Value = serde_json::from_slice(&fs::read(dir.join("window.json"))?)?;
    if let (Some(x), Some(y), Some(width), Some(height)) = (
        state["x"].as_i64(),
        state["y"].as_i64(),
        state["width"].as_f64(),
        state["height"].as_f64(),
    ) {
        // Leave the default placement intact if the previous monitor disappeared.
        for display in w.available_monitors()? {
            let area = display.work_area();
            let left = i64::from(area.position.x);
            let top = i64::from(area.position.y);
            let right = left + i64::from(area.size.width);
            let bottom = top + i64::from(area.size.height);
            if x < left - 16 || x >= right || y < top - 16 || y >= bottom {
                continue;
            }
            let scale = display.scale_factor();
            let width = ((width.max(860.0) * scale).round() as u32).min(area.size.width);
            let height = ((height.max(570.0) * scale).round() as u32).min(area.size.height);
            let x = x.clamp(left, right - i64::from(width));
            let y = y.clamp(top, bottom - i64::from(height));
            w.set_position(tauri::PhysicalPosition::new(x as i32, y as i32))?;
            w.set_size(tauri::PhysicalSize::new(width, height))?;
            break;
        }
    }
    if state["maximized"] == true {
        w.maximize()?;
    }
    Ok(())
}

pub fn run() {
    let builder =
        tauri::Builder::default().plugin(tauri_plugin_single_instance::init(|app, _, _| {
            if let Some(w) = app.get_webview_window("main") {
                let _ = w.unminimize();
                let _ = w.show();
                let _ = w.set_focus();
            }
        }));
    let builder = match (
        option_env!("LEAF_UPDATE_PUBLIC_KEY"),
        option_env!("LEAF_UPDATE_URL"),
    ) {
        (Some(key), Some(_)) if !key.is_empty() => {
            builder.plugin(tauri_plugin_updater::Builder::new().pubkey(key).build())
        }
        _ => builder,
    };
    builder
        .manage(Job::default())
        .on_window_event(|w, event| {
            if w.label() == "main" {
                if let tauri::WindowEvent::CloseRequested { api, .. } = event {
                    if w.state::<Job>().busy() {
                        api.prevent_close();
                    } else {
                        let _ = remember_window(w);
                        if let Some(c) = w.get_webview_window("capture") {
                            let _ = c.destroy();
                        }
                    }
                }
            }
        })
        .setup(|app| {
            let dir = app.path().app_data_dir()?;
            fs::create_dir_all(&dir)?;
            if let Some(w) = app.get_webview_window("main") {
                let _ = restore_window(&w, &dir);
            }
            let db = Connection::open(dir.join("shelf.sqlite3"))?;
            leaf::schema(&db)?;
            app.manage(Mutex::new(db));
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![request, image])
        .run(tauri::generate_context!())
        .expect("拾页启动失败");
}
