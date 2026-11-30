# Security Policy — 安全政策

[中文](#中文) · [English](#english)

## 中文

### 请不要在公开 Issue 里报告漏洞

如果你发现安全漏洞，请**不要**开公开 Issue、不要在 Discussion 或社交媒体上公开细节。

请用 GitHub 的私密漏洞报告：在本仓库的 **Security** 页点 **Report a vulnerability**，只有维护者能看到。

请写明：
- 漏洞描述、影响范围
- 复现步骤（越具体越好），以及电视品牌型号、安卓版本
- 受影响的版本
- 你的建议修复（如有）
- 是否需要匿名

### 处理流程

1. 我们在 2 个工作日内确认收到。
2. 我们会复现、评估严重程度，并在 14 天内给出初步处理计划。
3. 修复后我们会发补丁版本，并在 CHANGELOG / Release Notes 里致谢（经你同意）。
4. 在修复发布前，请不要公开披露。默认的 coordinated disclosure 期限为 90 天，特殊情况可协商。

### 支持的版本

| 版本 | 是否接受安全修复 |
|---|---|
| 最新版（main / 最新 Release） | ✅ |
| 上一个次版本 | 仅严重漏洞，视情况 |
| 更早版本 | ❌ 请升级到最新版 |

### 不在范围内的报告

- 依赖项本身的漏洞（请直接报给上游）
- 需要物理接触电视、社会工程、或非默认配置才能利用的问题
- 没有实际安全影响的理论问题
- 已在 README“已知限制”里写明的事项：局域网内用 http 通信，没有加密（请在自己家的网络里使用）

### 致谢

感谢所有负责任披露的研究者。我们会在修复发布时致谢（经你同意）。

---

## English

### Please don't report vulnerabilities in public Issues

If you find a security vulnerability, please **don't** open a public Issue or share details in Discussions or on social media.

Use GitHub's private vulnerability reporting instead: on this repository's **Security** tab, click **Report a vulnerability**. Only the maintainer can see it.

Please include:
- A description of the vulnerability and its impact
- Steps to reproduce (as specific as possible), plus the TV brand, model and Android version
- Affected versions
- Your suggested fix (if any)
- Whether you want to stay anonymous

### Process

1. We acknowledge receipt within 2 business days.
2. We reproduce it, assess severity and give an initial plan within 14 days.
3. After fixing, we release a patch and credit you in the CHANGELOG / Release Notes (with your consent).
4. Please don't disclose publicly before the fix is released. The default coordinated disclosure period is 90 days, negotiable in special cases.

### Supported versions

| Version | Security fixes |
|---|---|
| Latest (main / latest Release) | ✅ |
| Previous minor version | Severe issues only, case by case |
| Older versions | ❌ Please upgrade to the latest |

### Out of scope

- Vulnerabilities in dependencies themselves (please report them upstream)
- Issues that require physical access to the TV, social engineering, or non-default configuration
- Theoretical issues without real security impact
- Items already listed in the README's "Known limitations": communication on the local network uses plain http without encryption (please use it on your own home network)

### Thanks

Thanks to every researcher who discloses responsibly. We credit you when the fix is released (with your consent).
