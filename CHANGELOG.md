# Changelog

[中文](#中文) · [English](#english)

## 中文

格式遵循 [Keep a Changelog](https://keepachangelog.com/)，版本遵循 [Semantic Versioning](https://semver.org/)（`主版本.次版本.修订号`）。

每次发布会说明许可是否变化。已按 PolyForm Noncommercial 1.0.0 发布出去的版本，许可不追溯改变。

### [Unreleased]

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
