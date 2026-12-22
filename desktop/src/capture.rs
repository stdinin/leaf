//! Windows-only reader capture. Called on a blocking worker, never the UI thread.
use anyhow::{bail, ensure, Context, Result};
use regex::Regex;
use serde_json::{json, Value};
use std::{
    path::PathBuf,
    sync::{
        atomic::{AtomicBool, AtomicU64, Ordering::SeqCst},
        mpsc, Arc, LazyLock, Mutex,
    },
    time::{Duration, Instant},
};
use tauri::{
    webview::{NewWindowResponse, PageLoadEvent, PermissionResponse},
    AppHandle, Manager, WebviewUrl, WebviewWindow, WebviewWindowBuilder,
};
use url::Url;

const LABEL: &str = "capture";
const EXTRACT: &str = include_str!("../../assets/extract.js");
const COLLECTION: &str = include_str!("../../assets/zhihu.js");
const TIMEOUT: Duration = Duration::from_secs(12);

// Tauri's Windows custom-protocol transport uses http://ipc.localhost.
// Restrict connections in addition to disabling native messages, denying
// app assets, and the main-window-only command checks in windows.rs.
const INIT: &str = r#"(()=>{
    delete window.__TAURI__;
    delete window.__TAURI_IIFE__;
    const secure = () => {
        if (!document.head) return;
        observer.disconnect();
        const policy=document.createElement('meta');
        policy.httpEquiv='Content-Security-Policy';
        policy.content="connect-src https: wss: blob: data:; frame-src https: blob: data:; object-src 'none'; form-action https:";
        document.head.prepend(policy);
    };
    const observer=new MutationObserver(secure);
    observer.observe(document,{childList:true,subtree:true});
    secure();
})()"#;

#[derive(Clone, Copy, Default, PartialEq, Eq)]
enum Portal {
    #[default]
    Web,
    Zhihu,
    Bili,
    Douyin,
    Xhs,
    X,
}

fn public_https(url: &Url) -> bool {
    let Some(host) = url.domain() else {
        return false;
    };
    url.scheme() == "https"
        && url.username().is_empty()
        && url.password().is_none()
        && url.port().is_none()
        && host.contains('.')
        && !host.split('.').any(|part| part.is_empty())
        && !matches!(
            host.rsplit('.').next(),
            Some("localhost" | "local" | "internal" | "lan" | "home")
        )
}

impl Portal {
    fn for_url(url: &Url, focus: bool) -> Result<Self> {
        ensure!(public_https(url), "请使用公开网站的 HTTPS 链接");
        if !focus {
            return Ok(Self::Web);
        }
        let host = url.domain().unwrap_or_default();
        let portal = match host.strip_prefix("www.").unwrap_or(host) {
            "zhihu.com" | "zhuanlan.zhihu.com" => Self::Zhihu,
            "bilibili.com" | "passport.bilibili.com" => Self::Bili,
            "douyin.com" => Self::Douyin,
            "xiaohongshu.com" => Self::Xhs,
            "x.com" | "twitter.com" => Self::X,
            _ => bail!("该网站没有专注入口"),
        };
        ensure!(portal.allows(url), "请使用专注模式支持的页面");
        Ok(portal)
    }

    // Enforce the top-level portal boundary natively even before the Android
    // script is installed. The scripts also guard in-document SPA navigation.
    fn allows(self, url: &Url) -> bool {
        if !public_https(url) {
            return false;
        }
        let host = url.domain().unwrap_or_default();
        let path = url.path().trim_end_matches('/');
        let tab = |key: &str, value: &str| {
            url.query_pairs()
                .filter(|(k, _)| k == key)
                .all(|(_, v)| v == value)
        };
        macro_rules! route {
            ($pattern:literal) => {{
                static RE: LazyLock<Regex> = LazyLock::new(|| Regex::new($pattern).unwrap());
                RE.is_match(path)
            }};
        }
        match self {
            Self::Web => true,
            Self::Zhihu => match host {
                "account.zhihu.com" | "passport.zhihu.com" | "captcha.zhihu.com" => true,
                "zhuanlan.zhihu.com" => route!(r"^/p/[0-9]+$"),
                "zhihu.com" | "www.zhihu.com" => route!(
                    r"^/(?:collections(?:/mine)?|collection/[0-9]+|question/[0-9]+(?:/answer/[0-9]+)?|(?:pin|zvideo|p|tardis/zm/art)/[0-9]+|(?:signin|login|account|captcha|security|unhuman)(?:/.*)?)$"
                ),
                _ => false,
            },
            Self::Bili => match host {
                "passport.bilibili.com" => true,
                "account.bilibili.com" => route!(r"^/(?:account/security|login|h5)(?:/.*)?$"),
                "www.bilibili.com" | "bilibili.com" => route!(
                    r"^/(?:watchlater(?:/list|/index\.html)?|list/watchlater|medialist/play/watchlater(?:/.*)?|bangumi/play/(?:ep|ss)[0-9]+)$"
                ),
                _ => false,
            },
            Self::Douyin => match host {
                "sso.douyin.com"
                | "passport.douyin.com"
                | "open.douyin.com"
                | "verify.snssdk.com"
                | "rmc.bytedance.com" => true,
                "douyin.com" | "www.douyin.com" => {
                    (path == "/user/self" && tab("showTab", "favorite_collection"))
                        || route!(
                            r"^/(?:video/[0-9]+|note/[0-9]+|(?:login|passport|captcha|verify)(?:/.*)?)$"
                        )
                }
                _ => false,
            },
            Self::Xhs => match host {
                "www.xiaohongshu.com" | "xiaohongshu.com" => {
                    (route!(r"^/user/profile/[\w-]+(?:/[\w-]+)?$") && tab("tab", "fav"))
                        || route!(
                            r"^/(?:explore|(?:explore|discovery/item|board)/[\w-]+|(?:website-login|captcha|security|verify)(?:/.*)?)$"
                        )
                }
                _ => host.ends_with(".xiaohongshu.com") && path.starts_with("/website-login"),
            },
            Self::X => match host {
                "jf.x.com" => route!(r"^/onboarding(?:/.*)?$"),
                "x.com" | "www.x.com" | "twitter.com" | "www.twitter.com" => route!(
                    r"^/(?:login|logout|account/.*|i/(?:flow|jf/onboarding|oauth|sso|arkose|bounce|bookmarks)(?:/.*)?|i/history(?:/likes|/bookmarks)?|[A-Za-z0-9_]{1,30}/(?:likes|status/[0-9]+(?:/(?:photo|video)/[0-9]+)?|article/[0-9]+)|i/(?:web/status|articles)/[0-9]+)$"
                ),
                _ => false,
            },
        }
    }

    fn apply(self, window: &WebviewWindow, url: &Url) {
        let (asset, name) = match self {
            Self::Web => return,
            Self::Zhihu => (include_str!("../../assets/zh_focus.js"), "Zh"),
            Self::Bili => (include_str!("../../assets/bili_focus.js"), "Bili"),
            Self::Douyin => (include_str!("../../assets/dy_focus.js"), "Dy"),
            Self::Xhs => (include_str!("../../assets/xhs_focus.js"), "Xhs"),
            Self::X => (include_str!("../../assets/x_focus.js"), "X"),
        };
        // Keep third-party verification pages untouched.
        if !matches!(
            url.domain(),
            Some(
                "www.zhihu.com"
                    | "zhihu.com"
                    | "zhuanlan.zhihu.com"
                    | "bilibili.com"
                    | "www.bilibili.com"
                    | "douyin.com"
                    | "www.douyin.com"
                    | "xiaohongshu.com"
                    | "www.xiaohongshu.com"
                    | "x.com"
                    | "www.x.com"
                    | "twitter.com"
                    | "www.twitter.com"
            )
        ) {
            return;
        }
        let host = json!(url.host_str());
        let _ = window.eval(format!(
            "if(location.hostname==={host}){{\n{asset}\n;window.__leaf{name}Apply({{unlocked:false,bootstrap:true}});\n}}"
        ));
    }
}

#[derive(Default)]
struct Navigation {
    portal: Mutex<Portal>,
    ready: AtomicBool,
    revision: AtomicU64,
}

impl Navigation {
    fn start(&self) {
        self.ready.store(false, SeqCst);
        self.revision.fetch_add(1, SeqCst);
    }

    fn allows(&self, url: &Url) -> bool {
        self.portal.lock().is_ok_and(|portal| portal.allows(url))
    }
}

#[derive(Default)]
struct Session {
    nav: Arc<Navigation>,
    images: Option<(Url, u64, Vec<String>)>,
}

// Serialize requests, including clear vs open. WebView2 events only access
// Navigation, never this lock while the worker waits for an eval callback.
static SESSION: LazyLock<Mutex<Session>> = LazyLock::new(Default::default);

fn profile(app: &AppHandle) -> Result<PathBuf> {
    Ok(app.path().app_local_data_dir()?.join("capture-profile"))
}

fn isolate(window: &WebviewWindow) -> Result<()> {
    let (tx, rx) = mpsc::channel();
    window.with_webview(move |webview| {
        // SAFETY: Tauri runs this closure on the owning WebView2 UI thread.
        // No COM pointer escapes. Configure the blank view before navigating.
        let result = unsafe {
            webview.controller().CoreWebView2().and_then(|core| {
                let settings = core.Settings()?;
                settings.SetIsWebMessageEnabled(false)?;
                settings.SetAreHostObjectsAllowed(false)?;
                settings.SetAreDevToolsEnabled(false)?;
                settings.SetAreDefaultContextMenusEnabled(false)
            })
        };
        let _ = tx.send(result.map_err(|e| e.to_string()));
    })?;
    rx.recv_timeout(TIMEOUT)
        .context("采集窗口初始化超时")?
        .map_err(|e| anyhow::anyhow!("无法隔离采集窗口：{e}"))
}

fn create(app: &AppHandle, nav: Arc<Navigation>) -> Result<WebviewWindow> {
    let policy = nav.clone();
    let window =
        WebviewWindowBuilder::new(app, LABEL, WebviewUrl::External(Url::parse("about:blank")?))
            .title("拾页 · 网页采集")
            .inner_size(1050., 800.)
            .visible(false)
            .data_directory(profile(app)?)
            .general_autofill_enabled(false)
            .browser_accelerator_keys(false)
            .devtools(false)
            .on_navigation(move |url| {
                if !policy.allows(url) {
                    return false;
                }
                policy.start();
                true
            })
            .on_new_window(|_, _| NewWindowResponse::Deny)
            .on_download(|_, _| false)
            .on_permission_request(|_, _| PermissionResponse::Deny)
            // This hook is for Tauri's app protocol, not external HTTPS traffic.
            .on_web_resource_request(|_, response| {
                *response.status_mut() = tauri::http::StatusCode::FORBIDDEN;
                response.headers_mut().clear();
                *response.body_mut() = std::borrow::Cow::Borrowed(b"");
            })
            .initialization_script_for_all_frames(INIT)
            .on_page_load(move |window, payload| {
                let url = payload.url();
                if !nav.allows(url) {
                    return;
                }
                match payload.event() {
                    PageLoadEvent::Started => {
                        nav.start();
                        let _ = window
                            .set_title(&format!("拾页 · {}", url.origin().ascii_serialization()));
                    }
                    PageLoadEvent::Finished => {
                        let portal = nav.portal.lock().map(|p| *p).unwrap_or_default();
                        portal.apply(&window, url);
                        nav.ready.store(true, SeqCst);
                    }
                }
            })
            .build()?;
    if let Err(e) = isolate(&window) {
        let _ = window.destroy();
        return Err(e);
    }
    Ok(window)
}

fn eval(window: &WebviewWindow, script: String) -> Result<Value> {
    let (tx, rx) = mpsc::channel();
    window.eval_with_callback(script, move |raw| {
        let _ = tx.send(raw);
    })?;
    let raw = rx.recv_timeout(TIMEOUT).context("网页响应超时，请重试")?;
    ensure!(raw.len() <= 32 << 20, "网页返回内容过大");
    let value: Value = serde_json::from_str(&raw)?;
    ensure!(!value.is_null(), "页面已变化或未加载完成，请重试");
    Ok(value)
}

fn run_on_page(window: &WebviewWindow, url: &Url, script: &str) -> Result<Value> {
    let href = json!(url.as_str());
    let result = eval(
        window,
        format!(
        "(()=>{{if(location.href!=={href}||!document.body)return null;return (\n{script}\n);}})()"
    ),
    )?;
    ensure!(window.url()? == *url, "网页已切换，请重新提取");
    Ok(result)
}

// WebView2 ExecuteScript serializes a Promise immediately. Keep one pending
// canvas read in the document and poll it from the blocking worker instead.
// Never forward cookies to Rust or work around a tainted canvas.
const IMAGE: &str = r#"(src => {
    const draw = img => {
        const w=img.naturalWidth, h=img.naturalHeight;
        if (!w || !h || w*h>16000000 || w>16384 || h>16384) return '';
        const canvas=document.createElement('canvas');
        canvas.width=w; canvas.height=h;
        try {
            canvas.getContext('2d').drawImage(img,0,0);
            const data=canvas.toDataURL('image/webp',0.94);
            return data.length<=12582912 ? data.split(',')[1] || '' : '';
        } catch (_) { return ''; }
        finally { canvas.width=canvas.height=0; }
    };
    delete window.__leafCaptureImage;
    for (const node of document.images) {
        if (node.complete && (node.currentSrc || node.src)===src) {
            const value=draw(node);
            if (value) return value;
            break;
        }
    }
    const pending={value:false};
    window.__leafCaptureImage=pending;
    const img=new Image();
    img.crossOrigin='anonymous';
    img.onload=()=>{pending.value=draw(img)};
    img.onerror=()=>{pending.value=''};
    img.src=src;
    return false;
})"#;
const POLL_IMAGE: &str = r#"(()=>{
    const value=window.__leafCaptureImage?.value ?? '';
    if (value!==false) delete window.__leafCaptureImage;
    return value;
})()"#;

fn image(window: &WebviewWindow, url: &Url, src: &str) -> Result<Value> {
    if src.len() > 8192 || !Url::parse(src).is_ok_and(|u| public_https(&u)) {
        return Ok(json!(""));
    }
    let deadline = Instant::now() + Duration::from_secs(5);
    let mut result = run_on_page(window, url, &format!("{IMAGE}({})", json!(src)))?;
    while result == false && Instant::now() < deadline {
        std::thread::sleep(Duration::from_millis(80));
        result = run_on_page(window, url, POLL_IMAGE)?;
    }
    if result == false {
        let _ = window.eval("delete window.__leafCaptureImage");
    }
    if result.as_str().is_some_and(|s| s.len() <= 12 << 20) {
        Ok(result)
    } else {
        Ok(json!(""))
    }
}

fn clear_profile(app: &AppHandle) -> Result<()> {
    // The dedicated profile is also removable after the user closed the
    // capture window. WebView2 may briefly hold its files after destruction.
    let path = profile(app)?;
    let deadline = Instant::now() + Duration::from_secs(6);
    loop {
        match std::fs::remove_dir_all(&path) {
            Ok(()) => return Ok(()),
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => return Ok(()),
            Err(e) if Instant::now() >= deadline => {
                return Err(e).context("采集窗口登录数据未完全清除，请稍后重试")
            }
            Err(_) => std::thread::sleep(Duration::from_millis(120)),
        }
    }
}

pub fn handle(app: &AppHandle, action: &str, data: Value) -> Result<Value> {
    let mut session = SESSION
        .lock()
        .map_err(|_| anyhow::anyhow!("请重启网页采集"))?;
    let existing = app.get_webview_window(LABEL);
    match action {
        "capture_open" => {
            let raw = data["url"].as_str().context("缺少网页链接")?.trim();
            ensure!(
                raw.len() <= 8192 && !raw.contains(['\\', '\r', '\n', '\0']),
                "链接格式异常"
            );
            let url = Url::parse(raw).context("链接格式异常")?;
            let portal = Portal::for_url(&url, data["focus"] == true)?;
            let window = match existing {
                Some(window) => window,
                None => {
                    *session = Session::default();
                    create(app, session.nav.clone())?
                }
            };
            session.images = None;
            session.nav.start();
            *session
                .nav
                .portal
                .lock()
                .map_err(|_| anyhow::anyhow!("采集窗口状态异常"))? = portal;
            window.navigate(url.clone())?;
            window.unminimize()?;
            window.show()?;
            window.set_focus()?;
            return Ok(json!({"url":url.as_str(),"ready":false}));
        }
        "capture_close" | "capture_clear" => {
            if let Some(window) = existing {
                if action == "capture_clear" {
                    let _ = window.clear_all_browsing_data();
                }
                window.destroy()?;
            }
            *session = Session::default();
            if action == "capture_clear" {
                clear_profile(app)?;
            }
            return Ok(json!(true));
        }
        "capture_status" => {
            let Some(window) = existing else {
                return Ok(json!({"url":"","ready":false}));
            };
            let url = window.url()?;
            let allowed = session.nav.allows(&url);
            let ready = allowed && session.nav.ready.load(SeqCst);
            return Ok(json!({"url":if allowed {url.as_str()} else {""}, "ready":ready}));
        }
        _ => {}
    }

    let window = existing.context("请先打开网页采集窗口")?;
    if action == "capture_list" {
        // A pagination click may have started a full document navigation.
        let deadline = Instant::now() + Duration::from_secs(8);
        while !session.nav.ready.load(SeqCst) && Instant::now() < deadline {
            std::thread::sleep(Duration::from_millis(100));
        }
    }
    let revision = session.nav.revision.load(SeqCst);
    let url = window.url()?;
    ensure!(
        session.nav.allows(&url) && session.nav.ready.load(SeqCst),
        "请等待网页加载完成"
    );
    let result = match action {
        "capture_extract" => {
            session.images = None;
            let extract = if data["batch"] == true {
                EXTRACT.replacen("const autoExpand=false", "const autoExpand=true", 1)
            } else {
                EXTRACT.to_owned()
            };
            let script =
                format!("({extract}) ?? ({{blocked:'未找到正文，请等待网页加载或展开文章'}})");
            let mut v = run_on_page(&window, &url, &script)?;
            let fields = v.as_object_mut().context("未提取到文章")?;
            fields.insert("url".into(), json!(url.as_str()));
            for (key, default) in [
                ("title", json!("")),
                ("source", json!("")),
                ("html", json!("")),
                ("preview", json!("")),
                ("length", json!(0)),
                ("blocked", json!("")),
                ("images", json!([])),
            ] {
                fields.entry(key).or_insert(default);
            }
            let images = v["images"].as_array().context("图片列表格式异常")?;
            ensure!(images.len() <= 2000, "图片过多");
            let sources = images
                .iter()
                .map(|v| v.as_str().unwrap_or_default().to_owned())
                .collect();
            session.images = Some((url.clone(), revision, sources));
            v
        }
        "capture_list" | "capture_next" => {
            if url.domain() != Some("www.zhihu.com") {
                ensure!(action != "capture_next", "请打开知乎收藏夹");
                return Ok(
                    json!({"rows":[],"blocked":"请打开知乎收藏夹","index":false,"next":false}),
                );
            }
            if action == "capture_next" {
                let script = COLLECTION.replacen("const mode='read'", "const mode='next'", 1);
                // The click itself may navigate before the callback arrives.
                let next = eval(
                    &window,
                    format!(
                        "location.href==={} ? (\n{script}\n) : false",
                        json!(url.as_str())
                    ),
                )?;
                if let Some(reason) = next["blocked"].as_str() {
                    bail!("{reason}");
                }
                ensure!(next.is_boolean(), "无法识别翻页结果");
                return Ok(next);
            }
            let mut v = run_on_page(&window, &url, COLLECTION)?;
            let fields = v.as_object_mut().context("未识别知乎收藏夹")?;
            fields.entry("rows").or_insert(json!([]));
            fields.entry("blocked").or_insert(json!(""));
            fields.entry("index").or_insert(json!(false));
            fields.entry("next").or_insert(json!(false));
            v
        }
        "capture_image" => {
            let index = data["index"].as_u64().context("图片编号异常")?;
            let (page, version, images) = session.images.as_ref().context("请先提取文章")?;
            ensure!(
                page == &url
                    && *version == revision
                    && data["url"].as_str().is_none_or(|u| u == url.as_str()),
                "网页已切换，请重新提取"
            );
            let src = images
                .get(usize::try_from(index)?)
                .context("图片编号异常")?;
            image(&window, &url, src)?
        }
        _ => bail!("未知采集操作"),
    };
    ensure!(
        session.nav.revision.load(SeqCst) == revision,
        "网页已切换，请重新提取"
    );
    Ok(result)
}
