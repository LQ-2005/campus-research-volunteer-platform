# 追溯矩阵

## 1. 文档信息

| 项目 | 内容 |
| --- | --- |
| 项目名称 | 研愿：校园调研与志愿活动平台 |
| 文档版本 | v0.7（覆盖全部用例顺序图与完整状态模型） |
| 编写人 | 冯昊天（需求分析师） |
| 复核人 | 罗强（项目经理） |
| 编写日期 | 2026-11-25 |
| 最近修订 | 2026-12-08（补齐 UC-01 ~ UC-27 全部顺序图和 5 张状态图，更新模型追溯） |
| 关联 Issue | #12 用户故事与验收标准、#41 SRS 主体与用例、#44 用例图与需求追溯、#54 第 12 周分析模型、#56 补齐全部顺序图与状态模型 |
| 上游输入 | `docs/research/findings.md`、`docs/research/notes/` |
| 下游输出 | `docs/requirements/user-stories.md`、`docs/requirements/SRS-v1.0.md`（用例）、`models/`（用例与第 12 周分析模型）；测试用例待编写 |

## 2. 追溯链

```text
访谈证据（S1-Q2、O1-Q19、A2-Q6 ...）
  ↓
调研发现（F-01 ~ F-11）
  ↓
用户故事与验收条件（US-01 ~ US-27）
  ↓（故事落为线上 Issue，见 issue-drafts.md）
故事 Issue（#16 ~ #49）
  ↓
需求条目（REQ-01 ~ REQ-21、CAND-01）
  ↓
用例（UC-01 ~ UC-27，见 `SRS-v1.0.md` 第 6 节，用例图见 `models/use-case.puml`）
  ↓
分析模型（C01 ~ C23、状态图、顺序图，见 `analysis-model-index.md`）
  ↓
测试用例（TC-xx，待编写）
```

需求编号定义：REQ-17 匿名候选池与定向邀请、REQ-18 活动审核与举报、REQ-19 去标识化运营统计、REQ-20 同一时段重复报名拦截、REQ-21 平台账号与角色治理。五条已在 `findings.md` 补登（REQ-17 见 §6.2，REQ-18~21 见 §6.2 / §6.3），编号以本文档为准。

## 3. 证据 → 发现 → 故事 Issue → 需求 → 用例

| 访谈证据 | 调研发现 | 用户故事（故事 Issue） | 需求条目 | 用例 | 增量 |
| --- | --- | --- | --- | --- | --- |
| S1-Q2、S1-Q4、O3-Q3、O3-Q19 | F-01 | US-03（#19） | REQ-01、REQ-04 | UC-04 | v0.1 |
| S2-Q5、S2-Q20、S2-Q24 | F-02 | US-11（#22）、US-16、US-17（#26） | REQ-09、REQ-13 | UC-10、UC-14 | v0.2、v0.3 |
| S3-Q10（含追问） | F-03 | US-01、US-02（#17）、US-08（#21） | REQ-03、REQ-08 | UC-03、UC-07 | v0.1、v0.2 |
| S4-Q7、S4-Q8、O1-Q19、O1 纪要§异常场景 | F-04 | US-04（#19）、US-05（#18）、US-06、US-07（#20） | REQ-02、REQ-05、REQ-07 | UC-05、UC-06、UC-17、UC-21 | v0.1、v0.2 |
| S5-Q18、S5-Q19 | F-05 | US-12、US-13（#24）、US-14、US-15（#25）、US-26（#34） | REQ-11、REQ-16 | UC-13、UC-19、UC-22 | v0.2、v0.3 |
| S6-Q6、S6-Q20 | F-06 | US-22（#29） | REQ-14 | UC-15 | v0.3 |
| O1-Q5、O1-Q19、A1 纪要§期望 | F-07 | US-05（#18）、US-18（#28） | REQ-02、REQ-18 | UC-17、UC-23、UC-24 | v0.1、v0.3 |
| O2-Q14、O2-Q15、O2-Q19 | F-08 | US-09、US-10、US-11（#21、#22）、US-26（#34） | REQ-02、REQ-08、REQ-09、REQ-11 | UC-09、UC-10、UC-19 | v0.2 |
| O3-Q3、O3-Q19 | F-09 | US-03（#19）、US-25（#33） | REQ-01、REQ-15、CAND-01 | UC-04、UC-12、UC-18 | v0.1、候选 |
| A2-Q4、A2-Q5、A2-Q6、A2-Q9 | F-10 | US-07（#20）、US-20、US-21（#27） | REQ-12、REQ-17 | UC-11、UC-20、UC-26 | v0.2、v0.3 |
| A1-Q1、A1-Q2、A1-Q3、A1-Q9 | F-11 | US-18（#28） | REQ-18 | UC-16、UC-23、UC-24 | v0.3 |
| A1-Q8、A2-Q8 | F-11 | US-19（#28） | REQ-19 | UC-25 | v0.3 |
| A2-Q7 | F-11 | US-08（#21、#35） | REQ-20 | UC-08 | v0.2 |
| A1-Q9（权限滥用） | F-11 | US-27（#49） | REQ-21、REQ-06 | UC-27 | v0.1、v0.3 |
| A1-Q10、A1-Q11 | H7（部分，无独立发现） | US-17（#26） | REQ-13 | UC-14 | v0.3 |
| 项目基线 README、`04-external-integrations.md` | 无（设计决策） | US-06（#20）、US-23（#23）、US-24（#16） | REQ-06、REQ-07、REQ-10 | UC-01、UC-02、UC-06 | v0.1、v0.2 |

列内括号中的编号为该用户故事对应的线上 Issue；同一 Issue 覆盖多条故事时只标注一次，完整对照见下表。

故事 Issue 对照：US-01、US-02 → #17；US-03、US-04 → #19；US-05 → #18；US-06、US-07 → #20；US-08、US-09 → #21；US-10、US-11 → #22；US-12、US-13 → #24；US-14、US-15 → #25；US-16、US-17 → #26；US-18、US-19 → #28；US-20、US-21 → #27；US-22 → #29；US-23 → #23、#16；US-24 → #16；US-25 → #33；US-26 → #34；US-27 → #49。

## 4. 需求覆盖检查

| 需求条目 | 需求内容 | 覆盖故事 | 覆盖用例 | 状态 |
| --- | --- | --- | --- | --- |
| REQ-01 | 统一活动发布入口 | US-03、US-05 | UC-04、UC-17、UC-18 | 已覆盖 |
| REQ-02 | 发布模板（两类，带必填字段）与发布后维护 | US-05、US-26 | UC-17、UC-18、UC-19 | 已覆盖 |
| REQ-03 | 参与者偏好档案 | US-01、US-02 | UC-03、UC-07 | 已覆盖 |
| REQ-04 | 分类检索、列表与详情 | US-03 | UC-04、UC-05 | 已覆盖 |
| REQ-05 | 详情页完整展示参与条件 | US-04 | UC-05 | 已覆盖 |
| REQ-06 | 用户注册、登录、角色权限 | US-24（角色与权限）、US-23（登录）、US-27（资格授予） | UC-01、UC-02、UC-27 | 已覆盖 |
| REQ-07 | 资格匹配 | US-06、US-07 | UC-06 | 已覆盖 |
| REQ-08 | 报名、预约、确认、取消 | US-02、US-08、US-09 | UC-07、UC-09、UC-20 | 已覆盖 |
| REQ-09 | 候补队列与自动补位 | US-10、US-11 | UC-10 | 已覆盖 |
| REQ-10 | GitHub OAuth 登录 | US-23 | UC-02 | 已覆盖 |
| REQ-11 | 参与记录统一出口 | US-14、US-15、US-26 | UC-13、UC-19 | 已覆盖 |
| REQ-12 | 字段级隐私授权与访问审计 | US-20、US-21 | UC-07、UC-10、UC-11、UC-20、UC-26 | 已覆盖 |
| REQ-13 | 站内通知 + 邮件通知 | US-16、US-17 | UC-14、UC-19 | 已覆盖 |
| REQ-14 | 问答/评论区 | US-22 | UC-15 | 已覆盖 |
| REQ-15 | 线上问卷链接入口（平台不接收也不保存答卷） | US-25 | UC-12、UC-18 | 已覆盖 |
| REQ-16 | 组织者登记到场、完成确认 | US-12、US-13 | UC-13、UC-22 | 已覆盖 |
| REQ-17 | 匿名候选池与定向邀请 | US-07 | UC-11、UC-21 | 已覆盖 |
| REQ-18 | 活动审核与举报 | US-18 | UC-16、UC-17、UC-18、UC-19、UC-23、UC-24 | 已覆盖 |
| REQ-19 | 去标识化运营统计 | US-19 | UC-25 | 已覆盖 |
| REQ-20 | 同一时段重复报名拦截 | US-08 | UC-08、UC-10、UC-11 | 已覆盖 |
| REQ-21 | 平台账号与角色治理 | US-27 | UC-27 | 已覆盖 |
| CAND-01 | 问卷奖励机制 | 无 | 无 | 候选需求，不进入当前增量 |

## 4.1 用例覆盖检查

| 用例 | 名称 | 角色 | 关联需求 | 关联故事 |
| --- | --- | --- | --- | --- |
| UC-01 | 注册平台账号 | 未注册用户 | REQ-06 | US-24 |
| UC-02 | 登录系统 | 全部角色 | REQ-06、REQ-10 | US-23、US-24 |
| UC-03 | 维护个人偏好档案 | 参与者 | REQ-03 | US-01 |
| UC-04 | 浏览与筛选活动 | 参与者 / 组织者 / 平台运营者 | REQ-01、REQ-04 | US-03 |
| UC-05 | 查看活动详情 | 参与者 / 组织者 / 平台运营者 | REQ-04、REQ-05 | US-04 |
| UC-06 | 查看匹配推荐 | 参与者 | REQ-07 | US-06 |
| UC-07 | 报名参与活动 | 参与者 | REQ-03、REQ-08、REQ-12 | US-02、US-08、US-20 |
| UC-08 | 拦截时段冲突报名 | 参与者 | REQ-20 | US-08 |
| UC-09 | 取消报名 | 参与者 | REQ-08 | US-09 |
| UC-10 | 加入候补队列 | 参与者 | REQ-09、REQ-12、REQ-20 | US-10、US-11 |
| UC-11 | 接受定向邀请 | 参与者 | REQ-12、REQ-17、REQ-20 | US-07 |
| UC-12 | 填写外部问卷 | 参与者 | REQ-15 | US-25 |
| UC-13 | 查看报名状态与参与记录 | 参与者 | REQ-11、REQ-16 | US-13、US-14、US-15、US-26 |
| UC-14 | 接收站内通知 | 参与者 / 组织者 | REQ-13 | US-16、US-17 |
| UC-15 | 在活动详情页提问并查看回答 | 参与者 / 组织者 | REQ-14 | US-22 |
| UC-16 | 举报异常活动 | 参与者 / 组织者 | REQ-18 | US-18 |
| UC-17 | 发布调研或志愿活动 | 组织者 | REQ-01、REQ-02、REQ-18 | US-05 |
| UC-18 | 发布外部问卷入口 | 组织者 | REQ-01、REQ-02、REQ-15、REQ-18 | US-25 |
| UC-19 | 变更或撤销活动 | 组织者 | REQ-02、REQ-11、REQ-13、REQ-18 | US-26、US-16 |
| UC-20 | 查看报名名单 | 组织者 | REQ-08、REQ-12 | US-07、US-20 |
| UC-21 | 使用匿名候选池发起邀请 | 组织者 | REQ-17 | US-07 |
| UC-22 | 登记到场并确认活动完成 | 组织者 | REQ-16 | US-12、US-13 |
| UC-23 | 审核活动发布 | 平台运营者 | REQ-18 | US-18 |
| UC-24 | 处理举报 | 平台运营者 | REQ-18 | US-18 |
| UC-25 | 查看运营统计 | 平台运营者 | REQ-19 | US-19 |
| UC-26 | 导出名单并留痕 | 平台运营者 | REQ-12 | US-21 |
| UC-27 | 管理用户账号 | 平台运营者 | REQ-06、REQ-21 | US-27 |

## 4.2 非功能需求与 Issue 映射

| NFR Issue | 指标编号 | 关联故事 | 增量 | 负责人 |
| --- | --- | --- | --- | --- |
| #36 预约并发与性能验证 | NFR-P-01 ~ P-04 | US-03、US-08 | v0.2 | 冯昊天 |
| #37 个人隐私保护与信息复用边界 | NFR-S-01 ~ S-05 | US-02、US-20、US-21 | v0.3 | 冯昊天 |
| #38 可用性与外部依赖容错 | NFR-A-01 ~ A-05 | US-17、US-23 | v0.3 | 冯昊天 |

三条 NFR 的验收由本矩阵维护者负责，代码实现随关联功能 Issue 交付。

## 5. 需求 → 用例 → 模型元素

### 5.1 分析类

| 模型元素 | 分析类 | 关联需求 | 关联用例 |
| --- | --- | --- | --- |
| C01 | 用户账号 | REQ-03、REQ-06、REQ-21 | UC-01、UC-02、UC-03、UC-17、UC-27 |
| C02 | 角色与资格 | REQ-06、REQ-21 | UC-01、UC-02、UC-17、UC-27 |
| C03 | 参与者档案 | REQ-03、REQ-07、REQ-12、REQ-15、REQ-17 | UC-03、UC-06、UC-07、UC-10、UC-11、UC-12、UC-20、UC-21 |
| C04 | 可参与时段 | REQ-03、REQ-07、REQ-20 | UC-03、UC-06、UC-07、UC-08、UC-10 |
| C05 | 组织者资格申请 | REQ-06、REQ-21 | UC-27 |
| C06 | 参与机会 | REQ-01、REQ-02、REQ-04、REQ-05、REQ-08、REQ-09、REQ-11、REQ-12、REQ-15、REQ-17、REQ-18、REQ-19 | UC-04、UC-05、UC-06、UC-07、UC-08、UC-09、UC-10、UC-11、UC-12、UC-15、UC-16、UC-17、UC-18、UC-19、UC-20、UC-21、UC-22、UC-23、UC-24、UC-25、UC-26 |
| C07 | 机会模板 | REQ-02、REQ-08、REQ-09、REQ-12、REQ-15、REQ-17、REQ-18 | UC-05、UC-07、UC-10、UC-11、UC-17、UC-18、UC-19、UC-20、UC-21 |
| C08 | 机会时段 | REQ-04、REQ-05、REQ-08、REQ-12、REQ-20 | UC-04、UC-05、UC-07、UC-08、UC-09、UC-10、UC-11、UC-19、UC-22、UC-26 |
| C09 | 外部问卷入口 | REQ-02、REQ-15、REQ-18 | UC-12、UC-18、UC-23 |
| C10 | 报名记录 | REQ-03、REQ-08、REQ-09、REQ-11、REQ-12、REQ-16、REQ-20 | UC-07、UC-08、UC-09、UC-10、UC-11、UC-13、UC-19、UC-20、UC-22、UC-26 |
| C11 | 定向邀请 | REQ-09、REQ-13、REQ-17 | UC-10、UC-11、UC-14、UC-21 |
| C12 | 候补记录 | REQ-08、REQ-09、REQ-20 | UC-09、UC-10 |
| C13 | 到场记录 | REQ-11、REQ-16 | UC-13、UC-22 |
| C14 | 参与记录 | REQ-11、REQ-16、REQ-19 | UC-13、UC-22、UC-25 |
| C15 | 隐私披露授权 | REQ-12 | UC-07、UC-10、UC-11、UC-20、UC-26 |
| C16 | 审计记录 | REQ-12、REQ-18、REQ-21 | UC-20、UC-23、UC-24、UC-26、UC-27 |
| C17 | 站内通知 | REQ-09、REQ-13、REQ-14、REQ-18 | UC-10、UC-11、UC-14、UC-15、UC-19、UC-23、UC-24 |
| C18 | 邮件投递任务 | REQ-13 | UC-14 |
| C19 | 活动问答 | REQ-14 | UC-15 |
| C20 | 举报 | REQ-18 | UC-16、UC-24 |
| C21 | 治理处置记录 | REQ-06、REQ-18、REQ-21 | UC-23、UC-24、UC-27 |
| C22 | 运营统计快照 | REQ-19 | UC-25 |
| C23 | 第三方身份绑定 | REQ-06、REQ-10 | UC-02 |

### 5.2 状态模型

| 模型元素 | 状态或迁移 | 关联需求 | 关联用例 |
| --- | --- | --- | --- |
| S-OPP-DRAFT | C06 草稿 | REQ-01、REQ-02 | UC-17、UC-18 |
| S-OPP-PENDING | C06 待审核 | REQ-02、REQ-18 | UC-17、UC-18、UC-23 |
| S-OPP-REJECTED | C06 已驳回 | REQ-02、REQ-18 | UC-17、UC-18、UC-23 |
| S-OPP-RECRUITING | C06 招募中 | REQ-01、REQ-04、REQ-05、REQ-18 | UC-04、UC-05、UC-19、UC-23 |
| S-OPP-IN-PROGRESS | C06 进行中 | REQ-08、REQ-16 | UC-07、UC-19、UC-22 |
| S-OPP-ENDED | C06 已结束 | REQ-11、REQ-16 | UC-13、UC-19、UC-22 |
| S-OPP-WITHDRAWN | C06 已撤销及历史保留 | REQ-02、REQ-11、REQ-18 | UC-19、UC-24 |
| S-APP-PENDING | C10 待确认 | REQ-08、REQ-12 | UC-07、UC-20 |
| S-APP-CONFIRMED | C10 已确认 | REQ-08、REQ-17 | UC-07、UC-11、UC-20 |
| S-APP-REJECTED | C10 已拒绝 | REQ-08 | UC-07、UC-20 |
| S-APP-EXPIRED | C10 已过期 | REQ-08、REQ-09 | UC-07、UC-10、UC-20 |
| S-APP-CANCELLED | C10 已取消 | REQ-08、REQ-09 | UC-07、UC-09、UC-10 |
| S-APP-COMPLETED | C10 已完成 | REQ-11、REQ-16 | UC-13、UC-22 |
| S-APP-ABSENT | C10 缺席 | REQ-11、REQ-16 | UC-13、UC-22 |
| S-APP-INVALIDATED | C10 已失效 | REQ-11、REQ-18 | UC-13、UC-19、UC-24 |
| S-ACCOUNT-NORMAL | C01 正常 | REQ-06、REQ-21 | UC-01、UC-02、UC-27 |
| S-ACCOUNT-BANNED | C01 已封禁 | REQ-06、REQ-21 | UC-02、UC-27 |
| S-APPLICATION-SUBMITTED | C05 已提交 | REQ-06、REQ-21 | UC-27 |
| S-APPLICATION-PENDING | C05 待审核 | REQ-06、REQ-21 | UC-27 |
| S-APPLICATION-APPROVED | C05 已通过 | REQ-06、REQ-21 | UC-27 |
| S-APPLICATION-REJECTED | C05 已驳回 | REQ-06、REQ-21 | UC-27 |
| S-ROLE-UNASSIGNED | C02 未授予 | REQ-06、REQ-21 | UC-01、UC-02、UC-27 |
| S-ROLE-GRANTED | C02 已授予 | REQ-06、REQ-21 | UC-17、UC-27 |
| S-ROLE-REVOKED | C02 已收回 | REQ-06、REQ-21 | UC-27 |
| S-INV-PENDING | C11 待接受 | REQ-13、REQ-17 | UC-11、UC-21 |
| S-INV-ACCEPTED | C11 已接受 | REQ-09、REQ-17 | UC-11、UC-21 |
| S-INV-REJECTED | C11 已拒绝 | REQ-09、REQ-17 | UC-11、UC-21 |
| S-INV-EXPIRED | C11 已过期 | REQ-09、REQ-13、REQ-17 | UC-11、UC-21 |
| S-INV-INVALID | C11 已失效 | REQ-09、REQ-17 | UC-11、UC-21 |
| S-REPORT-PENDING | C20 待处理 | REQ-18 | UC-16、UC-24 |
| S-REPORT-MERGED | C20 已合并 | REQ-18 | UC-16、UC-24 |
| S-REPORT-PROCESSING | C20 处理中 | REQ-18 | UC-24 |
| S-REPORT-CONFIRMED | C20 已成立 | REQ-18 | UC-24 |
| S-REPORT-DISMISSED | C20 不成立 | REQ-18 | UC-24 |

### 5.3 顺序模型

| 模型元素 | 图名 | 对应用例 | 关联需求 |
| --- | --- | --- | --- |
| SQ-01 | `sequence-account-register.puml` | UC-01 注册平台账号 | REQ-06 |
| SQ-02 | `sequence-login.puml` | UC-02 登录系统 | REQ-06、REQ-10 |
| SQ-03 | `sequence-profile-update.puml` | UC-03 维护个人偏好档案 | REQ-03 |
| SQ-04 | `sequence-opportunity-search.puml` | UC-04 浏览与筛选活动 | REQ-01、REQ-04 |
| SQ-05 | `sequence-opportunity-detail.puml` | UC-05 查看活动详情 | REQ-04、REQ-05、REQ-12 |
| SQ-06 | `sequence-match-recommendation.puml` | UC-06 查看匹配推荐 | REQ-03、REQ-07、REQ-20 |
| SQ-07 | `sequence-registration.puml` | UC-07 报名参与活动 | REQ-03、REQ-08、REQ-12、REQ-20 |
| SQ-08 | `sequence-schedule-conflict.puml` | UC-08 拦截时段冲突报名 | REQ-20 |
| SQ-09 | `sequence-cancel-registration.puml` | UC-09 取消报名 | REQ-08、REQ-09 |
| SQ-10 | `sequence-waitlist.puml` | UC-10 加入候补队列 | REQ-08、REQ-09、REQ-12、REQ-20 |
| SQ-11 | `sequence-invitation-accept.puml` | UC-11 接受定向邀请 | REQ-12、REQ-13、REQ-17、REQ-20 |
| SQ-12 | `sequence-survey-redirect.puml` | UC-12 填写外部问卷 | REQ-15 |
| SQ-13 | `sequence-participation-record.puml` | UC-13 查看报名状态与参与记录 | REQ-11、REQ-16 |
| SQ-14 | `sequence-notification-delivery.puml` | UC-14 接收站内通知 | REQ-13 |
| SQ-15 | `sequence-qa.puml` | UC-15 在活动详情页提问并查看回答 | REQ-14 |
| SQ-16 | `sequence-report-submit.puml` | UC-16 举报异常活动 | REQ-18 |
| SQ-17 | `sequence-publish-opportunity.puml` | UC-17 发布调研或志愿活动 | REQ-01、REQ-02、REQ-18 |
| SQ-18 | `sequence-publish-survey.puml` | UC-18 发布外部问卷入口 | REQ-01、REQ-02、REQ-15、REQ-18 |
| SQ-19 | `sequence-change-opportunity.puml` | UC-19 变更或撤销活动 | REQ-02、REQ-11、REQ-13、REQ-18 |
| SQ-20 | `sequence-application-list.puml` | UC-20 查看报名名单 | REQ-08、REQ-12 |
| SQ-21 | `sequence-candidate-invitation.puml` | UC-21 使用匿名候选池发起邀请 | REQ-13、REQ-17 |
| SQ-22 | `sequence-attendance-completion.puml` | UC-22 登记到场并确认活动完成 | REQ-11、REQ-16 |
| SQ-23 | `sequence-admin-review.puml` | UC-23 审核活动发布 | REQ-18 |
| SQ-24 | `sequence-report-handling.puml` | UC-24 处理举报 | REQ-18 |
| SQ-25 | `sequence-operation-statistics.puml` | UC-25 查看运营统计 | REQ-19 |
| SQ-26 | `sequence-privacy-export.puml` | UC-26 导出名单并留痕 | REQ-12、NFR-03、NFR-07 |
| SQ-27 | `sequence-account-governance.puml` | UC-27 管理用户账号 | REQ-06、REQ-21 |

### 5.4 已有需求阶段模型

| 模型元素 | 图名 | 关联需求 | 关联用例 |
| --- | --- | --- | --- |
| UC-MODEL | `use-case.puml` | REQ-01 ~ REQ-21 | UC-01 ~ UC-27 |
| ACT-REG | `activity-registration-lock.puml` | REQ-08、REQ-20 | UC-07、UC-08、UC-20 |
| ACT-WAIT | `activity-waitlist.puml` | REQ-08、REQ-09、REQ-12、REQ-20 | UC-09、UC-10、UC-20 |
| ACT-PRIV | `activity-privacy-export.puml` | REQ-12 | UC-07、UC-20、UC-26 |

### 5.5 类图核心用例覆盖检查

| 用例 | 主要分析类 |
| --- | --- |
| UC-01 注册平台账号 | C01、C02 |
| UC-02 登录系统 | C01、C02、C23 |
| UC-03 维护个人偏好档案 | C01、C03、C04 |
| UC-04 浏览与筛选活动 | C06、C08 |
| UC-05 查看活动详情 | C06、C07、C08 |
| UC-06 查看匹配推荐 | C03、C04、C06 |
| UC-07 报名参与活动 | C03、C04、C06、C07、C08、C10、C15 |
| UC-08 拦截时段冲突报名 | C04、C06、C08、C10 |
| UC-09 取消报名 | C06、C08、C10、C12 |
| UC-10 加入候补队列 | C03、C04、C06、C07、C08、C10、C11、C12、C15、C17 |
| UC-11 接受定向邀请 | C03、C06、C07、C08、C10、C11、C15、C17 |
| UC-12 填写外部问卷 | C03、C06、C09 |
| UC-13 查看报名状态与参与记录 | C10、C13、C14 |
| UC-14 接收站内通知 | C11、C17、C18 |
| UC-15 在活动详情页提问并查看回答 | C06、C17、C19 |
| UC-16 举报异常活动 | C06、C20 |
| UC-17 发布调研或志愿活动 | C01、C02、C06、C07 |
| UC-18 发布外部问卷入口 | C06、C07、C09 |
| UC-19 变更或撤销活动 | C06、C07、C08、C10、C17 |
| UC-20 查看报名名单 | C03、C06、C07、C10、C15、C16 |
| UC-21 使用匿名候选池发起邀请 | C03、C06、C07、C11 |
| UC-22 登记到场并确认活动完成 | C06、C08、C10、C13、C14 |
| UC-23 审核活动发布 | C06、C09、C16、C17、C21 |
| UC-24 处理举报 | C06、C16、C17、C20、C21 |
| UC-25 查看运营统计 | C06、C14、C22 |
| UC-26 导出名单并留痕 | C06、C08、C10、C15、C16 |
| UC-27 管理用户账号 | C01、C02、C05、C16、C21 |

## 6. 缺口与待确认

1. **需求条目已补登**：REQ-17 ~ REQ-20 与发现 F-11 已在 `findings.md` 补登；后续如发现编号调整，以 `findings.md` 与本文档同步为准。
2. **F-11 覆盖范围**：F-11（运营侧缺少治理手段）统一支撑 REQ-18 审核举报、REQ-19 去标识化统计、REQ-20 时段冲突拦截，证据为 A1-Q1/Q2/Q3/Q8/Q9 与 A2-Q7/Q8。
3. **通知能力依赖**：US-07、US-11 在 v0.2 交付，只通过平台内列表与状态呈现结果，不依赖 v0.3 的 REQ-13 通知能力；通知在 v0.3 由 US-16、US-17 补齐。
4. **用例层已补齐**：UC-01 ~ UC-27 已随 SRS v1.0 建立映射，见 §3 与 §4.1；用例图见 `models/use-case.puml`（Issue #44）；测试用例（TC）仍待设计阶段补全。
5. **REQ-21 与 US-27**：平台账号与角色治理原只有需求条目，现已在 `findings.md` §4 F-11 团队推断与 §6.3、`user-stories.md` 中补登 F-11（A1-Q9）与 US-27，本矩阵新增对应行。
6. **角色口径**：UC-15 正文含参与者与组织者（组织者回复），§4.1 角色列按用例正文记为「参与者 / 组织者」。

## 7. 维护规则

- 新增或删除用户故事时，必须同步更新本矩阵第 3、4 节。
- 新增或删除用例时，必须同步更新第 3 节的用例列、第 4 节的覆盖用例列、第 4.1 节与 `models/use-case.puml`。
- 新增或删除分析类、状态、顺序图时，必须同步更新第 5 节、`analysis-model-index.md` 和对应 `.puml` / `.svg`。
- 新增或删除故事 Issue 时，必须同步更新第 3 节的故事 Issue 列与 `issue-drafts.md`。
- 需求条目编号一旦进入基线评审，不重排、不复用；作废的条目保留并标注状态。
- 每条用户故事至少保留一条证据来源；证据被推翻时，故事必须重新评审。
