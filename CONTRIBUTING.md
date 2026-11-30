# Contributing — 贡献指南

[中文](#中文) · [English](#english)

## 中文

感谢你愿意贡献。请先读完这一页，能省掉很多来回。

### 先说好：贡献即同意 CLA

提交 Issue 不需要签 CLA，提交 PR 需要。

提交 PR 即表示你同意 [CLA.md](CLA.md) 的全部条款，核心是两点：

1. 你的贡献按 **PolyForm Noncommercial 1.0.0** 授权给社区；
2. 你同时授权维护者（小声逼逼）以**商业许可**再许可你的贡献，该授权是永久、不可撤销、全球范围的。

如果你不能同意这两点，请不要提交 PR。只用 DCO（`git commit -s`）是不够的，它只证明你有权提交，没有给你商用再许可的权利。

### 我该从哪里开始

- 先看 Issue 列表，找标了 `good first issue` / `help wanted` 的。
- 大改动（新功能、改接口、改架构）请**先开 Issue 讨论**，不要直接写一大个 PR，容易白做。
- Bug 请用 Bug 模板，写清电视品牌型号、安卓版本、BB Cast 版本、复现步骤，并附上网页“导出诊断”下载的文件。

### 开发流程

#### 1. 准备环境

需要 JDK 21、Android SDK（platform 36）；NDK 和 CMake 缺的话 Gradle 会自动安装。

```bash
git clone https://github.com/imbbbbb/bb-cast.git
cd bb-cast
./gradlew assembleDebug                      # 构建，产物 app/build/outputs/apk/debug/app-debug.apk
./gradlew lintDebug testDebugUnitTest        # lint 和单元测试（GitHub Actions 也跑这两项）
```

改了电视端或网页的行为，还要在安卓 TV 模拟器（安卓 13 及以上）上跑模拟器测试：

```bash
cd tools && npm install && npx playwright install chromium webkit && cd ..
tools/run-all.sh app/build/outputs/apk/debug/app-debug.apk
```

详见 README 的“测试”一节。

#### 2. 分支

- `main`：受保护，只能通过 PR 合入。
- 你的分支：从 `main` 切，命名 `feat/xxx`、`fix/xxx`、`docs/xxx`。
- 一个 PR 只做一件事，不要把功能、重构、格式化混在一个 PR 里。

#### 3. 提交规范（Conventional Commits）

```
feat: 增加 xxx 功能
fix: 修复 xxx 在 yyy 下崩溃
docs: 更新 README 的安装说明
test: 为 xxx 增加测试
refactor: 重构 xxx，不改行为
chore: 升级依赖 / 改 CI
```

- 标题用英文、祈使句、不超过 72 字符。
- 破坏性变更在正文写 `BREAKING CHANGE: ...`。
- 每个提交请签名：`git commit -s -m "feat: ..."`（DCO sign-off）。

#### 4. 代码要求

- 保持与现有代码一致的风格（Kotlin 官方风格，注释用中文写清“为什么”）；提交前跑 `./gradlew lintDebug`，不能新增 lint 错误。
- 界面上的文字不要写死在代码里：放进 `app/src/main/res/values*/strings.xml`（电视端）或 `app/src/main/assets/web/i18n-*.js`（网页），五种语言（英文、简体、繁体、日文、韩文）都要有。
- 新功能必须有测试，Bug 修复请先补一个能复现的测试（单元测试或 `tools/` 下的模拟器测试）。
- 行为变化必须同步更新 README 和 CHANGELOG。
- 不要引入新依赖而不说明理由；新依赖请在 PR 描述里注明它的许可（MIT / Apache-2.0 / BSD / ISC / MPL 优先，GPL / AGPL / SSPL 默认不接受），并加进 [NOTICE.md](NOTICE.md)。
- 新建的源码文件顶部加 SPDX 头（已有的文件不要求）：
  ```
  // SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
  // Copyright (c) 2026 小声逼逼
  ```

#### 5. 提交 PR

- 用 PR 模板填写：改了什么、为什么改、怎么测的、关联哪个 Issue。
- GitHub Actions 必须全过，Review 通过后由维护者合并，一般用 Squash Merge。
- 维护者一般一周内首次回复，不承诺具体合并时间。

### 行为准则

参与本项目即表示你同意遵守 [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)。请友善、就事论事。

### 许可证相关提醒

- 不要把你没有权利贡献的代码（例如公司内部代码、别人的代码）提交进来。
- 不要删除或修改 LICENSE 和 `Required Notice:`。
- 不要把本项目重新包装成你自己的商业产品提交 PR。
- 图标和横幅不在许可范围内，不要提交替换或修改它们的 PR。

有疑问先开 Issue 问，别直接开 PR。

---

## English

Thanks for wanting to contribute. Please read this page first; it saves a lot of back and forth.

### First: contributing means agreeing to the CLA

Opening an Issue does not require the CLA; opening a PR does.

By opening a PR you agree to all terms of [CLA.md](CLA.md). The two key points are:

1. Your contribution is licensed to the community under **PolyForm Noncommercial 1.0.0**;
2. You also grant the maintainer (小声逼逼) the right to sublicense your contribution under a **commercial license**. This grant is perpetual, irrevocable and worldwide.

If you cannot agree to both, please do not open a PR. A DCO sign-off (`git commit -s`) alone is not enough: it only shows you have the right to submit, and grants no right to sublicense commercially.

### Where to start

- Check the Issue list for `good first issue` / `help wanted`.
- For big changes (new features, interface changes, architecture changes), **open an Issue to discuss first** instead of sending a large PR that may be wasted.
- For bugs, use the Bug template: TV brand and model, Android version, BB Cast version, steps to reproduce, and attach the file from "Export diagnostics" on the web page.

### Development

#### 1. Set up

You need JDK 21 and the Android SDK (platform 36); Gradle installs the NDK and CMake if they are missing.

```bash
git clone https://github.com/imbbbbb/bb-cast.git
cd bb-cast
./gradlew assembleDebug                      # build; output app/build/outputs/apk/debug/app-debug.apk
./gradlew lintDebug testDebugUnitTest        # lint and unit tests (GitHub Actions runs these too)
```

If you change behavior on the TV or the web page, also run the emulator tests on an Android TV emulator (Android 13 or later):

```bash
cd tools && npm install && npx playwright install chromium webkit && cd ..
tools/run-all.sh app/build/outputs/apk/debug/app-debug.apk
```

See the "Testing" section of the README.

#### 2. Branches

- `main`: protected; changes go in through PRs only.
- Your branch: from `main`, named `feat/xxx`, `fix/xxx`, `docs/xxx`.
- One PR does one thing. Don't mix features, refactoring and formatting in one PR.

#### 3. Commit messages (Conventional Commits)

```
feat: add xxx
fix: fix crash in xxx when yyy
docs: update install steps in README
test: add tests for xxx
refactor: restructure xxx without changing behavior
chore: bump dependencies / change CI
```

- Titles in English, imperative mood, at most 72 characters.
- Put breaking changes in the body as `BREAKING CHANGE: ...`.
- Sign off every commit: `git commit -s -m "feat: ..."` (DCO sign-off).

#### 4. Code

- Follow the existing style (official Kotlin style; comments explain "why"). Run `./gradlew lintDebug` before submitting; no new lint errors.
- Don't hard-code user-facing text: put it in `app/src/main/res/values*/strings.xml` (TV) or `app/src/main/assets/web/i18n-*.js` (web page), in all five languages (English, Simplified Chinese, Traditional Chinese, Japanese, Korean).
- New features need tests; for bug fixes, add a test that reproduces the bug first (a unit test or an emulator test under `tools/`).
- Behavior changes must update the README and CHANGELOG.
- Don't add dependencies without a reason; state the license of any new dependency in the PR (MIT / Apache-2.0 / BSD / ISC / MPL preferred; GPL / AGPL / SSPL not accepted by default), and add it to [NOTICE.md](NOTICE.md).
- Add an SPDX header at the top of new source files (existing files don't need one):
  ```
  // SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
  // Copyright (c) 2026 小声逼逼
  ```

#### 5. Pull requests

- Fill in the PR template: what changed, why, how you tested, and the related Issue.
- GitHub Actions must pass. After review, the maintainer merges, usually with Squash Merge.
- The maintainer usually replies within a week; no guaranteed merge time.

### Code of Conduct

By participating you agree to follow [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md). Be kind and stick to the facts.

### License reminders

- Don't submit code you have no right to contribute (for example, your company's internal code or someone else's code).
- Don't remove or change LICENSE or the `Required Notice:` line.
- Don't submit PRs that repackage this project as your own commercial product.
- The icons and banner are not covered by the license; don't send PRs that replace or modify them.

If in doubt, open an Issue to ask before sending a PR.
