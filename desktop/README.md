# 拾页 · Leaf Desktop 0.2.0

Windows x64 预览版。使用 Rust、Tauri 2、WebView2 和 SQLite，兼容 Android 0.11.3 的 Leaf-3 备份及局域网同步协议。桌面代码位于 `desktop/`。首次使用建议先在手机和电脑各做一次完整 ZIP 备份。

## 开始使用

- 安装版在当前用户目录安装，创建桌面与开始菜单快捷方式。便携包请完整解压，保留同目录的 `WebView2Loader.dll`，双击 `leaf-desktop.exe`。两者均需要 Microsoft Edge WebView2 Runtime。建议 Windows 11 x64。
- 升级前关闭旧版本。两种方式沿用 0.1.0 的书架，数据保存在 `%APPDATA%\studio.leaf.reader.desktop\shelf.sqlite3`。卸载程序会保留书架。使用新版本前请保留原始备份。书架、离线图片、续传缓存和 ZIP 未加密。
- 首次可选「打开示例文章」。鼠标选中文字后可高亮、划线和写笔记，点击已有标注可以改色、重新定位或删除。右侧目录与标注可跳转。用 Aa 调整字体、字号、正文宽度、行距或跟随系统主题。
- 加号支持粘贴 Markdown、导入 TXT 或 Markdown 文件（最多 8 MiB），以及慢读 LEAF-MARK-V1 标注（最多 16 MiB）。先导入文章可按原文链接关联标注。
- 「备份」可导入手机完整 ZIP。相同编号、元数据和正文的文章跳过，已有进度和批注保留，编号相同但元数据或正文冲突时整批回滚。需要合并已有文章的标注时使用「同步」。
- 「资料库」导出全书架到新的 Leaf 子目录，可在 Obsidian 作为仓库打开。每篇 Markdown 包含来源、分类、标签、正文和未删除的摘录与批注，图片在 media 目录。排版和定位信息以完整 ZIP 为准。

## 与手机或平板同步

1. 连接同一可信 Wi-Fi，在安卓拾页打开「局域网同步」并保持前台。
2. 电脑左下角点「同步」，选择发现的设备或手动填写手机 IPv4 地址，点击「双向同步」。在手机核对请求后点击「接收并同步」。本版由电脑发起，手机接收。
3. 查看上传、下载和复用情况。提交前可暂停，重连会校验并复用仍匹配的数据块。写入期间保持两端开启。如果没有收到对端确认，检查两端结果再重试。
4. 桌面端在提交前保存 ZIP，保留最近两份，位于书架目录下的 `sync`。可在同步面板另存最近一份。相同文章会合并标注、标注删除记录和进度，有冲突的正文或图片可保留为独立版本。删除整篇文章及回收站不跨设备同步。

发现使用 UDP 39871 和多播，连接使用 TCP 39871。若校园网限制多播，可试手动 IP。若设备互相隔离，请连接自己的手机热点。连接使用与手机兼容的 TLS 临时证书，指纹在同一连接上交换，不能独立证明对方身份。只在可信网络与自己的设备间使用。

## 网页剪藏

在「剪藏」填入 HTTPS 链接并打开。网页在独立窗口加载，按需登录、完成验证并展开正文，回书架点击「保存当前文章」。网页窗口使用独立 WebView2 用户目录，清除登录状态会关闭窗口并删除该目录内所有网站的浏览数据。可直接进入知乎收藏、B 站稍后再看、小红书、抖音收藏、X 书签或喜欢。视频入口用于在线浏览。

打开「知乎收藏」，登录并在主窗口点「读取知乎收藏」。选择收藏夹后会尝试翻页并按链接去重，点「导入未保存项」开始。网页提供明确收藏日期时以该日期排序。可选择一个收藏夹开启「启动时导入此收藏夹」，默认关闭。登录、验证、页面变化或正文提取异常时会停下，已保存文章保留。重新读取收藏夹可继续。单次最多尝试 50 页，条目达到 5000 后停止翻页。

正文经过清理，离线阅读时不会自行加载远程图片，点击外链复制地址。单篇最多尝试前 200 张图片，受网站跨域限制、尺寸和总量限制，部分图片可能缺失，保存结果会显示数量。图片经画布重新编码，动图可能仅保留一帧。

## 快捷键

| 按键 | 功能 |
| --- | --- |
| Ctrl+P / Ctrl+K | 命令面板 / 搜索正文、标题和标注 |
| Ctrl+B / Ctrl+Shift+B | 收起书架 / 收起分类和标签 |
| Ctrl+N / Ctrl+E | 添加文章 / 编辑文章信息 |
| Ctrl+O / Ctrl+M | 目录 / 标注 |
| Ctrl+Tab / Ctrl+Shift+Tab / Ctrl+W | 下一标签 / 上一标签 / 关闭标签 |
| F11 / Esc | 进入或退出沉浸阅读 / 退出沉浸阅读 |

## 构建和验证

在 Windows 安装 Rust stable、C++ 桌面开发工具和 WebView2 Runtime。进入 `desktop` 后运行下列命令。构建会从仓库内的 Android 资源目录复制共享阅读脚本，不依赖 Node.js 开发服务器。

```sh
cargo run --locked
cargo build --release --locked
cargo test --locked --no-default-features
# 额外验证需要 JDK 17+、JSON_JAR 指向 org.json 的 jar，以及空闲的回环端口 39871
cargo test --locked --no-default-features -- --include-ignored
# 安装 Playwright 与 Chromium 后运行，可设置 CHROMIUM_PATH
node tests/reader.cjs
node tests/workflows.cjs
```

Windows GNU 交叉编译目标为 `x86_64-pc-windows-gnu`。将 NSIS 的 BIN 指向含程序与 WebView2Loader.dll 的绝对目录，OUTPUT 指向安装包绝对路径，执行 `makensis -DBIN=... -DOUTPUT=... installer.nsi`。本预览包未做 Windows 代码签名。发布方只有在编译时同时配置 `LEAF_UPDATE_PUBLIC_KEY` 和 `LEAF_UPDATE_URL` 后才启用 Tauri 签名更新，后者需指向 HTTPS 更新清单。本次分发通过新安装包手动升级。

Rust 测试包括 Android Java 归档往返和本机回环同步。Chromium 交互测试使用模拟 IPC。Windows 真机安装、WebView2 实际登录、网站当前页面和手机跨网络环境尚未实测。
