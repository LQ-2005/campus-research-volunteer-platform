# 研愿数据库设计

**状态**　提议中　｜　**作者**　张纪昆　｜　**任务**　[#59](https://github.com/LQ-2005/campus-research-volunteer-platform/issues/59)　｜　**决策**　[ADR-003](adr/ADR-003.md)

## 1. 范围和读图方法

依据 [SRS v1.0 第 9、10 节](../requirements/SRS-v1.0.md)、[用户故事](../requirements/user-stories.md)和[分析类图](../../models/analysis-class.svg)设计 PostgreSQL 逻辑模型。模块归属按[架构 PR #62](https://github.com/LQ-2005/campus-research-volunteer-platform/pull/62)，接口编号按[契约 PR #61](https://github.com/LQ-2005/campus-research-volunteer-platform/pull/61)。两份 PR 的方案仍在评审，核对结果见第 6 节。

[查看完整 SVG](../../models/database-er.svg) · [PlantUML 源文件](../../models/database-er.puml)

![以账号、参与机会和报名为主线的 23 个核心实体](../../models/database-er.svg)

图按阅读主题分组，写入权限按下表的 M01～M08 划分。跨模块变更由应用服务在同一事务内调用各模块的公开操作。图中省略的外键和辅助表在下文列出。

- 默认主键为 `id uuid`。共享主键、复合主键单独标出。`→` 表示外键，省略目标列时指向主键。`?` 表示可空。业务主外键、状态及唯一键各列默认非空。历史数据被引用时限制删除，撤销和失效保留原标识。
- 时间用 `timestamptz`，接口用 RFC 3339。时段采用左闭右开区间，要求 `starts_at < ends_at`。所有截止判断取锁后数据库当前时间，等于截止点即失效。
- 状态用 `text` 加枚举值检查，开关用 `boolean`，容量和计数用非负整数。单行规则用 `CHECK`，跨行去重用唯一索引，跨表状态规则依靠统一加锁顺序与事务复核。

## 2. 核心逻辑表与分析类对应

### M01 账号与偏好

| 分析类 | 表 | 关系、关键字段与约束 |
| --- | --- | --- |
| C01 用户账号 | `account` | 规范化邮箱 `email_key?` 非空时唯一。记录 `display_name?`（可选注册昵称）、`password_hash?`、`email_verified_at?`、`mail_enabled`、`status`（ACTIVE / BANNED）。邮箱登录须有密码摘要，GitHub 登录可无本地密码。 |
| C02 角色与资格 | `role_assignment` | 主键 `(account_id → account, role)`。记录授予状态及生效时间。普通账号具有参与者能力，组织者资格须经审核，运营账号独立。授予与收回历史见 C21。 |
| C03 参与者档案 | `profile` | 主键 `account_id → account`，每个账号至多一份。保存姓名、学号、班级、年级、专业及必要联系字段。完整度按必填项计算。 |
| C04 可参与时段 | `availability` | `account_id → profile`，记录起止时间和可用标记。替换时锁定账号，同一档案的时段不得重叠，相邻允许。 |
| C05 组织者资格申请 | `organizer_request` | `applicant_id → account`，申请说明、提交时间、状态。对待审核行按申请人建唯一索引。自 v0.1 起，审核结果、角色变更与处置记录同事务提交。 |
| C23 第三方身份绑定 | `oauth_identity` | `account_id → account`，提供方、外部稳定标识、绑定及解绑时间。有效绑定的 `(provider, subject)` 唯一。禁止凭同名邮箱自动合并账号，表中不保存 OAuth 令牌。 |

`profile_tag` 以 `(account_id → profile, kind, tag)` 为主键，分别存兴趣与技能。封禁立即使会话失效，资格收回保留既有处置依据。

### M02 机会管理

| 分析类 | 表 | 关系、关键字段与约束 |
| --- | --- | --- |
| C06 参与机会 | `opportunity` | `owner_id → account`，标题、描述、类型 `kind`、发布状态、报名截止时间 `deadline_at`、资格与物品要求、确认模式 `mode?`、容量 `capacity?`、占用数 `occupied`。M02 管上限，M03 通过受控操作变更占用。 |
| C07 机会模板 | `template` | 主键 `opportunity_id → opportunity`，每个机会一份生效配置。记录正整数模板版本（字段或披露规则变更时递增）、匿名候选池开关 `candidate_pool`。随机会创建，发布时核对完整性。 |
| C08 机会时段 | `schedule` | `opportunity_id → opportunity`，起止时间、地点。相同机会的相同起止时间唯一，时长由区间计算。 |
| C09 外部问卷入口 | `survey_entry` | 主键 `opportunity_id → opportunity`。校验 HTTP(S) 链接、目标人群，截止时间取 C06。详情仅返回入口可见标记。仅 SURVEY-02 经目标人群、截止时间及协议校验后返回地址。 |
| C19 活动问答 | `question` | `opportunity_id → opportunity`、`author_id → account`、`answered_by? → account`，记录问题、回答、可见状态和时间。仅本活动组织者回答。截止后不可提问，历史问答仍可查。 |

`template_field` 以 `(opportunity_id → template, purpose, field_code)` 为主键，每行声明一个发布必填项、报名必填项或可披露字段。扩大披露范围须重新审核，既有授权不自动扩大。

- a 类调研、志愿活动（RESEARCH / VOLUNTEER）发布时至少有一个时段，容量非空且为正，`0 ≤ occupied ≤ capacity`。同一活动共享容量，一次报名覆盖全部时段。创建或修改报名截止时间时须晚于当前时间，且始终不晚于最早时段开始。到点停止新报名、入队、发邀和提问。默认 REVIEW，可选 DIRECT。调研模板包含知情同意、数据用途和保密说明。
- b 类 SURVEY 发布时必须有一个入口，容量和确认模式为空，占用为零。禁止创建站内报名、邀请、候补和到场记录。平台不保存问卷题目、答卷、录音或实验数据。
- 发布事务按类型检查子表，v0.1 允许直接发布，v0.3 执行发布审核。活动开始后禁止组织者变更或自行撤销。

### M03 匹配报名与 M04 候补

| 分析类 | 表 | 关系、关键字段与约束 |
| --- | --- | --- |
| C10 报名记录 | `application` | `opportunity_id → opportunity`、`participant_id → account`，状态、提交时间 `submitted_at`、所用模板版本、审核截止 `deadline?`、终止原因。对 PENDING / CONFIRMED 行按 `(opportunity_id, participant_id)` 建部分唯一索引。 |
| C11 定向邀请 | `invitation` | `opportunity_id → opportunity`、`invitee_id → account`、唯一 `application_id? → application`。记录发送时间、有效期、去标识摘要和状态。`expires_at` 晚于发送时间。PENDING 行按 `(opportunity_id, invitee_id)` 唯一。 |
| C12 候补记录 | `waitlist_entry` | `opportunity_id → opportunity`、`participant_id → account`、唯一 `application_id? → application`。记录 `ticket bigint`、入队时间、状态、顺延原因。`(opportunity_id, ticket)` 唯一，WAITING 行按 `(opportunity_id, participant_id)` 唯一。 |

- `application_value` 主键为 `(application_id → application, field_code)`。每行保存提交时的一项必要值，联系方式加密存储。档案变更不覆盖快照。匹配结果按最新档案计算。
- WL-01 入队尚无报名主键。用 `waitlist_consent(waitlist_id → waitlist_entry, template_version, granted_at)` 暂存本次授权，以候补 ID 为主键。用 `waitlist_field(waitlist_id → waitlist_consent, field_code, encrypted_value?, allowed)` 逐项保存快照与授权范围，前两列组成主键。排队期间禁止披露。M04 管理队列，M08 管理授权。
- 补位时复核资格、时段、当前必填项和原授权。缺失授权或新增必需披露项未获同意时，记录原因、结束该次排队并顺延。成功时在同一事务写入 C10、`application_value`、C15 及授权字段，保留原始授权时刻和版本，不得扩大范围。转入报名、退出或失效时删除候补临时数据。
- `candidate_ref` 用随机 UUID 作为活动内候选标识，`(opportunity_id → opportunity, account_id → account)` 唯一。仅候选池开启时返回去标识摘要。发邀请时按当前活动反查，拒绝跨活动复用标识。
- 仅 ACCEPTED 邀请、PROMOTED 候补关联生成的报名。转入时校验活动和本人一致，两个来源互斥。WAITING 不占名额。原始票号在活动锁内通过序列分配，允许空号。`position` 按该活动仍在 WAITING 的票号升序从 1 计算，退出无需批量改号。
- `promotion_event` 记录 `opportunity_id → opportunity`、释放来源、状态、创建时间和处理结果。释放事件的 `application_id? → application`、`invitation_id? → invitation` 恰有一个非空，各自唯一。一次释放最多产生一个补位事件。扩容时每个新增席位也可产生一个事件，两个来源外键均为空，按 `(opportunity_id, change_id, seat_no)` 唯一，变更标识与席位序号均必填。消费流程见 [ADR-003](adr/ADR-003.md)。

### M05 通知与 M06 记录

| 分析类 | 表 | 关系、关键字段与约束 |
| --- | --- | --- |
| C17 站内通知 | `notification` | `recipient_id → account`，业务事件标识、类型、内容、创建时间和 `read_at?`。`(event_id, recipient_id)` 唯一，同一状态变更重放沿用原事件标识。 |
| C18 邮件投递任务 | `mail_outbox` | `notification_id → notification`，渠道、唯一 `delivery_key`、状态、尝试次数、下次重试时间、租约截止、服务商消息号及最近错误类别。`(notification_id, channel)` 唯一。 |
| C13 到场记录 | `attendance` | 主键 `application_id → application`，`recorder_id → account`、登记时间及结果 ATTENDED / ABSENT。仅活动组织者可对已确认报名分批登记，同一报名更新原行。 |
| C14 参与记录 | `participation` | 唯一 `application_id → application`，完成确认时间、失效时间及原因。经报名取得本人、活动与完成状态。撤销保留失效历史，缺席不计为完成。 |

v0.2 在“我的报名”和名单展示进展。v0.3 为应通知的变更同事务写 C17，已验证邮箱且开启邮件的收件人同时写 C18，提交后投递。邮件幂等键由稳定的业务事件、收件人和渠道确定，重试沿用原键。服务商受理和超时的处理见第 4 节。

ATT-01 只更新本批涉及的行。ATT-02 锁定活动，结束前或还有已确认者未登记时整批拒绝。完成确认时按到场结果将报名转为 COMPLETED 或 ABSENT，同事务生成参与记录。本人记录导出与运营者名单导出分开鉴权。

### M07 治理与 M08 审计

| 分析类 | 表 | 关系、关键字段与约束 |
| --- | --- | --- |
| C20 举报 | `report` | `opportunity_id → opportunity`、`reporter_id → account`、非空原因、状态、提交时间、`merged_into? → report`。未合并行按 `(opportunity_id, reporter_id)` 唯一。合并只能指向同一活动的原单，禁止自引用。 |
| C21 治理处置记录 | `decision` | `operator_id → account`、`report_id? → report`、`target_account_id? → account`、`request_id? → organizer_request`，保存动作、原因、结论和时间。按动作验证对象，禁止处置本人账号。 |
| C22 运营统计快照 | `metric_snapshot` | `(period_start, period_end, dimension, metric)` 唯一，保存聚合值、样本量、抑制标记。按期间从业务表重算，小样本低于配置阈值时隐藏结果，禁止保存个人明细。 |
| C15 隐私披露授权 | `disclosure` | 主键 `application_id → application`，记录授权时间 `granted_at`、可见阶段、保留截止 `retain_until` 和可空的撤回时间。要求 `retain_until > granted_at`。缺失授权时禁止披露。 |
| C16 审计记录 | `audit_event` | `actor_id → account`、`decision_id? → decision`、`application_id? → application`、`opportunity_id? → opportunity`，保存动作、发生时间、结果、原因、导出条数和请求标识。仅追加。 |

`decision_opportunity` 主键为 `(decision_id → decision, opportunity_id → opportunity)`，支持一次处置涉及多个机会。举报从 PENDING 或 IN_PROGRESS 进入 UPHELD、DISMISSED 或 MERGED。下架决定、活动撤销、相关记录失效、审计及对应通知在同一事务提交。

## 3. 索引、幂等与错误语义

主键和唯一约束已有索引时避免重复创建。常用关联从外键列开始建索引，分页追加 `id` 作为稳定排序键。以下是首批候选索引，迁移后用代表性数据和执行计划复核。

| 访问路径 | 索引与失败处理 |
| --- | --- |
| 机会列表、时段冲突 | `opportunity(status, kind, deadline_at, id)`、`schedule(opportunity_id, starts_at, ends_at)`、`application(participant_id, status, opportunity_id)`。任意一对时段重叠返回 `SCHEDULE_CONFLICT`。 |
| APP-01、LIST-01 | C10 有效报名唯一索引拦截重复并返回 `DUPLICATE_APPLICATION`。名单按 `(opportunity_id, status, submitted_at, id)` 查询。余量不足返回 `SEAT_FULL`。 |
| INV-01、WL-01 | C11 重复待处理邀请或已有报名返回 `STATE_CONFLICT`。C12 重复排队返回 `DUPLICATE_APPLICATION`。按 `(opportunity_id, ticket)` 扫描 WAITING 行。为待审核报名的 `deadline` 和待处理邀请的 `expires_at` 分别建部分索引。 |
| RPT-01、运营处理 | C20 重复举报返回 `DUPLICATE_REPORT`，`mergedInto` 指向原单。待处理列表按 `(status, created_at, id)` 分页。 |
| 通知、邮件、补位 | C17 按 `(recipient_id, created_at, id)` 查收件箱。C18 仅索引待发送的 `(next_attempt_at, id)`。补位事件按 `(opportunity_id, status, created_at, id)` 消费。 |
| 授权与审计 | C15 按 `(retain_until, application_id)` 清理。C16 按 `(opportunity_id, occurred_at, id)` 和 `(actor_id, occurred_at, id)` 追溯。 |

**请求幂等。** APP-01、APP-04、INV-01、INV-03、INV-04、LIST-02、WL-01、ATT-01、ATT-02、RPT-01、EXP-01、USR-02 共 12 项写操作使用 `idempotency_record`。主键为 `(actor_id → account, operation, resource_id, request_key)`，资源取目标活动、报名、邀请或账号，`request_key` 为客户端 UUID。

1. 鉴权后登记规范化请求摘要。并发同键依靠唯一约束等待首个事务结束。业务结果与幂等记录原子提交，回滚允许重新执行。
2. 同键同请求返回首次 HTTP 状态码和响应体，包括原批次 ID 和首次排队序号。变更请求体返回 `409 IDEMPOTENCY_KEY_REUSED`。只保留回放所需内容，禁止缓存联系方式、导出文件和登录凭据。
3. 保留至少 24 小时，过期清理后视为新请求。即使更换请求键，业务唯一约束和状态前置条件仍生效。

## 4. 数据保留、披露和异步投递

**采集。** APP-01、WL-01、INV-03 均校验当前 `templateVersion` 和本人明确提交的 `disclosureConsent=true`。版本过期返回 `409 STATE_CONFLICT`，未同意返回 `422 FIELD_INVALID`，不得写入部分结果。普通报名和接受邀请时同步保存报名快照、所示模板版本、授权时间及逐项范围。候补按第 2 节暂存，不能用入队或接受操作推定同意。

**披露。** `disclosure_field` 以 `(application_id → disclosure, field_code)` 为主键。可见字段取活动声明、个人授权、角色权限的交集。组织者只能查本人活动，其他参与者无权查联系方式。确认前任何角色均不可从名单或报名详情取得手机号、微信号、家庭住址。确认后还要核对有效参与状态、授权及截止时间。

**到期。** 按活动结束时间加配置保留期确定 `retain_until`，配置值待项目确认。撤销、授权撤回或到期时立即停止披露。到期返回 `contact=null` 和 `contactExpired=true`，无需等待清理任务。后台删除或不可逆脱敏报名快照中的联系字段，清除临时导出文件。账号档案独立管理，禁止从档案回填过期名单。保留不含联系方式的参与历史、授权范围、治理与审计依据。

**导出。** M07 治理负责导出任务，M08 审计负责字段授权和留痕。 `export_scope` 主键为 `(operator_id → account, opportunity_id → opportunity, field_code)`，记录权限有效期。`export_task` 用 UUID 主键，关联申请运营者与活动，保存状态和文件失效时间。`export_field(export_id → export_task, field_code)` 和 `audit_field(audit_id → audit_event, field_code)` 分别以两列作主键，区分申请和实际输出范围。

- EXP-01 仅允许已获授权的 ADMIN 提交。越权字段拒绝整次请求。生成和 EXP-02 下载时复查权限及每行授权，过期字段置空。已生成文件可能过时，下载时按当前权限重新生成或拒绝交付旧文件。
- 按[隐私活动图](../../models/activity-privacy-export.svg)记录操作人、时间、活动、字段范围、实际条数与结果。审计写入失败不得交付文件。越权访问返回 403，拒绝审计独立提交，防止随业务回滚丢失。日志和审计禁止记录联系方式原值。

**邮件。** 按[外部集成约束](../04-external-integrations.md)短事务认领到期 PENDING 任务，置 SENDING 后提交，再调用服务商。已受理置 SENT。确定未受理且可重试时从 FAILED 退避回 PENDING，永久失败或耗尽次数置 DEAD。超时、断连、无法判定受理的响应及发送租约异常到期均转待核对，暂停普通重试。

按原键或服务商消息号查证。仅在能证明未受理且可重试，或服务商保证同键去重且仍在有效窗口内时才可再次发送。无法查证则人工处理并记录结论。待发送、待核对任务不得提前清除，幂等证据覆盖重试和核对窗口。发送失败不回滚报名。

## 5. 三范式与迁移顺序

业务表按第三范式拆分。标签、时段、授权字段和处置对象逐行保存。复合键表里的非键属性依赖整个键。参与记录经报名关联账号与活动，名单按关联查询生成，无需复制账号现值。

| 保留的数据 | 原因与一致性措施 |
| --- | --- |
| `opportunity.occupied` | 有意冗余的计数，便于高并发时单行条件更新。每次和报名、邀请状态同事务写入，按 ADR-003 的等式对账。 |
| 报名值、授权及投递依据 | 保存当次事实，档案变化不应改写历史。仅保留业务需要的字段，按用途独立清理。 |
| `metric_snapshot` 统计快照 | 固定统计时点并降低反复聚合成本。按唯一维度重建，禁止反向驱动名额或资格判定。 |

后续 Flyway 分批迁移，先建被引用表和约束，再建引用表及查询索引。本次仅交付设计。

1. 建账号、角色、档案和身份表，验证邮箱规范化、身份唯一及有效资格。
2. 建机会、模板、时段、问卷和问答。验证类型互斥、正容量与时间边界。
3. 建报名及快照，再建邀请、候补、候补临时授权与快照、补位事件、披露授权和请求幂等表。验证部分唯一索引及占用数约束。
4. 建通知与 Outbox、到场及参与、举报及处置、审计与导出、统计表。跨表依赖就绪后补齐关联约束。
5. 在空库和前一版本库分别执行迁移、校验版本与约束。已有数据先排查重复、孤立外键和占用差额，再启用约束。按 ADR-003 的并发场景做集成验收。

## 6. 与架构和 API 的核对结论

| 事项 | 设计约定与验证事项 |
| --- | --- |
| 模块与类型 | 8 个模块覆盖 C01～C23。D-05 采用 UUID 和带时区时间戳。D-04 剩余名额同时扣除预占与确认。 |
| 活动与时段 | 活动共享容量，逐段检查冲突。OPP-03 / OPP-04 的 `deadline` 对应 C06 的 `deadline_at`。 |
| 邀请 D-01 / Q-02 | 发出即预占，接受时复核资格与时段，成功后预占转为已确认。 |
| 候补 D-02 / Q-02 | 从进入待组织者确认时起算，配置时长默认建议 24 小时，最晚到活动首次开始。WL-03 的 `promotionDeadline` 取对应报名的 `deadline`。 |
| 披露授权 | APP-01、WL-01、INV-03 均提交快照、模板版本及本人授权。补位不得扩大入队时的授权范围。 |
| 邮件 D-03 / Q-01、Q-03 | 账号级总开关。服务商同键去重窗口、受理状态查询能力及错误分类仍待验证。 |
