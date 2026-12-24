# 研愿平台构件级详细设计

**第 15 周评审初稿** · [#67](https://github.com/LQ-2005/campus-research-volunteer-platform/issues/67) · 负责人 付艺豪 · 评审人 罗强 · 基线 `2d29b77`

本稿覆盖八模块，重点说明 v0.1 的 18 个操作。首轮演示从普通用户申请组织者资格开始，到另一位用户检索并查看新发布的活动结束。审核未通过时，直接调用发布接口也必须失败。

| 阅读目标 | 位置 |
| --- | --- |
| 查看 UML 模型 | [设计类图](../../models/design-class.svg) · [构件图](../../models/component.svg) · [读图说明](#uml) |
| 确定模块职责与数据写入方 | [构件边界](#modules) |
| 实现并联调首轮流程 | [v0.1 用例](#flows) |
| 处理并发、授权和投递故障 | [关键业务机制](#rules) |
| 按接口编号定位控制器与用例 | [接口索引](#index) |
| 复核异常和待定事项 | [验收场景](#checks) |

## 1. 设计依据与调用规则

业务条件取自 [SRS §5–9](../requirements/SRS-v1.0.md)。领域对象沿用 [CRC 卡](../requirements/crc-cards.md) 的 C01～C23，状态转换参照[分析模型](../requirements/analysis-model-index.md)与[顺序图](../requirements/sequence-model-index.md)。模块写入边界依据[概要架构](architecture.md)和[数据库设计](database.md)。HTTP 字段与错误码见[接口契约](api-contract.md)、[OpenAPI](openapi.yaml)及[追溯表](api-traceability.md)。

Java 21 与 Spring Boot 3 组成一个后端进程，八个模块共享 PostgreSQL。包名参考尚未合并的 [PR #66](https://github.com/LQ-2005/campus-research-volunteer-platform/pull/66)。下文类名与方法签名是设计建议。Repository 表示持久化接口，具体由 JPA 或 Mapper 适配，框架选型留给后端评审。

1. Vue 页面调用 `/api/v1`。Spring Security 从会话建立 `Actor(accountId: UUID, roles: Set<Role>, entry: Entry)`。申请人、操作者和活动所有者均由服务端确定。页面隐藏按钮不能替代后端校验。
2. Controller 负责解析路径、查询参数与请求 DTO，调用应用服务并映射 HTTP 响应。成功时只序列化响应 DTO。控制器方法名沿用 OpenAPI 的 operationId。
3. Service 组织用例，调用实体规则、本模块 Repository 和其他模块的公开接口。Repository 只负责本模块数据。跨模块调用传标识、命令或只读快照，禁止直接写对方表。
4. 写服务开启本地事务，参与同一用例的必要写入加入该事务，失败整体回滚，提交后才能返回成功。查询在只读事务中完成。等待人工决定或外部服务响应期间不持有数据库锁。
5. 未登录访问受保护操作返回 `401 UNAUTHENTICATED`。角色或归属不符返回 `403 FORBIDDEN`，由 AuditService.recordDenied 独立留痕。可解析但字段不合法返回 `422 FIELD_INVALID`，状态冲突返回 `409 STATE_CONFLICT`。各操作允许的响应以 OpenAPI 为准。

下文以 UUID 表示资源标识，以 OffsetDateTime 表示时间点，`?` 表示可空。服务签名省略 HTTP 包装。跨模块接口由提供方的应用服务实现，未列出的辅助字段见数据库设计。

<a id="modules"></a>

## 2. 构件边界与领域类

[分析类图](../../models/analysis-class.puml)中的 23 个领域类均保留原 C 编号。下表列出在[设计类图](../../models/design-class.puml)中更名的 13 个类，其余 10 个沿用原名。C05 的实体名改为 OrganizerRequest，接口响应仍使用 OrganizerApplication。

| 编号 | 模块 | 业务对象 | 分析类 | 设计类 |
| --- | --- | --- | --- | --- |
| C03 | M01 | 参与者档案 | `ParticipantProfile` | `Profile` |
| C04 | M01 | 可参与时段 | `AvailabilityWindow` | `Availability` |
| C05 | M01 | 组织者资格申请 | `OrganizerApplication` | `OrganizerRequest` |
| C08 | M02 | 机会时段 | `OpportunitySchedule` | `Schedule` |
| C09 | M02 | 外部问卷入口 | `ExternalSurveyEntry` | `SurveyEntry` |
| C13 | M06 | 到场记录 | `AttendanceRecord` | `Attendance` |
| C14 | M06 | 参与记录 | `ParticipationRecord` | `Participation` |
| C15 | M08 | 隐私披露授权 | `PrivacyDisclosure` | `Disclosure` |
| C16 | M08 | 审计记录 | `AuditRecord` | `AuditEvent` |
| C18 | M05 | 邮件投递任务 | `MailDeliveryTask` | `MailOutbox` |
| C19 | M02 | 活动问答 | `QAThread` | `Question` |
| C21 | M07 | 治理处置记录 | `ModerationDecision` | `Decision` |
| C22 | M07 | 运营统计快照 | `OperationSnapshot` | `MetricSnapshot` |

### 2.1 M01 账号与偏好 · account

- AuthService 通过 AccountRepository 读写账号和角色。OAuthService 通过 OAuthIdentityRepository 解析外部身份。ProfileService 通过 ProfileRepository 统一保存档案和时段。
- AccountService 实现 AccountAccess，通过 AccountRepository 和 ProfileRepository 查询有效组织者资格及必要档案快照。M05 调用 updateNotificationPreferences 更新本人通知开关，邮箱验证通过后调用 confirmVerifiedEmail，由 M01 核验凭据归属并保存验证结果。
- OrganizerQualificationService 实现 QualificationAccess。listApplications(status, page, size) 通过 OrganizerRequestRepository 分页查询申请，applyDecision(id, decision) 更新申请并通过 AccountRepository 执行角色变更。M07 负责审核权限和决定，M01 加入同一事务。
- C01 Account 保存 id、emailKey、passwordHash?、status。C02 RoleAssignment 以 accountId 和 role 标识资格，记录状态与生效时间。C23 OAuthIdentity 用 provider 和 subject 定位有效绑定。
- C03 Profile 以 accountId 标识本人，C04 Availability 用 accountId 关联档案，保存 startAt、endAt、available。C05 OrganizerRequest 保存 applicantId、statement、submittedAt 和 status。

### 2.2 M02 机会管理 · opportunity

- OpportunityService 负责发布、变更和撤销。OpportunityQueryService 负责列表和详情。TemplateService 按类型提供默认模板，按活动保存生效版本。SurveyService 负责问卷入口。QuestionService 负责提问和回答。
- OpportunityRepository、ScheduleRepository、TemplateRepository、SurveyRepository、QuestionRepository 分别访问活动、时段、模板、外部入口和问答。
- `OpportunityAccess.getSnapshot(id)` 返回活动条件、时段及模板版本。`CapacityAccess` 提供带条件的计数更新，仅由 M03 的名额服务调用。`OpportunityGovernanceAccess` 执行 M07 的审核或下架决定。三者分别由 OpportunityQueryService 与 OpportunityService 实现，见[设计类图](#uml)。
- C06 Opportunity 持有 ownerId、kind、status、deadlineAt、capacity?、occupied、mode?。C07 OpportunityTemplate 保存 opportunityId、version 和披露配置。C08 Schedule 保存起止时间、地点。C09 SurveyEntry 保存目标人群及链接。C19 Question 关联提问人、回答人和活动。

### 2.3 M03 匹配报名 · application

ApplicationService 通过 ApplicationRepository 提交、取消及审核报名。InvitationService 通过 InvitationRepository 管理邀请。MatchService 查询推荐和匿名候选。EligibilityPolicy.checkEligibility(profile, opportunity) 根据档案快照和活动条件判断资格，供推荐、报名及邀请复核使用。ScheduleConflictPolicy.hasConflict(requested, confirmed) 逐段比较请求时段与已确认时段，首尾相接允许。两个规则类只判断输入，不查库、不修改名额。报名或接受邀请时，由调用服务按 §4.1 加锁并读取最新数据后再执行判断。SeatAllocationService 统一处理占额、转确认和释放。

C10 Application 保存 opportunityId、participantId、status、submittedAt、deadline?、模板版本。C11 Invitation 保存 opportunityId、inviteeId、expiresAt、status 和 applicationId?。通过 RegistrationAccess 提供有效报名查询，SeatAllocationService 实现 SeatAllocationAccess，向 M04 提供 handlePromotion(command)，向 M06 提供 complete(command)。两者都按 §4.1 锁序校验旧状态，通过 CapacityAccess.occupy 或 release 更新计数。完成时仅对实际退出占用集合的报名释放名额。M06 登记到场时不能直接更新报名表。

### 2.4 M04 候补 · waitlist

WaitlistService 通过 WaitlistRepository 管理 C12 WaitlistEntry 的 ticket、participantId、opportunityId、status 和顺延原因。WaitlistAccess 向用例协调方提供排队及优先权查询。释放事务登记 PromotionEvent，PromotionWorker 在提交后通过 PromotionEventRepository 取待处理事件。PromotionService 复核队首并调用 M03 办理补位。WaitlistService 通过 DisclosureAccess.saveTemporary 暂存入队授权。PromotionService 调用 SeatAllocationAccess.handlePromotion 后，用返回的报名 ID 调用 DisclosureAccess.transfer，复核模板版本并转换授权。两步和事件完成标记同事务提交，任一步失败全部回滚。退出或失效时调用 clearTemporary。

### 2.5 M05 通知 · notification

NotificationAccess 接收业务事件。NotificationService 通过 NotificationRepository 保存 C17 Notification 的 recipientId、内容和已读时间。NotificationPreferenceService 协调邮箱验证与通知偏好，账号字段由 M01 更新。OutboxService 通过 OutboxRepository 写 C18 MailOutbox，保存 notificationId、幂等键、状态、重试次数与下次尝试时间。MailDeliveryWorker 在提交后调用 MailGateway，投递结果单独落库。

### 2.6 M06 记录 · participation

AttendanceService 通过 M03 查询已确认报名，核对活动归属后调用 AttendanceRepository，以 applicationId 更新 C13 Attendance 的 recorderId、登记时间和结果。ParticipationService 通过 ParticipationRepository 维护 C14 Participation 的 applicationId、完成时间和失效原因，提供本人历史与导出。ParticipationAccess 只向统计提供所需数据。外部问卷不生成到场记录。

### 2.7 M07 治理 · governance

OrganizerReviewService、OpportunityReviewService、AccountGovernanceService 通过 GovernanceAccess 承接治理用例，分别调用 M01、M02 执行状态变更。DecisionRepository 保存 C21 Decision 的 operatorId、requestId?、动作、原因、结论与时间。ReportService 通过 ReportRepository 处理 C20 Report 的 reporterId、opportunityId、status 和 mergedInto?。

StatisticsService 通过 MetricSnapshotRepository 保存 C22 MetricSnapshot 的统计期间、维度、样本量与抑制标记。ExportService 通过 ExportAuthorizationAccess.checkScope 校验申请范围，调用 ExportTaskRepository.save 保存任务与有效期。生成和下载时通过 findById 读取任务，复核范围后由 DisclosureAccess.visibleFields 逐行过滤，调用 AuditAccess.record 保存实际字段与条数。拒绝路径见 §4.4。活动名单导出与 M06 的本人记录导出分开。

### 2.8 M08 审计 · audit

本模块无独立 HTTP 入口。DisclosureService 通过 DisclosureRepository 管理 C15 Disclosure 的 applicationId、grantedAt、retainUntil、revokedAt? 及候补临时授权。DisclosureService 实现 DisclosureAccess。普通报名和接受邀请时，M03 调用 grant 记录授权。M04 通过该接口暂存、转换或清理候补授权。visibleFields 读取报名授权后委托 DisclosurePolicy.filterFields 按角色、阶段与授权范围过滤字段。ExportAuthorizationService 实现 ExportAuthorizationAccess，通过 ExportScopeRepository 校验操作人、活动、字段和有效期。AuditService 实现 AuditAccess，通过 AuditEventRepository 追加 C16 AuditEvent 的 actorId、动作、对象、时间、结果及请求标识。

<a id="flows"></a>

## 3. v0.1 首轮用例实现

### 3.1 注册、登录与偏好维护

| 页面及入口 | 服务调用与成功输出 | 实现条件与失败路径 |
| --- | --- | --- |
| 注册 AUTH-01 | `AuthService.register(RegisterRequest): Me`，201 | 规范化账号，检查必填项和密码规则。同事务创建 account 与默认 PARTICIPANT 角色，重复账号映射为 409 DUPLICATE_ACCOUNT。 |
| 用户及运营登录 AUTH-02、AUTH-06 | `AuthService.login(LoginRequest, Entry): SessionInfo`，200 并设置 Cookie | 入口由路由指定。凭据错误 401 INVALID_CREDENTIALS，封禁 403 ACCOUNT_BANNED，入口错配 403 ADMIN_ENTRY_REQUIRED。失败不得创建会话。 |
| 导航栏 AUTH-07、AUTH-03 | `AuthService.current(actor): Me`，200。 `logout(session?): void`，204 | 从当前账号读取有效角色及档案完成标记。退出时销毁会话，重复退出仍返回 204。 |
| 偏好页 PROF-01、PROF-02 | `ProfileService.getProfile(actor): Profile` 和 `updateProfile(actor, ProfileUpdateRequest): Profile`，200 | 只读写本人。basic、interests、skills、availability 必填，服务端计算 profileCompleted。倒置或重叠返回 422 TIME_RANGE_INVALID，相邻可接受。 |

保存偏好时锁定本人账号，更新 profile 与兴趣、技能关联，整体替换 availability。任一步失败保留旧档案。后续预填读取新快照，已提交报名中的快照保持原值。参见 [UC-03 顺序图](../../models/sequence-profile-update.svg)。

### 3.2 组织者资格申请与审核 · UC-27

**页面路径**　个人中心申请资格 → 运营工作台处理申请 → 个人中心刷新角色。参见[资格状态图](../../models/state-organizer-application.svg)。

| 入口 | Controller → Service | 数据访问和成功返回 |
| --- | --- | --- |
| ROLE-01 | OrganizerApplicationController → `OrganizerQualificationService.apply(actor, OrganizerApplicationCreateRequest)` | OrganizerRequestRepository.save 写 organizer_request，201 OrganizerApplication。 |
| ROLE-02 | OrganizerApplicationController → `OrganizerQualificationService.latest(actor)` | 按本人及提交时间取最近一次申请，200 OrganizerApplication。无申请返回 404 RESOURCE_NOT_FOUND。 |
| ROLE-03 | OrganizerReviewController → `OrganizerReviewService.list(actor, status, page, size)` | 运营者通过 QualificationAccess 分页读申请，200 PageOfOrganizerApplications。 |
| ROLE-04 | OrganizerReviewController → `OrganizerReviewService.decide(actor, applicationId: UUID, OrganizerApplicationDecisionRequest)` | M01 更新资格，M07 记处置，M08 记审计，200 OrganizerApplication。 |

**事务 A，提交申请。** 校验 statement，申请人取自 Actor。建立 PENDING 记录，按申请人唯一的待审索引兜底。重复提交返回 409 STATE_CONFLICT。提交完成即结束事务，人工审核另起请求。

**事务 B，作出决定。**

1. 检查运营入口和 ADMIN 权限，禁止处置本人。decision 只接受 APPROVE 或 REJECT。驳回缺少 reason 返回 422 FIELD_INVALID。
2. 通过 M01 读取申请并锁定相关账号与申请，复核申请归属和 PENDING 状态。已处理返回 409 STATE_CONFLICT。
3. M01 将申请更新为 APPROVED 或 REJECTED。仅批准时通过 AccountRepository 赋予 ORGANIZER，保留 PARTICIPANT。M07 保存 decision，M08 追加 audit_event。
4. 必要写入全部成功后提交。若审计写入失败，申请仍为待审，账号不获得新角色。用户刷新 ROLE-02 和 AUTH-07 后看到结论与有效角色。

### 3.3 活动发布 · UC-17、UC-19

**页面路径**　发布页选择调研或志愿类型 → 加载模板 → 提交 → 在「我的发布」查看结果。参见[发布顺序图](../../models/sequence-publish-opportunity.svg)。

| 入口 | 服务签名 | 数据与页面反馈 |
| --- | --- | --- |
| TPL-01 | `TemplateService.getTemplate(type): Template` | 按类型返回字段、必填与披露规则。此时没有活动 ID，不写活动实例模板。 |
| OPP-03 | `OpportunityService.publish(actor, OpportunityCreateRequest): OpportunityDetail` | 成功返回 201 和新活动 ID，页面打开详情。 |
| OPP-07 | `OpportunityQueryService.listMine(actor, status, page, size): PageOfOpportunitySummaries` | 按当前组织者 ownerId 过滤，可按状态查询本人非公开活动。 |

**发布事务** 由 OpportunityService.publish 负责。控制器不接收客户端指定的 ownerId、occupied 或审核结果。

1. 通过 AccountAccess 核对当前组织者资格。无资格时返回 403 FORBIDDEN，独立记录拒绝，禁止写入活动。
2. TemplateService.validate 检查 type、title、description、deadline、schedules、capacity、applicationMode。调研还要求知情同意、数据用途和保密说明，缺失返回 422 FIELD_INVALID。问卷走 SURVEY-01。
3. 至少一个时段，每段满足 `startAt < endAt`，截止时间满足 `now < deadline ≤ min(startAt)`。倒置、相等或截止越界返回 422 TIME_RANGE_INVALID。所有时段共享活动容量。
4. OpportunityRepository.save 写 opportunity，ownerId 为当前账号，deadline 映射到 deadline_at，occupied 初值为 0。TemplateRepository.save 保存本次模板版本和字段配置，ScheduleRepository.saveAll 写入该活动全部时段。任何写入失败回滚三部分。
5. v0.1、v0.2 发布成功即 RECRUITING。v0.3 才进入 PENDING_REVIEW，由 UC-23 处理内容审核。资格审批与内容审核是两个独立的状态转换。

### 3.4 活动检索 · UC-04 / OPP-01

**页面路径**　机会列表 → 组合筛选 → 翻页。参见[检索顺序图](../../models/sequence-opportunity-search.svg)。

`OpportunityController.searchOpportunities → OpportunityQueryService.search(actor, filter): PageOfOpportunitySummaries → OpportunityRepository.search`。

- 输入为 type、keyword、timeFrom、timeTo、page、size。登录后可用，页面从第 1 页开始，每页请求 20 条。时间范围倒置返回 422 TIME_RANGE_INVALID，分页越界返回 422 FIELD_INVALID。
- 在同一只读查询流程内按可见状态 RECRUITING、IN_PROGRESS、ENDED 过滤。未满足匹配资格仍可检索公开活动。时段筛选用存在性判断，保证同一活动命中多个时段时只计一条。
- 先按是否结束分组，再按开始时间升序，建议以活动 ID 打破并列。总数与分页使用同一过滤条件。按本页活动 ID 批量取得所需时段摘要，避免逐行查询。空结果返回 200、空列表与零总数。
- 列表只返回摘要，禁止包含外部问卷地址和参与者联系方式。NFR-02 的验证规模为 500 条数据、每页 20 条、P95 不超过 800 ms，需由压测验证。

### 3.5 活动详情 · UC-05 / OPP-02

**页面路径**　列表卡片或历史链接 → 详情页。参见[详情顺序图](../../models/sequence-opportunity-detail.svg)。

`OpportunityController.getOpportunityDetail → OpportunityQueryService.getDetail(actor, opportunityId: UUID): OpportunityDetail`。服务在只读事务中按以下顺序组装结果。

1. OpportunityRepository.findById 查询活动和状态。不存在返回 404 RESOURCE_NOT_FOUND。对已下架的历史链接按契约返回状态，禁用报名，不能借此读取非公开资料。
2. ScheduleRepository 和 TemplateRepository 读取时段、资格、物品、知情同意及披露要求。对有容量的活动按 `capacity − occupied` 计算 remainingSeats，多时段不累加。无权查看的字段省略，允许展示但未填写的字段返回 null，页面显示「未提供」。
3. 已截止或下架时 viewerCanApply 为 false。v0.1 页面不开放报名提交。问卷只计算 surveyEntry 可见性，响应不得含真实 URL。用户点击入口后必须另行授权。

### 3.6 外部问卷 · UC-18、UC-12

- **发布页 SURVEY-01** 调用 `SurveyService.publish(actor, SurveyCreateRequest): OpportunityDetail`。校验组织者资格、标题、截止时间、surveyUrl 和 audience。缺少目标人群或空范围未显式确认 confirmAllAudience=true 返回 422 FIELD_INVALID。协议限 HTTP(S)，否则返回 422 LINK_PROTOCOL_INVALID。活动与 survey_entry 同事务写入，截止时间取活动字段，返回 201。问卷不写报名名额、候补或到场记录。
- **详情页 SURVEY-02** 调用 `SurveyService.resolveRedirect(actor, opportunityId): SurveyRedirect`。按本人档案重新核对目标人群、期限与协议。非目标用户返回 403 FORBIDDEN，已截止返回 409 STATE_CONFLICT，链接失效返回 422 LINK_PROTOCOL_INVALID。仅通过时返回 200，包含 redirectUrl 和 expiresAt。跳转由前端发起，答卷留在外部平台。

<a id="rules"></a>

## 4. 关键业务机制与失败处理

本章给出应用服务的事务边界与判定顺序。v0.1 启用身份、资格与拒绝审计。v0.2 启用报名、邀请、候补和披露控制，用户从本人报名及名单查看进展。v0.3 增加名单导出、站内通知和邮件任务。下列方法为内部设计签名，HTTP 操作见[接口索引](#index)。

**GitHub 授权（v0.2，AUTH-04/05）。** `OAuthService.authorize(): URI` 与 `handleCallback(state, code)`，均为 302。一次性 state 绑定发起会话。验证后按 provider、subject 查绑定，禁止凭同名邮箱自动合并。外部交互在事务外完成，账号和绑定成功落库后建会话。取消或 state 无效返回 401 OAUTH_FAILED，超过 10 秒返回 504 OAUTH_TIMEOUT。

### 4.1 报名防重与并发占额 · UC-07、08、09、20

**容量约束。** 参照 [ADR-003](adr/ADR-003.md) 和[报名活动图](../../models/activity-registration-lock.svg)。每个有名额的活动只维护一个 occupied。HELD、BOOKED 分别表示预占和已确认的业务含义，无需额外存储名额状态。

```text
occupied = 报名数(PENDING) + 报名数(CONFIRMED) + 邀请数(PENDING)
remainingSeats = capacity − occupied
0 ≤ occupied ≤ capacity
```

**请求重放与业务唯一性。** APP-01、APP-04、INV-01、INV-03、INV-04、LIST-02、WL-01、ATT-01、ATT-02、RPT-01、EXP-01、USR-02 使用 Idempotency-Key。鉴权后由应用服务在业务事务内登记 idempotency_record，键为操作者、操作、资源 ID 和客户端 UUID，另存规范化请求摘要。只保存回放所需结果，排除联系方式、凭据与导出文件。

| 情况 | 处理 |
| --- | --- |
| 同键并发 | 唯一约束使后到者等待。首次提交后，同摘要回放原 HTTP 状态码和响应体，包括批次 ID 或最初排队序号。首次回滚则允许重新执行。 |
| 同键改请求体 | 返回 409 IDEMPOTENCY_KEY_REUSED，不执行写操作。 |
| 换键或记录过期 | 记录至少保留 24 小时。过期清理后按新请求处理，仍检查有效报名、待处理邀请和候补资格。 |

**APP-01 的事务入口** 为 `ApplicationService.submit(actor, opportunityId: UUID, ApplicationCreateRequest, key: UUID)`。Controller 将成功结果映射为 201，返回 applicationId、status、remainingSeats、waitlistAvailable。

1. 使用 READ COMMITTED，按活动 → 参与者账号 → 报名、邀请或候补业务行加锁。同类多行按 UUID 升序锁定。按子记录找到活动后，持锁复核归属和当前状态。所有占额入口遵守相同顺序。
2. 核对招募状态与截止时间。锁定账号后**另发一条查询**读取本人已确认的全部时段。任意两段满足 `a.start < b.end && b.start < a.end` 即冲突，返回 409 SCHEDULE_CONFLICT 并指出冲突活动及时间。首尾相接允许。改期需锁定受影响的已确认参与者并重新检查。
3. EligibilityPolicy 核对资格，DisclosureService 核对快照、授权和模板版本。档案缺项、资格不符、未明确同意分别返回 422 PROFILE_INCOMPLETE、ELIGIBILITY_FAILED、FIELD_INVALID。模板过期返回 409 STATE_CONFLICT，要求重新查看并确认。APP-01、INV-03、WL-01 共用该输入约束。
4. 在活动锁内检查同一人是否已有有效报名、待处理邀请或 WAITING 资格。有效报名重复返回 409 DUPLICATE_APPLICATION，报名表另以活动和参与者的部分唯一索引兜底。禁止绕过邀请或队列另行占额。有待处理补位事件且仍有人排队时，先处理候补。
5. `SeatAllocationService.reserve(opportunityId, n): boolean` 通过 M02 CapacityAccess 执行条件更新，仅在 `occupied + n ≤ capacity` 时增加 n。单人报名 n 为 1。余量不足返回 409 SEAT_FULL，提示 waitlistAvailable=true。DIRECT 写 CONFIRMED，REVIEW 写 PENDING。保存报名、快照、授权、必要审计、适用通知和幂等结果后统一提交。后续写入或唯一约束失败时回滚计数。
6. 死锁或暂时性存储失败时整笔回滚，用原键有限重试。定期在同一快照复核容量等式，发现差额先暂停该活动的名额变更，核查明细并审计修复。

| 后续入口 | 旧状态与校验 | 原子结果 |
| --- | --- | --- |
| LIST-02 · ApplicationService.decide | 本活动组织者审核未过期的 PENDING，确认前重新检查时段 | 确认转 CONFIRMED，占用不变。冲突保留预占。拒绝转 REJECTED 并释放。 |
| APP-04 · ApplicationService.cancel | 本人、首次开始前、PENDING 或 CONFIRMED | 转 CANCELLED，释放一次。已开始或已撤销返回 409 STATE_CONFLICT。成功返回 200，异步补位未完成时省略 promotedWaitlistEntry。 |
| 审核超时 · SeatAllocationService.release | 只允许到期且仍为 PENDING 的报名 | 转 EXPIRED 并释放。审核、取消和超时并发时，持锁复核，只有实际退出占用集合的一次变更可以减一。 |

### 4.2 邀请预占与接受 · UC-21、11

组织者经 LIST-03 选择匿名候选，邀请由 InvitationService 处理。参见[发出邀请](../../models/sequence-candidate-invitation.svg)和[接受邀请](../../models/sequence-invitation-accept.svg)。INV-02 只读本人邀请，不改变有效期。

| 方法与入口 | 校验与持久化 | 成功结果及占用变化 |
| --- | --- | --- |
| `invite(actor, opportunityId, candidateIds, expiresAt, key)` · INV-01 | 查活动归属、候选池、截止与有效期，批内去重，按 §4.1 锁序逐人复核互斥关系。任一冲突返回 409 STATE_CONFLICT 并列出冲突候选，余量不足返回 409 SEAT_FULL。 | 全批同一事务写 PENDING 邀请，预占 n 席。201 返回 invitationIds、expiresAt、reservedSeats。任一失败整批回滚。 |
| `accept(actor, invitationId, request, key)` · INV-03 | 仅受邀本人，锁后复核 PENDING、有效期、资格、全部时段和授权。非本人返回 403。 | 同事务转 ACCEPTED 并创建唯一关联的 CONFIRMED 报名，净变化 0。201 返回 applicationId、status、seatReserved=true。 |
| `decline(actor, invitationId, key)` · INV-04 | 本人拒绝有效邀请，条件更新 PENDING → DECLINED。 | 200 返回 invitationId、status、releasedSeats，减一，不产生负面记录。 |
| `expire(invitationId, now)` · 定时或访问时触发 | 到期后禁止接受。两个入口共用 PENDING → EXPIRED 条件更新。 | 仅更新成功者释放一席。到期处理提交前仍计入占用。 |

**最后一席示例。** 容量 10、已占 9，发出一份邀请后占用 10。接受时若时段冲突，返回 409 SCHEDULE_CONFLICT，保留有效预占，用户可在到期前更正后换键重试。接受成功时待处理邀请减一、已确认报名加一，余量仍为 0。若到期处理先成功，接受返回 409 STATE_CONFLICT，details.reason 为 EXPIRED。访问触发到期时先提交到期与释放结果，再映射冲突响应，避免抛异常撤销释放。

### 4.3 候补入队与顺延 · UC-10、09、20

**入队与退出。** `WaitlistService.join(actor, opportunityId, request, key)` 在 WL-01 校验名额已满、尚未截止、资格和授权。队列允许时段重叠，补位时重新检查。仍有余量返回 409 STATE_CONFLICT，换键重复入队返回 409 DUPLICATE_APPLICATION。事务内保存 WAITING 记录、递增 ticket 及 M08 的 waitlist_consent、waitlist_field。201 返回 waitlistId、position、status，不占额、不披露。WL-02 退出转 CANCELLED，同步清理临时数据并返回 204。WL-03 按有效 ticket 顺序重算本人 position，原票号不变。

**事件产生。** 释放事务只有在旧状态条件更新确实改变一行时才扣减占用。仍可补位时在同一事务写 promotion_event，以来源报名或邀请 ID 唯一去重。扩容按活动、变更 ID 和新增席位序号去重。原事务失败时不会留下孤立事件。普通报名和新邀请不得抢占已留给队列的空位。

**单次处理。** PromotionWorker 调用 `PromotionService.promoteNext(opportunityId): PromotionResult`。每次事务只处理一位，结果决定是否继续。参见[候补活动图](../../models/activity-waitlist.svg)。

1. 锁活动，按创建时间、ID 选最早未完成事件。已完成事件重放无副作用。活动关闭、已经开始或无余量时终止无效事件。无队首则关闭事件，余量恢复公开分配。
2. 按 ticket 找 WAITING 队首，遵循 §4.1 的账号与业务行锁序重新确认队首，不跳过被锁者。退出者不得补位。重新核对资格、已确认时段以及当前模板必需字段。只沿用原授权，禁止自动扩大范围。
3. 资格失效、冲突或授权不足时，标记 EXPIRED，写明原因并清除临时快照。保留未完成事件，提交后另起事务处理下一位。存储故障应回滚重试，不能将故障当作候选人不合格。
4. 通过时由 M03 受控占一席，创建报名，M08 将有效授权和快照转入报名并清理临时数据。M04 写 PROMOTED、applicationId 和事件完成标记。同事务提交，崩溃回滚后可重放。
5. DIRECT 立即确认。REVIEW 进入 PENDING，WL-03 的 promotionDeadline 取报名 deadline。计算式为 `min(进入待审时刻 + 配置时长, 最早时段开始时间)`。24 小时仅为 Q-02 建议值。提前改期只能收紧期限。拒绝或超时通过新的释放事件继续顺延。


### 4.4 权限校验、字段披露与审计 · UC-27、07、10、11、20、26

权限判定按会话、角色、资源归属、业务状态、字段授权逐层收窄。对可变条件，在写事务取得锁后复核。仅信任服务端 Actor 与资源实际归属。前端按钮状态、客户端声明的账号和过往下载权限均不能代替本次判断。

| 生效版本与操作 | 允许范围 | 拒绝或过滤结果 |
| --- | --- | --- |
| v0.1 · ROLE-04、OPP-03 | 运营者通过独立入口审核。有效组织者仅以本人身份发布。 | 失效会话 401 UNAUTHENTICATED。角色或归属不符 403 FORBIDDEN，独立留痕。 |
| v0.2 · APP-04、INV-03/04、WL-02 | 分别校验报名人、受邀人、候补人是否为本人。 | 非本人返回 403，不改变记录或名额。 |
| v0.2 · LIST-01/02 | 依具体接口，本活动组织者和有权运营者查看脱敏名单，仅本活动组织者决定报名。 | 非本人活动的组织者不能读取名单。运营者不因可查看而获得决定权，差异见 §6.1。 |
| v0.3 · EXP-01/02 | 仅有有效范围授权的运营者申请和下载活动名单。REC-02 只导出本人的参与历史。 | 无范围或请求字段超范围返回 403 EXPORT_NOT_AUTHORIZED。文件未就绪返回 409 STATE_CONFLICT。 |

**字段过滤。** `DisclosurePolicy.filterFields(actor, application, requestedFields, now): FieldSet` 在序列化或生成文件前运行。可见字段取请求范围、模板声明、本人授权、角色许可与当前参与阶段允许项的交集。缺少授权时默认不可见。排队期间不披露。未确认参与时，任何角色均不得从名单或导出取得手机号、微信号或家庭住址。确认后仅从报名快照读取必要字段。

活动结束时间加配置保留期得到 retainUntil，时长待确认。撤销、撤回授权或到期即停止披露，不等待后台清理。超期名单返回 contact=null、contactExpired=true，导出联系方式列置空。清理任务删除或不可逆脱敏快照中的联系信息并清除临时文件，禁止从当前档案回填。

**导出与审计。** `ExportService.createTask(actor, opportunityId, fields, key)` 经 ExportAuthorizationAccess.checkScope 校验后保存 export_task 与 export_field，返回 202 和 exportId。生成与下载均复核权限。download 校验申请人、文件期限、字段授权和每行联系方式时效，必要时重新过滤生成 CSV，禁止直接返回失效前缓存。记录操作人、时间、活动、实际字段与条数，审计必要写入失败时不交付文件。参见[隐私授权与名单导出](../../models/activity-privacy-export.svg)。

成功操作调用 `AuditService.record(event)` 加入业务事务。越权路径先结束失败的业务事务，再由独立审计服务以单独事务调用 `recordDenied(actor, target, reason, requestId)`，只追加必要标识和拒绝原因。审计存储故障时仍拒绝访问并告警，不能把未写入的审计记为成功。日志不记录联系方式、令牌或文件内容。

### 4.5 站内通知与 Outbox 投递 · v0.3 · UC-14

依据 [ADR-002](adr/ADR-002.md)、[外部集成规范 §4](../04-external-integrations.md)和[通知顺序图](../../models/sequence-notification-delivery.svg)，分开处理本地写入失败与外部投递失败。

**邮箱验证。** PREF-02 由 M05 协调 M01 锁定账号并撤销旧凭据，同事务写入仅含安全提示的 C17、email_verification 和 C18，返回 202。仅此验证邮件可发往尚未验证的目标地址，无需启用业务邮件。工作进程复核有效性后取临时密文投递。PREF-03 校验账号、摘要、时限及未消费、未撤销条件，在同一事务消费令牌并更新通知邮箱。过期、重放或归属不符均返回 422 FIELD_INVALID。

1. **业务事务。** `NotificationService.create(eventId, recipientId, payload)` 按事件和收件人去重写 notification。邮箱已验证且启用邮件时，`OutboxService.enqueue(notificationId, channel)` 同事务写 PENDING。delivery_key 由稳定事件、收件人和渠道确定，另以 notification_id 和 channel 唯一约束兜底。必要写入失败回滚业务。邮件仅含必要提示，不含未授权联系方式、精确地点或调研材料。
2. **短事务认领。** `OutboxRepository.claimReady(now, limit)` 只取到期 PENDING，锁定后置 SENDING，记录租约截止与尝试次数，提交后才调用 `MailGateway.send(deliveryKey, message)`。多实例不能同时认领同一任务。
3. **独立事务回写。** `MailDeliveryWorker` 按本次尝试次数与 SENDING 状态条件更新任务，记录服务商消息号或错误类别。过期工作线程不得覆盖后续核对结论。外部发送或回写失败均不撤销原业务。

| 证据 | 状态与后续动作 |
| --- | --- |
| 服务商明确已受理 | 置 SENT，停止投递。 |
| 确认未受理且可重试 | 记录 FAILED，按退避时间返回 PENDING，沿用原 delivery_key。超过配置上限置 DEAD。 |
| 明确永久拒收、模板或参数错误 | 保存失败原因，终止自动重试，转 DEAD 并交运营处理。 |
| 超时、断连、无法判明受理的 429 或 5xx、发送租约到期 | 转待核对，暂停普通重试。进程在服务商已受理、结果尚未落库时退出，也走该路径。 |
| 待核对结果 | 按原键或服务商消息号核验。明确受理转 SENT。确认未受理且允许重试，或服务商保证同键去重且有效期有安全余量，才允许重新入队。仅一次查无记录不足以重发。 |

无法核实时保留任务与幂等证据，交运营者核对。超过服务商状态保留期仍未知时人工升级，记录结论后方可关闭。Q-03 尚未确认服务商能力，默认不能假设其支持安全重发。业务请求键用于回放接口结果，邮件 delivery_key 用于控制外部投递，两者分别保存。

### 4.6 关键机制联调场景

下表为设计验收预期，需在后端与测试环境中验证。

| 场景 | 应观察的结果 |
| --- | --- |
| NFR-01 · 50 个符合条件的用户并发抢 10 席 DIRECT 活动 | 10 条 CONFIRMED，occupied=10，余量 0。独立测试同人双提交时只有一条有效报名。 |
| 同键重复提交、改请求体、换键重复报名 | 依次回放原响应、409 IDEMPOTENCY_KEY_REUSED、409 DUPLICATE_APPLICATION。占用只增加一次。 |
| 一人并发确认两个冲突活动，再测试首尾相接的两段 | 冲突时最多一项确认，另一项保留有效预占。相接时均可确认。 |
| 余一席邀两人，再对最后一席的有效邀请并发接受和超时处理 | 批量邀请零写入。后一场景只有一种终态，接受净变化 0，过期减一。 |
| 两名候补，首位缺少新增必需授权，重复消费同一释放事件 | 首位失效并清除临时数据，第二位只生成一份报名。距开始两小时时，待审期限最多两小时。 |
| NFR-03、07 · 越权查看、预生成名单后授权到期 | 越权返回 403 且可追溯。若只有联系方式到期，下载列为空。若导出范围已失效，整次下载被拒绝。 |
| 通知写入失败与外部邮件中断分别注入 | 必要本地写入失败无残留业务变更。NFR-04 要求外部故障 30 分钟内合法报名、取消和补位仍成功，任务不丢失。 |
| 服务商已受理但响应丢失，随后工作线程重启 | 先进入待核对。分别检查任务数量和服务商实际投递次数，同事件、收件人、渠道实际投递至多一次。 |

<a id="index"></a>

## 5. 接口到控制器的追溯

各表按 OpenAPI 首次开放版本排列，路径省略 `/api/v1`。接口归属由入口职责决定。例如，ROLE-04 经治理入口协调账号变更，OPP-06 经治理入口下架，LIST-03 由匹配服务提供匿名候选。M08 仅接受内部调用。

### 5.1 v0.1

| 编号 | 方法与相对路径 | Controller 方法 | 需求 | 用例 |
| --- | --- | --- | --- | --- |
| AUTH-01 | `POST /auth/register` | `AuthController.registerAccount` | REQ-06 | UC-01 |
| AUTH-02 | `POST /auth/login` | `AuthController.loginWithPassword` | REQ-06 | UC-02 |
| AUTH-03 | `POST /auth/logout` | `AuthController.logout` | REQ-06 | UC-02 |
| AUTH-06 | `POST /admin/auth/login` | `AuthController.loginAsAdministrator` | REQ-06,REQ-21 | UC-02,UC-27 |
| AUTH-07 | `GET /me` | `AuthController.getCurrentUser` | REQ-06,REQ-21 | UC-02 |
| OPP-01 | `GET /opportunities` | `OpportunityController.searchOpportunities` | REQ-01,REQ-04 | UC-04 |
| OPP-02 | `GET /opportunities/{opportunityId}` | `OpportunityController.getOpportunityDetail` | REQ-04,REQ-05 | UC-05 |
| OPP-03 | `POST /opportunities` | `OpportunityController.publishOpportunity` | REQ-01,REQ-02,REQ-18 | UC-17 |
| OPP-07 | `GET /me/opportunities` | `OpportunityController.listMyOpportunities` | REQ-01,REQ-02 | UC-17,UC-19 |
| PROF-01 | `GET /me/profile` | `ProfileController.getMyProfile` | REQ-03 | UC-03 |
| PROF-02 | `PUT /me/profile` | `ProfileController.updateMyProfile` | REQ-03 | UC-03 |
| ROLE-01 | `POST /me/organizer-application` | `OrganizerApplicationController.submitOrganizerApplication` | REQ-06 | UC-27 |
| ROLE-02 | `GET /me/organizer-application` | `OrganizerApplicationController.getMyOrganizerApplication` | REQ-06 | UC-27 |
| ROLE-03 | `GET /admin/organizer-applications` | `OrganizerReviewController.listOrganizerApplications` | REQ-06,REQ-21 | UC-27 |
| ROLE-04 | `POST /admin/organizer-applications/{applicationId}/decision` | `OrganizerReviewController.decideOrganizerApplication` | REQ-06,REQ-21 | UC-27 |
| SURVEY-01 | `POST /opportunities/surveys` | `SurveyController.publishSurveyEntry` | REQ-01,REQ-02,REQ-15,REQ-18 | UC-18 |
| SURVEY-02 | `GET /opportunities/{opportunityId}/survey-redirect` | `SurveyController.resolveSurveyRedirect` | REQ-15 | UC-12 |
| TPL-01 | `GET /opportunity-templates/{type}` | `TemplateController.getOpportunityTemplate` | REQ-02 | UC-17,UC-18 |

### 5.2 v0.2

| 编号 | 方法与相对路径 | Controller 方法 | 需求 | 用例 |
| --- | --- | --- | --- | --- |
| AUTH-04 | `GET /auth/github/authorize` | `AuthController.startGitHubAuthorization` | REQ-10 | UC-02 |
| AUTH-05 | `GET /auth/github/callback` | `AuthController.handleGitHubCallback` | REQ-10 | UC-02 |
| APP-01 | `POST /opportunities/{opportunityId}/applications` | `ApplicationController.submitApplication` | REQ-03,REQ-08,REQ-12,REQ-20 | UC-07,UC-08 |
| APP-02 | `GET /me/applications` | `ApplicationController.listMyApplications` | REQ-08 | UC-13 |
| APP-03 | `GET /applications/{applicationId}` | `ApplicationController.getApplicationDetail` | REQ-08,REQ-12 | UC-13,UC-20 |
| APP-04 | `POST /applications/{applicationId}/cancel` | `ApplicationController.cancelApplication` | REQ-08,REQ-09 | UC-09 |
| INV-01 | `POST /opportunities/{opportunityId}/invitations` | `InvitationController.createInvitations` | REQ-17,REQ-08 | UC-21 |
| INV-02 | `GET /me/invitations` | `InvitationController.listMyInvitations` | REQ-17 | UC-11 |
| INV-03 | `POST /invitations/{invitationId}/accept` | `InvitationController.acceptInvitation` | REQ-17,REQ-08,REQ-12,REQ-20 | UC-11 |
| INV-04 | `POST /invitations/{invitationId}/decline` | `InvitationController.declineInvitation` | REQ-17 | UC-11 |
| LIST-01 | `GET /opportunities/{opportunityId}/applications` | `RosterController.listOpportunityApplications` | REQ-08,REQ-12 | UC-20 |
| LIST-02 | `POST /applications/{applicationId}/decision` | `RosterController.decideApplication` | REQ-08,REQ-09,REQ-12,REQ-20 | UC-20 |
| LIST-03 | `GET /opportunities/{opportunityId}/candidates` | `MatchController.listAnonymousCandidates` | REQ-17 | UC-21 |
| MATCH-01 | `GET /me/matches` | `MatchController.listMatches` | REQ-07 | UC-06 |
| OPP-04 | `PATCH /opportunities/{opportunityId}` | `OpportunityController.updateOpportunity` | REQ-02,REQ-11,REQ-13,REQ-18 | UC-19 |
| OPP-05 | `POST /opportunities/{opportunityId}/withdraw` | `OpportunityController.withdrawOpportunity` | REQ-11,REQ-13 | UC-19 |
| WL-01 | `POST /opportunities/{opportunityId}/waitlist` | `WaitlistController.joinWaitlist` | REQ-09,REQ-12,REQ-20 | UC-10 |
| WL-02 | `DELETE /opportunities/{opportunityId}/waitlist/me` | `WaitlistController.leaveWaitlist` | REQ-09 | UC-10 |
| WL-03 | `GET /me/waitlist` | `WaitlistController.listMyWaitlist` | REQ-09 | UC-10 |

### 5.3 v0.3

| 编号 | 方法与相对路径 | Controller 方法 | 需求 | 用例 |
| --- | --- | --- | --- | --- |
| ADM-01 | `GET /admin/opportunities` | `OpportunityReviewController.listOpportunitiesForReview` | REQ-18 | UC-23 |
| ADM-02 | `POST /admin/opportunities/{opportunityId}/review` | `OpportunityReviewController.reviewOpportunity` | REQ-18,REQ-01 | UC-23 |
| ATT-01 | `PATCH /opportunities/{opportunityId}/attendance` | `AttendanceController.recordAttendance` | REQ-16,REQ-12 | UC-22 |
| ATT-02 | `POST /opportunities/{opportunityId}/completion` | `AttendanceController.confirmCompletion` | REQ-16,REQ-11 | UC-22 |
| EXP-01 | `POST /admin/exports` | `ExportController.createExport` | REQ-12 | UC-26 |
| EXP-02 | `GET /admin/exports/{exportId}/download` | `ExportController.downloadExport` | REQ-12 | UC-26 |
| NTF-01 | `GET /me/notifications` | `NotificationController.listMyNotifications` | REQ-13 | UC-14 |
| NTF-02 | `GET /me/notifications/unread-count` | `NotificationController.getUnreadNotificationCount` | REQ-13 | UC-14 |
| NTF-03 | `POST /me/notifications/{notificationId}/read` | `NotificationController.markNotificationRead` | REQ-13 | UC-14 |
| NTF-04 | `POST /me/notifications/read-all` | `NotificationController.markAllNotificationsRead` | REQ-13 | UC-14 |
| OPP-06 | `POST /opportunities/{opportunityId}/unpublish` | `OpportunityReviewController.unpublishOpportunity` | REQ-18 | UC-19,UC-24 |
| PREF-01 | `PUT /me/notification-preferences` | `NotificationPreferenceController.updateNotificationPreferences` | REQ-13 | UC-14 |
| PREF-02 | `POST /me/email-verifications` | `NotificationPreferenceController.requestEmailVerification` | REQ-13 | UC-14 |
| PREF-03 | `POST /me/email-verifications/confirm` | `NotificationPreferenceController.confirmEmailVerification` | REQ-13 | UC-14 |
| QA-01 | `GET /opportunities/{opportunityId}/questions` | `QuestionController.listQuestions` | REQ-14 | UC-15 |
| QA-02 | `POST /opportunities/{opportunityId}/questions` | `QuestionController.askQuestion` | REQ-14,REQ-13 | UC-15 |
| QA-03 | `POST /questions/{questionId}/answers` | `QuestionController.answerQuestion` | REQ-14,REQ-13 | UC-15 |
| REC-01 | `GET /me/participations` | `ParticipationController.listMyParticipations` | REQ-11 | UC-13 |
| REC-02 | `GET /me/participations/export` | `ParticipationController.exportMyParticipations` | REQ-11 | UC-13 |
| RPT-01 | `POST /opportunities/{opportunityId}/reports` | `ReportController.reportOpportunity` | REQ-18 | UC-16 |
| RPT-02 | `GET /admin/reports` | `ReportController.listReports` | REQ-18 | UC-24 |
| RPT-03 | `POST /admin/reports/{reportId}/decision` | `ReportController.decideReport` | REQ-18,REQ-13 | UC-24 |
| STAT-01 | `GET /admin/statistics/operations` | `StatisticsController.getOperationStatistics` | REQ-19 | UC-25 |
| USR-01 | `GET /admin/accounts` | `AccountGovernanceController.searchAccounts` | REQ-21 | UC-27 |
| USR-02 | `POST /admin/accounts/{accountId}/actions` | `AccountGovernanceController.takeAccountAction` | REQ-21,REQ-06 | UC-27 |

<a id="checks"></a>

## 6. 首轮联调验收与待确认事项

以下为设计预期，供数据库与测试负责人核对。使用独立的运营账号、申请人 A 和参与者 B。

| 操作 | 可观察结果 |
| --- | --- |
| A 未获资格直接提交 OPP-03 | 403，活动、模板和时段均无新增，拒绝审计可查。 |
| A 连续提交两次申请，运营者随后批准并重复批准 | 第二次申请与第二次决定均为 409。只有一份有效资格，A 保留参与者身份。 |
| 运营者驳回时遗漏原因，或模拟写入处置记录失败 | 前者 422，后者事务回滚。均不得授予资格。 |
| A 发布包含两个时段的调研，先令截止时间晚于首次开始，再修正 | 首次 422，修正后 201。一个活动、一份模板、两个时段，状态 RECRUITING。 |
| B 组合检索命中两个时段，随后打开详情 | 只计一条活动，详情余量等于共享容量减占用。关键词无匹配时列表为空。 |
| B 从历史详情访问已截止的活动，或尝试打开不符合条件的问卷 | 截止活动禁用报名。问卷详情不含地址，越权跳转 403。 |

### 6.1 版本与权限核对

| 涉及范围 | 一致约定 | 验收重点 |
| --- | --- | --- |
| UC-02、AUTH-04/05 | 按 SRS §5.2 的 REQ-10 和 #23，GitHub 登录从 v0.2 开放。 | v0.1 验证密码登录和未开放接口，v0.2 验证回调、失败和超时。 |
| UC-20、LIST-01/02 | 运营者可在授权范围内查看并留痕，只有本活动组织者能决定报名。 | 以运营者身份直接决定报名返回 403，报名状态和名额不变。 |

候补默认审核时长与邮件服务商能力分别沿用 SRS Q-02、Q-03 的待确认状态。

<a id="uml"></a>

## 7. UML 设计模型与核对结果

### 7.1 设计类图

[打开矢量图](../../models/design-class.svg) · [PlantUML 源文件](../../models/design-class.puml)

按 M01～M08 分块排布，共 100 个类与接口，包含 30 个应用服务、24 个 Repository、14 个对外访问接口、3 个控制器、2 个后台任务、3 个业务规则类，以及 C01～C23 与 PromotionEvent 共 24 个领域对象。蓝色接收请求，绿色组织用例，浅紫色为模块对外访问接口（Access），浅黄色为 Repository 持久化接口，白色为领域实体。空心三角虚线表示服务实现对外接口，虚线箭头由使用方指向依赖项，实体之间的数字表示多重性。

控制器是薄适配层，方法名与 OpenAPI operationId 逐一对应（见第 5 章），图中只画三个入口示意，其余控制器不重复绘制；DTO、请求包装和 ProfileSnapshot 等只读快照不在图中展开。类图展示 16 条跨模块调用依赖，按调用类指向其他模块 Access 接口的虚线箭头计数，不计模块内依赖及接口实现关系。主要调用方向见 §7.2 构件图。

### 7.2 构件图

[打开矢量图](../../models/component.svg) · [PlantUML 源文件](../../models/component.puml)

应用服务层表示各模块服务承担的用例编排职责。图中 Repository 合并展示各模块的持久化接口。箭头表示主要调用方向，图中八个构件在同一进程内运行。不同事务之间以持久化记录衔接。

| 评审路径 | 类图定位 | 构件协作与事务 |
| --- | --- | --- |
| UC-27 资格审核 | M07 OrganizerReviewService、M01 OrganizerQualificationService、M08 AuditService | M07 经 QualificationAccess 执行角色变更，决定、资格和成功审计同事务提交。 |
| UC-17 发布，UC-04、05 检索与详情 | M02 OpportunityController、OpportunityService、OpportunityQueryService | 写入前通过 M01 核实资格。读取时组装展示字段，问卷地址仅由 SURVEY-02 提供。 |
| UC-09、10 取消与候补 | M03 SeatAllocationService、M04 PromotionWorker、PromotionService | M03 释放时登记事件，提交后 M04 复核队首，经 M03 占额并由 M08 转换授权。 |
| UC-14 邮件投递 | M05 NotificationService、OutboxService、MailDeliveryWorker | 业务与待发记录同事务提交。工作线程认领后释放数据库锁，再经 MailGateway 请求邮件服务。 |
| UC-26 名单导出 | M07 ExportService、ExportTaskRepository、M08 ExportAuthorizationService | 申请和下载均检查导出范围。下载按当前授权过滤每一行，审计成功后交付。 |

### 7.3 检查范围

本次使用 PlantUML 1.2025.4 和 Graphviz 2.44.1 生成两张 SVG。验证环境中 PlantUML 自动调用随附的 dot.exe，可用 `java -jar plantuml.jar -testdot` 检查本机布局引擎。仓库根目录下可执行以下命令，替换 JAR 路径即可复现。

```shell
java -jar plantuml.jar -charset UTF-8 -failfast2 -tsvg models/design-class.puml models/component.puml
```

核对范围包括两图中的 M01～M08、类图中的 100 个类与接口及 C01～C23 覆盖、第 5 章的 62 个接口和本地链接。第 4 章和第 6 章中的场景用于评审与测试设计，尚未在运行环境执行。版本与权限核对见 §6.1。
