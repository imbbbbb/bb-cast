# BB Cast

[![License: PolyForm Noncommercial 1.0.0](https://img.shields.io/badge/License-PolyForm%20Noncommercial%201.0.0-blue.svg)](https://polyformproject.org/licenses/noncommercial/1.0.0)
[![Status: Actively Developed](https://img.shields.io/badge/status-actively--developed-brightgreen.svg)](#维护状态)

**源码可见，非商业免费，商业使用需另行授权。** 见下方“[许可](#许可)”。

[English](README.md) · 简体中文 · [本地自动化 API](docs/API.md) · [项目主页](https://imbbbbb.github.io/bb-cast/) · [下载安装包](https://github.com/imbbbbb/bb-cast/releases)

装在 Android TV / 电视盒子上的应用。它在局域网里提供一个网页（端口 `6688`，并支持通过 mDNS 访问 `bbcast.local:6688`），手机或电脑用浏览器打开后，可以给电视推送安装 APK、远程输入文字、遥控电视。推送、输入、遥控都只走局域网；唯一访问外网的是启动时的“检查新版本”（不发送任何设备信息，见“[在线升级](#在线升级)”）。

当前版本 `1.4.0`，支持安卓 9 及以上（`armeabi-v7a`、`arm64-v8a`）。主要在索尼电视（安卓 12）上测试。变更历史见 [CHANGELOG.md](CHANGELOG.md)。

## 功能

- **推送安装与传文件**：手机选文件（支持微信自动改名的 `.apk.1` 等后缀直接选），或把安装包/文件拖到电脑网页上，可以一次多个。单 APK 与分包（`.apks` / `.xapk` / `.apkm`）会自动按电视架构（32 位 `armeabi-v7a` / 64 位 `arm64-v8a`）前置校验并在电视端筛选匹配子包安装；普通文件（`.m3u`、`.json`、`.srt`、图片等）经电视确认后直接保存到 `Download/BBCast/`（Android 10+）或应用外部 `Download/BBCast/` 目录（Android 9）。网页和电视上都有推送记录，显示进度、结果、保存路径与失败原因，装好的应用可直接点“打开”。
- **远程输入**：在电视上点开输入框，会弹出 BB Cast 键盘。手机网页自动切到“输入”，手机上打的字（包括中文）实时出现在电视输入框里，支持将常用文本星标固定到“常用”。电视键盘也能用遥控器打字（触屏设备上可直接点击），支持拼音、英文、符号，还能用地球键切回系统键盘。
- **遥控**：方向键、OK、返回、主页、菜单、音量、静音、电视设置、待机，方向键和音量可以按住连发；手机端截屏预览默认收起为顶部轻量条，让方向盘、功能键与音量一屏全部点得到（点一下展开并记忆状态）；遥控页可切到“触控”面板操控电视上的半透明圆点光标（单指滑动移动、轻点确定、双指滚动、长按；开启 ADB 调试时支持全场景点击与按住拖拽，其余模式下走无障碍节点点击，方便操控侧载的手机应用）。电脑上可以用键盘或鼠标遥控。
- **已装应用**：网页端新增“应用”标签页，可列出电视上所有可启动应用（含无 TV Banner 的侧载手机 App），支持搜索、“用户 / 全部”筛选、真实图标、一键打开，以及弹窗二次确认防误触调起 Android 原生卸载确认。
- **多台电视**：局域网里有多台装了 BB Cast 的电视时，网页上可以切换。
- **设备授权与快捷访问**：扫电视上的二维码直接可用（采用 `?k=` 参数与 1 年期 Cookie + `localStorage` 双重持久化，扫码成功后自动轮换新配对码使旧截屏失效，并按设备唯一标识与离线同设备自动去重，避免重复确认或列表堆积）；手动输入地址的新设备，要在电视上点“允许”，允许过的设备可在电视设置里移除。同时内置局域网 mDNS 服务，支持访问 `http://bbcast.local:6688` 并将网页添加到手机主屏幕（PWA），电视更换局域网 IP 也能直接打开。局域网通信采用明文 HTTP，仅建议在受信任的家庭局域网中使用。

## 已验证机型参考

| 设备 / 环境 | 系统版本 | 推送安装 | 远程输入 | 遥控与截屏 | 备注 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| Sony BRAVIA 4K（如 XR-75X90J） | Android 12 (`armeabi-v7a`) | ✓ | ✓ | ✓（含 IP 控制） | 主力实测机型 |
| 小米电视 S65 Mini LED（`MiTV-MFTR0`） | HyperOS Android 14 (`armeabi-v7a`) | ✓（自动回退 `ACTION_VIEW`） | ✓（1.3.1+ 输入法进程内恢复） | ✓（ADB 增强） | 切回桌面后的强杀恢复待真机持续验证 |
| Android TV 13 模拟器（`tv33`） | Android 13 (`arm64-v8a`) | ✓（含分包与普通文件） | ✓ | ✓ | 每次发版全量自动化回归 |
- **自检与诊断**：电视上的自检页展示本机型号、安卓版本、支持的应用架构（32 位 / 64 位）、真实系统内存（已用 / 总量 GB）与本应用 CPU（含核数），并列出每项功能能不能用、为什么不能用，有问题的项可以直接跳到对应的设置。网页上可以导出诊断文件：电视品牌型号、系统版本、输入法和无障碍等设置的状态、自检结果、日志。导出时已去掉隐私（电视名、Wi-Fi 名、设备名换成 `<名称>`，IP 只留前两段，不含令牌、密钥和密码框内容），可以直接附在 GitHub issue 里。
- **关于**：电视设置最后一项“关于”在顶部展示版本号与内联更新状态、本机机型与支持的应用位数/架构，右侧提供单个智能更新按钮；下方保留项目官网二维码（在电视上本地生成，扫一扫或系统相机均可直开）。网页底部也有 GitHub 与联系作者链接。
- **多语言**：简体中文、繁体中文、英文、日文、韩文。电视端跟随电视的系统语言，网页跟随浏览器语言，两边互不影响；其他语言显示英文。电视键盘只有拼音和英文：简体中文界面默认拼音，其他语言默认英文（“中”键照常可用，打出的是简体）；繁体、日文、韩文请用手机远程输入，手机输入法能打的字都能上屏。

## 安装

1. 从[项目主页](https://imbbbbb.github.io/bb-cast/)（本站同源直链）或 [GitHub Releases](https://github.com/imbbbbb/bb-cast/releases) 下载最新 APK，拷到 U 盘，在电视上用文件管理器打开安装（第一次安装需要在电视上允许“安装未知应用”）。
2. 以后升级：打开 BB Cast 时如果有新版本，主界面顶部会提示“有新版本 x.y.z · 更新”，按“更新”即可（见下面“在线升级”）；也可以在网页“上传”里把新版 APK 推上去。升级后服务会自动恢复，网页自动重连，原有设置和记录都保留。

### 在线升级

- 每次打开 BB Cast 时检查一次：优先读取项目主页同源的 `dl/latest.json`，失败自动回退 GitHub Releases 上的 `latest.json`（只是一个普通的 GET 请求，不发送任何设备信息），有新版本就在主界面顶部提醒。不在后台定时检查。
- 按“更新”后下载安装包，核对大小、SHA-256、包名和版本号，都对得上才交给系统安装，系统会弹安装确认。不是同一把密钥签名的安装包，系统会拒绝安装。
- 设置 › 关于：在版本号旁内联查看当前更新状态，右侧单个智能按钮统一完成检查、下载更新与重试。
- 检查失败（没网、打不开 GitHub）时不打扰你，只记在诊断日志里；手动检查时会显示原因。

升级必须用同一把密钥签名的安装包，否则系统会提示签名冲突，只能卸载重装（数据会丢）。

### 安装或升级被 Google Play 保护机制拦截

带 Google 服务的电视和盒子（Google TV、Chromecast、Nvidia Shield 等）上，Google Play 保护机制目前把 BB Cast 判定为有害应用，安装或升级时会提示“已拦截有害应用（Harmful app blocked）：这个应用可以在未经你允许的情况下安装可能有害的应用”。原因推测是 BB Cast 能安装你推送过来的任意 APK、能用无障碍服务和本机 ADB 操作电视；它装任何东西都要你在电视上确认，源码都在本仓库里，可以自己查看。

如果你信任 BB Cast，可以关掉扫描后再安装：

- **Android TV，安卓 11 及以上**：打开 Google Play 商店 › 菜单 › Play Protect › 设置，关掉“使用 Play 保护机制扫描应用”（Scan apps with Play Protect）。
- **Android TV，安卓 10 及以下**：设置 › 应用 › 安全与限制，关掉“验证应用”（Verify apps）。
- **Google TV**：设置 › 隐私 › 安全，关掉“使用 Play 保护机制扫描应用”。这条路径来自第三方教程，Google 官方帮助只写了上面两种，不同设备可能不同。
- 有的设备在拦截提示里有“详细信息 › 仍要安装”，可以直接用；只有“知道了”时说明被完全拦截，必须先关掉扫描。

**请注意**：按 Google 的说明，被判为有害的应用，Play 保护机制可能会停用它甚至自动删除。所以装好后如果重新打开扫描，BB Cast 可能被停用。关掉扫描会降低这台电视对所有应用的保护，请自己权衡。来源：[Android TV 帮助：Google Play 保护机制](https://support.google.com/androidtv/answer/12188351)。没有 Google 服务的电视（例如很多国行电视）不受影响。

## 首次设置

第一次打开 BB Cast 会进入引导，五步：

1. **设为默认输入法**：远程输入、电视键盘、标准模式下的方向键都要用到。设好后，系统键盘的语音输入要按 BB Cast 键盘上的地球键切过去。
2. **开启无障碍服务**：推送时在电视上弹出确认、遥控的返回和主页、截屏都要用到。
3. **允许安装应用**：推送过来的 APK 要靠它安装。
4. **允许读取 Wi-Fi 名称**：只用来在主界面显示 Wi-Fi 名称（安卓规定读取 Wi-Fi 名称要定位权限，BB Cast 不使用位置），不允许也不影响其他功能。
5. **选择遥控方式**：见下一节。

每一步都有“去设置”的按钮，设好后自动打勾。没设好也能继续，主界面会标出受影响的功能。有的电视里，第三方键盘和无障碍的开关用遥控器拨不动：打开 USB 调试后，这两步会多一个“用 ADB 一键设置”。电视上找不到某个设置页时，页面上会给出在电脑上执行的 ADB 命令。

引导只自动出现一次，以后可以在“设置 → 重新引导”里再走一遍。

**注意**：不要在系统设置里“强行停止” BB Cast，也不要把它加进清理工具的名单。强行停止后，系统会关掉它的无障碍服务（有的电视还会换掉默认输入法）。如果打开了 USB 调试、并授权过 BB Cast，重新打开 BB Cast 时它会自动恢复无障碍；否则主界面会提示你去开启。

## 遥控方式

在引导最后一步或“设置 → 遥控方式”里选择，随时可以换。

| 方式 | 需要做什么 | 能用的场景 |
|---|---|---|
| **标准** | 完成基础设置即可用（默认输入法与无障碍） | 桌面、常规应用与系统设置都能用；少数弹窗和播放器里方向键可能没反应，这时网页会即时提示 |
| **增强 · IP 控制**（只限索尼） | 打开电视的 IP 控制并设一个密钥 | 可操控更多播放器和系统界面 |
| **增强 · ADB 调试** | 打开电视的 USB 调试 | 可操控更多播放器和系统界面 |

返回、主页、音量在两种方式下都能用。增强模式连不上时，电视和网页都会显示原因，提供“重试”和“用标准模式”；BB Cast 不会自己悄悄切回标准模式。

### 打开索尼 IP 控制

1. 电视设置 › 网络和互联网 › 远程设备设置 › 打开“远程控制”。
2. 电视设置 › 网络和互联网 › 家庭网络设置 › IP 控制：认证选“普通和预共享密钥”，再设一个预共享密钥（自己定一串字符）。
3. BB Cast 设置 › IP 控制：填入和第 2 步相同的密钥，按“保存并连接”。

“远程启动”不需要打开，BB Cast 用不到它，保持关闭可以省待机电。密钥只保存在电视上的 BB Cast 里，不会出现在网页和诊断文件里。

### 打开 ADB 调试

1. 电视设置 › 关于：连按“版本号”7 次，打开开发者选项。
2. 开发者选项里打开“USB 调试”。
3. BB Cast 设置 › 遥控方式 › 增强 › ADB 调试。电视上会问“允许 USB 调试吗？”，勾选“始终允许”再点“允许”。以后重启电视也不用再确认。

BB Cast 在电视内部连接本机的调试端口 5555，只执行固定的几条命令：发送遥控按键与触控坐标、启用自己的输入法、重新开启自己的无障碍服务。手机、平板这类设备默认不开 5555 端口，需要先在电脑上执行一次 `adb tcpip 5555`。

## 手机打不开网页怎么办

电视主界面二维码旁边的“打不开”里有同样的说明：

- 手机和电视要连同一个路由器的 Wi-Fi，不要用访客网络；
- 在路由器设置里关闭“AP 隔离”（有的路由器叫“客户端隔离”）；
- 在手机上关闭 VPN 和代理；
- 核对浏览器里的地址和电视上显示的 `http://电视IP:6688` 一致。

## 已知限制

- **自绘键盘的应用**：有些视频应用用自己画的键盘，不调用系统输入法，远程输入对它们无效：在这类应用里，手机网页一直显示“电视上还没有打开输入框”，请用电视遥控器输入。
- **标准模式的覆盖范围**：标准模式靠输入法和无障碍发按键，个别弹窗、浮层和播放器里方向键可能无效；触控板在未开启 ADB 调试时按无障碍控件节点点击与滚动，不支持按住拖拽和自绘画布点击（网页会即时提示）；需要全场景遥控与触控拖拽时用“增强 · ADB 调试”。
- **截屏**：需要安卓 11 及以上，并开启无障碍服务。播放有版权保护的视频时，截出来是黑屏。两次截屏至少相隔约 1 秒。
- **播放 / 暂停**：视频应用普遍不认媒体播放键，用 OK 键播放和暂停（和索尼的实体遥控器一样）。
- **语音输入**：BB Cast 设为默认输入法后，系统键盘的语音输入要先按地球键切回系统键盘。
- **网络唤醒**：电视待机或关机后，网页无法把它唤醒，要用电视遥控器开机。
- **只支持无线调试配对的设备**：ADB 调试方式不支持安卓 11 起的“无线调试”配对码，这类设备请用 IP 控制（索尼）或标准模式。
- **强行停止**：见“首次设置”里的注意事项。
- **只支持 IPv4 局域网**。
- **Google Play 保护机制拦截**：带 Google 服务的设备上，BB Cast 目前会被判为有害应用而拦截安装，见“安装”一节的说明。
- **32 位系统的电视与盒子**：部分 2 GB 及以下内存的设备（如 Nvidia Shield TV 2019 标准圆筒版、部分电视棒与电视）运行 32 位安卓系统（`armeabi-v7a`），可正常安装和使用 BB Cast，但系统无法安装仅打包了 64 位（`arm64-v8a`）的第三方应用（上传页会提前提示电视架构，并在选文件时直接拦截纯 64 位安装包）。
- **不支持无障碍与 ADB 调试的容器系统**：部分搭载安卓兼容容器的非原生安卓电视（如部分国行三星新款 Tizen 电视内置的容器）未开放无障碍服务与 ADB 调试；在这类设备上，保持电视停在 BB Cast 界面仍可正常弹窗确认推送安装 APK 和授权新设备，远程输入文字也照常可用，但后台接收弹窗、遥控返回/主页键、触控板与截屏不可用。
- **电视键盘没有日文、韩文、注音输入**：见“功能”里的多语言一条。
- **局域网内 http 不加密**：手机与电视之间的局域网通信未加密，请在自己家的网络里使用。

## 开发

### 结构

源码在 `app/src/main/java/com/bbcast/tv/`，电视内置网页在 `app/src/main/assets/web/`，项目主页在 `site/`。

**多语言**（`Lang.kt`、`web/i18n.js`）：
- 电视端文字都在 `res/values*/strings.xml`：`values`（英文，默认）、`values-b+zh+Hans`、`values-b+zh+Hant`（台湾、香港、澳门都用它）、`values-ja`、`values-ko`。
- 网页文字在 `web/i18n-<语言>.js`，`i18n.js` 按浏览器语言挑一份，规则和 `Lang.of` 一致。
- 电视推给网页、接口返回给网页的文字按网页的语言生成：要显示的话存成 `Msg`（文案编号 + 参数），广播状态时按每个网页的语言（实时连接带 `lang`，接口带 `X-BB-Lang` 头）各生成一次。
- 日志和诊断里的文字固定用简体中文（`Lang.log`）：读的是开发者，不随电视语言变。
- 推送记录的备注在 `pushes.json` 里存文案的资源名和参数。
- 网页按 `id` 找功能状态（`push`、`input`、`remote`、`shot`），不按名字。

| 模块 | 文件 | 说明 |
|---|---|---|
| 前台服务 | `ServerService.kt`、`BootReceiver.kt` | Ktor（CIO）网页服务和全部接口。开机、升级后自动启动。启动前先试绑 6688，被占用时主界面整屏报错。启动或轮询发现无障碍被关掉 / 进入系统 `Crashed services` 隔离态且本机 ADB 可用时自动恢复（只在开启过一次之后，`accessibilityEver`），否则第一次打开就会弹调试授权框 |
| 设备授权 | `Auth.kt`、`web/auth.js` | 二维码网址带配对码（`#k=…`），扫码用 `POST /api/pair` 换令牌；手动地址走 `POST /api/pair/request`，电视弹窗允许，60 秒无人操作算拒绝，被拒的 IP 60 秒内不再弹。授权数据在 `files/devices.json` |
| 实时连接 | `Clients.kt`、`TvState.kt`、`web/link.js` | `ws://电视IP:6688/ws?t=令牌`。连上立即收到 `{"type":"state", …}`，状态变化时电视主动推送（每 2 秒检查一次），同时接收网页触控板位移与点击帧。每 4 秒 ping，5 秒没回应就注销，锁屏或断网的手机最多 9 秒从“已连接”里去掉。网页断线后自动重连 |
| 推送 | `Pushes.kt` | `POST /api/push` 整批请电视确认 → `POST /api/push/{id}` 流式接收（30 秒收不到数据算中断）：单 APK 与分包（`.apks`/`.xapk`/`.apkm`）自动按架构筛选并走 `PackageInstaller` 会话（定制 ROM 缺失 `CONFIRM_INSTALL` 时单 APK 自动通过 `ApkProvider` + `InstallBridgeActivity` 回退 `ACTION_VIEW`）；普通文件写入 `Download/BBCast/`（Android 10+ 走 `MediaStore.Downloads` 零权限）。同一时间只提交一个安装。记录在 `files/pushes.json`，最多 50 条 |
| 已装应用 | `Apps.kt` | 列出电视与侧载可启动应用、等比渲染图标、打开应用与调起系统卸载确认（含后台启动防护与 `appsGen` 变更计数） |
| 电视键盘 | `BbIme.kt`、`Keyboard.kt` | 浮在应用下方，左边二维码（`#p=input`）。方向键和 OK 在 `onKeyDown/onKeyUp` 里转给 `Keyboard` 移动选中项；触屏设备可直接点击按键和候选词、长按退格清空。输入框状态随 `TvState.input` 推给网页，密码框不读内容 |
| 拼音 | `Pinyin.kt`、`cpp/bb_pinyin.cpp`、`cpp/pinyin/` | AOSP PinyinIME 引擎。候选栏一页放多少按实际宽度量，长拼音可分几次选。引擎只在输入法主线程上用 |
| 遥控与触控板 | `Remote.kt`、`Keys.kt`、`Mouse.kt`、`Ircc.kt`、`RemotePane.kt` | 按键只接受 `Key` 枚举里的白名单值，非法值返回 500 并记日志；触控板统一渲染半透明圆点光标，ADB 调试已连接时走本机 ADB 全场景坐标点击/滚动/拖拽，其余方式走无障碍节点坐标命中，闲置 15 秒或离开面板自动淡出光标 |
| 无障碍服务 | `BbAccessibilityService.kt` | 全局动作、焦点导航、半透明圆点光标与坐标节点点击/滚动、截屏（隐藏浮标与光标，相隔至少 1.1 秒排队，后台压缩并回收缓冲）、接收确认和授权弹窗（兼容触摸模式首按钮默认高亮）、顶部按键浮标（2 秒淡出） |
| 多台电视 | `Peers.kt` | NSD 注册 `_bbcast._tcp`，发现的服务排队逐个解析（安卓 12 以下并发解析会报错），只收 IPv4。电视名或 IP 变了就重新注册 |
| 电视界面 | `MainActivity`、`GuideActivity` + `Setup.kt`、`SettingsActivity`、`CheckActivity` + `Checks.kt`、`Ui.kt` | 按 960×540 dp 设计，屏幕小于 960×540 dp 时（如 5 寸触屏设备）整页等比缩小（`Ui.fit`），无障碍弹窗与浮标同样适用。找第一个可选控件用 `addFocusables(..., FOCUSABLES_ALL)`，触摸模式下 `getFocusables` 会返回空 |
| 诊断 | `Diag.kt`、`Checks.kt`、`Privacy.kt` | 最近 200 条运行日志、200 条按键记录、上次崩溃堆栈（`files/crash.txt`）。`GET /api/state` 给自动化测试脚本用，原样；`GET /api/diag` 导出给用户附在 issue 里：包含 `device`、`system`、`app`，文字用简体中文，并在 JSON 序列化前经 `Privacy.scrubDiagnostics` 去掉运行期出现过的电视名、Wi-Fi 名、设备名和 IP 后两段（单元测试 `PrivacyTest`）。日志只记路径不记参数 |
| 在线升级 | `Update.kt`、`Pushes.installLocal` | 主界面启动时（每个进程一次，开关开着才查）读 `BuildConfig.UPDATE_URL`；状态 `Update.State` 显示在主界面提示条和“关于”页。下载到 `cache/update.apk`，核对大小、SHA-256、包名、版本号，通过后作为一条推送记录（来源“在线升级”）走推送的安装流程。解析和校验有单元测试 `UpdateTest` |
| 网页 | `web/index.html`、`web/app.js` | 宽度 ≥ 900 px 且用鼠标时是电脑版，否则是手机版，实时切换。`#p=upload|input|remote|apps` 指定起始页。外部来的字符串（电视名、文件名）只用 `textContent` 写入 |

遥控通道：

| 通道 | 实现 | 用在 |
|---|---|---|
| A 无障碍全局动作 | `BbAccessibilityService.globalAction` | 返回、主页、待机；安卓 13+ 标准模式没有输入连接时的方向键 |
| A2 无障碍焦点导航 | `BbAccessibilityService.focusNavigate` | 安卓 13 以下标准模式没有输入连接时的方向键、OK |
| A3 无障碍节点触控 | `BbAccessibilityService.clickAt` / `scrollAt` | 标准模式与索尼 IP 控制模式下的触控板光标、轻点、长按、双指滚动 |
| B 输入法按键 | `BbIme.sendKey` | 标准模式的方向键、OK、菜单；输入面板的退格、回车 |
| C 本机 ADB | `Keys.kt` 里的 `Adb`（dadb 连 `127.0.0.1:5555`） | 增强 · ADB 调试（含全场景触控点击、滚动与按住拖拽）；一键启用输入法；恢复无障碍。首次连接最多等 30 秒，等用户点允许 |
| D 索尼 IP 控制 | `Ircc.kt`（`http://127.0.0.1`，按键码从电视的 `getRemoteControllerInfo` 读） | 增强 · IP 控制 |
| 系统接口 | `Keys.system` | 音量、静音、打开电视设置 |

### 构建

需要 JDK 21、Android SDK（platform 36）。NDK 28.2.13676358 和 CMake（3.22.1，Android Gradle 插件的默认版本）缺的话 Gradle 会自动安装：

```sh
./gradlew assembleDebug      # 没有签名密钥时用这个，产物 app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease    # 配好签名密钥（见“签名密钥”）后，产物 app/build/outputs/apk/release/app-release.apk
```

Debug 包用调试密钥签名，和正式包不能互相覆盖安装。每次推送到 GitHub，Actions 会自动构建 Debug 包、跑 lint 和单元测试（`.github/workflows/build.yml`）。

JDK 用 `JAVA_HOME` 指定，Android SDK 用 `ANDROID_HOME`（或 `local.properties` 里的 `sdk.dir`）指定。

启动图标是自适应图标（`mipmap-anydpi/ic_launcher.xml`，背景纯红 `#FE0031`，前景 `mipmap-xxxhdpi/ic_launcher_foreground.png`）；电视横幅是 `drawable-hdpi/banner.png`（480×270）。源图在 `docs/design/`。

### 测试

模拟器：电视用安卓 13 及以上的 Android TV 镜像；安卓 9 和触屏的问题用安卓 9 手机镜像复现（改成 720×1280、320 dpi、横屏）。两台不要同时开，否则 adb 命令会发错设备。

准备（一次）：在 `tools/` 下执行 `npm install` 和 `npx playwright install chromium webkit`；环境变量 `ANDROID_HOME` 指向 SDK（生成测试 APK 要用 build-tools 36.0.0）。

只开一台电视模拟器、装好要测的 BB Cast、打开 USB 调试，然后：

```sh
tools/run-all.sh app/build/outputs/apk/release/app-release.apk
```

它会生成推送用的小 APK（`/tmp/bb-apks`）和冒充第二台电视的 APK（`/tmp/bb-fake`）、启用 BB Cast 输入法，再按下表顺序跑七套（`guide-test` 会清空数据，所以放最前面），最后列出失败的套件。单独跑某一套前先执行 `adb forward tcp:16688 tcp:6688`，电视停在 BB Cast 主界面。

| 脚本 | 测什么 |
|---|---|
| `node tools/guide-test.mjs` | 清空数据、撤掉权限模拟刚装好，用遥控器走完五步引导，结束时把权限恢复 |
| `node tools/web-test.mjs` | 手机版、电脑版网页的主要流程和授权等待页，截图在 `/tmp/bb-web/` |
| `node tools/push-test.mjs <BB Cast 的 APK>` | 推送全流程：确认、拒绝、批量、失败原因、打开、卸载、200 MB 限速上传和内存、取消、重启后记录、无障碍关闭、自我升级 |
| `node tools/ime-test.mjs` | 电视键盘、拼音、远程输入（用“设置 → 设备名称 → 输入自定义名称”的输入框） |
| `node tools/remote-test.mjs` | 标准模式按键和耗时、没生效的提示、电源待机、增强模式（ADB）的授权、提示、重试、按键耗时 |
| `node tools/peers-test.mjs` | 多台电视的发现、消失、跳转、改名后重新广播、同时截屏 |
| `node tools/auth-test.mjs` | 设备授权、令牌校验、Host 校验、诊断里没有令牌，会清空数据 |
| `node tools/soak-test.mjs [轮数] [间隔分钟]` | 稳定性（不在 `run-all.sh` 里）：默认 24 轮、每小时一轮，每轮推送、输入、遥控各一次，检查服务进程没被杀 |
| `node tools/update-test.mjs <旧版> <新版> <另一把密钥签的新版>` | 在线升级（不在 `run-all.sh` 里）：脚本自己在 8765 端口起服务器冒充 GitHub Releases，按用例换 `latest.json`，测提醒、四种校验失败、签名不对、服务器出错、关掉自动检查后不联网、成功升级 |

各语言截图核对：`tools/lang-shots.sh [语言…]` 截电视端九个界面到 `/tmp/bb-lang/<语言>/`；`node tools/lang-web.mjs [语言…]` 截网页手机版和电脑版三页到 `/tmp/bb-lang/web/`，并检查手机版没有横向滚动条。

`web`、`push`、`ime`、`remote` 加 `BROWSER=webkit` 用 Safari 内核跑；`push-test` 的限速上传用的是 Chrome 专有接口，WebKit 下跑到这一步会中断。另有 `ws-test.mjs <令牌>`、`link-test.mjs <令牌>`（实时连接、假死客户端）、`authjs-test.mjs <二维码网址>`（网页端授权），`QrDecode.java` 用来从截图解二维码。

### 发版

```sh
tools/release.sh <更新说明.json>   # {"en": "...", "zh-CN": "...", "zh-TW": "...", "ja": "...", "ko": "..."}
```

按 `app/build.gradle.kts` 里的版本号构建签名的 Release 包，算 SHA-256，在 `build/release/<版本>/` 生成安装包和 `latest.json`；打印版本号和更新说明，输入 `yes` 才打 tag、用 `gh release create` 上传到 `imbbbbb/bb-cast` 的 Releases（`BB_RELEASE_REPO` 可改）。签名密钥不离开本机。

电视读取的地址是 `BuildConfig.UPDATE_URL`（支持逗号分隔的按序回退列表），默认依次尝试 `https://imbbbbb.github.io/bb-cast/dl/latest.json` 与 `https://github.com/imbbbbb/bb-cast/releases/latest/download/latest.json`；构建时用 `-Pbbcast.updateUrl=…` 可以改成测试服务器。

### 签名密钥

侧载升级必须一直使用同一把密钥签名，密钥丢失就只能卸载重装，数据全部丢失。

- 密钥放在仓库目录之外，不进 Git。准备一个 `keystore.properties`（`storeFile`、`password` 两项，别名固定为 `bbcast`），在 `~/.gradle/gradle.properties` 里用 Gradle 属性 `bbcast.keystore` 指向它；没有这个属性时 Release 包不签名。
- 请把密钥备份到至少两个地方。核对备份：`keytool -list -v -keystore <备份的 jks> -alias bbcast`，“SHA256”一行应和安装包证书一致；官方发布的 BB Cast 证书 SHA-256 以 `0B:76:3D:FB:45:00:BE:1D` 开头，导出诊断里的 `signature` 也是这一串。

### 第三方代码

- `app/src/main/cpp/pinyin/`、`app/src/main/assets/dict_pinyin.dat`：AOSP PinyinIME 引擎与词库（Apache-2.0，见 `cpp/pinyin/NOTICE`）。JNI 外壳 `bb_pinyin.cpp` 是自己写的；`cpp/stub/cutils/log.h` 用 NDK 日志接口替代了平台内部头文件。
- Ktor（Apache-2.0）、dadb（Apache-2.0）、ZXing（Apache-2.0）。

## 许可

本项目采用 **PolyForm Noncommercial License 1.0.0**，SPDX：`PolyForm-Noncommercial-1.0.0`。它限制商业用途，不属于 OSI 批准的许可，准确说法是**源码可见**（source-available）。

- **免费：** 个人使用、学习、研究、兴趣项目，以及非商业机构（学校、公益组织、公共研究机构、政府机构）使用、修改、分发。
- **不免费：** 任何商业使用，包括公司内部使用、接客户项目、预装在出售的设备里、对外提供托管服务、转售。
- **商业授权：** 通过 Telegram [t.me/me888888888888](https://t.me/me888888888888) 联系，说明你是谁、怎么用、规模多大。详见 [LICENSING.md](LICENSING.md)。
- **图标和横幅**是作者的频道头像，保留所有权利，不在许可范围内。

完整许可文本见 [LICENSE](LICENSE)，第三方组件见 [NOTICE.md](NOTICE.md)。

## 贡献

欢迎提 Issue 和 PR，但请先读 [CONTRIBUTING.md](CONTRIBUTING.md)。

- 提交 PR 即表示你同意 [CLA.md](CLA.md)：你的贡献按 PolyForm Noncommercial 1.0.0 授权给社区，同时授权维护者以商业许可再许可你的贡献。
- 提交请用 Conventional Commits，例如 `feat: ...`、`fix: ...`。
- 报告问题请写明电视品牌型号、安卓版本，并附上网页“导出诊断”下载的文件。

## 安全

不要在公开 Issue 里报告安全漏洞。请按 [SECURITY.md](SECURITY.md) 用 GitHub 的私密漏洞报告。

## 维护状态

- 维护者：小声逼逼（[@imbbbbb](https://github.com/imbbbbb)）
- 维护节奏：业余时间维护，Issue 一般一周内首次回复，不承诺响应时间。
- 行为准则：[CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)；治理：[GOVERNANCE.md](GOVERNANCE.md)。
