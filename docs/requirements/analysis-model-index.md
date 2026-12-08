# 第 12 周分析模型索引

## 1. 文档信息

| 项目 | 内容 |
| --- | --- |
| 项目名称 | 研愿：校园调研与志愿活动平台 |
| 基线 | SRS v1.0、REQ-01 ~ REQ-21、UC-01 ~ UC-27 |
| 关联 Issue | #54、#56 |
| 编写日期 | 2026-12-03；2026-12-08 补齐全部顺序图与状态图 |
| 建模工具 | PlantUML |
| 源文件位置 | `models/` |
| 追溯矩阵 | `docs/requirements/traceability.md` §5 |
| CRC 卡 | `docs/requirements/crc-cards.md` |

## 2. 交付范围

| 模型 | 文件 | 检查点 |
| --- | --- | --- |
| 分析类图 | `models/analysis-class.svg` | 23 个分析类；含属性、操作、关联和多重性；覆盖 UC-01 ~ UC-27 |
| 参与机会状态图 | `models/state-opportunity.svg` | 覆盖创建、审核、驳回、发布、进行、结束、撤销与重提 |
| 报名记录状态图 | `models/state-application.svg` | 覆盖直接确认、审核确认、拒绝、超时、取消、完成、缺席和失效 |
| 用户账号状态图 | `models/state-account.svg` | 正常、封禁与解封 |
| 组织者资格申请状态图 | `models/state-organizer-application.svg` | 提交、审核、驳回、重提与通过 |
| 角色与资格状态图 | `models/state-role-assignment.svg` | 未授予、已授予与已收回 |
| 定向邀请状态图 | `models/state-invitation.svg` | 待接受、已接受、已拒绝、已过期与已失效 |
| 举报状态图 | `models/state-report.svg` | 待处理、处理中、成立、不成立与重复合并 |
| 用例顺序图 | `models/sequence-*.svg` | 27 张，逐一对应 UC-01 ~ UC-27，详见 [顺序图完整索引](sequence-model-index.md) |

每张 SVG 都由同目录、同名的 `.puml` 文件生成。修改模型时应编辑源文件并重新生成图片，不能只改 SVG。

## 3. 分析类图

![研愿分析类图](../../models/analysis-class.svg)

[查看 PlantUML 源文件](../../models/analysis-class.puml) · [查看 CRC 卡](crc-cards.md)

## 4. 状态图

### 4.1 参与机会 C06

![参与机会状态图](../../models/state-opportunity.svg)

[查看 PlantUML 源文件](../../models/state-opportunity.puml)

### 4.2 报名记录 C10

![报名记录状态图](../../models/state-application.svg)

[查看 PlantUML 源文件](../../models/state-application.puml)

### 4.3 用户账号 C01

![用户账号状态图](../../models/state-account.svg)

[查看 PlantUML 源文件](../../models/state-account.puml)

### 4.4 组织者资格申请 C05

![组织者资格申请状态图](../../models/state-organizer-application.svg)

[查看 PlantUML 源文件](../../models/state-organizer-application.puml)

### 4.5 角色与资格 C02

![角色与资格状态图](../../models/state-role-assignment.svg)

[查看 PlantUML 源文件](../../models/state-role-assignment.puml)

### 4.6 定向邀请 C11

![定向邀请状态图](../../models/state-invitation.svg)

[查看 PlantUML 源文件](../../models/state-invitation.puml)

### 4.7 举报 C20

![举报状态图](../../models/state-report.svg)

[查看 PlantUML 源文件](../../models/state-report.puml)

## 5. 顺序图

共 27 张顺序图，覆盖 UC-01 ~ UC-27。逐项链接、覆盖范围和完整性检查见 [顺序图完整索引](sequence-model-index.md)。

## 6. 建模边界

- 类图表达业务对象与职责，不提前落实为数据库表、聚合框架或接口 DTO。
- 状态图只表达单个对象的状态，不以事件名冒充状态；非终态均有可达出路。
- 顺序图每张只对应一个主用例，27 个用例各一张；数据库只回答读写请求，不主动发布业务事件。
- 名额占用、候补补位和隐私导出均保留异常路径，便于后续测试用例按同一编号追溯。

