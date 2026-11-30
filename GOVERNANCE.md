# Governance — 治理

[中文](#中文) · [English](#english)

## 中文

本文档说明这个项目怎么做决定。项目还小的时候，保持简单；人多了再扩。

### 当前阶段：个人维护者模式

- **维护者（Maintainer）：** 小声逼逼（[@imbbbbb](https://github.com/imbbbbb)）
- 维护者拥有最终决定权：合并 PR、发版、改许可、改路线图。
- 维护目标：业余时间维护，Issue 一般一周内首次回复。

### 角色

| 角色 | 权限 |
|---|---|
| 维护者 | 合并 PR、发版、管理仓库设置、决定许可与商业授权 |
| 贡献者 | 提 Issue、提 PR、参与讨论，无直接合并权 |
| （未来）协作者 | 由维护者邀请，可 Review PR、打标签、管理 Issue，无发版权 |

### 决策方式

1. **日常决定**（修 Bug、小功能、文档）：维护者直接决定，PR Review 通过即合并。
2. **较大决定**（新功能、改接口、改架构、换依赖）：先开 Issue 讨论至少 3 天，维护者综合意见后决定。
3. **重大决定**（换许可、改商业模式、改名、归档项目）：在 Issue / Release Notes 里公示至少 14 天，说明理由和影响。

意见不一致时，以维护者决定为准，并在相关 Issue 里写明理由。

### 发版

- 版本号遵循 SemVer。
- 发版由维护者执行：打 Tag、写 Release Notes、更新 CHANGELOG。
- 破坏性变更需提前一个主版本在 CHANGELOG 里说明 deprecation。

### 许可与商业授权

- 许可变更、商业授权由维护者决定，变更前会在 CHANGELOG 和 Release Notes 里说明。
- 已发布版本的许可不追溯改变。

### 行为准则

所有参与者遵守 [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)。

### 如何成为协作者

持续贡献高质量 PR、参与 Review、帮助回答 Issue，经维护者邀请可成为协作者。没有固定名额和任期，长期不活跃会被移除。

---

## English

This document describes how decisions are made. While the project is small we keep it simple, and will expand as it grows.

### Current stage: single maintainer

- **Maintainer:** 小声逼逼 ([@imbbbbb](https://github.com/imbbbbb))
- The maintainer has the final say: merging PRs, releases, license changes and the roadmap.
- Maintained in spare time; Issues usually get a first reply within a week.

### Roles

| Role | Permissions |
|---|---|
| Maintainer | Merge PRs, release, manage repository settings, decide licensing and commercial licenses |
| Contributor | Open Issues and PRs, join discussions; no merge rights |
| (Future) Collaborator | Invited by the maintainer; can review PRs, label and manage Issues; no release rights |

### Decision making

1. **Everyday decisions** (bug fixes, small features, docs): decided by the maintainer; merged once the PR review passes.
2. **Larger decisions** (new features, interface or architecture changes, dependency changes): discussed in an Issue for at least 3 days, then decided by the maintainer.
3. **Major decisions** (license change, business model change, renaming, archiving): announced in an Issue / Release Notes at least 14 days ahead, with reasons and impact.

When opinions differ, the maintainer decides and records the reasons in the related Issue.

### Releases

- Versions follow SemVer.
- The maintainer releases: tags, writes Release Notes and updates the CHANGELOG.
- Breaking changes are announced as deprecations in the CHANGELOG one major version ahead.

### Licensing and commercial licenses

- License changes and commercial licenses are decided by the maintainer and announced in the CHANGELOG and Release Notes beforehand.
- Licenses of released versions do not change retroactively.

### Code of Conduct

All participants follow [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).

### Becoming a collaborator

Consistently contribute quality PRs, review, and help answer Issues, and the maintainer may invite you as a collaborator. There are no fixed seats or terms; long inactivity leads to removal.
