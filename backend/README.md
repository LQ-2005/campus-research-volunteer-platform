# 后端启动与健康检查

在仓库根目录打开 PowerShell 7，使用 Java 21、Maven 和 Docker Compose。先用 `mvn -version` 确认 Maven 正在使用的 Java 版本。

本地 PostgreSQL 和 Spring Boot 共用环境变量 `DB_PASSWORD`。首次初始化时自行设置密码。已有数据卷请使用原数据库密码，修改环境变量不会重置卷中的密码。在同一个终端执行以下命令。

```powershell
$env:DB_PASSWORD = Read-Host 'PostgreSQL password' -MaskInput
docker compose up -d --wait postgres
mvn -f backend/pom.xml spring-boot:run
```

使用 IntelliJ IDEA 时，刷新 Maven 项目，在本地运行配置中设置同一个 `DB_PASSWORD`，重启 `VolunteerApplication`。不要提交包含密码的运行配置。本地 Compose 只在回环地址发布数据库端口。后端默认连接 `localhost:5432/campus`，其他环境可通过 `SPRING_DATASOURCE_URL` 和 `SPRING_DATASOURCE_USERNAME` 覆盖。

## AUTH-04 GitHub 授权入口

`GET /api/v1/auth/github/authorize` 默认关闭（v0.1 返回 `404 RESOURCE_NOT_FOUND`）。本地开发设置 `GITHUB_OAUTH_ENABLED=true`、`GITHUB_CLIENT_ID` 和 `GITHUB_REDIRECT_URI` 后启用；回调地址须与 GitHub OAuth App 配置一致，使用 HTTPS，本机 localhost/127.0.0.1 可用 HTTP。缺少或无效配置返回 `503 SERVICE_UNAVAILABLE`，邮箱登录仍可用。

入口返回无响应体的 302，固定跳转 GitHub 授权地址，显式发送空 `scope`，只使用公开的 GitHub 用户 ID，不申请额外的个人资料或邮箱权限。随机 state 和 PKCE 验证器保存在服务端临时会话中，5 分钟有效、一次性消费；重新发起授权会替换旧 state。浏览器通过 HttpOnly、SameSite=Lax 的 `YY_OAUTH_SESSION` Cookie 关联会话，HTTPS 部署设置 `SESSION_COOKIE_SECURE=true`。此 Cookie 不代表平台登录成功。临时会话仍为单实例内存，重启后失效。

`GET /api/v1/auth/github/callback` 已接入 AUTH-05。服务端另需设置 `GITHUB_CLIENT_SECRET`；回调消费 state 后携带 PKCE 验证器交换授权码，再读取 GitHub 用户 ID。两次外部请求共享 10 秒期限。取消、错误/过期/重放 state 或无效身份返回 `401 OAUTH_FAILED`，超时返回 `504 OAUTH_TIMEOUT`，外部服务或配置不可用返回 503；失败可继续使用邮箱登录。

V4 按 C23 新建 `oauth_identity`，仅有效的 `(provider, subject)` 唯一。首次 GitHub 登录在同一事务内创建账号、PARTICIPANT 角色和绑定；后续按 GitHub 用户 ID 命中原账号。外部邮箱不会合并到已有邮箱账号，也不会写为本地邮箱登录凭据。已封禁账号、运营角色或已撤销绑定通过此公开入口登录时失败。成功提交后签发 `YY_SESSION`、轮换 CSRF 并 302 返回 `/`，令牌不写入 URL 或响应体。

自动化测试使用本地 HTTP stub，不访问 GitHub；覆盖 PKCE、身份唯一性、并发首次登录、事务回滚、失败与超时。真实 GitHub 联调需配置 OAuth App，回调地址须指向后端回调路径。当前授权和登录会话均在单实例内存中，测试结果不代表多实例部署可用。

## 查看迁移和就绪状态

应用启动时，Flyway 从 `src/main/resources/db/migration` 加载 SQL。在另一个终端查看结果。

```powershell
Invoke-RestMethod http://localhost:8080/actuator/health/readiness
docker exec campus-postgres psql -U campus -d campus -c "SELECT version, script, success FROM flyway_schema_history ORDER BY installed_rank"
docker exec campus-postgres psql -U campus -d campus -c "\dt"
```

V1～V13 成功时，历史表中对应版本的 `success` 均为 `t`。就绪端点检查应用状态、数据库连接、V1～V13 成功记录，以及 `account`、`role_assignment`、`opportunity`、`schedule`、`oauth_identity`、`profile`、`profile_tag`、`availability`、`organizer_request`、`decision`、`decision_opportunity`、`audit_event`、`notification`、`template`、`template_field`、`survey_entry`、`application`、`invitation`、`waitlist_entry`、`waitlist_consent`、`waitlist_field`、`application_value`、`disclosure`、`disclosure_field`、`idempotency_record`、`mail_outbox`、`promotion_event` 表。全部正常时返回 HTTP 200 和 `UP`。缺少迁移记录或任一依赖表时返回 HTTP 503。启动迁移失败时应用可能直接退出，应先查看启动日志。

## Swagger UI 接口调试

启动后打开 `http://localhost:8080/swagger-ui/index.html`。页面展示已实现的 `/api/v1/**` 接口，JSON 文档位于 `/v3/api-docs`。完整设计契约仍以 `docs/design/openapi.yaml` 为准。

展开「AUTH-01 邮箱注册」，点击「Try it out」，填写邮箱和密码，再点击「Execute」。打开页面会下发 `XSRF-TOKEN` Cookie，Swagger UI 自动将它放入 `X-XSRF-TOKEN` 请求头。重复使用邮箱会返回 409。请求会真实写入当前连接的数据库，请使用开发环境账号。

若遇到 CSRF 403，刷新页面取得 Cookie 后重试。部署时可设置 `API_DOCS_ENABLED=false` 同时关闭 UI 和文档端点。当前使用 Springdoc 2.8.14，与 Spring Boot 3.5.x 的兼容范围及 CSRF 配置参见 [Springdoc 官方说明](https://springdoc.org/v2/faq.html)。

## AUTH-01 邮箱注册

V2 按数据字典 C01、C02 更新 `account` 并创建 `role_assignment`。V1 只有用户名和单个角色，无法据此推断登录邮箱和密码。若 V1 已有账号，迁移会停止并保留原数据，需先确定存量账号映射方案。

在 PowerShell 7 中先向注册路径发送 OPTIONS 获取 CSRF Cookie，再用同一会话提交 JSON。

```powershell
$registerUrl = [uri]'http://localhost:8080/api/v1/auth/register'
Invoke-WebRequest -Method Options -Uri $registerUrl -SessionVariable registrationSession | Out-Null
$token = $registrationSession.Cookies.GetCookies($registerUrl)['XSRF-TOKEN'].Value
$body = @{
    accountName = 'student@example.org'
    password = Read-Host '输入注册密码' -MaskInput
} | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri $registerUrl -WebSession $registrationSession -Headers @{ 'X-XSRF-TOKEN' = $token } -ContentType 'application/json' -Body $body
```

邮箱去除首尾空白、转小写后须为 4 至 32 个字符。密码至少 8 个字符且包含字母和数字。可选昵称 `displayName` 去除两端空白后最多 100 个字符，空白视为未设置。V5 将它存入 `account.display_name`，与报名用的档案姓名分开。成功响应为 201，账号状态为 `ACTIVE`，仅具备 `PARTICIPANT` 角色，`profileCompleted=false`。注册不会建立登录会话。

重复邮箱返回 409，字段错误返回 422，缺失或错误的 CSRF 令牌返回 403。单实例对同一邮箱每分钟允许 10 次通过字段校验的注册请求，超限返回 429。

## AUTH-02 密码登录

`POST /api/v1/auth/login` 接收字符串字段 `accountName`、`password`。可在 Swagger 中用已注册账号调试；直接请求时先向同一路径发 OPTIONS 获取 `XSRF-TOKEN`，再通过 `X-XSRF-TOKEN` 请求头提交。

成功返回 200 和账号、角色、入口及过期时间，设置有效期 12 小时的 `YY_SESSION`（HttpOnly、SameSite=Lax），并轮换 `XSRF-TOKEN`。后续请求须读取新的 CSRF Cookie。密码错误或账号不存在返回 401；正确凭据对应封禁账号或运营账号时返回 403。账号与来源 IP 分别按一分钟窗口限制最多 10 次登录请求（含成功及处理中请求），超限返回 429 和 `Retry-After: 60`。

本地 HTTP 调试默认 `SESSION_COOKIE_SECURE=false`，HTTPS 部署须设置为 `true`。本轮会话和限流保存在单实例内存，重启即清空，不适用于多实例共享登录。业务接口的权限校验随各自功能接入。

## AUTH-06 运营者独立入口登录

`POST /api/v1/admin/auth/login` 接收与普通登录相同的 `accountName`、`password`，仅允许具备已生效且未撤销的 `ADMIN` 角色的账号。成功返回 `entry: "ADMIN"`，签发 `YY_SESSION` 并轮换 CSRF 令牌；之后可使用现有 `/api/v1/me` 和 `/api/v1/auth/logout`。

普通账号进入管理入口、运营账号进入普通入口均返回 `403 ADMIN_ENTRY_REQUIRED`。凭据错误返回 401，封禁返回 403；失败不签发会话。入口由服务端路由确定，请求体里的 `entry` 不改变入口。两种登录共享账号/IP 每分钟 10 次的请求频率限制，也共享连续 5 次凭据错误后的账号锁定；成功登录会清除连续失败计数，锁定默认持续 15 分钟，可通过 `LOGIN_FAILURE_LOCK` 调整。失败记录的空闲过期时间取 15 分钟和配置锁定期中较长者。部署在反向代理后时，用 `TRUSTED_PROXY_CIDRS` 配置可信代理网段（CIDR，多个网段逗号分隔）；应用仅在直接连接方属于该网段时解析 `X-Forwarded-For`。同时应限制应用端口只允许可信代理访问，避免客户端绕过代理。

Swagger 中选择 AUTH-06 调试；直接请求时先向管理登录路径发 OPTIONS 获取 CSRF Cookie，再带 `X-XSRF-TOKEN` 提交。缺失或错误的 CSRF 令牌返回 403。本次不创建默认运营账号、不添加授予角色接口；需使用已配置有效 ADMIN 角色的账号。集成测试中的运营角色仅在回滚事务内创建。本功能无数据库迁移，不包含运营业务接口的权限实现。

## AUTH-03 退出登录

`POST /api/v1/auth/logout` 无请求体，携带当前 `YY_SESSION` Cookie 和 `X-XSRF-TOKEN` 请求头。成功撤销当前会话，清除登录 Cookie（`Path=/`、`Max-Age=0`），轮换 `XSRF-TOKEN`，返回无响应体的 204。同一账号的其他会话不受影响。

未携带登录 Cookie、会话已失效或重复退出时也返回 204；但仍需通过 CSRF 校验，令牌缺失或错误返回 403。首次请求可先向退出路径发 OPTIONS 获取 CSRF Cookie，重复退出时使用上次响应中的新令牌。Swagger 中可在登录后直接调用退出接口。本功能沿用内存会话，不涉及数据库迁移。

## AUTH-07 查询当前用户

登录后携带 `YY_SESSION` 调用 `GET /api/v1/me`，返回当前账号 ID、有效角色、账号状态及邮箱验证和通知开关。每次查询从数据库读取最新状态，不使用登录时的角色快照；客户端传入的账号 ID 不参与身份判定。响应设置 `Cache-Control: no-store`。GET 不需要 CSRF 请求头，但会提供 CSRF Cookie 供后续写请求使用。

未登录、未知/过期/已退出会话返回 `401 UNAUTHENTICATED`。账号被删除或封禁也返回 401，并撤销本次会话。此查询不能代替后续各业务接口的权限校验。

已设置注册昵称时返回 `displayName`，未设置时省略，不以邮箱或档案姓名代替。`profileCompleted` 与 PROF-01 使用同一规则。

## PROF-01 读取个人档案

参与者及具备参与者能力的组织者携带 `YY_SESSION` 请求 `GET /api/v1/me/profile`。只读取会话本人，查询参数不能指定其他账号。响应禁止缓存。无有效会话或账号已封禁返回 401，缺少角色权限返回 403。

V5 按数据字典新增 `profile`、`profile_tag` 和 `availability`。未建档时返回 200 和以下空结构，读取不会创建记录。

```json
{
  "basic": {"studentNo":"","name":"","phone":"","className":"","grade":"","major":""},
  "interests": [],
  "skills": [],
  "availability": [],
  "profileCompleted": false
}
```

基础信息六项均有值且至少有一个 `available=true` 时段时，完整度为 true。兴趣和技能可以为空。返回全部时段，按开始时间升序排列。档案保存由 PROF-02 提供。

读取已加密手机号需由服务端注入 `PROFILE_PHONE_KEY`（32 字节随机密钥的 Base64 编码）。`phone_cipher` 采用 AES-256-GCM，依次存放 12 字节随机 IV、密文和 16 字节认证标签，附加认证数据为账号 UUID 的小写标准字符串（UTF-8）。无手机号时无需密钥。已有密文但密钥缺失或认证失败时返回通用 500。

## PREF-01 设置邮件通知开关（REQ-13、UC-14）

登录后向 `PUT /api/v1/me/notification-preferences` 发送 `{"mailEnabled":true}` 开启邮件通知，传 `false` 关闭。携带 `YY_SESSION`、登录后最新的 `XSRF-TOKEN` Cookie 和同值的 `X-XSRF-TOKEN` 请求头。成功返回 200，可通过 `GET /api/v1/me` 的 `mailNotificationEnabled` 读回。

只有已验证通知邮箱的账号才能开启，否则返回 `422 EMAIL_NOT_VERIFIED` 并保留原设置。关闭无需验证。可选字段 `mailAddress` 仅校验格式，本接口只更新本人的 `account.mail_enabled`，不修改通知地址或验证状态。响应示例为 `{"mailEnabled":true,"mailAddress":null,"emailVerified":true}`。更换地址需走 PREF-02/03。

缺失或错误的 CSRF 令牌返回 403。通过 CSRF 校验但没有有效会话返回 401。缺少开关或邮箱格式无效返回 `422 FIELD_INVALID`。每个账号每分钟最多保存 60 次，超限返回 429。

## ROLE-01 提交组织者资格申请（REQ-06、UC-27）

参与者登录后向 `POST /api/v1/me/organizer-application` 发送以下 JSON。携带 `YY_SESSION`、登录后最新的 `XSRF-TOKEN` Cookie 和同值的 `X-XSRF-TOKEN` 请求头。

```json
{"statement":"希望组织校园志愿服务活动，已有两次活动协调经验。"}
```

成功返回 `201`，包含 `applicationId`、会话本人的 `accountId`、`status`（`PENDING`）、去除首尾空白的 `statement` 和 `submittedAt`。审核结论及时间均为 `null`。提交申请不会授予组织者角色。

V6 按 C05 创建 `organizer_request` 表。部分唯一索引保证同一账号只有一条待审申请。重复或并发提交时仅首次写入成功，其余返回 `409 STATE_CONFLICT`。驳回后可以重新提交，历史记录保留。已具备组织者资格的参与者再次申请也返回 409。

- 申请说明必填，不能全为空白，最多 500 个字符。字段校验失败返回 `422 FIELD_INVALID`，JSON 类型错误返回 `400 INVALID_REQUEST`。
- CSRF 令牌缺失或错误返回 403。通过 CSRF 校验后，无有效会话返回 401，缺少参与者角色或具有运营角色返回 `403 FORBIDDEN`。
- 单实例按账号限流，每分钟最多 60 次，超限返回 `429 TOO_MANY_ATTEMPTS` 和 `Retry-After: 60`。

## ROLE-02 查询本人组织者资格申请（REQ-06、UC-27）

携带 `YY_SESSION` 调用 `GET /api/v1/me/organizer-application`，无需请求体或 CSRF 请求头。服务端只按会话账号查询，按提交时间取最近一次申请。已取得组织者资格且保留参与者角色的用户仍可查询。

成功返回 `200` 和与 ROLE-01 相同结构的申请对象，响应禁止缓存。驳回后重新提交时返回新申请。待审时 `reviewedAt` 为 `null`，已审核时返回实际审核时间。`reviewConclusion` 从关联处置记录读取，待审或无处置记录时为 `null`。

无申请返回 `404 RESOURCE_NOT_FOUND`，会话无效返回 `401 UNAUTHENTICATED`，缺少参与者角色或具有运营角色返回 `403 FORBIDDEN`。运行 ROLE-01 的专项测试命令可同时验证查询权限、账号隔离、审核时间和重新申请后的查询结果。

## ROLE-03 运营者查询组织者资格申请列表（REQ-06、REQ-21、UC-27）

通过 AUTH-06 运营入口登录后，携带 `YY_SESSION` 调用 `GET /api/v1/admin/organizer-applications?status=PENDING&page=1&size=20`。只读查询无需 CSRF 请求头。普通入口的旧会话即使后来获得运营者角色也需重新从运营入口登录。

| 参数 | 规则 |
| --- | --- |
| `status` | 可选，取值为 `PENDING`、`APPROVED`、`REJECTED`。省略时查询全部状态。 |
| `page` | 从 1 开始，默认 1。 |
| `size` | 每页 1～20 条，默认 20。 |

成功返回 `200`，包含 `items`、`page`、`size`、`total` 和 `totalPages`。先按状态筛选，再按提交时间倒序分页，时间相同时按申请 ID 倒序。超过末页时返回空数组并保留筛选后的总数。每项字段与 ROLE-02 一致，已审核的结论按本页申请 ID 批量查询。响应禁止缓存。

会话无效或账号已封禁返回 `401 UNAUTHENTICATED`，普通入口会话或已失去运营权限返回 `403 FORBIDDEN`。状态非法或分页越界返回 `422 FIELD_INVALID`，分页类型错误返回 `400 INVALID_REQUEST`。

在测试用 PostgreSQL 上执行 `mvn -B -ntp -f backend/pom.xml "-Dtest=OrganizerReviewControllerTest,OrganizerReviewEndpointTest" test` 可验证权限、筛选、分页及同一提交时间下的排序。

## ROLE-04 运营者审核组织者资格申请（REQ-06、REQ-21、UC-27）

从 ROLE-03 获取申请 ID，使用运营入口登录后的 `YY_SESSION` 和最新的 `XSRF-TOKEN` Cookie，请求头 `X-XSRF-TOKEN` 使用相同令牌。向 `POST /api/v1/admin/organizer-applications/{applicationId}/decision` 发送以下任一 JSON 请求体。

```json
{"decision":"APPROVE"}
```

```json
{"decision":"REJECT","reason":"请补充活动组织经验"}
```

成功返回 `200` 和更新后的申请。批准后状态为 `APPROVED`，保留参与者角色，新增或恢复组织者角色。申请人用原会话刷新 AUTH-07 即可查看。驳回后状态为 `REJECTED`，写入一条站内通知，允许重新申请。审核说明最多 500 个字符，去除首尾空白后作为 `reviewConclusion` 返回。批准未填说明时使用“审核通过”，驳回必须填写原因。

- 无有效会话返回 401，非运营入口或无运营权限返回 `403 FORBIDDEN`，CSRF 校验失败返回 403。禁止审核本人申请（`422 SELF_ACTION_NOT_ALLOWED`）。
- 请求格式错误返回 400，字段非法返回 `422 FIELD_INVALID`，申请不存在返回 `404 RESOURCE_NOT_FOUND`，重复或并发审核仅第一次成功，后续返回 `409 STATE_CONFLICT`。单实例每名运营者每分钟最多 60 次，超限返回 429 和 `Retry-After: 60`。
- V7 新增 C21 处置、C16 审计和 C17 站内通知表。按账号 ID 顺序加锁后复核权限和申请归属。申请、角色、处置、成功审计及驳回通知同事务提交。越权拒绝在回滚后独立审计。资格申请通过 `decision.request_id` 关联，审计通过 `decision_id` 关联处置。
- `decision.report_id` 保留可空，待举报表建立后补外键。V10 已补充 `audit_event.application_id` 到报名表的外键。资格审核驳回和活动下架会写入站内通知，通知中心和邮件投递属于后续版本。

连接测试库后执行 `mvn -B -ntp -f backend/pom.xml "-Dtest=OrganizerDecisionEndpointTest,HealthEndpointTest" test`，验证并发审核、权限、通知、结论回读、审计失败回滚及 V7 就绪检查。

## TPL-01 获取活动类型模板（REQ-02、UC-17、UC-18）

携带有效的 `YY_SESSION` 调用 `GET /api/v1/opportunity-templates/{type}`，例如 `GET /api/v1/opportunity-templates/RESEARCH`。所有已登录账号均可读取，无需 CSRF 请求头。查询仅返回默认模板，不创建活动、不保存模板实例，也不授予发布权限。

| type | 主要字段 | requiresConsentNotice |
| --- | --- | --- |
| `RESEARCH` | 活动基础字段，另需知情同意说明 `consentNotice`、数据用途 `dataUsage`、保密要求 `confidentiality` | true |
| `VOLUNTEER` | 名称、描述、报名截止时间、活动时段、名额和报名确认模式必填 | false |
| `SURVEY` | 名称、截止时间、目标人群和外部问卷链接必填，不提供线下报名控件 | false |

成功返回 `200`。顶层 `type` 标识所选类型，`candidatePoolDefault=false`、`applicationModeDefault="REVIEW"`，问卷不使用这两项报名设置。每个 `fields` 元素包含 `key`、`label`、`dataType`、`required`、`visibleToOrganizer` 和 `options`。确认模式可选 `DIRECT` 或 `REVIEW`，非枚举字段选项为空数组。当前字段均为组织者可见的发布配置，不代表参与者授权披露个人信息。

`dataType` 是展示提示。发布时 `schedules` 仍为包含开始、结束时间的时段数组，`schedules.location` 与 `schedules.durationMinutes` 对应各时段的可选属性。`disclosureFields` 为字符串数组，问卷 `audience` 为目标人群对象，面向全体时需同时确认 `confirmAllAudience=true`。

会话无效或账号被封禁返回 `401 UNAUTHENTICATED`。按 TC-API-TPL-001，非法类型（含小写）返回 `422 FIELD_INVALID` 且 `field=type`。OpenAPI 列出的 `404 RESOURCE_NOT_FOUND` 用于类型合法但模板不存在的情况。当前三种类型均有默认模板。

连接测试库后执行 `mvn -B -ntp -f backend/pom.xml "-Dtest=TemplateControllerTest,TemplateEndpointTest" test` 验证模板、默认值、会话与异常响应。

## OPP-03 发布调研或志愿活动（REQ-01、REQ-02、REQ-18、UC-17）

取得组织者资格后，使用普通入口的 `YY_SESSION` 和最新的 `XSRF-TOKEN` Cookie，将同一 CSRF 令牌放入 `X-XSRF-TOKEN` 请求头，向 `POST /api/v1/opportunities` 发送 JSON。示例中的时间需要在发布时仍有效。

```json
{
  "type": "RESEARCH",
  "title": "校园步行体验访谈",
  "description": "参加一次访谈并核对访谈摘要。",
  "deadline": "2030-05-10T18:00:00+08:00",
  "schedules": [
    {"startAt": "2030-05-11T09:00:00+08:00", "endAt": "2030-05-11T10:00:00+08:00", "location": "图书馆研讨室"},
    {"startAt": "2030-05-12T09:00:00+08:00", "endAt": "2030-05-12T09:30:00+08:00"}
  ],
  "capacity": 12,
  "applicationMode": "REVIEW",
  "candidatePoolEnabled": false,
  "eligibilityRequirements": "本校在读学生",
  "itemRequirements": "请携带校园卡",
  "disclosureFields": ["grade"],
  "consentNotice": "自愿参与，可随时退出。",
  "dataUsage": "仅用于校园步行体验分析。",
  "confidentiality": "匿名汇总，不公开个人访谈记录。"
}
```

- `RESEARCH` 和 `VOLUNTEER` 都需提供类型、标题（最多 120 个字符）、描述、截止时间、至少一个时段、正整数名额及确认模式（`DIRECT` 或 `REVIEW`）。调研另需提供示例末尾三项说明。此接口不发布外部问卷。
- 时间使用带时区偏移的 RFC 3339 格式。截止时间须晚于数据库当前时间，且不晚于最早时段开始。时段起止必须递增，允许首尾相接，不允许重叠。时长由服务端按起止时间计算。所有时段共享一份名额。
- 成功返回 `201` 和 `OpportunityDetail`。活动立即进入 `RECRUITING`，初始余量等于名额，模板版本为 1。发布者来自会话。候选池默认关闭，披露范围默认空数组，字段声明不授予实际披露权限。v0.1 不开放报名提交和活动内容审核。
- 会话无效返回 401，无组织者资格或运营者账号返回 `403 FORBIDDEN` 并独立记录拒绝审计。CSRF 校验失败返回 403。格式错误返回 400，字段缺失或非法返回 `422 FIELD_INVALID`，时间越界返回 `422 TIME_RANGE_INVALID`。单实例每账号每分钟最多 60 次发布请求，超限返回 429 和 `Retry-After: 60`。
- V8 为活动补充资格和物品要求，将时段地点对齐为可空文本，新增 `template` 和 `template_field`。沿用 V3 的 `application_mode`。活动、模板字段和时段同事务写入，任一写入失败全部回滚。

使用测试库执行 `mvn -B -ntp -f backend/pom.xml "-Dtest=OpportunityPublishEndpointTest,OpportunityMigrationTest,HealthEndpointTest" test`，验证发布、权限、时间边界、事务回滚、迁移和就绪检查。

## OPP-01 浏览与筛选活动列表（REQ-01、REQ-04、UC-04）

携带有效 `YY_SESSION` 调用 `GET /api/v1/opportunities`，无需 CSRF 请求头。参与者、组织者和运营者均可访问。账号须正常，无需完成档案或满足报名资格。示例请求如下。

```http
GET /api/v1/opportunities?type=VOLUNTEER&keyword=图书&timeFrom=2030-05-01T00:00:00Z&timeTo=2030-05-31T23:59:59Z&page=1&size=20
```

| 可选参数 | 规则 |
| --- | --- |
| `type` | `RESEARCH`、`VOLUNTEER` 或 `SURVEY`，省略时不限类型。 |
| `keyword` | 去除首尾空白后在标题或描述中做不区分大小写的子串匹配。空白不筛选，百分号和下划线按字面匹配。 |
| `timeFrom`、`timeTo` | RFC 3339 时间，可仅传一端。时区偏移中的加号需编码为 `%2B`。同一时段须满足结束晚于下界、开始不晚于上界。多时段命中只计一次，无时段的问卷仅在未指定时间时参与检索。 |
| `page`、`size` | 从第 1 页开始，默认每页 20 条，允许 1～20 条。 |

成功返回 `200` 和 `items`、`page`、`size`、`total`、`totalPages`。仅返回 `RECRUITING`、`IN_PROGRESS`、`ENDED`，已结束排最后。组内按最早开始时间升序，无时段排在组末，同一时间按活动 ID 升序。无匹配时总数和页数均为 0，超出末页时保留筛选后的总数并返回空数组。

摘要使用全部时段的最早开始、最晚结束和首个时段的地点。剩余名额为活动容量减去已占名额。列表不返回问卷地址或联系方式。会话无效或账号封禁返回 `401 UNAUTHENTICATED`，时间范围倒置返回 `422 TIME_RANGE_INVALID`，类型、时间格式及分页参数非法返回 `422 FIELD_INVALID`。

连接测试库后执行 `mvn -B -ntp -f backend/pom.xml "-Dtest=OpportunitySearchEndpointTest" test`，验证发布后跨账号检索、可见状态、组合筛选、时段去重和 500 条数据分页。NFR-02 性能复测需在隔离库中准备 500 条公开活动，登录后每页请求 20 条，预热后轮询 25 页，统计 HTTP 响应时间 P95 和错误率。

## OPP-02 查看活动详情（REQ-04、REQ-05、UC-05）

使用 OPP-01 列表中的 `opportunityId`，携带有效的 `YY_SESSION` 调用 `GET /api/v1/opportunities/{opportunityId}`。只读查询无需 CSRF 请求头。响应禁止缓存。

- 已登录用户可以查看 `RECRUITING`、`IN_PROGRESS` 和 `ENDED` 活动。按开始时间排列全部时段，时长按分钟计算。摘要使用最早开始、最晚结束和首个时段地点。各时段共享名额，`remainingSeats` 为容量减去已占用数。
- 未填写的地点、资格、物品及调研说明等可选字段返回 `null`，前端可显示“未提供”。`disclosureFields` 仅列出模板中 `DISCLOSE` 的字段代码，无披露项时为空数组。没有实例模板的历史活动按版本 1 处理，默认关闭候选池，披露范围为空。
- 前端按 `deadline` 判断截止，接口保留原活动状态。v0.1 尚未开放报名提交，`viewerCanApply` 为 `false`。历史链接指向已撤销活动时返回 `200 WITHDRAWN`，不展示标题、正文、地点、时段或披露内容。
- 无效会话或封禁账号返回 `401 UNAUTHENTICATED`。活动不存在、ID 无效、草稿、待审核或已驳回均返回 `404 RESOURCE_NOT_FOUND`。

V9 按 C09 创建 `survey_entry`。详情只返回布尔值 `surveyEntry`，不返回外部地址、目标人群配置或用户档案。问卷未结束且未截止、链接协议为 HTTP(S)、当前参与者符合范围时入口可见。目标人群以 JSON 文本保存，例如 `{"grades":["2026"],"majors":["数学"]}`。年级和专业分别匹配，同一维度任选一个，两项均有限制时须同时满足。空对象表示全体参与者，配置缺失或损坏时隐藏入口。问卷发布和跳转接口另行实现。

连接测试库后执行 `mvn -B -ntp -f backend/pom.xml "-Dtest=OpportunityDetailEndpointTest,OpportunityMigrationTest,HealthEndpointTest" test`，覆盖跨账号发布、检索与详情读取、字段披露、历史链接、问卷可见性、V8 升级和 V9 就绪检查。

## SURVEY-01 发布线上问卷入口（REQ-01、REQ-02、REQ-15、REQ-18、UC-18）

组织者通过 `POST /api/v1/opportunities/surveys` 发布问卷。携带 `YY_SESSION`、`XSRF-TOKEN` Cookie 和同值的 `X-XSRF-TOKEN` 请求头。可先向同一路径发 OPTIONS 获取令牌。请求示例如下。

```json
{
  "title": "校园学习习惯调查",
  "description": "预计用时三分钟",
  "deadline": "2030-12-01T12:00:00+08:00",
  "surveyUrl": "https://example.org/forms/study",
  "audience": { "grades": ["2026"], "majors": ["数学"] }
}
```

标题必填，最多 120 个字符。说明可省略。截止时间须晚于数据库当前时间。链接最长 2048 个字符，须为带主机名的 HTTP(S) 地址。v0.1 仅校验格式，发布时不会访问外部链接。

`audience` 必填。年级和专业均为非空字符串数组，同一维度内任一值匹配即可，不同维度同时生效。省略某个维度或传空数组表示该维度不限。面向全体时传 `"audience": {}` 并在请求顶层传 `"confirmAllAudience": true`。

成功返回 `201 OpportunityDetail`，类型为 `SURVEY`，状态为 `RECRUITING`。活动、模板快照与 V9 的 `survey_entry` 在同一事务中写入。问卷没有时段、名额和报名模式。响应中的 `surveyEntry` 按当前用户的可见范围计算，不返回链接和目标人群。平台不保存题目和答卷。

无有效会话返回 401，越权发布返回 403 并记录审计。无效链接返回 `422 LINK_PROTOCOL_INVALID`，缺少必填字段、截止时间已过或全体范围未确认返回 `422 FIELD_INVALID`。与普通活动发布共用账号限流，超过每分钟 60 次返回 429。

## SURVEY-02 获取问卷跳转链接（REQ-15、UC-12）

参与者或组织者携带 `YY_SESSION` 请求 `GET /api/v1/opportunities/{opportunityId}/survey-redirect`，无需 CSRF 请求头。点击入口时重新校验角色、本人档案、问卷状态、截止时间和链接格式。组织者发布自己的问卷也须满足目标人群条件。

成功返回 `200` 和 `Cache-Control: no-store`。前端使用 `redirectUrl` 打开外部问卷。`expiresAt` 取问卷截止时间，表示平台允许获取入口的期限。平台不主动访问外部站点，无法判断外部页面是否仍在线，也不接收答卷。

```json
{
  "redirectUrl": "https://example.org/forms/study",
  "expiresAt": "2030-12-01T04:00:00Z"
}
```

- 无有效会话返回 `401 UNAUTHENTICATED`。角色无权限、目标人群不匹配或范围配置损坏返回 `403 FORBIDDEN` 并记录审计。
- ID 无效、非问卷活动、非公开活动或入口不存在返回 `404 RESOURCE_NOT_FOUND`。
- 已截止、结束或撤销返回 `409 STATE_CONFLICT`。链接格式无效或协议不是 HTTP(S) 返回 `422 LINK_PROTOCOL_INVALID`。

## OPP-05 撤销活动（UC-19）

启动前设置 `OPPORTUNITY_WITHDRAW_ENABLED=true` 启用撤销，默认关闭。组织者携带 `YY_SESSION` 和 CSRF 令牌发送 `POST /api/v1/opportunities/{opportunityId}/withdraw`，无需请求体。

只允许撤销本人发布且处于 `RECRUITING` 的活动。调研和志愿活动以最早时段开始时间为界，报名截止后、活动开始前仍可撤销。问卷没有时段，当前以截止时间为界。

成功返回 200 和状态为 `WITHDRAWN` 的受限活动详情。V10 新增报名、邀请和候补表。撤销在同一事务内释放名额，将待处理和已确认报名、待处理邀请标为 `INVALIDATED`，将等待中的候补标为 `EXPIRED`，并写入审计。保留历史记录，撤销后无法再获取问卷跳转链接。

- 无有效会话返回 401。CSRF 校验失败、资格不足或非本人活动返回 403。越权撤销会记录审计。
- 开关关闭或活动不存在返回 404。活动已开始、问卷已截止或重复撤销返回 `409 STATE_CONFLICT`。
- 与发布接口共用账号限流，超过每分钟 60 次返回 429。

## OPP-06 运营者下架违规活动（v0.3，REQ-18、UC-24）

设置 `OPPORTUNITY_UNPUBLISH_ENABLED=true` 启用下架，默认关闭，与组织者撤销开关独立。使用运营入口登录取得的 `YY_SESSION`，携带 `XSRF-TOKEN` Cookie 和同值的 `X-XSRF-TOKEN` 请求头，向 `POST /api/v1/opportunities/{opportunityId}/unpublish` 发送 JSON。

```json
{"reason":"活动内容违反平台招募规范"}
```

下架范围按公开检索状态确定，包括 `RECRUITING`、`IN_PROGRESS` 和 `ENDED`。成功返回 200 和状态为 `WITHDRAWN` 的受限详情。下架后活动不再出现在检索结果中，历史链接仍显示下架状态，不开放报名和问卷入口。

V11 新增 `decision_opportunity`，将处置决定关联到活动。下架、释放名额、终止有效报名和待处理邀请、结束候补、写入决定及审计、生成站内通知在同一事务中完成。组织者及本次受影响的用户每人收到一条 `OPPORTUNITY_WITHDRAWN` 通知。下架原因仅存入决定和审计，不向参与者披露。

- 原因须为非空白字符串，最多 500 个字符。原因或活动编号格式错误返回 400。
- 无有效会话返回 401。CSRF 校验失败、非运营者会话或处置本人活动返回 403。
- 开关关闭或活动不存在返回 404。重复下架或非公开状态返回 409。
- 同一运营账号每分钟超过 60 次下架请求返回 429，响应包含 `Retry-After`。

## APP-01 提交活动报名（v0.2，UC-07、UC-08）

默认关闭，设置 `APPLICATION_SUBMIT_ENABLED=true` 启用。启用前通过 `APPLICATION_SNAPSHOT_KEY` 提供独立的 32 字节随机密钥的 Base64 编码，跨重启保持一致，勿提交到仓库。缺少有效密钥时，需要保存快照字段的报名会失败并回滚。

参与者携带 `YY_SESSION`、`XSRF-TOKEN` Cookie 和同值的 `X-XSRF-TOKEN` 请求头，请求 `POST /api/v1/opportunities/{opportunityId}/applications`。每次新报名生成一个 UUID 放入 `Idempotency-Key` 请求头。先通过详情确认当前模板版本及披露范围。以下示例适用于声明披露年级的活动。

```json
{
  "templateVersion": 1,
  "contactSnapshot": {"grade": "2025"},
  "disclosureConsent": true,
  "extraFields": {}
}
```

- 仅调研、志愿活动可报名。详情中的 `viewerCanApply` 提供入口提示，提交时在活动和参与者账号加锁后重新校验。已确认活动的任意时段交叉均拦截，首尾相接允许。待处理邀请和候补不得重复占额。
- 资格要求目前为自由文本。空条件、无、不限、在校生、本校在读学生按完整档案处理。年级、专业和班级支持档案原值或带中文字段名前缀的精确匹配，如 `专业：数学`。无法核实的其他文本暂返回 `ELIGIBILITY_FAILED`。报名表自填内容不改变资格判断。
- 返回 201 和 `applicationId`、`status`、`remainingSeats`、`waitlistAvailable`。直接确认返回 `CONFIRMED`，审核预占返回 `PENDING`，均占一席。审核截止暂取 `APPLICATION_REVIEW_WINDOW`（默认 24h）与首次开始时间中较早的时点。
- V12 新增快照、披露授权及字段范围、幂等记录、补位事件和邮件待发表。仅保存模板声明的报名或披露字段，值使用 AES-GCM 加密，披露范围限于 DISCLOSE 字段。保留截止暂定为最后时段结束加 `APPLICATION_RETENTION`（默认 30d）。直接确认时写入站内通知，邮箱已验证且开启通知时同事务写邮件待发任务。此接口不执行邮件投递、到期清理或候补补位。
- 同账号、同活动、同键、同内容在 24 小时内回放首次业务结果。调整内容后使用新键，网络中断或事务失败时使用原键重试。同键改内容返回 `409 IDEMPOTENCY_KEY_REUSED`。
- 缺少或非法幂等键返回 400。无会话返回 401，非参与者或 CSRF 校验失败返回 403。功能关闭或活动不存在返回 404。超过每账号每分钟 60 次返回 429。
- 满额或已有优先补位返回 `409 SEAT_FULL`，`details[0].waitlistAvailable=true`。时段冲突返回 `409 SCHEDULE_CONFLICT` 和冲突活动、时段。重复报名返回 `409 DUPLICATE_APPLICATION`。活动不可报名或模板版本过期返回 `409 STATE_CONFLICT`。档案不全、资格不符、未明确授权或模板字段无效返回 422。

## APP-02 查看我的报名（v0.2，REQ-08、UC-13）

参与者携带 `YY_SESSION` 调用 `GET /api/v1/me/applications`，无需 CSRF 请求头。组织者保留参与者能力，同样可以查询本人报名；仅具运营角色或封禁账号不能访问。

| 参数 | 规则 |
| --- | --- |
| `status` | 可选，取值为 `PENDING`、`CONFIRMED`、`CANCELLED`、`REJECTED`、`EXPIRED`、`COMPLETED`、`ABSENT`、`INVALIDATED`，省略时返回全部状态。 |
| `page` | 从 1 开始，默认 1。 |
| `size` | 每页 1～20 条，默认 20。 |

成功返回 `200` 和 `Cache-Control: no-store`，响应包含 `items`、`page`、`size`、`total`、`totalPages`。只返回会话本人的报名，按提交时间倒序，同一提交时间按报名 ID 倒序。每项包含 `applicationId`、`opportunityId`、`opportunityTitle`、`status`、`submittedAt`，以及活动全部时段的最早 `startAt` 和最晚 `endAt`（无时段时为 `null`）。无报名或页码超出末页时返回空数组，并保留筛选后的总数。接口只读，不改变名额、报名状态或披露授权；联系方式与冲突信息由 APP-03 报名详情提供。

无有效会话返回 `401 UNAUTHENTICATED`，角色不符返回 `403 FORBIDDEN`，状态或分页越界返回 `422 FIELD_INVALID`，分页参数类型错误返回 `400 INVALID_REQUEST`。

连接测试库后执行 `mvn -B -ntp -f backend/pom.xml "-Dtest=MyApplicationsEndpointTest" test`，验证权限、本人隔离、状态筛选、时段摘要与分页。

## LIST-01 查看活动报名名单（v0.2，REQ-08、REQ-12、UC-20）

组织者或运营者携带 `YY_SESSION` 调用 `GET /api/v1/opportunities/{opportunityId}/applications`，与 APP-01 提交报名共用路径、方法不同。功能由独立开关控制，需设置 `ROSTER_ENABLED=true`，关闭时返回 `404 RESOURCE_NOT_FOUND`。

查询参数与 APP-02 相同：`status` 可选过滤八种报名状态，`page` 默认 1，`size` 默认 20、范围 1～20；非法取值返回 `422 FIELD_INVALID`，类型错误返回 `400 INVALID_REQUEST`。名单按提交时间倒序稳定分页，响应带 `Cache-Control: no-store`，结构为 `items`、`page`、`size`、`total`、`totalPages`，每项包含 `applicationId`、`opportunityId`、`opportunityTitle`、`status`、`submittedAt` 及活动时段摘要 `startAt`、`endAt`。

访问控制与隐私规则（UC-20）：

- 仅本活动组织者（活动所有者）可查看；其他账号返回 `403 FORBIDDEN` 并以独立事务写入 `LIST-01 DENIED` 审计留痕。
- 运营角色（ADMIN）可查看任意活动名单，每次成功查看在同一事务写入 `LIST-01 SUCCESS` 审计留痕；组织者本人查看不写审计。
- 联系方式只解密报名授权范围（`disclosure_field`）内声明的字段：确认后的报名（`CONFIRMED`、`COMPLETED`、`ABSENT`）返回 `contact` 映射，待审核等未到可见阶段的报名不返回 `contact`；保留期已过或授权被撤回时 `contactExpired=true` 且 `contact` 缺省。快照解密失败一律报错，不降级返回密文。
- 活动不存在返回 `404 RESOURCE_NOT_FOUND`。

连接测试库后执行 `mvn -B -ntp -f backend/pom.xml "-Dtest=RosterEndpointTest" test`，验证权限与审计留痕、空名单、披露字段过滤与可见阶段、保留期过期、状态筛选与分页、非法参数和活动不存在。

## LIST-02 确认或拒绝报名（v0.2，REQ-08、REQ-09、REQ-12、UC-20）

组织者携带 `YY_SESSION`、CSRF 凭据和 `Idempotency-Key` 调用 `POST /api/v1/applications/{applicationId}/decision`，请求体 `{ decision: "CONFIRM"|"REJECT", reason? }`（`reason` 可选、最长 500 字）。与 LIST-01 共用开关 `ROSTER_ENABLED=true`，关闭时返回 `404`。

- 仅本活动组织者可审核；其他账号（含运营者身份）返回 `403 FORBIDDEN` 并以独立事务写入 `LIST-02 DENIED` 审计，报名与名额不变。报名不存在返回 `404`；`decision` 非法或 `reason` 超长返回 `422 FIELD_INVALID`；缺少/非法幂等键或请求体返回 `400`；每账号每分钟超过 60 次返回 `429`。
- `CONFIRM`：先复核参与者全部已确认时段（ADR-003 锁序：活动 → 参与者账号 → 报名行），冲突返回 `409 SCHEDULE_CONFLICT`（`details` 含冲突活动 ID）并保留原预占；成功把 `PENDING` 转 `CONFIRMED`，不扣减名额，联系方式随即对组织者可见。`REJECT`：条件状态更新作为释放守卫，`PENDING` 转 `REJECTED` 并释放一次预占；活动仍可招募时同事务登记唯一 `promotion_event` 供补位处理器按序补位。
- 非 `PENDING` 状态或活动已开始、已撤销返回 `409 STATE_CONFLICT`。幂等范围为账号、操作 `LIST-02`、报名 ID 与请求键：24 小时内同键重试回放首次状态码与响应体（含失败结果），不重复释放名额；同键换内容返回 `409 IDEMPOTENCY_KEY_REUSED`。成功决定写入 `LIST-02 CONFIRMED`/`REJECTED` 审计。
- 响应返回 `200` 和决定后的报名摘要（`applicationId`、`opportunityId`、`opportunityTitle`、`status`、`submittedAt`、`startAt`、`endAt`、`contact`、`contactExpired`），响应带 `Cache-Control: no-store`。

连接测试库后执行 `mvn -B -ntp -f backend/pom.xml "-Dtest=DecisionEndpointTest" test`，验证权限与拒绝审计、确认后联系方式披露与名额不变、拒绝释放与补位登记、时段冲突保留预占、状态与活动守卫、幂等回放和请求校验。

## WL-01 加入候补队列（v0.2，REQ-09、REQ-12、REQ-20、UC-10）

名额已满时，参与者携带 `YY_SESSION`、CSRF 凭据和 `Idempotency-Key` 调用 `POST /api/v1/opportunities/{opportunityId}/waitlist`，请求体与 APP-01 相同（`templateVersion`、`contactSnapshot`、`disclosureConsent`、可选 `extraFields`）。受开关 `WAITLIST_ENABLED` 控制（默认关闭，关闭时返回 `404`）；请求路径命中现有 CSRF 过滤规则 `/api/v1/opportunities/*`。

- 仅参与者（`PARTICIPANT` 且非 `ADMIN`）可加入候补，其他身份返回 `403 FORBIDDEN`；活动不存在返回 `404`。按 ADR-003 锁序先锁活动、再锁参与者账号行，之后登记幂等键并做业务校验。
- 校验顺序与 APP-01 一致：活动必须处于招募中、未截止、未开始（否则 `409 STATE_CONFLICT`）；档案不完整返回 `422 PROFILE_INCOMPLETE`；模板版本不符返回 `409 STATE_CONFLICT` 并要求重新确认；未同意披露或快照字段非法返回 `422 FIELD_INVALID`；资格不符返回 `422 ELIGIBILITY_FAILED`。已有有效报名或待处理邀请返回 `409 STATE_CONFLICT`，同一活动换键重复入队返回 `409 DUPLICATE_APPLICATION`。仍有名额时返回 `409 STATE_CONFLICT`（提示直接报名）；候补队列允许时段重叠，补位时再重新核对。
- 入队只写 `WAITING` 记录与候补侧临时授权，不占名额、不向组织者披露：V13 新建 `waitlist_consent`（模板版本、授权时间）与 `waitlist_field`（逐项加密快照及 `allowed` 授权范围），快照 AES/GCM 加密且 AAD 绑定候补 ID。票号在活动锁内取当前最大值加一（允许空号），`position` 按该活动仍在 `WAITING` 的票号升序从 1 计算，退出无需批量改号。成功写入 `WL-01 WAITING` 审计。
- 幂等范围为账号、操作 `WL-01`、活动 ID 与请求键：24 小时内同键重放回放首次状态码与响应体，不重复入队、不改变序号；同键换内容返回 `409 IDEMPOTENCY_KEY_REUSED`。每账号每分钟超过 60 次返回 `429`。成功返回 `201` 和 `waitlistId`、`opportunityId`、`opportunityTitle`、`position`、`status=WAITING`、`joinedAt`（`promotionDeadline` 暂为空，仅在审核补位进入待审时有值），响应带 `Cache-Control: no-store`。

连接测试库后执行 `mvn -B -ntp -f backend/pom.xml "-Dtest=WaitlistJoinEndpointTest" test`，覆盖权限与会话、满员入队与快照加密存储、同键回放与键复用冲突、余量拒绝、模板/授权/资格/档案校验、截止与已开始活动守卫、多人排队序号及已有报名互斥。

## WL-02 主动退出候补（v0.2，REQ-09、UC-10）

本人携带 `YY_SESSION` 和 CSRF 凭据调用 `DELETE /api/v1/opportunities/{opportunityId}/waitlist/me`，无请求体、无 `Idempotency-Key` 要求。与 WL-01 共用开关 `WAITLIST_ENABLED`，关闭时返回 `404`。

- 仅本人（`PARTICIPANT` 且非 `ADMIN`）可退出自己的候补；其他身份返回 `403 FORBIDDEN`，无会话返回 `401`，活动不存在或本人无 `WAITING` 记录返回 `404 RESOURCE_NOT_FOUND`。按 ADR-003 锁序先锁活动、再锁参与者账号行，之后条件状态更新。
- 成功返回 `204`（`Cache-Control: no-store`），响应无内容。条件更新只结束仍在排队的记录：`WAITING` 转 `CANCELLED`，票号保留（允许空号），他人 `position` 按剩余 `WAITING` 票号升序实时重算，客户端不缓存序号。
- 退出同事务删除候补侧临时数据（`waitlist_consent` 与其级联的 `waitlist_field` 快照），并写入 `WL-02 CANCELLED` 审计。退出后可重新调用 WL-01 入队，取得新的票号排在队尾；名额占用前后不变。已退出后再次退出返回 `404`。

连接测试库后执行 `mvn -B -ntp -f backend/pom.xml "-Dtest=LeaveWaitlistEndpointTest" test`，覆盖权限与会话、退出清理临时快照与审计、重复退出守卫、序号重算及退出后重新入队。

## WL-03 查看我的候补（v0.2，REQ-09、UC-10）

本人携带 `YY_SESSION` 调用 `GET /api/v1/me/waitlist`，支持 `page`（≥1，默认 1）和 `size`（1~20，默认 20）分页。与 WL-01 共用开关 `WAITLIST_ENABLED`，关闭时返回 `404`；无会话返回 `401`，非参与者身份返回 `403`，分页参数越界返回 `422 FIELD_INVALID`（`field` 标明 `page` 或 `size`）。

- 返回 `200` 和 `Cache-Control: no-store` 的分页列表：`items`（`waitlistId`、`opportunityId`、`opportunityTitle`、`position`、`status`、`joinedAt`、`promotionDeadline`）、`page`、`size`、`total`、`totalPages`。按加入时间倒序排列，跨活动聚合本人全部候补记录（含已退出、已失效的历史条目，`status` 标明当前状态）。
- `position` 由服务端实时计算：`WAITING` 按该活动有效队列票号升序从 1 计算，前序成员退出后自动前移；其他状态按加入时的票号顺序计算，原票号不变。
- `promotionDeadline` 仅在审核补位已把候补转 `PROMOTED` 且关联报名仍为 `PENDING` 时返回该报名的审核截止（服务端取配置时长届满与活动首次开始的较早时刻，Q-02），其余状态为空。审核确认模式下补位记录同时出现在「我的报名」`PENDING`。

连接测试库后执行 `mvn -B -ntp -f backend/pom.xml "-Dtest=ListMyWaitlistEndpointTest" test`，覆盖权限与会话、实时序号与状态展示、退出后序号重算、跨活动分页倒序及 PROMOTED 条目的补位确认时限。

## MATCH-01 查看匹配推荐（v0.2，REQ-07、UC-06）

参与者携带 `YY_SESSION` 调用 `GET /api/v1/me/matches`，支持 `page`（≥1，默认 1）和 `size`（1~20，默认 20）分页。只读接口，无需 CSRF 与幂等键。受独立开关控制，需设置 `MATCH_ENABLED=true`，关闭时返回 `404 RESOURCE_NOT_FOUND`。

- 档案不完整返回 `200` 空列表且 `profileRequired=true`，不报错；否则返回 `200` 和 `Cache-Control: no-store` 的分页列表：`items`（`opportunityId`、`title`、`type`、`startAt`、`endAt`、`matchScore`、`conflict`）、`page`、`size`、`total`、`totalPages`、`profileRequired=false`。
- 硬过滤：候选仅限招募中、未截止且时段未开始的活动；资格按报名同一条 `EligibilityPolicy` 策略核对，不满足的机会不出现；有时段的活动每个时段都必须与本人可用窗口（`availability` 且 `available=true`）相交，无时段的问卷不受时段约束。
- `matchScore` 只影响排序：可用窗口对活动时段时长的覆盖率（0~1，两位小数），无时段问卷为满分；排序为分数降序，同分按开始时间与 ID 稳定排列。
- `conflict` 恒有值：候选时段与本人 `CONFIRMED` 报名的其他活动重叠时 `hasConflict=true` 并列出 `conflictingOpportunityIds` 与原因（候选自身不计冲突），否则为空列表且原因置空。
- 无会话返回 `401`，非参与者身份返回 `403`，分页参数越界返回 `422 FIELD_INVALID`（`field` 标明 `page` 或 `size`）。候选与时段在同一只读 `REPEATABLE_READ` 快照内读取。

连接测试库后执行 `mvn -B -ntp -f backend/pom.xml "-Dtest=MatchEndpointTest" test`，覆盖权限与会话、分页校验、档案不完整提示、资格与时段硬过滤、覆盖率排序、已确认活动冲突标注及分页。该测试类会在开始前清除其他测试遗留的活动数据（本接口全局扫描招募中活动，断言依赖干净数据）。

## APP-04 取消报名（v0.2，REQ-08、REQ-09）

与 APP-01 共用开关，需设置 `APPLICATION_SUBMIT_ENABLED=true`。参与者携带 `YY_SESSION`、`XSRF-TOKEN` Cookie 和同值 `X-XSRF-TOKEN` 请求头，在 `Idempotency-Key` 放入本次操作新生成的 UUID，请求 `POST /api/v1/applications/{applicationId}/cancel`，无请求体。

- 仅报名人本人可取消 `PENDING` 或 `CONFIRMED` 报名，且必须在活动首次开始前。成功返回 200 和 `applicationId`、`status=CANCELLED`、释放后的 `remainingSeats`。补位结果异步处理，未确定时省略 `promotedWaitlistEntry`，不返回补位报名。
- 活动已开始、活动已撤销或报名处于其他状态返回 `409 STATE_CONFLICT`。非本人返回 403 `FORBIDDEN` 并单独写入拒绝审计，报名与占用不变。缺少或非法幂等键返回 400，无会话返回 401，CSRF 校验失败返回 403，报名不存在或功能关闭返回 404，每账号每分钟超过 60 次返回 429。
- 报名状态条件更新、释放占用、成功审计（`APP-04`）、幂等结果在同一事务提交，仅当旧状态确实改变一行时扣减一次占用。活动仍可招募且候补队列非空时同事务写入唯一 `promotion_event`，供后续补位处理器按序处理；本接口不直接生成补位报名。活动截止后、首次开始前仍允许取消，但不再登记补位事件。
- 幂等范围为账号、操作 `APP-04`、报名 ID 与请求键。24 小时内同键重试回放首次状态码与响应体（包括首次失败结果），不重复释放；记录过期后同键按新请求执行。取消不删除报名记录、报名快照或披露授权。

连接测试库后执行 `mvn -B -ntp -f backend/pom.xml "-Dtest=CancelApplicationEndpointTest" test`，验证权限与审计、状态守卫、幂等回放、补位事件登记、并发释放一次及审计失败回滚。

## V3 活动与时段约束（#79）

V3 保留 V1/V2 和现有 `application_mode` 列名，按类型约束容量：问卷的容量、报名模式须为空且占用为 0；调研和志愿须有正容量、DIRECT/REVIEW 模式，且占用不超过容量。报名模式不再有默认值，发布时应显式传入。新活动默认 DRAFT，标题最长 120；时段地点可空，同活动的起止时间组合唯一。

升级不会改写已有活动的状态或修剪历史数据。如已有超额容量、过长标题、重复时段等不符合新约束的数据，迁移事务会回滚；应备份并核对这些记录后再重试，不要修改已执行的 V1/V2。`OpportunityMigrationTest` 使用独立随机 schema，覆盖空库、V2 升级、约束拒绝及迁移失败回滚，测试结束清理自己的 schema。

## 自动化测试

`OrganizerApplicationControllerTest` 覆盖 ROLE-01 的会话、权限、CSRF、字段校验和响应。连接测试用 PostgreSQL 后，在仓库根目录执行 `mvn -B -ntp -f backend/pom.xml "-Dtest=OrganizerApplicationControllerTest,OrganizerApplicationEndpointTest,HealthEndpointTest" test`，验证真实写入、重复提交、并发冲突、驳回后重提和 V6 就绪检查。并发用例使用独立连接，测试结束仅清理本次创建的账号和相关数据。

`RegisterEndpointTest` 通过 MockMvc 调用真实注册路由，覆盖成功及唯一 PARTICIPANT 角色、规范化邮箱冲突、弱密码字段错误、CSRF 缺失或错误和失败后数据库无额外写入。集成测试使用事务回滚。

## 后端 CI

涉及后端、Compose 或 CI 配置的 PR 以及合入 main 的相关改动会触发 [Backend CI](../.github/workflows/backend.yml)。工作流在新运行器上生成临时密码，启动空的 PostgreSQL 16，再用 Java 21 执行 `mvn -B -ntp -f backend/pom.xml verify`，包含注册接口、活动发布、检索与详情查询、就绪检查及迁移约束测试。

## 项目结构

后端采用模块化单体，所有模块在同一个 Spring Boot 应用中运行。源码位于 `src/main/java/org/yanyuan/volunteer`。

| 模块目录 | 职责 |
| --- | --- |
| `account` | 账号与偏好 |
| `opportunity` | 参与机会管理 |
| `application` | 匹配报名与邀请 |
| `waitlist` | 候补 |
| `notification` | 通知与邮件投递 |
| `participation` | 到场与参与记录 |
| `governance` | 平台治理与导出 |
| `audit` | 隐私授权与审计 |

各业务模块预留 `controller`、`service`、`mapper` 和 `entity` 目录，分别用于接口、业务处理、数据访问和业务实体。当前使用 Spring JDBC 访问 PostgreSQL。跨模块调用通过公开能力协作，数据写入职责以概要架构设计为准。
