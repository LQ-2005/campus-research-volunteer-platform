# 平台 API 接口契约 v1.0

## 1. 文档信息

| 项 | 内容 |
| --- | --- |
| 文档名称 | 研愿：校园调研与志愿活动平台 平台 API 接口契约 |
| 版本 | v1.0 |
| 日期 | 2026-12-16 |
| 作者 | 冯昊天 |
| 评审人 | 罗强（唯一评审人） |
| 关联 Issue | #60 |
| 需求基线 | SRS v1.0、REQ-01 ~ REQ-21、UC-01 ~ UC-27、NFR-01 ~ NFR-08 |
| 上游输入 | #58 八模块与协作边界（付艺豪）、`models/analysis-class.puml`（C01 ~ C23）、SRS §9 技术约束 |
| 同批交付物 | `docs/design/openapi.yaml`（OpenAPI 3.0.3）、`docs/design/api-traceability.md` |
| 下游文档 | 数据库设计（#59）、测试计划（待编写） |

本文件规定平台对外 HTTP 接口的范围、认证、权限、错误语义与调用约束。机器可读契约以 [openapi.yaml](openapi.yaml) 为准，接口与需求的对应关系见 [api-traceability.md](api-traceability.md)。本阶段只定义契约，不实现控制器、服务或数据库代码。

## 2. 范围

### 2.1 覆盖范围

按 #58 的八个业务模块组织接口，覆盖账号与登录、档案与偏好、组织者资格、机会查询与发布、报名与候补、定向邀请、名单与到场、参与记录、通知、问答、举报与治理、运营统计与名单导出。

| 模块 | 数据归属 | 本文接口前缀 |
| --- | --- | --- |
| 账号与偏好 | 账号、角色资格、资格申请、档案、可用时段、第三方绑定 | `/auth`、`/me` |
| 机会管理 | 模板、机会、时段、容量、问卷入口、问答 | `/opportunity-templates`、`/opportunities`、`/questions` |
| 匹配报名 | 匹配、冲突检查、报名快照、匿名候选池与邀请、名额占用 | `/me/matches`、`/applications`、`/invitations`、`/candidates` |
| 候补 | 排队顺序、退出、顺延 | `/waitlist` |
| 通知 | 站内通知、已读、邮件开关 | `/notifications`、`/me/notification-preferences` |
| 记录 | 到场、缺席、完成、参与记录 | `/attendance`、`/completion`、`/me/participations` |
| 治理 | 审核决定、举报、账号处置、去标识化统计、名单导出 | `/admin` |
| 审计 | 字段授权与访问留痕 | 无对外查询接口，由服务端写入 |

### 2.2 不做什么

- 不定义问卷题目、答卷或统计接口：平台只保存外部链接与目标人群，`SURVEY-02` 只返回跳转地址（REQ-15、UC-12）。
- 不为 GitHub OAuth、第三方邮件服务定义业务接口，只保留适配边界（§6.4）。
- 不提供参与者自助签到接口，到场登记只由组织者调用（REQ-16、UC-22）。
- 不提供组织者导出名单接口，导出只归平台运营者（UC-26、US-21）。
- 不暴露审计查询、Outbox 管理、运维健康检查等内部接口。

## 3. 通用约定

### 3.1 传输与版本

| 项 | 约定 |
| --- | --- |
| 基础路径 | `/api/v1` |
| 请求方法 | 查询 `GET`、创建 `POST`、整体变更 `PUT`、局部变更 `PATCH`、撤销类操作 `POST`（不使用带副作用的 `DELETE`，候补退出除外） |
| 媒体类型 | 请求与响应 `application/json; charset=utf-8`；本人记录导出与运营导出返回 `text/csv; charset=utf-8`（带 BOM，便于 Excel 打开） |
| 时间 | RFC 3339 带时区偏移，如 `2026-12-16T14:00:00+08:00`；时长用分钟整数 |
| 标识 | 资源标识统一为 UUID 字符串，不使用自增主键对外暴露 |
| 字段缺失 | 当前调用者无权查看的字段整体省略，不返回 `null`；组织者未填写的展示字段返回 `null`，前端按 REQ-05 显示「未提供」 |
| 版本策略 | 路径版本 `/api/v1`；增量差异用 `x-increment` 标注，不通过多版本路径并存 |

### 3.2 认证与会话

- 登录成功后服务端建立会话，通过 `HttpOnly`、`Secure`、`SameSite=Lax` 的 `YY_SESSION` Cookie 承载；前端不接触令牌本身。
- 身份区分两个入口：`/auth/*` 面向参与者与组织者，`/admin/auth/login` 面向平台运营者。用普通入口登录运营账号返回 `403 ADMIN_ENTRY_REQUIRED`，用管理入口登录非运营账号同样返回该错误（UC-02 A3）。
- 未登录、会话过期或会话已被撤销时返回 `401 UNAUTHENTICATED`，且响应体不含业务数据（SRS §9.4）；唯一例外是 `AUTH-03` 退出登录，无论会话是否存在都返回 `204`。
- 账号封禁时服务端撤销现有会话并拒绝新建会话：携带旧 Cookie 的后续请求按 `401 UNAUTHENTICATED` 处理（服务端不再区分失效原因），只有登录入口能识别封禁并返回 `403 ACCOUNT_BANNED`。
- 状态变更接口要求同源请求，跨站请求由 Spring Security 的标准 CSRF 防护拒绝，返回 `403` 且不计业务错误码。前端交互约定如下：
  - 服务端在建立会话时下发可读 Cookie `XSRF-TOKEN`（非 `HttpOnly`），前端从 Cookie 读取后放入请求头 `X-XSRF-TOKEN`；
  - 所有写接口（`POST`、`PUT`、`PATCH`、`DELETE`）必须携带该请求头，`GET` 不校验；
  - 登录、退出、会话重建时服务端轮换令牌，前端以后一次响应中的 Cookie 为准；
  - 前端未携带或令牌不匹配时返回 `403`，前端应重新获取会话状态后重试，不重试原请求体。

### 3.3 角色与权限

角色是能力集合，不是互斥身份。组织者继承参与者全部能力，平台运营者只额外具备治理与统计能力，不具备报名、候补能力（SRS §3.3）。

| 能力 | `PARTICIPANT` | `ORGANIZER`（继承前者） | `ADMIN` |
| --- | --- | --- | --- |
| 浏览、检索、查看详情 | ✅ | ✅ | ✅ |
| 报名、取消、候补、接受邀请 | ✅ | ✅ | ❌ |
| 发布、变更、撤销本人活动 | ❌ | ✅（需组织者资格） | ❌ |
| 查看报名名单（LIST-01） | ❌ | ✅（仅本人活动、仅披露字段） | ✅（限授权范围并审计） |
| 确认或拒绝报名（LIST-02） | ❌ | ✅（仅本人活动） | ❌（运营者身份无决定权） |
| 到场登记与完成确认 | ❌ | ✅（仅本人活动、仅 a 类） | ❌ |
| 审核活动、处理举报、账号处置、统计、导出 | ❌ | ❌ | ✅ |

认证与授权的判定顺序固定如下，接口不得自行组合状态码：

| 状况 | 状态码与错误码 | 说明 |
| --- | --- | --- |
| 未登录、会话过期、会话已被撤销 | `401 UNAUTHENTICATED` | 不返回业务数据 |
| 登录时账号或密码错误 | `401 INVALID_CREDENTIALS` | 不区分账号不存在与密码错误 |
| 登录时账号处于封禁状态 | `403 ACCOUNT_BANNED` | 仅在登录入口返回，且不建立会话 |
| 已登录但角色能力不足 | `403 FORBIDDEN` | 按 NFR-03 留痕 |
| 资源归属不符（访问他人活动、他人报名） | `403 FORBIDDEN` | 不用 `404` 掩盖，按 NFR-03 留痕 |
| 入口与账号类型不匹配 | `403 ADMIN_ENTRY_REQUIRED` | 普通入口登录运营账号，或管理入口登录非运营账号 |
| 资源不存在或对当前调用者不可见 | `404 RESOURCE_NOT_FOUND` | 如已下架活动 |

### 3.4 分页与排序

| 参数 | 约定 |
| --- | --- |
| `page` | 页码，从 `1` 开始，缺省 `1` |
| `size` | 每页条数，缺省 `20`，最大值 `20`（REQ-04 单页固定 20 条）；超过上限返回 `422 FIELD_INVALID` |
| 响应结构 | `{ "items": [...], "page": 1, "size": 20, "total": 0, "totalPages": 0 }` |
| 默认排序 | 机会列表「未结束在前、已结束在后」，同组按开始时间升序（REQ-04）；报名与记录按提交时间倒序（REQ-11） |
| 空结果 | 返回 `200` 与空 `items`，不返回错误（UC-04 A1） |

### 3.5 错误模型

所有非 2xx 响应使用统一结构：

```json
{
  "code": "SEAT_FULL",
  "message": "名额已满，可加入候补",
  "field": null,
  "traceId": "b3f1c2d4e5a6",
  "details": [{ "opportunityId": "...", "remainingSeats": 0 }]
}
```

| `code` | HTTP | 触发条件 |
| --- | --- | --- |
| `INVALID_REQUEST` | 400 | 请求体无法解析、类型不匹配 |
| `UNAUTHENTICATED` | 401 | 未登录或会话失效 |
| `INVALID_CREDENTIALS` | 401 | 账号或密码错误 |
| `OAUTH_FAILED` | 401 | `state` 校验失败、授权被取消 |
| `FORBIDDEN` | 403 | 角色能力不足或资源归属不符，需留痕 |
| `ACCOUNT_BANNED` | 403 | 登录入口检测到账号处于封禁状态，拒绝建立会话（REQ-21） |
| `ADMIN_ENTRY_REQUIRED` | 403 | 入口与账号类型不匹配 |
| `EXPORT_NOT_AUTHORIZED` | 403 | 无导出权限或字段超出授权范围 |
| `RESOURCE_NOT_FOUND` | 404 | 资源不存在或不可见 |
| `CANDIDATE_POOL_DISABLED` | 404 | 活动未启用匿名候选池 |
| `DUPLICATE_ACCOUNT` | 409 | 注册账号已存在 |
| `DUPLICATE_APPLICATION` | 409 | 同一活动重复报名 |
| `SEAT_FULL` | 409 | 名额已满（含预占计入容量后满额） |
| `SCHEDULE_CONFLICT` | 409 | 与本人已确认活动时段重叠（REQ-20） |
| `STATE_CONFLICT` | 409 | 当前状态不允许该流转（已开始取消、重复确认等） |
| `DUPLICATE_REPORT` | 409 | 同一用户对同一活动重复举报，已合并 |
| `IDEMPOTENCY_KEY_REUSED` | 409 | 同一幂等键用于不同请求体 |
| `FIELD_INVALID` | 422 | 字段缺失、格式非法、分页越界 |
| `PROFILE_INCOMPLETE` | 422 | 档案缺必填项（UC-07 A3） |
| `ELIGIBILITY_FAILED` | 422 | 不满足活动资格条件 |
| `TIME_RANGE_INVALID` | 422 | 时间倒置、时段重叠或超出可选范围 |
| `LINK_PROTOCOL_INVALID` | 422 | 问卷链接不是 http/https（UC-18 A1） |
| `CONTENT_INVALID` | 422 | 问答内容为空或超长（UC-15 A2） |
| `SELF_ACTION_NOT_ALLOWED` | 422 | 运营者处置自身账号（UC-27 A1） |
| `EMAIL_NOT_VERIFIED` | 422 | 开启邮件通知但邮箱未验证 |
| `TOO_MANY_ATTEMPTS` | 429 | 登录失败达阈值或触发限流，带 `Retry-After` |
| `INTERNAL_ERROR` | 500 | 未预期异常，`traceId` 用于定位 |
| `SERVICE_UNAVAILABLE` | 503 | 依赖不可用且无法降级 |
| `OAUTH_TIMEOUT` | 504 | GitHub 授权回调超过 10 秒（REQ-10、NFR-04） |

校验失败时 `field` 指向首个出错字段，`details` 列出全部字段级问题；`message` 面向用户，可直接展示。上述通用响应在 `openapi.yaml` 的 `components.responses` 中统一声明：`BadRequest`、`Unauthorized`、`Forbidden`、`NotFound`、`Conflict`、`UnprocessableEntity`、`TooManyRequests`、`InternalServerError`、`ServiceUnavailable`。

### 3.6 幂等与并发

特定写接口必须携带 `Idempotency-Key`（UUID，客户端生成，建议 24 小时内不重复），共 12 个操作：

| 接口 | 幂等范围 | 重复提交结果 |
| --- | --- | --- |
| `APP-01` 报名 | 账号 + 活动 + 键 | 返回首次结果，不新增记录、不重复占用 |
| `APP-04` 取消报名 | 报名 + 键 | 返回首次结果，不重复释放名额 |
| `INV-01` 发出邀请 | 活动 + 请求体 + 键 | 返回同一批 `invitationIds`，不重复预占名额 |
| `INV-03` / `INV-04` 接受或拒绝邀请 | 邀请 + 键 | 返回首次结果，状态不二次流转 |
| `LIST-02` 确认或拒绝报名 | 报名 + 决定 + 键 | 返回首次结果，确保名额只释放一次 |
| `WL-01` 加入候补 | 账号 + 活动 + 键 | 返回首次排队序号，不重复入队 |
| `ATT-01` 到场登记、`ATT-02` 完成确认 | 活动 + 批次 + 键；每批使用新键，失败重试复用原键 | 同一键重试返回首次结果；不同批次的记录合并而非覆盖整份名单（UC-22 A2） |
| `RPT-01` 举报 | 账号 + 活动 + 键 | 返回首次结果或 `DUPLICATE_REPORT` |
| `EXP-01` 导出 | 运营者 + 活动 + 字段 + 键 | 返回同一 `exportId` |
| `USR-02` 账号处置 | 目标账号 + 动作 + 键 | 返回首次结果，不重复留痕 |

- 相同键、不同请求体返回 `409 IDEMPOTENCY_KEY_REUSED`，不执行副作用。
- 服务端幂等记录至少保留 24 小时（与客户端建议窗口一致，可按配置延长）；唯一性作用域为「账号或会话 + 接口 + 资源标识 + 键」，不同接口或不同资源即使键相同也互不影响。
- 保留期内重试返回首次的 HTTP 状态码与响应体，不重新执行；超过保留期后同一键可重新使用，视为新请求。
- 幂等记录只保存结果摘要与状态码，不保存完整响应中的隐私字段。
- 名额占用与释放由匹配报名模块在同一事务内更新，条件更新保证不超员；预占（`PENDING`）与已确认（`CONFIRMED`）都计入容量，预占转确认不再扣减（SRS §9.3）。
- 重复释放不得二次释放：取消、拒绝、超时三条路径共用一个「释放一次」的状态守卫。

### 3.7 限流与重试

- 登录接口按账号与来源 IP 分别限制每分钟 10 次请求；普通与运营入口共享计数。连续 5 次凭据错误后账号锁定 15 分钟，成功登录清除连续失败计数；频率限制与连续失败锁定独立计数，均返回 `429 TOO_MANY_ATTEMPTS` 与 `Retry-After`（UC-02 A1）。部署在反向代理后时，仅当直接连接方属于 `TRUSTED_PROXY_CIDRS` 配置的可信网段才采用 `X-Forwarded-For`，并应阻止外部直接访问应用端口。
- 其余写接口按账号限流，仅在异常流量下触发；客户端对 `429`、`503` 按 `Retry-After` 退避重试，写接口重试必须复用原 `Idempotency-Key`。

### 3.8 审计与隐私

以下行为由服务端写入审计记录（C16），不在接口响应中返回审计标识，仅 `USR-02`、`EXP-01` 返回 `auditId` 便于对账：

- 越权访问返回 `403`（REQ-12、UC-20 A1、UC-26 A1/A2）；
- 运营者查看名单、导出名单（操作人、时间、活动、字段范围、条数）；
- 账号处置、组织者资格审核、活动审核、举报处理（操作人、时间、原因或结论）；
- 联系方式在保留期外失效后的任何请求（NFR-07）。

接口在未确认参与阶段不返回手机号、微信号、家庭住址；确认后仅返回活动模板声明披露的字段（REQ-12）。

### 3.9 增量与开关

| 能力 | v0.1 | v0.2 | v0.3 |
| --- | --- | --- | --- |
| 组织者资格申请与审核 | ✅ | ✅ | ✅ |
| 活动发布审核（`PENDING_REVIEW`） | ❌ 提交即 `RECRUITING` | ❌ | ✅ |
| GitHub OAuth 登录 | ❌ | ✅ | ✅ |
| 报名、取消、候补、邀请 | ❌ | ✅ | ✅ |
| 名单查看与确认/拒绝 | ❌ | ✅ | ✅ |
| 站内通知、问答、变更通知 | ❌ | ❌ | ✅ |
| 到场登记与完成确认 | ❌ | ❌ | ✅ |
| 举报、活动审核、账号处置、统计、导出 | ❌ | ❌ | ✅ |

接口在未上线增量中被调用时返回 `404 RESOURCE_NOT_FOUND`（未开放的资源路径）或 `403 FORBIDDEN`（资源存在但能力未开放），由服务端按发布配置决定，契约不再拆路径。

## 4. 接口分组总览

| 分组 | 接口编号 | 数量 |
| --- | --- | --- |
| 账号与登录 | `AUTH-01` ~ `AUTH-07` | 7 |
| 档案与偏好 | `PROF-01` ~ `PROF-02` | 2 |
| 组织者资格 | `ROLE-01` ~ `ROLE-04` | 4 |
| 机会与模板 | `TPL-01`、`OPP-01` ~ `OPP-07` | 8 |
| 外部问卷入口 | `SURVEY-01` ~ `SURVEY-02` | 2 |
| 问答 | `QA-01` ~ `QA-03` | 3 |
| 匹配与报名 | `MATCH-01`、`APP-01` ~ `APP-04` | 5 |
| 候补 | `WL-01` ~ `WL-03` | 3 |
| 名单与邀请 | `LIST-01` ~ `LIST-03`、`INV-01` ~ `INV-04` | 7 |
| 到场与完成 | `ATT-01` ~ `ATT-02` | 2 |
| 参与记录 | `REC-01` ~ `REC-02` | 2 |
| 通知与偏好 | `NTF-01` ~ `NTF-04`、`PREF-01` ~ `PREF-03` | 7 |
| 举报、审核、治理、统计、导出 | `RPT-01` ~ `RPT-03`、`ADM-01` ~ `ADM-02`、`USR-01` ~ `USR-02`、`STAT-01`、`EXP-01` ~ `EXP-02` | 10 |

共 62 个接口操作，逐一在 §5 说明，并在 `api-traceability.md` 追溯。

## 5. 接口明细

> 每个接口给出权限、增量、幂等要求、关键请求与响应字段，以及该接口特有的错误码。通用错误（`UNAUTHENTICATED`、`INTERNAL_ERROR`）不再逐条重复。

### 5.1 账号与登录

| 编号 | 方法与路径 | 权限 | 增量 | 用例 |
| --- | --- | --- | --- | --- |
| AUTH-01 | `POST /auth/register` | 公开 | v0.1 | UC-01 |
| AUTH-02 | `POST /auth/login` | 公开 | v0.1 | UC-02 |
| AUTH-03 | `POST /auth/logout` | 已登录 | v0.1 | UC-02 |
| AUTH-04 | `GET /auth/github/authorize` | 公开 | v0.2 | UC-02 |
| AUTH-05 | `GET /auth/github/callback` | 公开 | v0.2 | UC-02 |
| AUTH-06 | `POST /admin/auth/login` | 公开 | v0.1 | UC-02、UC-27 |
| AUTH-07 | `GET /me` | 已登录 | v0.1 | UC-02 |

- **AUTH-01** 请求 `{ accountName, password, displayName }`；成功 `201` 返回 `{ accountId, accountStatus, roles, profileCompleted }`，账号默认角色 `PARTICIPANT`。错误：`DUPLICATE_ACCOUNT`、`FIELD_INVALID`（账号格式、密码复杂度，UC-01 A2）。
- **AUTH-02** 请求 `{ accountName, password }`；成功 `200` 返回 `{ accountId, roles, accountStatus, entry: "USER", expiresAt }` 并设置 Cookie。错误：`INVALID_CREDENTIALS`、`ACCOUNT_BANNED`、`ADMIN_ENTRY_REQUIRED`、`TOO_MANY_ATTEMPTS`。
- **AUTH-03** 无请求体，始终返回 `204`：正常退出销毁会话；会话已失效或未携带 Cookie 时同样返回 `204`，不返回 `401`，避免前端重复调用退出时出现无意义错误。
- **AUTH-04** 返回 `302` 重定向至 GitHub 授权页，`state` 由服务端一次性生成并绑定会话（SRS §9.5）。不返回令牌。
- **AUTH-05** 校验 `state` 与授权码，成功后建立会话并 `302` 至首页；`state` 不匹配或授权取消返回 `401 OAUTH_FAILED`；回调超过 10 秒返回 `504 OAUTH_TIMEOUT`，且不创建半登录状态（UC-02 A2）。
- **AUTH-06** 请求同 `AUTH-02`，`entry` 返回 `"ADMIN"`；非运营账号返回 `403 ADMIN_ENTRY_REQUIRED`。
- **AUTH-07** 返回 `{ accountId, displayName, roles, accountStatus, profileCompleted, emailVerified, mailNotificationEnabled }`，用于前端决定可见入口。

### 5.2 档案与偏好

| 编号 | 方法与路径 | 权限 | 增量 | 用例 |
| --- | --- | --- | --- | --- |
| PROF-01 | `GET /me/profile` | 参与者 | v0.1 | UC-03 |
| PROF-02 | `PUT /me/profile` | 参与者 | v0.1 | UC-03 |

- **PROF-01** 返回 `Profile`：`{ basic: { studentNo, name, phone, className, grade, major }, interests: [], skills: [], availability: [{ startAt, endAt, available }], profileCompleted }`。
- **PROF-02** 请求体为 `ProfileUpdateRequest`，只含 `basic`、`interests`、`skills`、`availability`，四个字段均必填；`profileCompleted` 由服务端计算，客户端提交时忽略。响应返回完整 `Profile`。`availability` 时段倒置或相互重叠返回 `422 TIME_RANGE_INVALID`（UC-03 A2），基础信息缺字段返回 `422 FIELD_INVALID`（UC-03 A1）。保存后仅影响后续匹配与报名预填，不改写已提交报名快照（REQ-03）。

### 5.3 组织者资格

| 编号 | 方法与路径 | 权限 | 增量 | 用例 |
| --- | --- | --- | --- | --- |
| ROLE-01 | `POST /me/organizer-application` | 参与者 | v0.1 | UC-27 |
| ROLE-02 | `GET /me/organizer-application` | 参与者 | v0.1 | UC-27 |
| ROLE-03 | `GET /admin/organizer-applications` | 运营者 | v0.1 | UC-27 |
| ROLE-04 | `POST /admin/organizer-applications/{applicationId}/decision` | 运营者 | v0.1 | UC-27 |

- **ROLE-01** 请求 `{ statement }`，`201` 返回申请对象；已有待审申请返回 `409 STATE_CONFLICT`。
- **ROLE-02** 返回最近一次申请 `{ applicationId, status, statement, submittedAt, reviewConclusion, reviewedAt }`，无申请返回 `404 RESOURCE_NOT_FOUND`。
- **ROLE-03** 支持 `status=PENDING|APPROVED|REJECTED` 与分页。
- **ROLE-04** 请求 `{ decision: "APPROVE"|"REJECT", reason? }`；`decision` 必填，`reason` 仅在 `REJECT` 时必填，批准可省略，驳回缺失原因返回 `422 FIELD_INVALID`。通过后账号获得 `ORGANIZER` 角色。重复决定返回 `409 STATE_CONFLICT`；非运营者返回 `403 FORBIDDEN`。操作写入审计（REQ-06、REQ-21）。

### 5.4 机会与模板

| 编号 | 方法与路径 | 权限 | 增量 | 用例 |
| --- | --- | --- | --- | --- |
| TPL-01 | `GET /opportunity-templates/{type}` | 已登录 | v0.1 | UC-17、UC-18 |
| OPP-01 | `GET /opportunities` | 已登录 | v0.1 | UC-04 |
| OPP-02 | `GET /opportunities/{opportunityId}` | 已登录 | v0.1 | UC-05 |
| OPP-03 | `POST /opportunities` | 组织者 | v0.1 | UC-17 |
| OPP-04 | `PATCH /opportunities/{opportunityId}` | 组织者 | v0.2 | UC-19 |
| OPP-05 | `POST /opportunities/{opportunityId}/withdraw` | 组织者 | v0.2 | UC-19 |
| OPP-06 | `POST /opportunities/{opportunityId}/unpublish` | 运营者 | v0.3 | UC-19、UC-24 |
| OPP-07 | `GET /me/opportunities` | 组织者 | v0.1 | UC-17、UC-19 |

- **TPL-01** 返回模板 `{ type, fields: [{ key, label, dataType, required, visibleToOrganizer, options }], requiresConsentNotice, candidatePoolDefault: false, applicationModeDefault: "REVIEW" }`，`type` 取 `RESEARCH|VOLUNTEER|SURVEY`（REQ-02）。
- **OPP-01** 查询参数 `type`、`keyword`、`timeFrom`、`timeTo`、`page`、`size`；只返回当前调用者可见的 `RECRUITING|IN_PROGRESS|ENDED` 活动，`ENDED` 排在后面；非法时间区间返回 `422 TIME_RANGE_INVALID`（UC-04 A2）。
- **OPP-02** 返回 `OpportunityDetail`：基础字段、`remainingSeats`、`eligibilityRequirements`、`itemRequirements`、`disclosureFields`、`consentNotice`、`dataUsage`、`confidentiality`、`applicationMode`、`candidatePoolEnabled`、`deadline`、`templateVersion`、`surveyEntry`（仅为入口可见性布尔值，非问卷为 false，详情不含外部地址）、`viewerCanApply`。已截止或已下架时 `viewerCanApply=false` 并返回状态（UC-05 A2/A3）。
- **OPP-03** 请求包含 `type`、`title`、`description`、`deadline`、`schedules`、`capacity`、`eligibilityRequirements`、`itemRequirements`、`disclosureFields`、`consentNotice`、`dataUsage`、`confidentiality`、`candidatePoolEnabled`、`applicationMode`。调研类缺知情同意、数据用途或保密要求返回 `422 FIELD_INVALID`。响应 `201`，`status` 在 v0.1 为 `RECRUITING`，v0.3 为 `PENDING_REVIEW`（REQ-01、REQ-18）。
- **OPP-04** 允许在活动开始前更新 `deadline` 和时段，省略的字段沿用原值。按合并后的数据校验，时间倒置或截止时间非法返回 `422 TIME_RANGE_INVALID`；缩小名额至低于当前占用返回 `409 STATE_CONFLICT`；涉及扩大信息公开范围的变更返回 `202` 与 `reviewRequired=true`（UC-19 A2）。活动已开始返回 `409 STATE_CONFLICT`。
- **OPP-03 / OPP-04** 活动至少有一个时段。创建时必填报名截止时间，创建或修改截止时间时须晚于当前时间，且始终不得晚于首次开始。任一时段起止倒置、起止相等或截止越界均返回 `422 TIME_RANGE_INVALID`。到达截止点即停止新报名、入队、发邀及提问。
- **OPP-05** 撤销活动，`200` 返回 `status: "WITHDRAWN"`；已开始的活动返回 `409 STATE_CONFLICT`（UC-19 A1）。撤销后已有报名置 `INVALIDATED`，参与记录保留并标注失效（REQ-11）。
- **OPP-06** 运营者下架违规活动，请求 `{ reason }`，`200` 返回 `WITHDRAWN`，写审计（UC-24）。
- **OPP-07** 返回本人发布的全部活动（含 `DRAFT`、`PENDING_REVIEW`、`REJECTED`），支持 `status` 过滤。

### 5.5 外部问卷入口

| 编号 | 方法与路径 | 权限 | 增量 | 用例 |
| --- | --- | --- | --- | --- |
| SURVEY-01 | `POST /opportunities/surveys` | 组织者 | v0.1 | UC-18 |
| SURVEY-02 | `GET /opportunities/{opportunityId}/survey-redirect` | 参与者、组织者 | v0.1 | UC-12 |

- **SURVEY-01** 请求 `{ title, description, deadline, audience: { grades: [], majors: [] }, surveyUrl, confirmAllAudience? }`。`audience` 必填但允许为空对象；为空表示面向全体参与者，此时必须同时提交 `confirmAllAudience=true`，省略 `audience` 或未二次确认均返回 `422 FIELD_INVALID`（UC-18 A3）。链接只接受 `http`/`https`，否则 `422 LINK_PROTOCOL_INVALID`。响应只保存链接与目标人群，不含任何题目或答卷字段。
- **SURVEY-02** 校验链接协议、截止时间与目标人群，通过后 `200` 返回 `{ redirectUrl, expiresAt }`，两者均必填且非空；非目标人群返回 `403 FORBIDDEN`（UC-12 A1）；链接失效返回 `422 LINK_PROTOCOL_INVALID`；已截止返回 `409 STATE_CONFLICT`。平台不接收答卷，无回写接口。

### 5.6 问答

| 编号 | 方法与路径 | 权限 | 增量 | 用例 |
| --- | --- | --- | --- | --- |
| QA-01 | `GET /opportunities/{opportunityId}/questions` | 已登录 | v0.3 | UC-15 |
| QA-02 | `POST /opportunities/{opportunityId}/questions` | 参与者、组织者 | v0.3 | UC-15 |
| QA-03 | `POST /questions/{questionId}/answers` | 该活动组织者 | v0.3 | UC-15 |

- **QA-01** 分页返回 `{ questionId, content, askerDisplayName, askedAt, answer, answeredAt }`，`askerDisplayName` 只显示普通用户标识，不含联系方式（REQ-14）。
- **QA-02** 请求 `{ content }`；空内容或超长返回 `422 CONTENT_INVALID`；报名截止后返回 `409 STATE_CONFLICT`（UC-15 A1）。写入后向组织者生成站内通知（REQ-13）。
- **QA-03** 非本人活动返回 `403 FORBIDDEN`；已回答的问题重复回答返回 `409 STATE_CONFLICT`；回答后向提问者生成站内通知。

### 5.7 匹配与报名

| 编号 | 方法与路径 | 权限 | 增量 | 用例 |
| --- | --- | --- | --- | --- |
| MATCH-01 | `GET /me/matches` | 参与者 | v0.2 | UC-06 |
| APP-01 | `POST /opportunities/{opportunityId}/applications` | 参与者 | v0.2 | UC-07、UC-08 |
| APP-02 | `GET /me/applications` | 参与者 | v0.2 | UC-13 |
| APP-03 | `GET /applications/{applicationId}` | 本人、该活动组织者、运营者 | v0.2 | UC-13、UC-20 |
| APP-04 | `POST /applications/{applicationId}/cancel` | 本人 | v0.2 | UC-09 |

- **MATCH-01** 返回 `{ items: [{ opportunityId, title, type, startAt, endAt, matchScore, conflict }] }`。资格或时段不满足的机会不出现（硬过滤）；`matchScore` 只影响排序；与已确认活动冲突时 `conflict: { hasConflict: true, conflictingOpportunityIds, reason }`（REQ-07、UC-06 A2）。档案不完整返回 `200` 空列表并带 `profileRequired=true`（不报错）。
- **APP-01** 请求 `{ templateVersion, contactSnapshot, disclosureConsent: true, extraFields: {} }`，必须带 `Idempotency-Key`。成功 `201` 返回 `{ applicationId, status: "CONFIRMED"|"PENDING", remainingSeats, waitlistAvailable }`。`status` 取决于活动 `applicationMode`：`DIRECT` 直接确认并占额，`REVIEW` 预占并置 `PENDING`。错误：`SEAT_FULL`（含 `waitlistAvailable=true`，UC-07 A1）、`SCHEDULE_CONFLICT`（`details` 含冲突活动与时段，UC-08）、`DUPLICATE_APPLICATION`、`PROFILE_INCOMPLETE`、`ELIGIBILITY_FAILED`、`STATE_CONFLICT`（活动已截止或已下架）。
- **APP-02** 返回本人报名，`status` 取 `PENDING|CONFIRMED|CANCELLED|REJECTED|EXPIRED|COMPLETED|ABSENT|INVALIDATED`。
- **APP-03** 本人返回完整详情；该活动组织者仅返回披露字段与状态（不含未授权联系方式）；越权返回 `403` 并留痕（UC-20 A1）。
- **APP-04** 必须带 `Idempotency-Key`。活动已开始返回 `409 STATE_CONFLICT`（UC-09 A1）；已撤销的报名返回 `409 STATE_CONFLICT`（UC-09 A2）。成功 `200` 返回 `{ applicationId, status: "CANCELLED", remainingSeats, promotedWaitlistEntry }`，名额立即释放并触发候补补位判断（REQ-08）。

### 5.8 候补

| 编号 | 方法与路径 | 权限 | 增量 | 用例 |
| --- | --- | --- | --- | --- |
| WL-01 | `POST /opportunities/{opportunityId}/waitlist` | 参与者 | v0.2 | UC-10 |
| WL-02 | `DELETE /opportunities/{opportunityId}/waitlist/me` | 本人 | v0.2 | UC-10 |
| WL-03 | `GET /me/waitlist` | 参与者 | v0.2 | UC-10 |

- **WL-01** 请求体与 APP-01 相同，入队仅保存快照及授权，不占名额，不向组织者披露。必须带 `Idempotency-Key`。成功 `201` 返回 `{ waitlistId, position, status: "WAITING" }`；同一键重试返回首次结果，不重复入队、不改变序号；不同键重复入队返回 `409 DUPLICATE_APPLICATION`；仍有名额返回 `409 STATE_CONFLICT`。同一活动不重复入队（REQ-09）。
- **WL-02** 主动退出，`204`；退出后后续序号前移，其他记录 `position` 由服务端重算，客户端不缓存序号。
- **WL-03** 分页返回本人候补 `{ waitlistId, opportunityId, opportunityTitle, position, status, joinedAt, promotionDeadline }`。`promotionDeadline` 为服务端按配置计算的补位确认时限；审核确认模式下若已补位，`status` 变为 `PROMOTED` 并同时出现在「我的报名」`PENDING`（Q-02）。

### 5.9 名单与邀请

| 编号 | 方法与路径 | 权限 | 增量 | 用例 |
| --- | --- | --- | --- | --- |
| LIST-01 | `GET /opportunities/{opportunityId}/applications` | 该活动组织者、运营者 | v0.2 | UC-20 |
| LIST-02 | `POST /applications/{applicationId}/decision` | 该活动组织者 | v0.2 | UC-20 |
| LIST-03 | `GET /opportunities/{opportunityId}/candidates` | 该活动组织者 | v0.2 | UC-21 |
| INV-01 | `POST /opportunities/{opportunityId}/invitations` | 该活动组织者 | v0.2 | UC-21 |
| INV-02 | `GET /me/invitations` | 参与者 | v0.2 | UC-11 |
| INV-03 | `POST /invitations/{invitationId}/accept` | 受邀者本人 | v0.2 | UC-11 |
| INV-04 | `POST /invitations/{invitationId}/decline` | 受邀者本人 | v0.2 | UC-11 |

- **LIST-01** 只返回模板 `disclosureFields` 声明的字段，`contact` 在保留期外置空（`null` 并在 `contactExpired=true` 标明，UC-20 A2）。支持 `status` 过滤；`applicationMode=DIRECT` 时不返回确认/拒绝操作提示（UC-20 A4）。
- **LIST-02** 请求 `{ decision: "CONFIRM"|"REJECT", reason }`，必须带 `Idempotency-Key`。`CONFIRM` 先复核已确认时段，冲突返回 `409 SCHEDULE_CONFLICT` 并保留原预占。成功时将 `PENDING` 转 `CONFIRMED` 且不再扣减名额；`REJECT` 释放预占并触发候补补位。非 `PENDING` 状态返回 `409 STATE_CONFLICT`；非本人活动 `403`；操作写审计（REQ-08、REQ-12）。
- **LIST-03** 只在 `candidatePoolEnabled=true` 时可用，否则 `404 CANDIDATE_POOL_DISABLED`。返回 `{ candidateId, grade, major, skills, matchScore, invited }`，不含姓名、手机号、微信号（REQ-17）。
- **INV-01** 请求 `{ candidateIds: [], expiresAt }`，必须带 `Idempotency-Key`，同一键重试返回同一批 `invitationIds` 且不重复预占。整批原子处理：候选全部通过校验且名额足够时才发出全部邀请；任一候选已邀请或已报名返回 `409 STATE_CONFLICT`（`details.candidateIds` 列出冲突候选），名额不足返回 `409 SEAT_FULL`（UC-21 A3），两种情况都不发出任何邀请。成功 `201` 返回 `{ invitationIds, expiresAt, reservedSeats }`。预占模型见 §7 D-01。
- **INV-02** 返回 `{ invitationId, opportunityId, opportunityTitle, status, expiresAt, candidateSummary }`，`status` 取 `PENDING|ACCEPTED|DECLINED|EXPIRED|INVALIDATED`。
- **INV-03** 请求体与 APP-01 相同，由本人确认预填内容及披露范围。接受时复核资格及所有时段，不符合资格返回 `422 ELIGIBILITY_FAILED`，冲突返回 `409 SCHEDULE_CONFLICT` 并指出冲突活动及时段。校验失败不生成报名，有效邀请保留预占，可在到期前更正后换键重试或拒绝。必须带 `Idempotency-Key`。接受后生成 `CONFIRMED` 报名，`201` 返回 `{ applicationId, status: "CONFIRMED", seatReserved: true }`；过期返回 `409 STATE_CONFLICT`（`details.reason="EXPIRED"`）；已拒绝或已接受返回 `409 STATE_CONFLICT`。名额已在发出时预占，接受不再二次占额（见 §7 D-01）。
- **INV-04** 必须带 `Idempotency-Key`。拒绝邀请，`200` 返回 `{ invitationId, status: "DECLINED", releasedSeats }`；同一键重试返回首次结果，名额只释放一次；不产生负面记录（REQ-17）。

### 5.10 到场与完成

| 编号 | 方法与路径 | 权限 | 增量 | 用例 |
| --- | --- | --- | --- | --- |
| ATT-01 | `PATCH /opportunities/{opportunityId}/attendance` | 该活动组织者 | v0.3 | UC-22 |
| ATT-02 | `POST /opportunities/{opportunityId}/completion` | 该活动组织者 | v0.3 | UC-22 |

- **ATT-01** 使用 `PATCH` 语义：只更新 `records` 中列出的报名记录，未列出的记录保持原值，因此支持分批登记；同一 `applicationId` 再次登记时覆盖该条状态，不重复生成记录。请求 `{ records: [{ applicationId, attendance: "ATTENDED"|"ABSENT" }] }`，必须带 `Idempotency-Key`，每批使用新键，失败重试复用原键。只允许 `CONFIRMED` 报名登记；b 类活动返回 `409 STATE_CONFLICT`（UC-22 A4）；活动未开始允许提前登记，返回 `200` 并提示 `completionAllowed=false`（UC-22 A1）；非本人活动 `403` 并留痕（UC-22 A3）。响应中的计数为累计值，不是本批次数量。
- **ATT-02** 无请求体，必须带 `Idempotency-Key`。活动未结束返回 `409 STATE_CONFLICT`；存在未登记到场的已确认报名时返回 `409 STATE_CONFLICT` 并列出 `unregisteredApplicationIds`（UC-22 验收：提示先完成到场登记）。成功 `200` 返回 `{ opportunityId, completedCount, absentCount, confirmedAt }`，到场者 `COMPLETED`、未到场者 `ABSENT`，并生成参与记录（REQ-16）。

### 5.11 参与记录

| 编号 | 方法与路径 | 权限 | 增量 | 用例 |
| --- | --- | --- | --- | --- |
| REC-01 | `GET /me/participations` | 参与者 | v0.3 | UC-13 |
| REC-02 | `GET /me/participations/export` | 本人 | v0.3 | UC-13 |

- **REC-01** 支持 `type`、`from`、`to`、`page`；按时间倒序返回 `{ recordId, opportunityId, title, type, role, startAt, endAt, organizer, completionStatus, invalidated }`。活动撤销后 `invalidated=true` 且记录保留（REQ-11）。无记录返回空列表（UC-13 A1）。
- **REC-02** 返回 `text/csv`，只含本人记录；范围为空返回 `422 FIELD_INVALID`（UC-13 A3）。导出不写运营审计，仅记录本人操作日志。

### 5.12 通知与偏好

| 编号 | 方法与路径 | 权限 | 增量 | 用例 |
| --- | --- | --- | --- | --- |
| NTF-01 | `GET /me/notifications` | 已登录 | v0.3 | UC-14 |
| NTF-02 | `GET /me/notifications/unread-count` | 已登录 | v0.3 | UC-14 |
| NTF-03 | `POST /me/notifications/{notificationId}/read` | 本人 | v0.3 | UC-14 |
| NTF-04 | `POST /me/notifications/read-all` | 本人 | v0.3 | UC-14 |
| PREF-01 | `PUT /me/notification-preferences` | 已登录 | v0.3 | UC-14 |
| PREF-02 | `POST /me/email-verifications` | 已登录 | v0.3 | UC-14 |
| PREF-03 | `POST /me/email-verifications/confirm` | 已登录 | v0.3 | UC-14 |

- **NTF-01** 支持 `unreadOnly`，分页返回 `{ notificationId, eventType, title, body, read, createdAt }`；`eventType` 取 `INVITATION|APPLICATION_CONFIRMED|APPLICATION_CANCELLED|WAITLIST_PROMOTED|INVITATION_EXPIRING|OPPORTUNITY_CHANGED|OPPORTUNITY_WITHDRAWN|COMPLETION_CONFIRMED|QA_ANSWERED|REPORT_RESULT`（REQ-13）。
- **NTF-02** 返回 `{ unread }`。
- **NTF-03 / NTF-04** 标记已读，`204`；重复标记保持已读，幂等。
- **PREF-01** 请求 `{ mailEnabled, mailAddress }`；开启但邮箱未验证返回 `422 EMAIL_NOT_VERIFIED`（UC-14 A1）。未开启邮件通知时只生成站内通知。
- **PREF-02** 请求 `{ mailAddress }`，`202` 触发验证邮件（通过 Outbox 异步发送）；学校邮箱与普通邮箱同一流程（REQ-13）。 该邮件用于验证目标地址，不要求已验证或已开启业务邮件。新请求撤销前一凭据。
- **PREF-03** 请求 `{ token }`，`200` 返回 `{ emailVerified: true }`；无效或过期令牌返回 `422 FIELD_INVALID`。 仅当前账号可一次性消费有效令牌，过期、撤销、已用或归属不符均按无效处理。

### 5.13 举报、审核、治理、统计与导出

| 编号 | 方法与路径 | 权限 | 增量 | 用例 |
| --- | --- | --- | --- | --- |
| RPT-01 | `POST /opportunities/{opportunityId}/reports` | 参与者、组织者 | v0.3 | UC-16 |
| RPT-02 | `GET /admin/reports` | 运营者 | v0.3 | UC-24 |
| RPT-03 | `POST /admin/reports/{reportId}/decision` | 运营者 | v0.3 | UC-24 |
| ADM-01 | `GET /admin/opportunities` | 运营者 | v0.3 | UC-23 |
| ADM-02 | `POST /admin/opportunities/{opportunityId}/review` | 运营者 | v0.3 | UC-23 |
| USR-01 | `GET /admin/accounts` | 运营者 | v0.3 | UC-27 |
| USR-02 | `POST /admin/accounts/{accountId}/actions` | 运营者 | v0.3 | UC-27 |
| STAT-01 | `GET /admin/statistics/operations` | 运营者 | v0.3 | UC-25 |
| EXP-01 | `POST /admin/exports` | 运营者 | v0.3 | UC-26 |
| EXP-02 | `GET /admin/exports/{exportId}/download` | 运营者 | v0.3 | UC-26 |

- **RPT-01** 请求 `{ reason }`，必须带 `Idempotency-Key`；原因为空返回 `422 FIELD_INVALID`（UC-16 A2）；同一用户重复举报同一活动返回 `409 DUPLICATE_REPORT`，`details.mergedInto` 给出原举报号（UC-16 A1）。
- **RPT-02** 支持 `status=PENDING|IN_PROGRESS|UPHELD|DISMISSED|MERGED` 与分页。
- **RPT-03** 请求 `{ action: "WARN"|"UNPUBLISH"|"DISMISS", conclusion }`；`UNPUBLISH` 同时将活动置 `WITHDRAWN`；非 `PENDING|IN_PROGRESS` 返回 `409 STATE_CONFLICT`；写审计并向举报人与组织者生成通知（UC-24）。
- **ADM-01** 默认 `status=PENDING_REVIEW`，返回模板完整性检查结果 `templateCheck: { passed, missingFields }`（UC-23 A1）。
- **ADM-02** 请求 `{ decision: "APPROVE"|"REJECT", reason }`；通过后 `RECRUITING` 并进入公开列表；驳回必须带 `reason` 且活动 `REJECTED`，组织者可修改后重提（UC-23）。非 `PENDING_REVIEW` 返回 `409 STATE_CONFLICT`；写审计并通知组织者。
- **USR-01** 支持 `keyword`、`status`、`organizerQualified` 过滤，返回 `{ accountId, displayName, accountStatus, organizerQualified, createdAt }`，不返回手机号、邮箱等隐私字段（REQ-21）。
- **USR-02** 请求 `{ action: "BAN"|"UNBAN"|"REVOKE_ORGANIZER", reason }`，必须带 `Idempotency-Key`。处置自身账号返回 `422 SELF_ACTION_NOT_ALLOWED`（UC-27 A1）；封禁后该账号会话失效，未完成报名由服务端通知组织者（UC-27 A2）。成功 `200` 返回 `{ accountId, accountStatus, organizerQualified, decidedAt, auditId }`，写审计（REQ-21）。
- **STAT-01** 返回四类聚合指标与样本抑制标记：`{ range, metrics: { applications, attendanceRate: { value, suppressed }, typeDistribution: [{ type, count, ratio, suppressed }], gradeRatio: [{ grade, ratio, suppressed }] }, generatedAt }`。某维度样本低于阈值时 `value=null`、`suppressed=true`，不出现姓名、学号、手机号（REQ-19、UC-25 A1）。
- 治理模块负责名单导出任务，审计模块负责字段授权和留痕。生成与下载均复核当前权限、字段范围及逐行授权，审计写入失败不得交付。
- **EXP-01** 请求 `{ opportunityId, fields: [] }`，必须带 `Idempotency-Key`，`202` 返回 `{ exportId, status: "PENDING" }`；无权限返回 `403 EXPORT_NOT_AUTHORIZED`（UC-26 A1）；字段超出授权范围返回 `403 EXPORT_NOT_AUTHORIZED` 并留痕（UC-26 A2）。
- **EXP-02** 文件就绪返回 `text/csv`，含操作人、时间、活动、字段范围与条数对应的审计记录；未就绪返回 `409 STATE_CONFLICT`；超期联系方式列置空（UC-26 A3）。

## 6. 关键交互约束

### 6.1 名额与状态

- 一次报名覆盖一个活动的全部时段，按活动共享容量。机会管理定义容量，匹配报名统一更新占用。待审核报名与待处理邀请均计入 `held`，候补排队不占额。`PENDING` 与 `CONFIRMED` 均计入容量（`remainingSeats = capacity - held - confirmed`）。
- 报名、确认、拒绝、取消、过期、候补补位、邀请接受或拒绝，全部在同一事务内更新报名状态与名额，条件更新防超员，重复调用不得二次占用或释放。
- 取消仅允许活动开始前；开始后返回 `409 STATE_CONFLICT`。

### 6.2 时段冲突

- 报名时比对本人已确认活动时段，重叠返回 `409 SCHEDULE_CONFLICT`，`details` 含冲突活动与时段（REQ-20）。
- 入队允许时间重叠。补位时逐段复核资格、时间及授权，未通过则记录原因并顺延，不扣减名额。审核模式只在进入待组织者确认时预占，审核被拒或超时后释放并顺延。截止取进入待确认时刻加配置时长与首次开始时间的较早者，默认建议 24 小时。客户端以 `promotionDeadline` 为准。
- APP-01、WL-01、INV-03 共用 `ApplicationCreateRequest`。先通过 OPP-02 展示模板声明，再由本人确认预填快照，提交 `templateVersion` 及 `disclosureConsent: true`。未明确同意返回 `422 FIELD_INVALID`，档案不全返回 `422 PROFILE_INCOMPLETE`，模板版本过期返回 `409 STATE_CONFLICT` 并要求重新确认。失败不写报名、候补或授权。
- 服务端按所示版本保存字段范围和授权时间。补位仅沿用入队时的有效授权，必要字段超出授权范围时顺延，退出或失效清除临时快照。组织者在确认前看不到联系方式，确认后仍按权限、授权范围和保留期过滤。

### 6.3 通知与 Outbox

- 业务事务内同时写入站内通知与待发邮件任务，事务提交后由后台任务投递；接口不等待投递结果，邮件失败不影响主流程（REQ-13、NFR-04）。
- 幂等键按「业务事件 + 收件人 + 渠道」生成，同一事件只生成一条待发任务；接口不暴露 Outbox 状态。

### 6.4 外部适配边界

| 外部服务 | 边界 | 契约表现 |
| --- | --- | --- |
| GitHub OAuth | 服务端接收回调、一次性校验 `state`、交换授权码、取最少身份信息 | 仅 `AUTH-04`、`AUTH-05`；失败或超时不产生半登录状态 |
| 第三方邮件 | 服务端适配器读取 Outbox 并调用服务商 | 无对外接口；模板只用事件所需字段 |
| 外部问卷平台 | 平台只保存链接与目标人群 | 仅 `SURVEY-02` 返回跳转地址，不接收答卷 |

## 7. 与数据库设计的衔接

本契约与 #59 的数据库设计按以下约定衔接。

| 编号 | 事项 | 当前契约处理 | 状态 |
| --- | --- | --- | --- |
| D-01 | 定向邀请 | INV-01 整批预占，INV-03 接受时转为已确认，拒绝或过期只释放一次 | 无余量在发出时拦截，接受时不再扣减 |
| D-02 | 候补确认 | 按 §6.2 计算补位审核截止时间 | WL-03 返回实际截止时间 |
| D-03 | 邮件通知 | 账号级总开关 `mailEnabled` | 当前版本不按事件细分 |
| D-04 | 名额计数 | 每个活动共享一份容量 | 余量扣除待处理邀请、待审核报名与已确认报名 |
| D-05 | 主键与时间 | UUID 与 RFC 3339 | 库内 UUID 与 timestamptz |

## 8. 未决事项

| 编号 | 事项 | 影响接口 |
| --- | --- | --- |
| Q-03 | 邮件服务商幂等与状态查询能力 | 无对外接口，影响 Outbox 内部实现 |
| — | #59 数据库设计合入后核对唯一约束与索引对接口语义的支撑 | `APP-01`、`INV-01`、`WL-01`、`RPT-01` |

## 9. 校验记录

| 检查项 | 方法 | 结果 |
| --- | --- | --- |
| OpenAPI 结构 | PyYAML 解析 `docs/design/openapi.yaml` | 通过，YAML 可解析，`openapi: 3.0.3` |
| 接口编号一致性 | 本文、`openapi.yaml` 的 `x-api-id`、`api-traceability.md` 三方比对 | 62 个操作一一对应 |
| `operationId` 唯一性 | 脚本统计 | 无重复 |
| 需求覆盖 | `x-requirements` 汇总 | REQ-01 ~ REQ-21 全部覆盖 |
| 用例覆盖 | `x-use-cases` 汇总 | UC-01 ~ UC-27 全部覆盖 |
| 通用错误响应覆盖 | 统计每个操作的 `responses` | 56 个受保护操作均有 `401`；带请求体的操作均有 `400`；33 个写操作均有 `429`；62 个操作均有 `500`；外部依赖操作有 `503` |
| 内部引用 | 解析 515 处 `$ref` | 0 处失效 |

逐项结果与覆盖矩阵见 [api-traceability.md](api-traceability.md) §9。
