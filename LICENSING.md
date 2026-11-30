# Licensing — 许可与商业授权说明

[中文](#中文) · [English](#english)

## 中文

本文是说明，不是许可本身。如与 [LICENSE](LICENSE) 冲突，以 LICENSE 原文为准。

### 1. 双许可结构

| 使用场景 | 适用许可 |
|---|---|
| 非商业使用 | PolyForm Noncommercial 1.0.0（免费） |
| 商业使用 | 需另行取得商业许可（付费 / 另行约定） |

BB Cast 是 **source-available（源码可见），不是 OSI 开源**。

### 2. 什么算非商业（免费）

- 个人学习、研究、实验、兴趣项目、私人娱乐，无预期商业应用。例如：在自己家的电视上装 BB Cast，用手机给它推送应用、打字、遥控。
- 慈善组织、教育机构、公共研究机构、公共安全 / 健康组织、环保组织、政府机构使用，不论资金来源。

在上述范围内，你可以：使用、复制、修改、分发（含修改后的版本），但分发时必须附上 LICENSE 全文或链接，以及 `Required Notice:` 那行。

### 3. 什么算商业（需要商业许可）

以下任何一项都算商业使用，需要先拿到商业许可：

- 在公司内部使用，包括内部工具、内部系统、为公司业务运行而用。例如：酒店、门店、展厅、会议室、培训机构批量部署在电视或盒子上。
- 为客户做项目时使用，或作为交付物的一部分。例如：帮客户安装、调试电视时使用或预装 BB Cast 并收费。
- 嵌进收费产品 / 服务，或作为收费产品的一部分。例如：预装在出售的电视、盒子、投影仪里。
- 对外提供托管、SaaS、API 服务（即使软件本身不收费）。
- 转售、分发给第三方以获利，或用于广告、引流、获客。例如：上架到收费应用商店，或捆绑广告重新打包发布。
- 以本项目名义或代码为基础做商业宣传。

**判断口诀：** 如果有人因此赚钱、省了商业成本、或为业务服务，就是商业。

不确定时，请先联系问，不要先用了再问。

### 4. 如何申请商业许可

通过 Telegram 联系：**[t.me/me888888888888](https://t.me/me888888888888)**

请写明：
1. 你 / 公司是谁，联系方式
2. 怎么用（内部用 / 嵌进产品 / 托管服务 / 客户项目）
3. 规模（设备数、用户数、预计收入模式）
4. 需要的期限、是否需要专属支持

我们一般在 7 个工作日内回复。商业许可条款单独提供，不在仓库里公开。

### 5. 试用

如需在决定购买前评估商业适用性，可申请 **30 天评估试用**（需书面确认，仅限评估，不得用于生产或对外服务）。试用条款以 Telegram 上的书面确认为准。

### 6. 已发布版本的许可

- 已经按 PolyForm Noncommercial 1.0.0 发布出去的版本，拿到的人按那个版本享有的权利不受之后改许可的影响。
- 未来版本可能更换许可，届时会在 CHANGELOG 和 Release Notes 里明确说明。

### 7. 第三方组件

BB Cast 包含的第三方代码（AOSP 拼音引擎和词库、Ktor、kotlinx-coroutines、dadb、ZXing）保留各自的许可（均为 Apache-2.0），见 [NOTICE.md](NOTICE.md)。本项目的许可不改变这些组件的许可。

### 8. 商标与图标

项目名称、Logo、品牌不包含在代码许可里。未经书面许可，不得用项目名称 / Logo 做商业分叉、做产品名、或暗示官方背书。Fork 请改名。

BB Cast 的启动图标、电视横幅及其源图（`app/src/main/res/mipmap-*`、`app/src/main/res/drawable-hdpi/banner.png`、`docs/design/` 下的图片）是作者的频道头像，**保留所有权利，不在本许可范围内**。分发修改版时请替换成你自己的图标。

### 9. 常见问题

**Q：我在自己家里用，算商业吗？**
A：不算，个人使用、学习和兴趣项目是免费的。

**Q：我在公司上班，下班自己学着用，算商业吗？**
A：学习本身不算，但一旦用于公司项目、内部系统、或为公司产出，就变成商业。

**Q：我是非营利组织，但收了捐赠 / 服务费，算商业吗？**
A：许可里非商业机构的使用不看资金来源，但如果你把软件作为收费服务对外提供，仍需商业许可。

**Q：我 fork 后改了，改的部分能商用吗？**
A：不能。修改后的版本同样受 PolyForm Noncommercial 1.0.0 约束，商业使用仍需授权。

---

## English

This document is an explanation, not the license itself. If it conflicts with [LICENSE](LICENSE), the LICENSE text prevails.

### 1. Dual licensing

| Use | License |
|---|---|
| Noncommercial use | PolyForm Noncommercial 1.0.0 (free) |
| Commercial use | Requires a separate commercial license (paid / by agreement) |

BB Cast is **source-available, not OSI open source**.

### 2. What counts as noncommercial (free)

- Personal study, research, experiments, hobby projects and private entertainment, with no anticipated commercial application. For example: installing BB Cast on the TV at your home and using your phone to push apps to it, type and control it.
- Use by charitable organizations, educational institutions, public research organizations, public safety or health organizations, environmental protection organizations and government institutions, regardless of their source of funding.

Within this scope you may use, copy, modify and distribute (including modified versions), but anyone who gets a copy from you must also get the full LICENSE text or its URL, plus the `Required Notice:` line.

### 3. What counts as commercial (requires a commercial license)

Any of the following is commercial use and needs a commercial license first:

- Use inside a company, including internal tools, internal systems, or running your business. For example: deploying it on TVs or boxes in hotels, shops, showrooms, meeting rooms or training centers.
- Use while doing projects for clients, or as part of a deliverable. For example: using or preinstalling BB Cast when installing or setting up TVs for paying customers.
- Embedding it in a paid product or service, or as part of one. For example: preinstalling it on TVs, boxes or projectors that you sell.
- Offering it as a hosted, SaaS or API service (even if the software itself is free).
- Reselling or distributing it to third parties for profit, or using it for advertising, traffic or customer acquisition. For example: publishing it in a paid app store, or repackaging it with ads.
- Commercial promotion in the name of, or based on the code of, this project.

**Rule of thumb:** if someone makes money from it, saves commercial costs with it, or uses it to serve a business, it is commercial.

When in doubt, ask first instead of using it first.

### 4. How to get a commercial license

Contact on Telegram: **[t.me/me888888888888](https://t.me/me888888888888)**

Please include:
1. Who you or your company are, and how to reach you
2. How you will use it (internal / embedded in a product / hosted service / client project)
3. Scale (number of devices, users, expected revenue model)
4. The term you need, and whether you need dedicated support

We usually reply within 7 business days. Commercial license terms are provided separately and are not published in this repository.

### 5. Evaluation

To evaluate commercial suitability before buying, you can request a **30-day evaluation** (requires written confirmation, evaluation only, no production use and no service to others). The evaluation terms are those confirmed in writing on Telegram.

### 6. Licenses of released versions

- Versions already released under PolyForm Noncommercial 1.0.0 keep the rights granted under that version, regardless of later license changes.
- Future versions may change license; any change will be stated clearly in the CHANGELOG and Release Notes.

### 7. Third-party components

Third-party code included in BB Cast (the AOSP pinyin engine and dictionary, Ktor, kotlinx-coroutines, dadb, ZXing) keeps its own license (all Apache-2.0); see [NOTICE.md](NOTICE.md). This project's license does not change the licenses of those components.

### 8. Trademarks and icons

The project name, logo and branding are not covered by the code license. Without written permission you may not use the project name or logo for a commercial fork, as a product name, or to imply official endorsement. Please rename your fork.

BB Cast's launcher icon, TV banner and their source images (`app/src/main/res/mipmap-*`, `app/src/main/res/drawable-hdpi/banner.png`, and the images under `docs/design/`) are the author's channel avatar. **All rights reserved; they are not covered by this license.** Replace them with your own icons when you distribute a modified version.

### 9. FAQ

**Q: I use it at home. Is that commercial?**
A: No. Personal use, study and hobby projects are free.

**Q: I work at a company and use it in my spare time to learn. Is that commercial?**
A: Learning itself is not, but once it is used for company projects, internal systems or company output, it becomes commercial.

**Q: We are a nonprofit but receive donations or service fees. Is that commercial?**
A: Use by noncommercial organizations does not depend on funding, but if you offer the software as a paid service to others you still need a commercial license.

**Q: I forked and modified it. Can I use my changes commercially?**
A: No. Modified versions are also bound by PolyForm Noncommercial 1.0.0, and commercial use still needs a license.
