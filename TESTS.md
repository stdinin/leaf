# 0.11.5 全量回归检验（2026-12-26）

- 知乎批量导入提前按内容编号去重，已导入的旧链接不会进入新队列。本轮修复连续 Markdown 链接以及中文问号、叹号分隔时可能漏识别新增链接的问题，补充共用文本 URL 识别器的回归断言。验证 9,999 条历史链接加 1 条新链接、顺序中间插入、移动版别名、带查询参数、长编号、混合站点、非法域名与全部重复的情况。
- JVM 回归通过 `check_archive.sh`、`check_merge.sh`、`check_scale.sh`、`check_mandu.sh`、`ListPickerTest`（18 项）、`SearchAndExportTest`。规模测试覆盖 10,000 篇文章、50,000 条标注。
- 局域网同步连续追加 5 轮压力回归全部通过，覆盖发现、TLS、双向传输、并行分块校验与写入、损坏分块重下、断线续传、重复合并、同步前备份、清理。Android LAN Probe DEX 成功编译，并加入并行分块损坏恢复的检查。
- 15 套离线 Chromium 脚本全部通过（其中 `test.py` 首次并行运行时等待字体页面超时，独立复测通过）。链接路由使用 19 个域名的 24 条构造样本，覆盖 5 项目标缺失拦截。没有联网或使用真实账号。
- 5 套 Android 隔离 QA 测试包（书架、知乎、LAN、慢读、启动页）成功编译并通过临时 QA 签名验证。新增 `test_launch_android.py` 和 `tests/LaunchDeviceTest.fixture`，可在隔离安装包中通过 0 至 4 五个阶段校验默认分类、标签、待读列表、恢复全部、底栏隐藏收藏入口、重复导入和增量队列。每个阶段应先强制停止 QA 进程，再用 ACTION_MAIN 启动并传入 phase，等待对应 PASS 日志。
- 预览版 APK 构建、包名、版本 0.11.5（35）、minSdk 26、targetSdk 35、压缩文件完整性和 zipalign 检查通过。仅用临时 QA 证书验证签名流程，原预览版证书尚未签署。

**设备运行待验证。** 当前执行环境无 KVM。Android 30 软件模拟器在约 213 秒时被 ADB 识别为 device，但约 250 秒后仍未完成系统启动，未执行 APK 安装或设备端用例。实际 Android 启动页、覆盖升级、登录状态下知乎导入速度、两台设备真实 Wi-Fi 同步速度尚未验收。上述本地筛选耗时和模拟页面结果不代表真实网络耗时或网站成功率。

# 0.11.4 底栏拆分为「文章 / 收藏 / 标注」三栏与专属收藏平台页

- 新增 `FocusHub.java`：在底栏「文章」（原「全部」）与「标注」之间新增独立的「收藏」界面，集中收纳「知乎原网页 / 小红书收藏 / B站稍后再看 / 推特点赞 / 抖音收藏」五大在线专注入口及「知乎离线收藏」「网站登录与会话」入口，并从任意专注平台返回时自动落回「收藏」页。
- `Main.java` 与 `ListPicker.java`：底栏更新为「切换列表 + 文章 / 收藏 / 标注 + 添加」，精简侧边栏（23 项收口为 14 项）与「＋」添加面板（移除底部两行重复的在线平台按钮），保持 `test_android.py` 对 `marked` 字段的兼容并更新打包清单。
- 验证：`ListPickerTest` 与完整编译签名通过；小米 13（`cbc817d3`）真机覆盖安装 `0.11.4`（`versionCode=34`）实测三栏切换、「收藏」页排版、精简加号面板与返回路径零崩溃。

# 0.11.3 慢读风格全屏「选择列表」界面与扩展筛选

- 新增 `ListPicker.java`、矢量图标（`ic_grid` / `ic_more_lists` / `ic_categories` / `ic_hash`）与 `tests/ListPickerTest.java`，替换书架左下角原弹窗为慢读风格全屏「选择列表」，支持实时后台统计、双列圆角水印卡片 / 紧凑单列列表切换、顶部实时过滤分类与标签、可折叠分组（「更多列表 / 分类(N) / 标签(N)」）、彩色弧形分类卡与圆角标签胶囊、以及 `＋` 新建和长按改色/重命名/删除。
- `Main.java`：新增「未整理收藏」「未收藏」「包含标注」筛选模式并统一接入 `matchesMode()` 与墓碑感知的 `hasActiveMarks()`，底栏自动展示当前激活列表/分类/标签名；同步更新 `test_android.py` 与 `test_zh_android.py`。
- 验证：`ListPickerTest`（18 项断言）、`check_archive.sh`、`check_merge.sh` 全部通过；小米 13（`cbc817d3`）真机覆盖安装 `0.11.3`（`versionCode=33`）实测卡片视图、列表视图与点击筛选零崩溃。

# 0.11.2 知乎原网页专注收藏入口（手机宽重排 + 评论区保留 + 一键离线保存）

- 新增 `ZhFocus.java`、`assets/zh_focus.js` 与 `test_zh_focus.py`，在侧栏与底部加号面板新增「知乎原网页」入口，纳入全屏沉浸顶栏（隐藏状态栏、左移标题避开挖孔摄像头），自带顶栏「原网页 / 专注」切换与「保存」离线剪藏。
- Playwright 390×844 回归（`python test_zh_focus.py`）：覆盖 `/collections/mine` 与 `/question/<qid>/answer/<aid>` 解除 1175px/1032px 溢出（`scrollWidth <= innerWidth`）、自动识别并隐藏无名哈希 296px 右侧边栏、隐藏「查看全部回答 / 更多回答 / 关注」、保留完整评论区与弹窗关闭、拦截首页/热榜/搜索/他人主页/`m.zhihu.com`/`zhihu://` 及放行登录页。
- JVM 原生路由白名单单测（`ZhFocus.allowedUrl` / `isAuthUrl` / `isDetailUrl` / `isFolderUrl`，18/18 全过）与五平台 Playwright 回归全过，并推送 `main` 至远端。

# 0.11.1 专注收藏全屏沉浸顶栏（隐藏状态栏并左移标题避开挖孔摄像头）

- `Main.java`、`XhsFocus.java`、`BiliFocus.java`、`XFocus.java`、`DyFocus.java`：四大在线专注收藏入口（小红书收藏、B站稍后再看、推特点赞、抖音收藏）统一纳入沉浸全屏，隐藏系统状态栏并将顶栏上提到原状态栏高度以扩大有效显示面积；通过共享 `focusTitle()` 将标题紧贴左上返回键左对齐，使屏幕顶部居中摄像头挖孔区保持空白、零文字遮挡。
- 验证：四平台 Playwright 回归与完整 APK 编译签名校验全部通过，推送 `main` 至远端 `origin/main`。

# 0.11.0 抖音收藏夹专注模式（双列重排 + 底部抽屉评论区）

- 新增 `DyFocus.java`、`assets/dy_focus.js` 与 `test_dy_focus.py`，在侧栏与底部加号面板新增「抖音收藏」入口（加号面板拆为两行两列「小红书收藏 | B站稍后再看」与「推特点赞 | 抖音收藏」），自带顶栏一键「原网页 / 专注」切换、横屏全屏视频播放与三级返回（评论抽屉 → 视频弹窗 → 书架）。
- Playwright 390×844 回归（`python test_dy_focus.py`）：覆盖解除 `body` `min-width: 1024px` 零横向溢出、双列收藏网格、隐藏侧栏/顶栏/个人资料/主标签/页脚、打开视频后点击评论以全宽底部抽屉展示而不把播放器挤成 54px、隐藏「AI / TA的作品 / 相关推荐 / 大家都在搜 / 听抖音 / 关注+」、拦截推荐/精选/搜索/直播/他人主页与 `snssdk1128://`、以及未登录页面完整保留。
- JVM 原生路由白名单单测（`DyFocus.allowedUrl` / `isAuthUrl` / `isDetailUrl`，18/18 全过）与全四平台 Playwright 回归全部通过。

# 0.10.10 等 Vue 水合后再执行小红书页内跳转，彻底消除 `risk pass`

- `XhsFocus.java` 与 `assets/xhs_focus.js`：移除 `onProgressChanged(n>=40)` 提前注入，改为等 `onPageFinished`、`document.readyState === 'complete'` 且页面卡片水合 500ms 后，在保留导航节点布局的透明遮罩下再触发页内 Vue Router 点击进个人主页并自动切「收藏」，避免未水合时误发硬 HTTP GET 触发小红书 `risk pass`。
- 验证：`python test_xhs_focus.py`、`test_bili_focus.py`、`test_x_focus.py` 全部通过，小米 13（`cbc817d3`）真机打开「小红书收藏」直达 1227 篇收藏且无 `risk pass`。

# 0.10.9 根治小红书冷启动直达收藏触发 `risk pass` 风控的问题

- `XhsFocus.java` 与 `assets/xhs_focus.js`：实机排查确认小红书服务端会用 `risk pass` 拦截冷启动直接 `GET /user/profile/<uid>?tab=fav`，而经 `/explore` 通过页内 Vue Router 点击个人主页链接再切「收藏」完全无风控。现改为先静默加载 `/explore`（遮罩隐藏发现流），自动页内点击个人主页并切到「收藏」页签，彻底避免冷启动直达收藏触发 `risk pass`。
- 验证：`python test_xhs_focus.py`、`test_bili_focus.py`、`test_x_focus.py` 全部通过，小米 13（`cbc817d3`）真机实测打开「小红书收藏」直达 1227 篇收藏且零 `risk pass`。

# 0.10.8 全平台专注入口新增一键「原网页 / 专注」切换与小红书风控页放行

- `XhsFocus.java`、`BiliFocus.java`、`XFocus.java`：在顶栏与「选项」菜单统一新增一键「原网页 / 专注」切换。开启「原网页」时彻底关闭 `*_focus.js` 净化与拦截、放行全部 HTTPS 跳转（仍拦截 `xhsdiscover://` / `bilibili://` / `twitter://` 等 App 唤起）、切为 `loadWithOverviewMode(true)` 并重载当前页，遇登录、风控或验证卡住可一键脱困；完成后点「专注」自动恢复手机宽专注模式。
- `XhsFocus.java` 与 `assets/xhs_focus.js`：补充放行小红书 `/website-login/...` 全部子路径与 `risk pass` 风控验证页。
- 验证：三平台 Playwright 回归与 `XhsFocus`/`BiliFocus`/`XFocus` JVM 路由单测全过，小米 13（`cbc817d3`）覆盖安装 `0.10.8`（`versionCode=27`）通过。

# 0.10.7 放行新版 X 登录流程（`/i/jf/onboarding/web`）

- `XFocus.java` 与 `assets/x_focus.js`：将新版 X 统一登录流路径 `/i/jf/onboarding`、`jf.x.com/onboarding`、`/account/*`、`/i/oauth*`、`/i/sso*` 及新版输入框（`autocomplete*="username"`、`username_or_email`、`#jf-input-*`）加入认证放行白名单，修复点击「继续」切换密码/验证步骤时被路由围栏拦住的问题。
- 验证：`python test_x_focus.py`（新增 `/i/jf/onboarding/web` 与 `#/s/password` 步进 `pushState` 回归）、`XFocus` JVM 路由单测与小米 13（`cbc817d3`）覆盖安装 `0.10.7`（`versionCode=26`）全部通过。

# 0.10.6 推特点赞（X）专注模式（支持喜欢/书签与一键保存）

- 新增 `XFocus.java`、`assets/x_focus.js` 与 `test_x_focus.py`，在侧栏与底部加号面板新增「推特点赞」入口，直达 `https://x.com/i/history/likes`（并可在选项或页签切换书签），支持全屏视频、分级返回（图片弹窗/全屏 → 推文详情 → 点赞列表 → 书架）及顶栏一键「保存」离线剪藏。
- Playwright 390×844 回归（`python test_x_focus.py`）：基于纯语义属性（无 `data-testid`）验证隐藏顶部多余 `< 历史` 行、底部悬浮导航胶囊、右下角悬浮 Grok/聊天按钮、推广广告、关注按钮与详情页「发现更多」推荐流，保留推文正文/图片/回复评论，拦截 `/home`/`/explore`/`/search`/`/i/grok`/他人主页/标签与 SPA `pushState` 越界，且完整放行 `/i/flow/login` 登录流。
- JVM 原生路由白名单单测（`XFocus.allowedUrl` / `isDetailUrl` / `isAuthUrl`，22/22 全过）与 `test_bili_focus.py`、`test_xhs_focus.py` 全部通过。

# 0.10.5 B 站评论区移动端全宽重排

- `assets/bili_focus.js`：针对 B 站评论区各 Lit Web Component 精准移除桌面端 80px / 34px 左侧头像空白竖栏——主评论（`bili-comment-renderer`）头像缩为 30px 仅与用户名同行，正文/配图/底栏占满 100% 宽度并隐藏右侧挂件；嵌套回复（`bili-comment-replies-renderer` / `bili-comment-reply-renderer`）改用 12px 细竖线轻缩进与行内左浮动头像，第 2 行起铺满整行；评论框头像缩至 38px，并监听 Shadow DOM 新增节点使展开回复和翻页评论即时生效。
- 验证：`python test_bili_focus.py`（新增嵌套 Shadow DOM 全宽评论断言）与小米 13（`cbc817d3`）真机评论区与展开回复实测全部通过。

# 0.10.4 收口 B 站稍后再看操作栏与评论区细节

- `assets/bili_focus.js`：运行时标记 `.list-header-filter` / `.list-header-options` 的真实父容器为竖排两行（彻底找回被中间包裹层挤出右屏的「搜索 / 清除已看完 / 批量管理 / 播放全部」），简介折叠行高与 72px 盒高对齐（`24px` 整 3 行无半行裁切），并阻止评论区时间、点赞数字与「回复」按钮被挤断换行。
- 验证：`python test_bili_focus.py`（新增中间包裹层回归断言）与小米 13（`cbc817d3`）真机实测全部通过。

# 0.10.3 优化 B 站稍后再看真机细节（禁用悬浮小窗与底部悬浮评论栏）

- `assets/bili_focus.js`：
  - 播放页禁用滚动触发的悬浮小窗播放（`[data-screen="mini"]` 保持页内流式布局、隐藏 `.bpx-player-mini-warp`，全屏与网页全屏不受影响），并隐藏 `<bili-comments>` Shadow DOM 滚动出现的底部悬浮评论输入栏、修复占位提示文字换行溢出。
  - 播放页修复长视频标题单行裁切（改为完整换行）、统一互动工具栏为单行、校准简介折叠行高（`21px` 消除半行裁切）并隐藏弹幕栏内「弹幕礼仪 >」腾出输入空间。
  - 列表页将筛选栏与操作栏改为上下两行整齐横排，修复折叠态搜索放大镜图标错位裁切。
- 验证：`python test_bili_focus.py` 全部通过，小米 13（`cbc817d3`）真机实测列表页与播放页评论区无悬浮遮挡。

# 0.10.2 B站稍后再看专注模式与手机端自适应重排

- 新增 `BiliFocus.java`、`assets/bili_focus.js` 与 `test_bili_focus.py`，在侧栏与底部加号面板新增「B站稍后再看」入口，支持横屏全屏视频播放与智能分级返回（全屏 → 稍后再看列表 → 书架），并顺手修复 `Main.repaint()` 定时切换主题时遇到进度条子视图可能触发 `ClassCastException` 的隐患。
- Playwright 390×844 回归（`python test_bili_focus.py`）：覆盖 `/watchlater/list` 与 `/list/watchlater/` 破除 1060px/1080px 溢出（`scrollWidth <= innerWidth`）、双列网格重排、播放器置顶、隐藏顶栏/页脚/推荐/标签/关注、保留开放 Shadow DOM 评论区（`<bili-comments>`）并经 `composedPath()` 拦截评论内搜索与空间跳转、拦截 `/video/` / 首页 / 搜索 / 动态 / 直播 / `m.bilibili.com` / `bilibili://`、以及 `passport.bilibili.com` 登录页零干预。
- JVM 原生路由白名单单测（`BiliFocus.allowedUrl` / `isPlayerUrl`）、`test_xhs_focus.py` 与核心回归套件全部通过。

# 0.10.1 隐藏小红书多余的悬浮主标签栏

- `assets/xhs_focus.js`：隐藏整条 `.user-page-sticky` / `.xhs-user-page-primary-tabs`（避免官方 sticky 脚本在隐藏顶栏后把「收藏」悬浮在页面中间），并让 `.feeds-tab-container` 顶齐展示「笔记 / 专辑 / 文件」子栏与双列收藏卡片。
- 验证：`python test_xhs_focus.py` 通过，小米 13（`cbc817d3`）覆盖安装 `0.10.1`（`versionCode=20`）通过。

# 0.10.0 小红书专注收藏（桌面 UA + 手机比例 + 双层防沉迷围栏）

- 新增 `XhsFocus.java`、`assets/xhs_focus.js` 与 `test_xhs_focus.py`，在侧栏与底部加号面板新增「小红书收藏」入口，并支持 `WebChromeClient.onShowCustomView` 全屏视频播放。
- Playwright 390×844 回归（`python test_xhs_focus.py`）：覆盖首次 UID 自动识别、隐藏顶栏/底栏/侧栏/非收藏页签/「猜你想搜」/关注按钮、完整保留收藏瀑布流与笔记详情评论区（含展开回复）、保留 `xsec_token` 参数、拦截 `/explore` 首页/`/search_result`/他人主页/标签搜索与 SPA `pushState` 越界、Android 返回键优先关弹窗、以及未登录时完整保留登录弹窗。
- JVM 原生路由白名单单测（`XhsFocus.allowedUrl`，12/12 全过）与 `bash check_archive.sh`、`bash check_merge.sh`、`test_capture.py`、`test_pending.py`、`test_zhihu.py` 全部通过。

# 0.9.1 知乎多收藏夹更新时间锚点与小米 13 实机全量校准

- `assets/zhihu.js` 与 `Zhihu.java`：在收藏夹列表页解析各收藏夹卡片的 `YYYY-MM-DD 更新` 日期作为对应收藏夹的顺序锚点基准时间（避免较旧的收藏夹盖过最新更新的主收藏夹），补充知乎真实 DOM `.CollectionDetailPageItem` 选择器，并将长收藏夹翻页等待容忍度提升至约 6.7s，且在 `finish()` 中兜底落盘已扫顺序。
- 验证：`python test_zhihu.py`、`bash check_merge.sh` 全通过；小米 13（`cbc817d3`）实机升级至 `0.9.1`（`versionCode=18`），15 秒内完成 4 个真实知乎收藏夹（`我的收藏` 29 页 + `推免` + `因吹斯汀` + `科研`，共跳过校准 598 条），实测 `#我的收藏` 顶部条目与知乎网页版收藏顺序逐条一致；「待读链接」一键清理 7 条已失效小红书条目成功，零崩溃。

# 0.9.0 平台提取升级、知乎收藏保序、一键补图与原位重选区

- JVM 与合并单测：`bash check_archive.sh`、`bash check_merge.sh`（新增 `collectApprox` 与精确收藏时间合并优先级、`ShelfMerge.computeOrderAnchors` 首次全扫/顶部新增/中间补导插值/底部追加/时钟回拨/窄区间钳制、`ShelfMerge.calibrateOrder` 有序清单校准测试）、`bash check_mandu.sh`、`tests/SearchAndExportTest.java` 全部通过。
- 9 套 Playwright Chromium 浏览器测试：`test.py`（新增暗色 SVG 样式、VitePress `.vp-doc` 与评论/推荐去噪、`<noscript>`/`srcset` 懒加载、`null_720w` 占位图过滤）、`test_capture.py`（新增 X Articles 长文、`Show more` 自动展开、同作者 Thread 串推、Quote Tweet 引用块、小红书轮播全抓与仅 App 墙识别、B站 `opus`、GitHub README/Issue、公众号画廊、飞书规则）、`test_pending.py`（新增非硬墙软警告 `>=120` 字与有图短笔记自动放行、通用提取阈值与硬墙拦截）、`test_zhihu.py`（新增 `<script id="js-initialData">` 收藏时间戳解析、排除文章发布时间与严格页序保持）及 `test_marks.py`、`test_extra.py`、`test_mandu_marks.py`、`test_profile.py`、`test_reader_viewport.py` 全部通过。
- Android 15 x86_64 模拟器四套端到端验证：`qa/Leaf.apk`（`LeafTest`）、`qa-lan/Leaf.apk`（`LeafLanTest` 真 TLS 双向同步）、`qa-mandu/Leaf.apk`（`ManduDevice: DONE`，118 条标注/34 篇 `state.json`）、以及 `studio.leaf.reader.preview` 从 `0.7.5`（13）→ `0.8.1`（16）→ `0.9.0`（17）连续覆盖升级全部通过，无崩溃。

# 0.8.1 安全 SVG 离线图片支持与图片 URL 修复

- `Main.java` 新增 `imageMime(File)`：在 `BitmapFactory` 位图识别之外支持无 `<script>` / 事件属性 / `javascript:` / `<!ENTITY` 的安全 SVG（`image/svg+xml`），统一覆盖离线下载、阅读器 WebView `shouldInterceptRequest`、单图另存与带图 HTML 导出；下载前自动剥离图片 URL 中的 `#fragment`（如 CSDN `#pic_center`）并附带 `Accept` 请求头。
- 小米 13（`cbc817d3`）真机验证：`0.8.0 → 0.8.1`（`versionCode=16`）覆盖安装无崩溃；通过原位补图合并修复 50 篇缺图中的 49 篇（99/101 张存活图，含 25 张 `csguide.cn` SVG 架构图、2 张公众号 `mmbiz_svg` 与 1 张 GitHub SVG），随后使用手机内登录会话补导入 30 篇未入库文章（含 7 篇原仅批注占位页自动关联迁移），全程 `AndroidRuntime:E` 零报错。

# 0.8.0 数据安全、同步墓碑、存储分片与导出增强

- JVM 与集成单测：`bash check_archive.sh`（新增容错跳过损坏文章条目回归）、`bash check_merge.sh`（新增标注稳定 `id` / `manduId` 跨端合并、删除墓碑防复活、2M 字符上限优先裁旧墓碑、冲突副本 `syncAt` 标记，以及 UDP/TCP/TLS 与断点续传回归）、`bash check_mandu.sh`、`tests/SearchAndExportTest.java`（多关键词 AND 搜索与上下文片段、`ShelfIndex` `state.json` 原子读写与 `MetaCache`、`MarkdownExport` YAML frontmatter/HTML→MD/MathJax/表格/跳过墓碑标注）全部通过。
- 9 套 Playwright Chromium 浏览器测试：`test.py`（新增 `$5 ... $10` 货币误识别过滤）、`test_marks.py`（新增稳定 `id`/`updatedAt`、两步确认删除、墓碑隐藏、`LeafNotes.save` `ok/busy/limit/fail` 细分反馈）、`test_mandu_marks.py`（新增慢读导入标注浮条改色/下划线与 8 位色切换、墓碑删除）、`test_pending.py`（新增英文登录/Cloudflare 墙拦截、软硬警告区分）、`test_extra.py`、`test_capture.py`、`test_profile.py`、`test_zhihu.py`、`test_reader_viewport.py` 全部通过。
- Android 15 x86_64 模拟器四套端到端验证：
  - `qa/Leaf.apk`（`LeafTest`）：真实 Android SQLite FTS4 多字/单字搜索、Obsidian Markdown 导出、备份与还原（经 `ShelfIndex` 读写）全部通过。
  - `qa-lan/Leaf.apk`（`LeafLanTest`）：真实 Android TLS 握手、错误指纹拒连、双向同步、同步前快照与重复同步幂等全部通过。
  - `qa-mandu/Leaf.apk`（`ManduDevice`）：118 条慢读标注 / 34 篇文章导入、5 篇已存正文 WebView 高亮、重复导入新增 0 跳过 118、补存正文迁移 4 条标注、备份还原保 118 条标注与 28 占位页全部通过；落盘核验 `files/articles/*/state.json` 存在 34 份且 `shared_prefs/leaf.xml` 中 `marks*` 残留为 0。
  - 预览包连续覆盖升级验证：`studio.leaf.reader.preview` 从 `0.7.5`（`versionCode=13`）→ `0.7.6`（`versionCode=14`）→ `0.8.0`（`versionCode=15`，同一预览 `.p12` 密钥 SHA-256 `74aeb725174bce97d1fa3cf43b95aaa4300926c36553c300bef5d9b8fd915f3d`）连续 `adb install -r` 覆盖启动无崩溃。

# 0.7.6 慢读标注导入增强

- 解析器与 JVM 单测：`bash check_mandu.sh`、`bash check_archive.sh`、`bash check_merge.sh` 全通过。覆盖 0.7.5 黄金 `manduId` 兼容（升级后重复导入不产生重复标注）、单条坏记录容错、缺失结束标记恢复、多种日期/颜色写法、链接归一与调色板按色相归类。
- 浏览器定位与配色回归：`python test_mandu_marks.py`（新增 14 项，含重复句按导出顺序消歧、全角/零宽字符、脚注、行内公式、单字差异、NFKC 多字符展开如省略号 `…`、8 位 `sourceColor`、浅色/夜间配色切换与无正文占位页）以及 `test.py`、`test_marks.py`、`test_extra.py`、`test_capture.py`、`test_pending.py`、`test_profile.py`、`test_zhihu.py`、`test_reader_viewport.py` 全部通过。
- Android 15 x86_64 模拟器端到端验证：通过 `python test_mandu_android.py` 构建隔离包 `studio.leaf.reader.manduqa`，推入 118 条标注 / 34 篇文章的夹具（含 2 条异常记录）运行 `ManduDeviceTest`：全部通过（118 条导入、5 篇已存正文精准高亮、29 篇缺失正文自动入待读队列、重复导入新增 0 跳过 118、补存正文后 4 条标注迁移并清理占位页、备份还原后 118 条标注与 28 占位页完整保留）。
- 覆盖升级验证：在 Android 15 模拟器上先安装真机基线 `studio.leaf.reader.preview` 0.7.5（`versionCode=13`），再使用同一 `.p12` 密钥（SHA-256 `74aeb725174bce97d1fa3cf43b95aaa4300926c36553c300bef5d9b8fd915f3d`）签名的 `Leaf-0.7.6-preview.apk`（`versionCode=14`）执行 `adb install -r` 覆盖安装并启动，版本更新成功且无崩溃。

# 0.7.5 慢读标注导入

- 运行 bash check_mandu.sh 可验证模板、字段、时区、重复导入与输入校验。传入导出的 Markdown 文件作为参数可核对记录数。针对本次提供的文件实测读取 118 条，按链接识别为 34 篇，22 条包含笔记。
- 对实际文件完成导入存储测试，验证已有摘录保留、重复导入、补存正文时自动关联。运行 python test_marks.py 可验证两次定位结果、RGBA、波浪线及多行笔记。
- 可运行 python test_mandu_android.py 构建 Android 测试包。用 adb install -r qa-mandu/Leaf.apk 安装后，将样本通过 adb shell -T run-as studio.leaf.reader.manduqa tee files/fixture.md 写入测试应用私有目录（先用 run-as 创建 files），然后用 adb shell am start -S -n studio.leaf.reader.manduqa/studio.leaf.reader.Main 启动。adb logcat -d -s ManduDevice 查看文件选择回调、首次导入、去重、补存正文和备份恢复的验证日志。

# 0.7.4 同步进度与中断恢复

- bash check_archive.sh、bash check_merge.sh 通过。包含损坏快照、重复合并、冲突保留、备份、附件、连接校验、断开与恢复。
- 在 Android 9 x86_64 模拟器上使用 app_process 加载实际交付 APK 的类和独立测试 DEX。复现方式见 check_lan_device.sh。首次测试的 12 秒等待上限导致模拟器测试超时，延长测试脚本的等待上限后，同一 APK 通过。没有改动应用的超时设置。
- 使用两套独立书架，双向传输中断后破坏一块缓存、修改源端摘要、交换发起方再同步。接收端复用 709361 字节，实际下载 1388956 字节，双方各新增一篇。校验了附件内容、进度回调与成功后缓存清理。以上为回环样例，未在小米实体手机和平板测量吞吐量和界面显示。
- 每次重连重新创建本地快照和比对清单。只续传可验证的数据块，不保留旧版未完成的会话。单条 TLS 连接全双工传输。

# 0.7.3 局域网同步

运行 bash check_merge.sh 覆盖临时证书轮换、双端快照和重复合并、中断及证书不匹配。已通过。
运行 bash check_lan_device.sh Leaf-preview.apk 可通过 adb 调用安装包中的正式同步代码，测试 DEX 仅提供两套独立书架和测试入口。在 Android 9 x86_64 模拟器通过 app_process 加载 APK 和独立测试 DEX，连续两轮通过局域网回环测试，含 UDP 发现报文、TCP 拒绝和接受、临时证书生成、TLS 握手、双向传输和合并。测试未操作实际应用界面，未验证小米实体设备之间的 Wi-Fi 或热点传输。
旧版调用在独立 app_process 进程中缺少 AndroidKeyStore 提供程序，此现象无法证明小米的应用进程也遇到同一原因。

# 0.7.2 局域网同步

运行 bash check_merge.sh。两套独立测试书架使用 127.0.0.1 和 127.0.0.2 验证发现报文、拒绝和接受请求、同一 TCP 连接升级到 TLS、双向合并。额外测试涵盖重复同步、校验失败、损坏压缩包、恢复和备份。回环测试不覆盖真实 Wi-Fi 广播转发、HyperOS 权限和 Android 硬件密钥管理。

# 拾页 0.7.0 验证

| 范围 | 结果 |
| --- | --- |
| 签名 | 核对了 0.6.1 的 SHA‑256 证书。源码与保存的候选签名中没有找到匹配的私钥。用不匹配的密钥运行发布脚本，脚本拒绝生成更新 APK。原包名待签名包与签名后的并存预览包均构建完成。 |
| 局域网 | JVM 真实 TLS 连接完成双向交换与回执，错误证书指纹、错误配对码及截断快照均被拒绝。同步前快照保留。重复同步未增加副本。 |
| 数据保护 | 不同设备编号下的文章去重、标注合并、更新的进度、收藏时间、互补图片和内容冲突通过测试。模拟保存失败后，已安装文件和元数据撤回。 |
| 收藏时间 | 本地构造的收藏夹通过秒时间戳、ISO 时间、仅日期、正文中的无关日期、发布日期与无效日期夹具。 |
| 阅读 | Chromium 的手机和平板视口通过正文宽度、全屏标题与轻点切换检查。标注、公式、脚注、目录与站点提取的回归用例通过。 |

局域网配对和知乎收藏日期尚未在用户的真实手机、平板与知乎账号上核对。不同校园网的设备隔离规则可能影响互联。发布包待原签名密钥，覆盖安装未完成。

# 拾页 0.6.1 正文核对验证

本次使用本地构造的知乎页面和 Android 9 x86_64 模拟器，未登录用户账号，未联网核验截图对应原文。

- test_profile.py 复现作者卡片比正文先出现的回答和专栏。新版能排除作者资料和邻近回答，保留正文格式、真实短回答、公式和脚注。无正文、仅有简介、加载占位和仅有评论时拒绝保存，延迟加载后可以重新提取。
- test_zh_android.py 的 pass 15 在独立测试包写入五篇旧文。实际修复两篇，保留一篇正常短文，跳过一篇编辑过的文章，对无法加载的页面保留旧文。检查标题以外的日期、标注记录、收藏、标签、原文备份、待导入队列及待读列表。输出 REPAIR ok=true saved=2 failed=1 skipped=1。
- pass 10 自动展开阅读全文，三篇成功，一篇失效留待重试，非知乎链接保留，未进入交互网页。输出 full=true web=false queued=0。
- test_links.py 对 639 条 URL、19 个主机名生成本地页面，正例和 472 个反例通过。测试输入清单不随源码分发。
- test.py、test_marks.py、test_extra.py、test_capture.py、test_zhihu.py 和 check_archive.sh 通过，覆盖排版、目录、选区、标注、登录提示、去重分页和备份还原。
- 两版发行 APK 用 apksigner 验签，签名证书指纹一致。模拟器 adb install -r 从 0.6.0 升级至 0.6.1 成功。

以下是历次版本测试记录。

# 拾页 0.6.0 批量导入验证

使用 Android 9 x86_64 模拟器，测试包拦截 WebView 的网络请求并返回本地构造页面。文章正文、分类、收藏、已存数量、队列、是否打开交互网页均由测试代码检查。未使用真实登录账号。以下耗时包含模拟器初始化导入器和本地页面处理时间，不含真实网络下载。图片并行补齐尚未用用户账号实测。

| 场景 | 结果 |
| --- | --- |
| 旧待读队列含重复回答、失效文章、有效专栏、想法与非知乎链接 | 保存 3 篇，失败 1 篇，非知乎链接保留。普通阅读全文按钮展开后，完整句子出现在正文文件中 |
| 再次提交 5 条，包含之前保存的 3 条 | 新增 2 篇，跳过 3 条 |
| 连续 20 条构造想法 | 20 篇全部入库，耗时 18.352 秒 |
| 两篇中第一篇要求登录 | 暂停，保存队列内的 2 条链接 |

首次启动迁移测试中，自动保存了 3 篇已有知乎待读，保留了 1 条其他网站链接。上述各组没有打开手动操作网页。网页识别回归会将原链接逐一用于本地构造页面，网络全部被测试工具拦截。真实网页的响应速度、登录状态、限流和正文结构可能不同，无法据此预估全部收藏导入时间。

---

以下为历史版本记录，0.6.0 已将待读知乎链接改为直接入库。

# 拾页 0.5.0 验证记录

Android 9 x86_64 模拟器已安装并启动正式包，验证加号菜单和知乎收藏设置入口。版本号 5，包名 studio.leaf.reader。安装包与 0.4.0 的签名证书 SHA-256 一致。

## 知乎增量导入

独立 QA 包用 WebView 拦截并返回本地 HTML，调用与正式版相同的收藏页和正文提取流程。以下数据均为构造测试，未连接个人知乎账号。两个收藏夹中有重复回答、带查询参数的待读条目、19 位回答编号和第二页的专栏文章。

| 测试场景 | 新增 | 已离线 | 待读 |
| --- | ---: | ---: | ---: |
| 第一次启动，两个收藏夹，含分页和跨夹重复 | 2 | 2 | 1 |
| 再次启动，内容无变化 | 0 | 2 | 1 |
| 第二个收藏夹增加一条想法 | 1 | 3 | 1 |
| 进入模拟登录页 | 0 | 3 | 1 |

另在最终增量扫描实现中，第一篇导入期间按系统 Home 键，随后切回应用。恢复时只请求剩余的第二篇，书架最终保留两篇。登录页测试收到暂停提示。离线数量按分类、加星、正文文件非空验证。Chromium 本地测试覆盖收藏夹入口、翻页、跳过无关域名与推荐内容、空列表、登录和验证提示。另已回归 639 条旧地址对应的本地构造页与 472 个目标缺失场景，以及原文排版、公式、脚注、目录和标注。

## 限制

未验证真实账号的短信、扫码或其他身份验证，未使用真实账号进行端到端收藏同步。实际账号可见范围、反复跳转、应答延迟、内容删除、图片下载及页面结构变化仍需在设备上核对。模拟结果不代表在线成功率。完整备份仍需通过用户自己的目录或服务。

---

以下为 0.4.0 历史基线。

# 拾页 0.4.0 验证记录

## 安装与视觉验证

- 包名 studio.leaf.reader，版本 0.4.0，versionCode 4，最低 Android 8.0，目标 Android 15。使用 apksigner 验证签名。与交付版 0.3.0 的证书 SHA-256 相同。Android 9 x86_64 模拟器已执行覆盖安装及启动。
- 在 Android 9 模拟器切换系统夜间模式，观察书架与阅读器明暗切换、隐藏状态栏、添加面板和阅读页三行工具栏。
- 独立 QA 包写入五条示例摘录，检查高亮、来源、时间、批注竖线，点第三条后原文中对应文字出现在屏幕中部。此测试的示例标注不会写入交付版。
- QA 包用 WebView 拦截网络请求，返回两个本地测试页面。第一条 19 位编号匹配并返回 120 字，第二条目标编号缺失，停止检查。测试命令为 adb shell am start -n studio.leaf.reader.qa/studio.leaf.reader.Main --ez reviewTest true。查看 LeafTest 日志。此项验证前台流程，不连接真实账号。
- QA 包验证中文单字与多字搜索、Markdown、备份还原、跳过相同编号、标注、进度、收藏、图片字节与知乎、公众号地址键。

## 提取测试

输入 639 行，包含 19 个域名。Java 正则及 URI 检查读取了全部行，按知乎内容键合并后为 635 条。小红书相同路径的不同访问参数均保留。第 4 与 65 行疑似截断，可分别与第 28、113 行比对。原始清单和检查记录没有打包进应用或源码。

test_links.py 使用原地址和拦截所有网络请求的 Chromium。每种内容构建一个包含干扰项的示例页面，用地址中的原始编号填充署名信息或链接。断言正文、加粗、公式、脚注、无关内容排除，以及特定平台的图集、代码换行、文件夹链接。目标缺失时再测试一次。639 个构造页和 472 个目标缺失用例均通过。后者包括 461 个回答、8 条想法、2 条 X 帖子和 1 个论坛楼层。

CSV 中的 0.3 和 0.4 两列采用相同的构造页。样例专门针对新规则和旧版薄弱处，存在大量同结构页面，不能用通过数推算真实网站的保存率。公开网页抽查仅查看去掉参数的页面能否返回可读内容，重复路径共享同一次观察。未抽查项没有联网验收。应用内可主动使用自己的可见会话做检查。具体页面仍应核对预览、实际字数和图片。

## 其他回归

- test.py 检查站点选择器、通用与手动提取、清洗、懒加载图、标题和跳转、MathJax、TeX、KaTeX、MathML、脚注和标注。
- test_marks.py 检查重复选区、跨格式及跨段、重叠、笔记删除和恢复、字号和方向变化、旧标注及手动修复。
- test_extra.py 检查误识别、目录折叠、手动标题、位置恢复、书签、编辑。test_capture.py 检查登录和折叠提示、图片、颜色与缩进、通用和整页提取。
- check_archive.sh 检查压缩备份、还原、路径检查与截断文件处理。

## 范围限制

未在用户真机、Android 15 挖孔屏、第三方扫码应用、中文语音引擎、WebDAV 服务或真实登录状态下逐站验收。定时主题未跨真实整夜测试。网页可能因为登录、验证、动态布局、内容下架或外链失效而无法完整提取。读到文字并不保证图片、公式和原文完整，批量检查不会自动保存或下载全部资源。应用不能继承慢读登录态。
