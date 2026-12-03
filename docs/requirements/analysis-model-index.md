# 第 12 周分析模型索引

## 1. 文档信息

| 项目 | 内容 |
| --- | --- |
| 项目名称 | 研愿：校园调研与志愿活动平台 |
| 基线 | SRS v1.0、REQ-01 ~ REQ-21、UC-01 ~ UC-27 |
| 关联 Issue | #54 |
| 编写日期 | 2026-12-03 |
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
| UC-07 顺序图 | `models/sequence-registration.svg` | 报名校验、时段冲突、原子占额、两种确认模式和通知 |
| UC-10 顺序图 | `models/sequence-waitlist.svg` | 入队、重复检查、取消释放、补位、顺延和模式分流 |
| UC-26 顺序图 | `models/sequence-privacy-export.svg` | 权限、字段范围、保留期、拒绝与成功导出留痕 |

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

## 5. 顺序图

### 5.1 UC-07 报名参与活动

![UC-07 报名顺序图](../../models/sequence-registration.svg)

[查看 PlantUML 源文件](../../models/sequence-registration.puml)

### 5.2 UC-10 加入候补队列与自动补位

![UC-10 候补顺序图](../../models/sequence-waitlist.svg)

[查看 PlantUML 源文件](../../models/sequence-waitlist.puml)

### 5.3 UC-26 导出名单并留痕

![UC-26 导出顺序图](../../models/sequence-privacy-export.svg)

[查看 PlantUML 源文件](../../models/sequence-privacy-export.puml)

## 6. 建模边界

- 类图表达业务对象与职责，不提前落实为数据库表、聚合框架或接口 DTO。
- 状态图只表达单个对象的状态，不以事件名冒充状态；非终态均有可达出路。
- 顺序图每张只对应一个主用例；数据库只回答读写请求，不主动发布业务事件。
- 名额占用、候补补位和隐私导出均保留异常路径，便于后续测试用例按同一编号追溯。

