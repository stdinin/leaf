# 拾页 · Leaf Desktop 0.1.0

Windows x64 离线阅读器预览版。桌面代码在 `desktop/`，Android 项目仍在仓库根目录。Windows 界面由 Tauri 2 和 WebView2 承载，Rust 使用 SQLite 保存书架。运行时不启动本地 HTTP 服务。

## 开始使用

1. 将便携包完整解压到一个新文件夹，保留同目录下的 `WebView2Loader.dll`，双击 `leaf-desktop.exe`。需要 Microsoft Edge WebView2 Runtime。本预览版未经代码签名。
2. 首次使用可以点「打开示例文章」，拖选文字，选择高亮颜色、划线或笔记。点击已有高亮可以改色、重新定位或删除。工具栏可查看多级目录和标注列表、调整字号或切换深浅主题。
3. 在手机上打开拾页的「备份与导出 → 完整备份到 ZIP」，将 ZIP 传到电脑，点击桌面左下角「备份 → 导入拾页 ZIP」。保留原始备份。
4. 用左上角加号添加文稿，支持粘贴 Markdown、导入 TXT 或 Markdown（正文最多 8 MiB）。慢读标注请选择 LEAF-MARK-V1 模板（最多 16 MiB），建议先导入完整书架再导入标注，以便按原文链接关联。只有摘录时点击「标注」查看内容。
5. Ctrl+K 搜索，Ctrl+B 隐藏或显示书架，Ctrl+N 添加。阅读工具栏的下载按钮导出当前文章的摘录及批注为 Markdown。要保留完整数据和标注定位，请使用「备份 → 导出完整 ZIP」。

数据文件位于 `%APPDATA%\studio.leaf.reader.desktop\shelf.sqlite3`。解压目录仅存放程序。书架和导出的 ZIP 均未加密，请按私人文件保管。一次只打开一个实例编辑书架。

## 兼容范围

- 复用 Android 的 `notes.js`、`outline.js`、`math.js` 和 NOTICE。构建时自动从 `../assets/` 复制。目录、标注锚点、删除记录和阅读位置沿用手机字段。
- Leaf-3 ZIP 会保留原始正文和附件。相同编号、相同元数据和正文的重复文章跳过，保留电脑端的进度、标注和图片。同一编号的元数据或正文不同则整批回滚。此版本没有双向增量同步。导回手机前，请先单独备份手机书架。
- 正文按允许的排版元素重建，显示备份内的 PNG、JPEG、GIF、WebP 和 AVIF。外部链接点击后复制地址，远程图片不自动请求。暂不支持网页剪藏、知乎登录、局域网同步、回收站和自动更新。
- 本次已交叉编译 Windows x64，测试了核心和 Chromium 阅读交互。尚未在 Windows 实机验证 WebView2、文件对话框或在 Android 设备验证完整恢复。

## 开发与验证

使用包含 C++ 桌面开发工具的 Windows 和 Rust stable，从仓库根目录执行以下命令。默认构建把界面嵌入二进制，无需 Node.js 开发服务器。

```powershell
cd desktop
cargo run --locked
cargo build --release --locked
```

默认输出为 `target/release/leaf-desktop.exe`。GNU 目标还需同目录的 x64 WebView2Loader.dll。界面资源变动后重新构建。

```sh
# 在 desktop 目录运行。核心测试无需桌面依赖。
cargo test --locked --no-default-features
# JDK 12+，直接调用仓库的 Archive.java 验证双向读写
cargo test --locked --no-default-features --test interop -- --include-ignored
# 可选。需要 Playwright 和 Chromium，可设置 CHROMIUM_PATH
node tests/reader.cjs
```

交互测试通过模拟 IPC 检查鼠标选区、批注保存、重开定位、收藏、目录、夜间模式和正文隔离。Rust 测试另外覆盖 SQLite 持久化、异常回滚、慢读样例及归档校验。
