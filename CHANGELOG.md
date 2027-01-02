# Changelog

[中文](#中文) · [English](#english)

## 中文

格式遵循 [Keep a Changelog](https://keepachangelog.com/)，版本遵循 [Semantic Versioning](https://semver.org/)（`主版本.次版本.修订号`）。

每次发布会说明许可是否变化。已按 PolyForm Noncommercial 1.0.0 发布出去的版本，许可不追溯改变。

### [Unreleased]

### [1.4.0] - 2027-01-02

许可未变化（PolyForm Noncommercial 1.0.0）。

#### 新增
- **发送链接到电视 & 电视直链下载安装**：在网页「上传」页可直接粘贴 `http://`/`https://` 链接在电视打开；若为 `.apk` / `.apk.1` / `.apks` / `.xapk` / `.apkm` 安装包直链，经电视弹窗确认后由电视直接下载、按架构校验并进入安装流程。
- **媒体播放控制条**：网页「遥控」页新增 5 键媒体控制条（上一曲 / 快退 / 播放暂停 / 快进 / 下一曲），标准与增强模式均可用，并保持手机端默认一屏显示全部按键。
- **已保存文件管理**：网页「上传」页新增 `Download/BBCast` 已保存文件列表，支持查看大小、在电视上直接打开或删除普通文件。
- **应用导出与跨电视互传**：网页「应用」页支持将电视已装应用导出为 `.apk` 或分包 `.apks` 下载到本地；当同局域网存在多台 BB Cast 电视时，可直接将应用推送安装到另一台已发现的电视（严格限定 NSD 局域网发现列表）。
- **常用应用快捷栏 & 睡眠定时**：可在「应用」页星标常用应用并在「遥控」页顶部一键启动；「遥控」页顶部新增睡眠定时待机按钮（30 / 60 / 90 / 120 分钟或取消）。
- **ADB 应用管理与体积显示**：「应用」页新增安装包体积展示，在「增强 · ADB 调试」模式下支持对第三方应用执行强行停止与清除数据（含二次确认弹窗）。
- **访客细粒度权限**：扫码配对的设备默认拥有完整权限；手动输入地址经电视允许的访客设备默认仅允许遥控与远程输入，禁止推送安装与卸载/删除操作，并可在电视「设置 › 已授权设备」中随时一键切换权限。
- **PWA 系统分享直达 & 本地自动化 API 文档**：PWA 清单新增 `share_target`（手机系统分享菜单可直接将链接或文本发给 BB Cast）；新增中英双语 [docs/API.md](docs/API.md)（含 iOS 快捷指令与 Home Assistant 配置示例）。

#### 安全与工程改进
- **安装包瘦身近半（12.2 MB → 6.2 MB）**：Release 正式版开启 R8 代码混淆优化与资源压缩，并经全量自动化回归与 JNI 拼音输入法实测验证。
- **局域网安全加固**：扫码配对成功后立即轮换新配对码使旧截屏自动失效；WebSocket 与状态变更接口增加浏览器 `Origin` 白名单校验；无障碍自动恢复改为仅在 BB Cast 处在前台时触发，消除后台意外弹出 USB 调试授权框的风险。
- **工程可靠性**：端口避让新增上次成功端口粘性记忆；清理全部 Lint 警告并启用 `warningsAsErrors` 严格门禁；新增 Android TV 模拟器 E2E CI 流水线（`e2e.yml`）与公开机型兼容性矩阵；GitHub Pages 同步流程改为直接监听 Release 发布事件。

### [1.3.2] - 2027-01-01

许可未变化（PolyForm Noncommercial 1.0.0）。

#### 改进
- 「设置 › 输入法」新增「电视键盘弹出方式」切换，默认改为**按确定后弹出**（拦截方向键路过输入框时的隐式弹出请求，并在输入框聚焦未弹键盘时支持按确定键兜底调出且不误输入字母，手机网页远程输入不受影响）；同时保留**焦点移入自动弹出**选项以兼容少数非标准应用。

### [1.3.1] - 2027-01-01

许可未变化（PolyForm Noncommercial 1.0.0）。

#### 修复与改进
- 解耦网页服务引擎与前台服务壳：在小米 HyperOS 等拒绝后台/非系统应用 `startForeground()` 的定制电视 ROM 上，输入法（`BbIme`）或无障碍服务被系统拉活时可直接在进程内按需恢复网页服务，不再因前台服务被拦截而无法远程输入（修复 #8）。
- 键盘左侧二维码区增加真实状态检测：当网络未连接或网页服务启动失败时不再显示连不上的假二维码，改为明确提示原因并提供可用电视遥控器聚焦操作的「重试」按钮。
- 彻底清理无障碍空闲浮层窗口：遥控按键浮标与触控板光标在淡出后立即从 `WindowManager` 移除，空闲时不残留隐形 `TYPE_ACCESSIBILITY_OVERLAY` 系统窗口，降低被部分电视 ROM 窗口策略误杀的风险。
- 新增默认端口冲突自动避让：优先监听 `6688`，仅在被其他应用占用时依次自动切换至 `8866`、`8888`、`6666`，主界面地址、二维码、mDNS 提示、键盘二维码、局域网发现与自检页同步跟随实际端口。

### [1.3.0] - 2026-12-31

许可未变化（PolyForm Noncommercial 1.0.0）。

#### 新增
- 内置纯 Kotlin 轻量 mDNS 响应器并支持 PWA：局域网内可直接访问 `http://bbcast.local:6688`，并可将网页添加到手机主屏幕以固定入口，不受电视局域网 IP 变更影响；主界面 IP 下方新增 `bbcast.local:6688` 低调提示。
- 推送应用安装完成后，在电视端弹出轻量 `已安装 <应用名>` Toast 提示（自身升级除外）。

#### 改进
- 修复扫码授权无法记住已连接设备的问题并新增唯一设备去重：二维码配对参数由 `#k=` 改为 `?k=`（兼容 iOS Safari「此连接不安全」拦截页不丢参数，入页即清理地址栏）；新增 1 年期 `bbcast_token` / `bbcast_cid` Cookie 与 `localStorage` 双重持久化；按持久 `clientId` 与离线同 `(设备名, IP)` 自动覆盖旧记录，不再在「已授权设备」中堆积重复项。
- 重构「设置 › 关于」界面：顶部改为左右对齐栏，版本号旁内联展示更新状态（手动检查无新版时补充轻量 Toast 反馈），右侧提供唯一智能更新按钮（合并检查、下载与重试），默认启动自动检查且不遮挡主界面二维码；底部精简为单个项目官网二维码卡片（扫一扫或系统相机均可直接打开）。
- 优化自检页资源展示：将内存项改为真实的**系统内存**（`已用 / 总量 GB`），诊断 JSON 同时保留 `ramUsedMB`、`ramMB` 与本应用 `appPssMB`；将 CPU 项明确标注为**本应用 CPU**并附带设备核心数。

### [1.2.1] - 2026-12-30

许可未变化（PolyForm Noncommercial 1.0.0）。

#### 改进
- 重塑电视端全局焦点视觉体系：全屏统一为单一 2dp 纯白焦点框（设置左侧栏采用 14dp 大圆角），移除与遥控器焦点冲突的蓝框和灰框；遥控方式生效卡片改用右上角绿色对勾圆标，增强通道生效按钮改用左侧绿点，设置页当前所在菜单改用左侧 3dp 绿色圆角竖条，彻底消除双光标歧义。
- 全量修复设置页、主界面、自检页、首次引导与推送确认弹窗 7 处父容器缩放裁切问题，使获焦放大的圆角矩形与胶囊按钮完整显示、不再被切平。
- 网页端「应用」页点击「卸载」改为弹窗二次确认（展示应用名与包名），进一步防止误触打断电视画面。
- 优化手机端截屏大图保存与分享：移除 `<a>` 链接包裹并在 iOS 上改用内联 `data:image/jpeg`，使 iPhone 长按画面即可直接调用系统「存储到照片 / 转发」菜单；支持文件分享的环境优先调起系统分享面板，其余环境自动回退文件下载。

### [1.2.0] - 2026-12-30

许可未变化（PolyForm Noncommercial 1.0.0）。

#### 新增
- 支持推送并安装分包应用（`.apks` / `.xapk` / `.apkm`）：前端按 ZIP 中央目录对明确声明 ABI 的分包前置拦截，电视端自动按 `Build.SUPPORTED_ABIS` 优先级筛选匹配架构的子包写入同一 `PackageInstaller` 会话安装。
- 支持通过上传页直接推送普通文件（如 `.m3u`、`.json`、`.srt`、图片等）：电视确认接收后，Android 10+ 零存储权限写入公共 `Download/BBCast/`，Android 9 写入应用外部 `Download/BBCast/`，并在推送记录中展示准确保存路径。
- 网页端新增「应用」标签页：列出电视上所有可启动应用（含无 TV Banner 的侧载手机应用），支持搜索、「用户 / 全部」筛选、真实图标、一键打开、两段式防误触调起系统卸载确认，以及卸载/安装后通过 `appsGen` 自动无闪烁刷新。
- 网页端「输入」页支持将常用文本星标固定到「常用」（清空最近发送不影响收藏，取消固定时退回最近发送顶部防手滑丢失）。
- 网页端补齐官方 `icon` / `apple-touch-icon` 图标，并增加 `<meta name="darkreader-lock">` 与根元素深色声明，防止 Safari 暗黑扩展（如 Dark Night / Dark Reader）二次反色导致按钮底色与状态圆点丢失。

#### 改进
- 手机端遥控页截屏预览默认收起为顶部轻量条，使方向盘、返回/主页/菜单与音量全部落在一个首屏内，点击可一键展开并记住展开状态；电脑版左侧截屏大图保持不变。
- 优化无障碍未开启且 BB Cast 退到后台时打开/卸载应用的后台启动（BAL）提示，不再误报成功；优化 `#appSearch` 字号防止 iOS Safari 聚焦自动缩放、非方形应用图标等比绘制与电脑版长保存路径单行省略。

### [1.1.6] - 2026-12-27

许可未变化（PolyForm Noncommercial 1.0.0）。

#### 新增
- 电视端「自检」页与「设置 › 关于」页新增支持的应用位数与架构详情（区分纯 32 位 `armeabi-v7a`、64 / 32 位双兼容与纯 64 位 `arm64-v8a`），方便直接确认当前电视支持 32 位还是 64 位软件。
- 网页端「上传」界面常驻提示当前电视支持的位数与安装包架构后缀，并在选择或拖入 APK 瞬间通过本地读取 ZIP 中央目录识别原生库架构：遇到不兼容的安装包（如向 32 位电视上传纯 64 位应用）直接秒级拦截并提示原因，无需先在电视确认接收或白传流量；电视端收包后亦增加同等架构兜底校验。

### [1.1.5] - 2026-12-22

许可未变化（PolyForm Noncommercial 1.0.0）。

#### 新增
- 无障碍服务不可用时（如部分国行三星新款 Tizen 电视的安卓兼容容器），只要电视当前停在 BB Cast 界面上，自动回退在前台界面内弹出接收 APK 与新设备授权确认框，使推送安装与手动地址连接无需无障碍也可正常使用；同时自动探测隐藏的系统无障碍组件并在无障碍引导页提供“打开安卓系统设置（开启调试）”入口（#5）。

#### 修复
- 修复电视自带清理功能在后台清空应用缓存并删除空的 `cache/push` 子目录后，`File.usableSpace` 返回 `0` 导致推送误报“电视存储空间不足：剩余 0 KB”的问题（#4）。
- 修复在 Android 9–11 电视上开机自启网页服务后打开主界面时，因已运行的 `ServerService` 未在 `onStartCommand` 中再次调用 `startForeground()` 导致 5 秒后触发 `RemoteServiceException` 崩溃的问题（#4）。

### [1.1.4] - 2026-12-20

许可未变化（PolyForm Noncommercial 1.0.0）。

#### 修复
- 彻底修复在微信内置浏览器、国产手机系统浏览器（Android `WebView`）及装有自定义 `.apk` 类型声明应用的 iPhone / iPad 上，推送选文件时 `.apk` 依然置灰无法点选的问题；同时为内置网页静态资源增加 `Cache-Control: no-cache` 防止升级后沿用旧版脚本缓存（#2）。
- 修复在精简了系统无障碍或输入法设置页的定制电视（如部分小米电视）上，从主界面点击“去开启 / 去设置”时因 `ActivityNotFoundException` 崩溃的问题：自动跳转至内置 ADB 一键设置与命令说明的对应引导步骤（#2）。

### [1.1.3] - 2026-12-10

许可未变化（PolyForm Noncommercial 1.0.0）。

#### 新增
- 支持直接选择并推送微信接收时自动改名的 `.apk.1` 安装包，推送时自动还原为 `.apk` 文件名。

#### 修复
- 修复在 iPhone / iPad（Safari 及所有 iOS 浏览器）及部分安卓文件管理器中选择推送文件时，`.apk` 安装包显示为灰色无法点选的问题（#2）。

### [1.1.2] - 2026-12-05

许可未变化（PolyForm Noncommercial 1.0.0）。

#### 修复
- 修复在部分定制电视系统（如小米电视 Android 14）上因系统安装器缺失 `CONFIRM_INSTALL` 入口导致推送或在线升级安装时崩溃退出的问题：自动回退标准 `ACTION_VIEW` 系统安装界面并隔离广播接收异常（#1）。
- 修复进程异常退出导致无障碍服务被系统标记为 `Crashed` 时状态仍误报“已开启”且无法自动恢复的问题：已开启 ADB 调试时自动执行先关再开重新绑定，未开启调试时明确提示在系统设置中重开（#1）。

### [1.1.1] - 2026-12-01

许可未变化（PolyForm Noncommercial 1.0.0）。

#### 修复
- 修复 Android 9–12 设备开启「增强 · ADB 调试」时触控板点击、长按与拖拽无响应的问题，并合并连续双指滚动帧以避免低配设备指令积压延迟。

#### 优化
- 项目主页现于构建时同源托管最新正式签名 APK 与 `dl/latest.json` 直链，无需依赖 `api.github.com` 或跳转 GitHub Releases 附件域名即可直接下载安装包；电视端在线升级同步支持项目主页直链与 GitHub Releases 双源自动回退。

### [1.1.0] - 2026-12-01

许可未变化（PolyForm Noncommercial 1.0.0）。

#### 新增
- 遥控页新增「按键 / 触控」切换与大面积触控板：在电视上显示半透明圆点光标，支持单指滑动移动、轻点确定、双指滚动与长按（开启「增强 · ADB 调试」时支持全场景点击与按住拖拽，其余模式下按无障碍控件节点点击与滚动，方便操控侧载的手机版应用）；电脑端遥控页同步支持鼠标移动、点击拖拽、滚轮与右键返回。
- 触控板内置长按选词菜单、下拉刷新与页面缩放拦截保护；离开触控页或闲置 15 秒无操作自动淡出隐藏电视光标，截屏时自动避让光标。

#### 修复
- 修复设备处于触摸模式（Touch Mode）时，电视上的授权与推送接收确认弹窗首按钮未自动高亮、且遥控器第一下方向键被吞掉的问题。

### [1.0.0] - 2026-11-30

#### 新增
- 首次公开发布：在电视上开一个局域网网页，手机或电脑用浏览器打开后，可以推送安装 APK、远程输入文字（含中文）、遥控电视。
- 电视端和网页支持简体中文、繁体中文、英文、日文、韩文。
- 许可：PolyForm Noncommercial 1.0.0，源码可见，非商业免费，商业使用需另行授权。

---

## English

The format follows [Keep a Changelog](https://keepachangelog.com/), and versions follow [Semantic Versioning](https://semver.org/) (`MAJOR.MINOR.PATCH`).

Every release states whether the license changed. Versions already released under PolyForm Noncommercial 1.0.0 keep their license.

### [Unreleased]

### [1.4.0] - 2027-01-02

License unchanged (PolyForm Noncommercial 1.0.0).

#### Added
- **Send URL to TV & Direct APK Download**: Paste any `http://` or `https://` URL on the Upload tab to open it on the TV; direct package URLs (`.apk`, `.apk.1`, `.apks`, `.xapk`, `.apkm`) prompt for confirmation on the TV, download directly on the TV with ABI validation, and proceed to install.
- **Media playback controls**: Added a compact 5-key media bar (Previous, Rewind, Play/Pause, Fast Forward, Next) on the Remote tab that works in both Standard and Enhanced modes while keeping mobile controls on a single screen.
- **Saved files manager**: Browse, open on TV, or delete ordinary files saved in `Download/BBCast/` right from the Upload tab.
- **App export & TV-to-TV transfer**: Export installed apps from the Apps tab as `.apk` or split `.apks` bundles, or send them directly to another BB Cast TV discovered on the same LAN via NSD.
- **Favorite apps quick-launch & sleep timer**: Star apps on the Apps tab to pin a quick-launch bar on the Remote tab; added a sleep timer button (30 / 60 / 90 / 120 min) to put the TV into standby automatically.
- **ADB app actions & app size**: Displays installed APK sizes in the Apps list, plus Force Stop and Clear Data (with confirmation dialog) when using Enhanced · ADB debugging mode.
- **Fine-grained guest permissions**: QR-paired devices keep full permissions by default, whereas manually TV-approved guests default to remote & typing only (blocking push/install/delete/uninstall) and can be toggled anytime in **Settings › Authorized devices**.
- **PWA Share Target & Local Automation API docs**: Added Web Share Target support in `manifest.json` so links and text can be shared directly from the phone OS; added bilingual [docs/API.md](docs/API.md) with iOS Shortcuts and Home Assistant examples.

#### Security & Engineering
- **Nearly 50% smaller APK (12.2 MB → 6.2 MB)**: Enabled R8 minification and resource shrinking for Release builds with full E2E and JNI PinyinIME verification.
- **LAN security hardening**: QR pairing keys now rotate immediately after each successful scan; added browser `Origin` allowlist checks for WebSocket and state-changing requests; restricted automatic ADB accessibility recovery to foreground sessions to prevent unexpected USB debugging prompts over other apps.
- **Reliability & CI**: Sticky port preference across restarts; resolved all Lint warnings with `warningsAsErrors = true`; added Android TV emulator E2E workflow (`e2e.yml`) and Verified Devices matrix; updated Pages deployment to trigger directly on Release publication.

### [1.3.2] - 2027-01-01

License unchanged (PolyForm Noncommercial 1.0.0).

#### Changed
- Added **On-screen keyboard popup** mode in **Settings › Input method**, defaulting to **Press OK to show** (filters implicit D-pad focus popup requests with an explicit `DPAD_CENTER` fallback that suppresses accidental key input on key-up, while remote phone typing stays available anytime), with an **Auto-show on focus** option retained for legacy apps.

### [1.3.1] - 2027-01-01

License unchanged (PolyForm Noncommercial 1.0.0).

#### Fixed & Changed
- Decoupled the Ktor web engine from the foreground service shell: on vendor TV ROMs (such as Xiaomi HyperOS Android 14) that block `startForeground()` for non-system apps, `BbIme` and `BbAccessibilityService` now recover the LAN web server directly in-process on demand so remote typing works without a foreground service (#8).
- Replaced dead QR codes on the TV keyboard with honest status feedback: when offline or when the web server fails to start, the left panel shows the reason and a D-pad focusable **Retry** button instead of a broken QR code.
- Removed idle `TYPE_ACCESSIBILITY_OVERLAY` window leaks: remote key badges and the trackpad cursor are now removed from `WindowManager` after fade-out so no invisible system windows linger when idle.
- Added automatic fallback port selection: prefers port `6688` and automatically falls back to `8866`, `8888`, or `6666` if occupied, updating the home address, QR codes, mDNS hint, keyboard QR, LAN discovery, and self-check automatically.

### [1.3.0] - 2026-12-31

License unchanged (PolyForm Noncommercial 1.0.0).

#### Added
- Built-in pure-Kotlin mDNS responder (`bbcast.local`) and PWA manifest support: access the TV web UI at `http://bbcast.local:6688` and add it to your phone's Home Screen so it keeps working even if the TV's LAN IP changes; shows a subtle `bbcast.local:6688` hint below the IP on the TV home screen.
- Added a lightweight `Installed <App>` Toast notification on the TV when a pushed app finishes installing (skipped for self-updates).

#### Changed
- Fixed QR pairing session loss and added unique device deduplication: switched QR URLs from `#k=` to `?k=` (survives iOS Safari's HTTP warning interstitial, stripped immediately via `history.replaceState`), added 1-year `bbcast_token` / `bbcast_cid` Cookie + `localStorage` dual persistence, and deduplicated re-pairings by `clientId` or offline `(name, lastIp)` so devices never pile up as duplicates.
- Redesigned **Settings › About**: top header now aligns app/version/inline update status on the left with a single smart update button on the right (check / download / retry; auto-checks on launch with non-intrusive home-screen banner and lightweight Toast when already up to date), and simplified the bottom card to a single project website QR code scannable with any camera or QR scanner.
- Clarified **Self-check** resource metrics: replaced process-only memory with real TV **System memory** (`used / total GB`, while keeping `appPssMB` alongside `ramUsedMB`/`ramMB` in exported diagnostics) and renamed CPU to **App CPU** with device core count.

### [1.2.1] - 2026-12-30

License unchanged (PolyForm Noncommercial 1.0.0).

#### Changed
- Unified TV D-pad focus visuals across all screens: reserved the crisp 2dp white focus ring exclusively for the single focused control (with 14dp rounded corners on the Settings sidebar), replaced competing active blue/gray boxes with a top-right green checkmark badge on the active Remote mode card, a leading green dot on the active Enhanced channel button, and a 3dp green vertical indicator bar for the current Settings page.
- Disabled child/padding clipping across all TV focus containers (Settings, Main, Self-check, Setup Guide, and confirmation modals) so 1.04x focused pills and rounded cards are never sliced flat.
- Upgraded web **Apps** uninstall protection to an explicit confirmation modal showing app name and package name before invoking Android's uninstall dialog on the TV.
- Improved mobile screenshot saving & sharing: removed the `<a>` link wrapper around the enlarged screenshot and switched iOS previews to inline `data:image/jpeg` so long-pressing directly triggers native "Save to Photos" / Share, while using Web Share API files when supported and falling back to file download otherwise.

### [1.2.0] - 2026-12-30

License unchanged (PolyForm Noncommercial 1.0.0).

#### Added
- Added split APK bundle push and install support (`.apks` / `.xapk` / `.apkm`): inspects declared ABI splits locally in the browser before upload, and automatically selects matching native splits by `Build.SUPPORTED_ABIS` priority into a single `PackageInstaller` session on the TV.
- Added ordinary file pushing (`.m3u`, `.json`, `.srt`, images, etc.) on the unified Upload tab: after TV confirmation, files stream to `Download/BBCast/` via `MediaStore.Downloads` with zero storage permissions on Android 10+ (or the app's external `Download/BBCast/` on Android 9) and display the exact saved path.
- Added a web **Apps** tab listing launchable TV and sideloaded phone apps with search, User/All filtering, real icons, one-tap launch, two-tap protected Android uninstall confirmation, and automatic flicker-free refresh via `appsGen`.
- Added pinned favorites on the web **Input** tab (unaffected by clearing recent items; unpinning returns the item to recent history to prevent accidental loss).
- Added official web `icon` / `apple-touch-icon` assets and `<meta name="darkreader-lock">` + root dark `color-scheme` declarations to prevent Safari dark-mode extensions (such as Dark Night / Dark Reader) from overriding native dark UI backgrounds and status dots.

#### Changed
- Collapsed the mobile Remote tab screenshot preview into a compact top toggle bar by default so the D-pad, navigation keys, and volume controls all fit on a single screen (tap to expand, preference persisted; desktop layout unchanged).
- Added background activity launch (BAL) guards when opening/uninstalling apps while Accessibility is off and BB Cast is in the background, set the app search input to `16px` to prevent iOS Safari focus zoom, preserved aspect ratio when rendering non-square app icons, and added single-line ellipsis for long saved-file paths on desktop.

### [1.1.6] - 2026-12-27

License unchanged (PolyForm Noncommercial 1.0.0).

#### Added
- Added supported app bitness and ABI details (distinguishing 32-bit-only `armeabi-v7a`, 64/32-bit dual-compatible, and 64-bit-only `arm64-v8a` systems) to the TV's Self-check and Settings › About screens.
- Added an upfront architecture banner on the web Upload tab and instant local APK ABI inspection via the ZIP Central Directory: incompatible APKs (such as a 64-bit-only app selected for a 32-bit TV) are blocked immediately in the browser before popping up a TV prompt or uploading any data, backed by a matching server-side ABI check on the TV.

### [1.1.5] - 2026-12-22

License unchanged (PolyForm Noncommercial 1.0.0).

#### Added
- When the Accessibility service is unavailable (such as inside the Android compatibility container on certain China-region Samsung Tizen TVs), APK receive prompts and manual device authorization dialogs now fall back to displaying inside BB Cast's foreground screen when BB Cast is open on the TV; BB Cast also probes hidden exported system Accessibility activities and provides a shortcut to open Android system settings to enable debugging (#5).

#### Fixed
- Fixed a false "Not enough storage on TV: 0 KB free" error caused by `File.usableSpace` returning `0` after a TV's built-in cache cleaner deleted the empty `cache/push` subdirectory in the background (#4).
- Fixed a `RemoteServiceException` crash on Android 9–11 TVs 5 seconds after opening the home screen when `ServerService` was already running from boot, by calling `startForeground()` in `onStartCommand` as well (#4).

### [1.1.4] - 2026-12-20

License unchanged (PolyForm Noncommercial 1.0.0).

#### Fixed
- Completely fixed `.apk` files remaining greyed out in the file picker under WeChat's built-in browser, OEM Android `WebView` browsers, and iPhones / iPads where third-party apps register custom `.apk` UTIs, by removing `accept` filtering on mobile/touch devices and serving built-in web assets with `Cache-Control: no-cache` (#2).
- Fixed an `ActivityNotFoundException` crash when clicking "Turn on / Go to settings" from the home screen on custom TV ROMs (such as certain Xiaomi TVs) that strip system Accessibility or Input Method settings pages, falling back to the corresponding built-in setup guide step with one-click ADB setup (#2).

### [1.1.3] - 2026-12-10

License unchanged (PolyForm Noncommercial 1.0.0).

#### Added
- Direct selection and push support for `.apk.1` package files automatically renamed by WeChat, restoring their `.apk` filename on push.

#### Fixed
- Fixed `.apk` files appearing greyed out and unselectable in the system file picker on iPhone / iPad (Safari and all iOS browsers) and certain Android file managers (#2).

### [1.1.2] - 2026-12-05

License unchanged (PolyForm Noncommercial 1.0.0).

#### Fixed
- Fixed a crash during APK push and online update installs on OEM TV ROMs (such as Xiaomi TV Android 14) whose `PackageInstaller` lacks a `CONFIRM_INSTALL` activity handler, automatically falling back to the standard `ACTION_VIEW` package installer and isolating receiver exceptions (#1).
- Fixed accessibility status falsely reporting "On" and failing to recover when Android isolates the service in `Crashed services` after an unexpected process exit: BB Cast now automatically toggles the service off and back on via local ADB when debugging is enabled, or clearly prompts to toggle it in Accessibility settings (#1).

### [1.1.1] - 2026-12-01

License unchanged (PolyForm Noncommercial 1.0.0).

#### Fixed
- Fixed trackpad taps, long-presses, and press-and-drag having no effect on Android 9–12 devices under "Enhanced · ADB debugging", and coalesced rapid two-finger scroll frames to prevent command queueing on slower devices.

#### Changed
- The project website now hosts the latest signed APK and `dl/latest.json` directly on the same origin during Pages builds so downloads no longer depend on `api.github.com` or GitHub Releases asset redirects; TV online updates now try the project website first and fall back to GitHub Releases automatically.

### [1.1.0] - 2026-12-01

License unchanged (PolyForm Noncommercial 1.0.0).

#### Added
- **Trackpad mode** on the Remote page: switch between Buttons and a full-width Trackpad controlling a translucent dot cursor on the TV — slide to move, tap to click, two-finger scroll, and press-and-hold (supports full-screen touch and press-and-drag under "Enhanced · ADB debugging", and accessibility node clicks/scrolls in other modes for sideloaded phone apps). Desktop browsers also support mouse pointer movement, click-and-drag, scroll wheel, and right-click Back.
- Built-in mobile browser guards against long-press copy/paste callouts, pull-to-refresh, and pinch zoom; the cursor fades out automatically after 15 seconds of inactivity or when leaving the trackpad, and hides during screenshots.

#### Fixed
- Fixed TV authorization and APK receive confirmation dialogs not highlighting the primary button and consuming the first D-pad press when the system is in Touch Mode.

### [1.0.0] - 2026-11-30

#### Added
- First public release: BB Cast serves a web page on your TV's local network. Open it in a browser on your phone or computer to push and install APKs, type text (including Chinese) and control the TV.
- The TV app and the web page are available in Simplified Chinese, Traditional Chinese, English, Japanese and Korean.
- License: PolyForm Noncommercial 1.0.0. Source-available; free for noncommercial use; commercial use needs a separate license.

[Unreleased]: https://github.com/imbbbbb/bb-cast/compare/v1.1.6...HEAD
[1.1.6]: https://github.com/imbbbbb/bb-cast/compare/v1.1.5...v1.1.6
[1.1.5]: https://github.com/imbbbbb/bb-cast/compare/v1.1.4...v1.1.5
[1.1.4]: https://github.com/imbbbbb/bb-cast/compare/v1.1.3...v1.1.4
[1.1.3]: https://github.com/imbbbbb/bb-cast/compare/v1.1.2...v1.1.3
[1.1.2]: https://github.com/imbbbbb/bb-cast/compare/v1.1.1...v1.1.2
[1.1.1]: https://github.com/imbbbbb/bb-cast/compare/v1.1.0...v1.1.1
[1.1.0]: https://github.com/imbbbbb/bb-cast/compare/v1.0.0...v1.1.0
[1.0.0]: https://github.com/imbbbbb/bb-cast/releases/tag/v1.0.0
