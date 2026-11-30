# NOTICE — 第三方声明 / Third-party notices

[中文](#中文) · [English](#english)

## 中文

本项目采用 PolyForm Noncommercial License 1.0.0，见 [LICENSE](LICENSE)。

### 本项目

Copyright (c) 2026 小声逼逼
Required Notice: Copyright (c) 2026 小声逼逼 (https://github.com/imbbbbb)

### 第三方组件

以下组件保留各自的许可，分发时请一并保留它们的声明。

| 组件 | 版本 | 许可 | 用途 | 来源 |
|---|---|---|---|---|
| AOSP PinyinIME 拼音引擎和词库 | AOSP | Apache-2.0 | 电视键盘的拼音输入（`app/src/main/cpp/pinyin/`、`app/src/main/assets/dict_pinyin.dat`，声明见 `app/src/main/cpp/pinyin/NOTICE`） | https://android.googlesource.com/platform/packages/inputmethods/PinyinIME |
| Ktor（server-cio、server-websockets） | 3.6.1 | Apache-2.0 | 电视上的网页服务和实时连接 | https://github.com/ktorio/ktor |
| kotlinx-coroutines-android | 1.11.0 | Apache-2.0 | 协程 | https://github.com/Kotlin/kotlinx.coroutines |
| dadb | 2.0.0 | Apache-2.0 | 连接电视本机的 ADB（增强模式 · ADB 调试） | https://github.com/mobile-dev-inc/dadb |
| ZXing core | 3.5.4 | Apache-2.0 | 在电视上生成二维码 | https://github.com/zxing/zxing |
| Gradle Wrapper | — | Apache-2.0 | 构建（`gradlew`、`gradle/wrapper/`） | https://gradle.org |

只在开发时用、不随安装包分发的工具（如测试用的 Playwright，Apache-2.0）不在此列。

JNI 外壳 `app/src/main/cpp/bb_pinyin.cpp` 和 `app/src/main/cpp/stub/cutils/log.h` 是本项目自己写的，按本项目的许可。

#### 兼容性规则

- 允许引入：MIT / Apache-2.0 / BSD / ISC / MPL-2.0
- 引入 GPL / AGPL / SSPL / LGPL 到发行代码里，需要先在 Issue 里说明理由并经维护者同意，默认不批准。
- 每个新依赖进仓库前，在 PR 里注明许可。

### 图片

- 启动图标、电视横幅及其源图（`app/src/main/res/mipmap-*`、`app/src/main/res/drawable-hdpi/banner.png`、`docs/design/*.png`）：作者的频道头像，保留所有权利，**不在本项目许可范围内**。
- `docs/design/*.html`：作者的界面设计稿，按本项目的许可。

---

## English

This project is licensed under the PolyForm Noncommercial License 1.0.0; see [LICENSE](LICENSE).

### This project

Copyright (c) 2026 小声逼逼
Required Notice: Copyright (c) 2026 小声逼逼 (https://github.com/imbbbbb)

### Third-party components

The following components keep their own licenses. Please keep their notices when you distribute them.

| Component | Version | License | Used for | Source |
|---|---|---|---|---|
| AOSP PinyinIME engine and dictionary | AOSP | Apache-2.0 | Pinyin input on the TV keyboard (`app/src/main/cpp/pinyin/`, `app/src/main/assets/dict_pinyin.dat`; notice in `app/src/main/cpp/pinyin/NOTICE`) | https://android.googlesource.com/platform/packages/inputmethods/PinyinIME |
| Ktor (server-cio, server-websockets) | 3.6.1 | Apache-2.0 | Web server and live connection on the TV | https://github.com/ktorio/ktor |
| kotlinx-coroutines-android | 1.11.0 | Apache-2.0 | Coroutines | https://github.com/Kotlin/kotlinx.coroutines |
| dadb | 2.0.0 | Apache-2.0 | Connecting to the TV's own ADB (Enhanced · ADB debugging) | https://github.com/mobile-dev-inc/dadb |
| ZXing core | 3.5.4 | Apache-2.0 | Generating QR codes on the TV | https://github.com/zxing/zxing |
| Gradle Wrapper | — | Apache-2.0 | Building (`gradlew`, `gradle/wrapper/`) | https://gradle.org |

Development-only tools that are not shipped in the app (such as Playwright for tests, Apache-2.0) are not listed.

The JNI wrapper `app/src/main/cpp/bb_pinyin.cpp` and `app/src/main/cpp/stub/cutils/log.h` are written for this project and are under this project's license.

#### Compatibility rules

- Allowed: MIT / Apache-2.0 / BSD / ISC / MPL-2.0
- Bringing GPL / AGPL / SSPL / LGPL into shipped code requires explaining why in an Issue and approval by the maintainer; not approved by default.
- Every new dependency must state its license in the PR.

### Images

- Launcher icon, TV banner and their source images (`app/src/main/res/mipmap-*`, `app/src/main/res/drawable-hdpi/banner.png`, `docs/design/*.png`): the author's channel avatar. All rights reserved; **not covered by this project's license**.
- `docs/design/*.html`: the author's UI design mockups, under this project's license.
