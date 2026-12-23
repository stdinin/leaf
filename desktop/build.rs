fn main() {
    for path in [
        "index.html",
        "app.js",
        "desktop.js",
        "shelf.js",
        "shelf.css",
        "annotations.js",
        "annotations.css",
        "extras.js",
        "capture.js",
        "style.css",
        "reader.html",
        "reader.js",
        "paging.js",
        "reader.css",
    ] {
        println!("cargo:rerun-if-changed=ui/{path}");
    }
    for asset in ["notes.js", "outline.js", "math.js", "NOTICE.txt"] {
        let src = format!("../assets/{asset}");
        println!("cargo:rerun-if-changed={src}");
        std::fs::copy(&src, format!("ui/{asset}")).expect("copy Android reader assets");
    }
    #[cfg(feature = "desktop")]
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("windows") {
        tauri_build::build()
    }
}
