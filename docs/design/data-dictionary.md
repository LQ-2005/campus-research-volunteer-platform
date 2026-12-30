# 数据字典与迁移设计

**状态**　评审初稿　｜　**任务**　[#68](https://github.com/LQ-2005/campus-research-volunteer-platform/issues/68)　｜　**基线**　[数据库概要设计](database.md)、[ADR-003](adr/ADR-003.md)、[API 契约](api-contract.md)

本文覆盖 v0.1～v0.3 的 C01～C23 和辅助表，用于指导后续 PostgreSQL 和 Flyway 实施。本次不执行迁移。字段长度、默认值及非 API 固定的状态集合是详细设计建议，须结合前端、构件设计和测试评审后定稿。系统不保存外部问卷题目、答卷、录音或实验数据。

## 阅读约定

每行表示一列。类型为 PostgreSQL 类型，时间一律采用 `timestamptz`。字符串长度以字符计数。键与引用列标出 PK 和 FK，复合约束见各表说明。可空列为“否”时禁止 NULL，默认值为“—”且不可空的字段须由写入方提供。主键 UUID 由服务生成，不在数据库设置隐含默认值。外键默认 `ON DELETE RESTRICT`，除候补临时字段清理外不自动级联删除。敏感字段存放密文，密钥和密文格式由服务端密钥管理实现决定。

`now()` 指事务时间，事务锁等待后的截止时间判断使用 PostgreSQL `clock_timestamp()`，在获得必要锁后获取，避免事务开始时间过时。枚举用 varchar 和 CHECK 实现，列表、字段集合拆为子表。按当前基线，机会共享容量、报名覆盖全部时段。API 里 title 最长 120、reason 最长 500、UUID 和 RFC 3339 时间等约束须同步保持一致。未列业务状态的集合需在迁移前经业务与测试共同确定。

## 核心表和辅助表

### C01　`account`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `display_name` | `varchar(100)` | 是 | — | — |
| `email_key` | `varchar(254)` | 是 | — | — |
| `password_hash` | `varchar(255)` | 是 | — | — |
| `notification_email_enc` | `bytea` | 是 | — | — |
| `email_verified_at` | `timestamptz` | 是 | — | — |
| `mail_enabled` | `boolean` | 否 | `false` | — |
| `status` | `varchar(16)` | 否 | `ACTIVE` | — |
| `created_at` | `timestamptz` | 否 | `now()` | — |

display_name 为可选注册昵称，空白视为未设置，不以邮箱或真实姓名回填。email_key 非空唯一；status ACTIVE/BANNED；邮箱登录需密码摘要，邮件验证需邮箱；邮箱标准化由服务处理。 notification_email_enc 保存验证通过的通知地址，与登录标识分开。通知地址变更时须重新验证，验证成功前不向新地址投递业务邮件。

### C02　`role_assignment`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `account_id` | `uuid` | 否 | — | PK，FK → `account.id` |
| `role` | `varchar(24)` | 否 | — | PK |
| `status` | `varchar(16)` | 否 | `ACTIVE` | — |
| `effective_at` | `timestamptz` | 否 | — | — |

PK(account_id,role)；role PARTICIPANT/ORGANIZER/ADMIN；status ACTIVE/REVOKED。

### C03　`profile`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `account_id` | `uuid` | 否 | — | PK，FK → `account.id` |
| `student_no` | `varchar(64)` | 是 | — | — |
| `name` | `varchar(100)` | 是 | — | — |
| `phone_cipher` | `bytea` | 是 | — | — |
| `class_name` | `varchar(100)` | 是 | — | — |
| `grade` | `varchar(32)` | 是 | — | — |
| `major` | `varchar(120)` | 是 | — | — |
| `updated_at` | `timestamptz` | 否 | `now()` | — |

档案可逐步填写，完整度按字段计算；手机号密文不进入日志。

### C04　`availability`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `account_id` | `uuid` | 否 | — | FK → `profile.account_id` |
| `starts_at` | `timestamptz` | 否 | — | — |
| `ends_at` | `timestamptz` | 否 | — | — |
| `available` | `boolean` | 否 | `true` | — |

CHECK starts_at < ends_at；索引(account_id,starts_at)；同人重叠由服务在账号锁下校验。

### C05　`organizer_request`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `applicant_id` | `uuid` | 否 | — | FK → `account.id` |
| `description` | `text` | 否 | — | — |
| `status` | `varchar(16)` | 否 | `PENDING` | — |
| `submitted_at` | `timestamptz` | 否 | `now()` | — |
| `reviewed_at` | `timestamptz` | 是 | — | — |

status PENDING/APPROVED/REJECTED；PENDING 的 applicant_id 部分唯一。

### C23　`oauth_identity`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `account_id` | `uuid` | 否 | — | FK → `account.id` |
| `provider` | `varchar(32)` | 否 | — | — |
| `subject` | `varchar(255)` | 否 | — | — |
| `bound_at` | `timestamptz` | 否 | `now()` | — |
| `revoked_at` | `timestamptz` | 是 | — | — |

有效行 (provider,subject) 部分唯一 WHERE revoked_at IS NULL；索引(account_id)。

### 辅助　`profile_tag`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `account_id` | `uuid` | 否 | — | PK，FK → `profile.account_id` |
| `kind` | `varchar(16)` | 否 | — | PK |
| `tag` | `varchar(100)` | 否 | — | PK |

PK(account_id,kind,tag)；kind INTEREST/SKILL。

### C06　`opportunity`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `owner_id` | `uuid` | 否 | — | FK → `account.id` |
| `title` | `varchar(120)` | 否 | — | — |
| `description` | `text` | 否 | — | — |
| `kind` | `varchar(16)` | 否 | — | — |
| `status` | `varchar(24)` | 否 | `DRAFT` | — |
| `deadline_at` | `timestamptz` | 否 | — | — |
| `mode` | `varchar(16)` | 是 | — | — |
| `capacity` | `integer` | 是 | — | — |
| `occupied` | `integer` | 否 | `0` | — |
| `eligibility` | `text` | 是 | — | — |
| `materials` | `text` | 是 | — | — |
| `created_at` | `timestamptz` | 否 | `now()` | — |

kind RESEARCH/VOLUNTEER/SURVEY；status DRAFT/PENDING_REVIEW/REJECTED/RECRUITING/IN_PROGRESS/ENDED/WITHDRAWN；a 类 capacity>0 且 mode DIRECT/REVIEW，SURVEY 时二者 NULL 且 occupied=0；0≤occupied≤capacity；索引(status,kind,deadline_at,id)、(owner_id)。

### C07　`template`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `opportunity_id` | `uuid` | 否 | — | PK，FK → `opportunity.id` |
| `version` | `integer` | 否 | `1` | — |
| `candidate_pool` | `boolean` | 否 | `false` | — |
| `consent_notice` | `text` | 是 | — | — |
| `data_use_notice` | `text` | 是 | — | — |
| `confidentiality_notice` | `text` | 是 | — | — |

CHECK version>0；字段或披露规则变更递增版本。

### C08　`schedule`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `opportunity_id` | `uuid` | 否 | — | FK → `opportunity.id` |
| `starts_at` | `timestamptz` | 否 | — | — |
| `ends_at` | `timestamptz` | 否 | — | — |
| `location` | `text` | 是 | — | — |

CHECK starts_at<ends_at；UNIQUE(opportunity_id,starts_at,ends_at)；索引(opportunity_id,starts_at,ends_at)。

### C09　`survey_entry`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `opportunity_id` | `uuid` | 否 | — | PK，FK → `opportunity.id` |
| `url` | `varchar(2048)` | 否 | — | — |
| `audience` | `text` | 否 | — | — |

服务层校验 HTTP(S) URL；截止时间由 opportunity 保存；不保存外部题目和答卷。

### C19　`question`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `opportunity_id` | `uuid` | 否 | — | FK → `opportunity.id` |
| `author_id` | `uuid` | 否 | — | FK → `account.id` |
| `body` | `text` | 否 | — | — |
| `answer` | `text` | 是 | — | — |
| `answered_by` | `uuid` | 是 | — | FK → `account.id` |
| `status` | `varchar(16)` | 否 | `PUBLISHED` | — |
| `created_at` | `timestamptz` | 否 | `now()` | — |
| `answered_at` | `timestamptz` | 是 | — | — |

答复与答复人、答复时间共同存在；索引(opportunity_id,created_at,id)；状态集合待评审。

### 辅助　`template_field`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `opportunity_id` | `uuid` | 否 | — | PK，FK → `template.opportunity_id` |
| `purpose` | `varchar(16)` | 否 | — | PK |
| `field_code` | `varchar(64)` | 否 | — | PK |
| `required` | `boolean` | 否 | `false` | — |
| `label` | `varchar(120)` | 否 | — | — |
| `data_type` | `varchar(16)` | 否 | — | — |

PK(opportunity_id,purpose,field_code)；purpose PUBLISH/APPLY/DISCLOSE；字段规则变更递增 template.version。

### C10　`application`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `opportunity_id` | `uuid` | 否 | — | FK → `opportunity.id` |
| `participant_id` | `uuid` | 否 | — | FK → `account.id` |
| `status` | `varchar(16)` | 否 | — | — |
| `template_version` | `integer` | 否 | — | — |
| `submitted_at` | `timestamptz` | 否 | `now()` | — |
| `deadline` | `timestamptz` | 是 | — | — |
| `reason` | `varchar(500)` | 是 | — | — |

PENDING/CONFIRMED 部分唯一(opportunity_id,participant_id)；版本>0；状态见 API；索引(participant_id,status,opportunity_id)、(opportunity_id,status,submitted_at,id)，PENDING deadline 部分索引。

### C11　`invitation`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `opportunity_id` | `uuid` | 否 | — | FK → `opportunity.id` |
| `invitee_id` | `uuid` | 否 | — | FK → `account.id` |
| `application_id` | `uuid` | 是 | — | FK → `application.id` |
| `status` | `varchar(16)` | 否 | `PENDING` | — |
| `sent_at` | `timestamptz` | 否 | `now()` | — |
| `expires_at` | `timestamptz` | 否 | — | — |
| `candidate_summary` | `jsonb` | 是 | — | — |

expires_at>sent_at；PENDING 的 (opportunity_id,invitee_id) 部分唯一；application_id 非空唯一；PENDING expires_at 部分索引。

### C12　`waitlist_entry`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `opportunity_id` | `uuid` | 否 | — | FK → `opportunity.id` |
| `participant_id` | `uuid` | 否 | — | FK → `account.id` |
| `application_id` | `uuid` | 是 | — | FK → `application.id` |
| `ticket` | `bigint` | 否 | — | — |
| `status` | `varchar(16)` | 否 | `WAITING` | — |
| `joined_at` | `timestamptz` | 否 | `now()` | — |
| `reason` | `varchar(500)` | 是 | — | — |

UNIQUE(opportunity_id,ticket)；WAITING 的 (opportunity_id,participant_id) 部分唯一；application_id 非空唯一；ticket>0；状态 WAITING/PROMOTED/CANCELLED/EXPIRED。

### 辅助　`application_value`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `application_id` | `uuid` | 否 | — | PK，FK → `application.id` |
| `field_code` | `varchar(64)` | 否 | — | PK |
| `value_text` | `text` | 是 | — | — |
| `encrypted_value` | `bytea` | 是 | — | — |

PK(application_id,field_code)；二种值恰有一种非空，联系方式必须密文，过期按策略清除。

### 辅助　`candidate_ref`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `opportunity_id` | `uuid` | 否 | — | FK → `opportunity.id` |
| `account_id` | `uuid` | 否 | — | FK → `account.id` |

随机 UUID 对外作为候选 ID；UNIQUE(opportunity_id,account_id)；不可跨活动使用。

### 辅助　`waitlist_consent`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `waitlist_id` | `uuid` | 否 | — | PK，FK → `waitlist_entry.id` |
| `template_version` | `integer` | 否 | — | — |
| `granted_at` | `timestamptz` | 否 | — | — |

version>0；排队期间临时保留，退出、失效或转正时清理。

### 辅助　`waitlist_field`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `waitlist_id` | `uuid` | 否 | — | PK，FK → `waitlist_consent.waitlist_id` |
| `field_code` | `varchar(64)` | 否 | — | PK |
| `encrypted_value` | `bytea` | 是 | — | — |
| `allowed` | `boolean` | 否 | — | — |

PK(waitlist_id,field_code)；敏感快照加密，禁止向组织者披露，级联清理临时子项。

### 辅助　`promotion_event`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `opportunity_id` | `uuid` | 否 | — | FK → `opportunity.id` |
| `application_id` | `uuid` | 是 | — | FK → `application.id` |
| `invitation_id` | `uuid` | 是 | — | FK → `invitation.id` |
| `change_id` | `uuid` | 是 | — | — |
| `seat_no` | `integer` | 是 | — | — |
| `status` | `varchar(16)` | 否 | `PENDING` | — |
| `created_at` | `timestamptz` | 否 | `now()` | — |
| `result` | `varchar(500)` | 是 | — | — |

释放事件恰有一个来源，application_id 和 invitation_id 各自非空唯一；扩容事件两者为空，change_id 和正数 seat_no 必填，(opportunity_id,change_id,seat_no) 非空唯一；索引(opportunity_id,status,created_at,id)。

### C13　`attendance`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `application_id` | `uuid` | 否 | — | PK，FK → `application.id` |
| `recorder_id` | `uuid` | 否 | — | FK → `account.id` |
| `result` | `varchar(16)` | 否 | — | — |
| `recorded_at` | `timestamptz` | 否 | `now()` | — |

result ATTENDED/ABSENT；仅活动组织者登记已确认报名；每报名一条，可分批更新。

### C14　`participation`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `application_id` | `uuid` | 否 | — | FK → `application.id` |
| `confirmed_at` | `timestamptz` | 否 | — | — |
| `invalidated_at` | `timestamptz` | 是 | — | — |
| `invalidated_reason` | `varchar(500)` | 是 | — | — |

UNIQUE(application_id)；已撤销活动保留失效记录；完成状态通过 application 获取。

### C15　`disclosure`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `application_id` | `uuid` | 否 | — | PK，FK → `application.id` |
| `granted_at` | `timestamptz` | 否 | — | — |
| `template_version` | `integer` | 否 | — | — |
| `visible_phase` | `varchar(16)` | 否 | — | — |
| `retain_until` | `timestamptz` | 否 | — | — |
| `revoked_at` | `timestamptz` | 是 | — | — |

retain_until>granted_at；template_version>0；索引(retain_until,application_id)；可见阶段及到期在服务端逐次校验。

### 辅助　`disclosure_field`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `application_id` | `uuid` | 否 | — | PK，FK → `disclosure.application_id` |
| `field_code` | `varchar(64)` | 否 | — | PK |

PK(application_id,field_code)；保留授权范围，不保存联系方式。

### C16　`audit_event`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `actor_id` | `uuid` | 否 | — | FK → `account.id` |
| `decision_id` | `uuid` | 是 | — | FK → `decision.id` |
| `application_id` | `uuid` | 是 | — | FK → `application.id` |
| `opportunity_id` | `uuid` | 是 | — | FK → `opportunity.id` |
| `action` | `varchar(64)` | 否 | — | — |
| `occurred_at` | `timestamptz` | 否 | `now()` | — |
| `result` | `varchar(32)` | 否 | — | — |
| `reason` | `varchar(500)` | 是 | — | — |
| `row_count` | `integer` | 是 | — | — |
| `request_id` | `uuid` | 是 | — | — |

row_count IS NULL OR row_count>=0；索引(opportunity_id,occurred_at,id)、(actor_id,occurred_at,id)；只追加，拒绝日志独立事务。

### C17　`notification`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `recipient_id` | `uuid` | 否 | — | FK → `account.id` |
| `event_id` | `uuid` | 否 | — | — |
| `type` | `varchar(64)` | 否 | — | — |
| `content` | `text` | 否 | — | — |
| `created_at` | `timestamptz` | 否 | `now()` | — |
| `read_at` | `timestamptz` | 是 | — | — |

UNIQUE(event_id,recipient_id)；索引(recipient_id,created_at,id)；内容不得包含未授权敏感字段。

### 辅助　`email_verification`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `account_id` | `uuid` | 否 | — | FK → `account.id` |
| `notification_id` | `uuid` | 否 | — | FK → `notification.id` |
| `address_enc` | `bytea` | 是 | — | — |
| `token_digest` | `bytea` | 否 | — | — |
| `delivery_payload_enc` | `bytea` | 是 | — | — |
| `created_at` | `timestamptz` | 否 | `now()` | — |
| `expires_at` | `timestamptz` | 否 | — | — |
| `consumed_at` | `timestamptz` | 是 | — | — |
| `revoked_at` | `timestamptz` | 是 | — | — |

notification_id 和 token_digest 分别唯一。expires_at > created_at，消费与撤销互斥。对未消费且未撤销的 account_id 建部分唯一索引，对 expires_at 建清理索引。

- PREF-02 锁定账号并撤销旧请求（含已逾期记录）。同一事务写入 C17 安全提示、绑定本人及标准化目标地址的验证记录和 C18。C17 收件人必须为该账号，内容仅提示发起验证。验证邮件独立于业务邮件开关，发送前复核有效期和撤销状态。
- 只用摘要核对凭据。异步投递所需的临时密文仅供工作进程解密，受理确认后清空。PREF-03 按相同顺序锁定账号和验证记录，在锁内按实时时钟检查归属、摘要、未消费、未撤销且未到期。成功时一次性标记消费、将目标地址加密写入 C01 并设置验证时间，不改变登录标识。失败返回 `422 FIELD_INVALID`，不改账号。
- 消费、撤销或过期时清空临时地址和投递载荷，未投递任务终止并记录无敏感值的原因。后台按保留策略清理失效记录。令牌、验证链接与完整地址不得进入站内提示、审计、日志或幂等键。

### C18　`mail_outbox`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `notification_id` | `uuid` | 否 | — | FK → `notification.id` |
| `channel` | `varchar(16)` | 否 | `EMAIL` | — |
| `delivery_key` | `varchar(128)` | 否 | — | — |
| `status` | `varchar(24)` | 否 | `PENDING` | — |
| `attempt_count` | `integer` | 否 | `0` | — |
| `next_attempt_at` | `timestamptz` | 是 | — | — |
| `lease_until` | `timestamptz` | 是 | — | — |
| `provider_message_id` | `varchar(255)` | 是 | — | — |
| `error_kind` | `varchar(64)` | 是 | — | — |

UNIQUE(delivery_key)、UNIQUE(notification_id,channel)；attempt_count≥0；PENDING 的(next_attempt_at,id) 部分索引；状态 PENDING/SENDING/SENT/FAILED/DEAD/待核对。

### C20　`report`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `opportunity_id` | `uuid` | 否 | — | FK → `opportunity.id` |
| `reporter_id` | `uuid` | 否 | — | FK → `account.id` |
| `reason` | `varchar(500)` | 否 | — | — |
| `status` | `varchar(16)` | 否 | `PENDING` | — |
| `created_at` | `timestamptz` | 否 | `now()` | — |
| `merged_into` | `uuid` | 是 | — | FK → `report.id` |

merged_into 不指向自己；未合并行 (opportunity_id,reporter_id) 部分唯一；索引(status,created_at,id)；合并目标同活动由事务校验。

### C21　`decision`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `operator_id` | `uuid` | 否 | — | FK → `account.id` |
| `report_id` | `uuid` | 是 | — | FK → `report.id` |
| `target_account_id` | `uuid` | 是 | — | FK → `account.id` |
| `request_id` | `uuid` | 是 | — | FK → `organizer_request.id` |
| `action` | `varchar(32)` | 否 | — | — |
| `reason` | `varchar(500)` | 否 | — | — |
| `conclusion` | `text` | 是 | — | — |
| `decided_at` | `timestamptz` | 否 | `now()` | — |

按动作验证目标类型和权限，禁止处置本人；索引(operator_id,decided_at)。

### C22　`metric_snapshot`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `period_start` | `timestamptz` | 否 | — | — |
| `period_end` | `timestamptz` | 否 | — | — |
| `dimension` | `varchar(128)` | 否 | — | — |
| `metric` | `varchar(64)` | 否 | — | — |
| `sample_size` | `integer` | 否 | — | — |
| `value` | `numeric(20,6)` | 是 | — | — |
| `suppressed` | `boolean` | 否 | `false` | — |

UNIQUE(period_start,period_end,dimension,metric)；period_start<period_end、sample_size≥0；只保存聚合结果。

### 辅助　`decision_opportunity`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `decision_id` | `uuid` | 否 | — | PK，FK → `decision.id` |
| `opportunity_id` | `uuid` | 否 | — | PK，FK → `opportunity.id` |

PK(decision_id,opportunity_id)；索引(opportunity_id)。

### 辅助　`idempotency_record`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `actor_id` | `uuid` | 否 | — | PK，FK → `account.id` |
| `operation` | `varchar(64)` | 否 | — | PK |
| `resource_id` | `uuid` | 否 | — | PK |
| `request_key` | `uuid` | 否 | — | PK |
| `request_hash` | `char(64)` | 否 | — | — |
| `http_status` | `smallint` | 否 | — | — |
| `response_body` | `jsonb` | 否 | — | — |
| `created_at` | `timestamptz` | 否 | `now()` | — |
| `expires_at` | `timestamptz` | 否 | — | — |

PK(actor_id,operation,resource_id,request_key)；expires_at≥created_at+24h；索引(expires_at)；结果与业务同事务，不缓存敏感内容。

### 辅助　`export_scope`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `operator_id` | `uuid` | 否 | — | PK，FK → `account.id` |
| `opportunity_id` | `uuid` | 否 | — | PK，FK → `opportunity.id` |
| `field_code` | `varchar(64)` | 否 | — | PK |
| `valid_from` | `timestamptz` | 否 | — | — |
| `valid_until` | `timestamptz` | 否 | — | — |

PK(operator_id,opportunity_id,field_code)；valid_from<valid_until。

### 辅助　`export_task`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `id` | `uuid` | 否 | — | PK |
| `operator_id` | `uuid` | 否 | — | FK → `account.id` |
| `opportunity_id` | `uuid` | 否 | — | FK → `opportunity.id` |
| `status` | `varchar(16)` | 否 | `PENDING` | — |
| `created_at` | `timestamptz` | 否 | `now()` | — |
| `expires_at` | `timestamptz` | 否 | — | — |
| `storage_key` | `varchar(255)` | 是 | — | — |

status PENDING/READY/EXPIRED；expires_at>created_at；存储键不作为下载授权，下载时复核权限。

### 辅助　`export_field`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `export_id` | `uuid` | 否 | — | PK，FK → `export_task.id` |
| `field_code` | `varchar(64)` | 否 | — | PK |

PK(export_id,field_code)。

### 辅助　`audit_field`

| 字段 | 类型 | 可空 | 默认值 | 键与引用 |
| --- | --- | --- | --- | --- |
| `audit_id` | `uuid` | 否 | — | PK，FK → `audit_event.id` |
| `field_code` | `varchar(64)` | 否 | — | PK |

PK(audit_id,field_code)，表示实际字段范围。

## 事务、不变量与清理

- 占用量满足 `occupied = PENDING 报名 + CONFIRMED 报名 + PENDING 邀请`。活动行先锁定，同一活动容量条件更新；邀请发送即预占，接受转报名时净占用不变，拒绝和到期只释放一次。活动和账号分别按 UUID 升序取得锁，再锁子记录。锁后下一条查询重新检查时段和状态。
- 同活动同人跨报名、待处理邀请与排队的互斥由活动锁内事务复核。单表部分唯一索引不能单独保证跨表互斥。取消、拒绝和过期以旧状态条件更新决定是否释放，补位事件与释放同事务。候补按 ticket 先后检查资格、时段、必填快照和授权。
- WL-01 暂存候补快照与本人的原始授权。补位成功时原授权时间和范围复制到报名授权，禁止扩大。退出、失效或补位转入报名后同事务删除临时快照和授权。读取、下载时即时检查保留期，不依赖定时清理。
- Outbox 与业务、站内通知同事务写入。发送结果不确定进入待核对，只有确认未受理或供应商保证有效窗口内同键去重才可重发。同一请求键重试返回首次结果，服务端记录至少 24 小时。

## 迁移与恢复

1. 由迁移负责人依据已评审字典新建有序的 Flyway 版本。先建 account、角色、档案、身份，再建 opportunity、template、schedule、入口与问答。之后建立 application、快照、invitation、waitlist、候补临时数据和补位事件。
2. 建立披露授权、通知、邮箱验证、邮件 Outbox、到场、参与、举报、decision，再建立 audit、导出、统计及幂等表。外键循环或后置依赖通过后续迁移增加。创建前检查历史数据，先清理重复和孤立记录，再建立唯一、检查和外键约束。不要修改已在共享环境成功执行的版本文件。
3. 空库和上一版本副本分别执行 migrate 与 validate，检查版本顺序、checksum、约束、部分索引、数据转换及可重复启动。检查数据库角色最小权限。以隔离数据测试 50 人抢 10 席、同人重复报名、邀请接受与超时、候补顺延和隐私到期。
4. 执行前备份并验证可恢复性，记录发布版本及备份时间。失败时停止应用写入并查看 schema history、迁移日志和实际结构。PostgreSQL 可事务化的语句失败后应确认回滚情况，非事务语句须先人工核实和修复遗留对象，再按 Flyway 文档确认何时执行 repair。已提交的数据或结构问题以新版本前滚修复，必要时按演练过的恢复点恢复备份。不得直接删除历史记录掩盖失败。
5. 维护各环境迁移版本、备份及恢复演练记录。部署启动只在迁移成功后开放就绪检查。密钥、真实账号、联系方式和生产连接串不写入迁移文件或仓库。

## 待评审

- 字段长度、状态和值域，特别是 question、promotion_event 的状态以及模板字段值域，需与构件设计和 OpenAPI 同步。
- 联系方式和快照密文的加密格式、密钥轮换、保留期配置，以及删除与备份过期策略待明确。
- 邮件服务商的幂等窗口、受理查询、状态保存与人工核对 SLA 待验证，不能仅凭本地唯一索引保证实际只投递一次。
