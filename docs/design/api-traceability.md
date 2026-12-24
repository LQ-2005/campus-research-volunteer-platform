# 接口与需求追溯 v1.0

## 1. 文档信息

| 项 | 内容 |
| --- | --- |
| 文档名称 | 研愿：校园调研与志愿活动平台 接口与需求追溯 |
| 版本 | v1.0 |
| 日期 | 2026-12-16 |
| 作者 | 冯昊天 |
| 评审人 | 罗强（唯一评审人） |
| 关联 Issue | #60 |
| 基线 | SRS v1.0、REQ-01 ~ REQ-21、UC-01 ~ UC-27、NFR-01 ~ NFR-08 |
| 追溯对象 | `docs/design/api-contract.md`、`docs/design/openapi.yaml` |
| 上游追溯 | `docs/requirements/traceability.md`（需求 ↔ 用例）、`docs/requirements/sequence-model-index.md` |

## 2. 追溯规则

- 接口编号形如 `AUTH-01`，前缀对应业务分组；同一编号在三处保持一致：契约 §5、`openapi.yaml` 的 `x-api-id`、本文件。
- `openapi.yaml` 用 `x-requirements`、`x-use-cases`、`x-increment`、`x-module` 标注归属，本文件所有表格由该文件生成后人工核对，不另行手工编造。
- 每个接口至少关联一条 REQ 与一条 UC；需求与用例编号取自 SRS §5、§6，不新增编号。
- 增量标注表示接口首次可用的版本；同一接口在后续增量扩展字段时不改标注，改动记录在契约 §3.9。
- 接口不覆盖的 SRS 内容必须显式说明原因（§8），不允许静默缺失。

## 3. 接口清单与追溯

| 编号 | 方法与路径 | 模块 | 增量 | 需求 | 用例 |
| --- | --- | --- | --- | --- | --- |
| ADM-01 | `GET /admin/opportunities` | 治理 | v0.3 | REQ-18 | UC-23 |
| ADM-02 | `POST /admin/opportunities/{opportunityId}/review` | 治理 | v0.3 | REQ-18、REQ-01 | UC-23 |
| APP-01 | `POST /opportunities/{opportunityId}/applications` | 匹配报名 | v0.2 | REQ-03、REQ-08、REQ-12、REQ-20 | UC-07、UC-08 |
| APP-02 | `GET /me/applications` | 匹配报名 | v0.2 | REQ-08 | UC-13 |
| APP-03 | `GET /applications/{applicationId}` | 匹配报名 | v0.2 | REQ-08、REQ-12 | UC-13、UC-20 |
| APP-04 | `POST /applications/{applicationId}/cancel` | 匹配报名 | v0.2 | REQ-08、REQ-09 | UC-09 |
| ATT-01 | `PATCH /opportunities/{opportunityId}/attendance` | 记录 | v0.3 | REQ-16、REQ-12 | UC-22 |
| ATT-02 | `POST /opportunities/{opportunityId}/completion` | 记录 | v0.3 | REQ-16、REQ-11 | UC-22 |
| AUTH-01 | `POST /auth/register` | 账号与偏好 | v0.1 | REQ-06 | UC-01 |
| AUTH-02 | `POST /auth/login` | 账号与偏好 | v0.1 | REQ-06 | UC-02 |
| AUTH-03 | `POST /auth/logout` | 账号与偏好 | v0.1 | REQ-06 | UC-02 |
| AUTH-04 | `GET /auth/github/authorize` | 账号与偏好 | v0.2 | REQ-10 | UC-02 |
| AUTH-05 | `GET /auth/github/callback` | 账号与偏好 | v0.2 | REQ-10 | UC-02 |
| AUTH-06 | `POST /admin/auth/login` | 账号与偏好 | v0.1 | REQ-06、REQ-21 | UC-02、UC-27 |
| AUTH-07 | `GET /me` | 账号与偏好 | v0.1 | REQ-06、REQ-21 | UC-02 |
| EXP-01 | `POST /admin/exports` | 治理 | v0.3 | REQ-12 | UC-26 |
| EXP-02 | `GET /admin/exports/{exportId}/download` | 治理 | v0.3 | REQ-12 | UC-26 |
| INV-01 | `POST /opportunities/{opportunityId}/invitations` | 匹配报名 | v0.2 | REQ-17、REQ-08 | UC-21 |
| INV-02 | `GET /me/invitations` | 匹配报名 | v0.2 | REQ-17 | UC-11 |
| INV-03 | `POST /invitations/{invitationId}/accept` | 匹配报名 | v0.2 | REQ-17、REQ-08、REQ-12、REQ-20 | UC-11 |
| INV-04 | `POST /invitations/{invitationId}/decline` | 匹配报名 | v0.2 | REQ-17 | UC-11 |
| LIST-01 | `GET /opportunities/{opportunityId}/applications` | 匹配报名 | v0.2 | REQ-08、REQ-12 | UC-20 |
| LIST-02 | `POST /applications/{applicationId}/decision` | 匹配报名 | v0.2 | REQ-08、REQ-09、REQ-12、REQ-20 | UC-20 |
| LIST-03 | `GET /opportunities/{opportunityId}/candidates` | 匹配报名 | v0.2 | REQ-17 | UC-21 |
| MATCH-01 | `GET /me/matches` | 匹配报名 | v0.2 | REQ-07 | UC-06 |
| NTF-01 | `GET /me/notifications` | 通知 | v0.3 | REQ-13 | UC-14 |
| NTF-02 | `GET /me/notifications/unread-count` | 通知 | v0.3 | REQ-13 | UC-14 |
| NTF-03 | `POST /me/notifications/{notificationId}/read` | 通知 | v0.3 | REQ-13 | UC-14 |
| NTF-04 | `POST /me/notifications/read-all` | 通知 | v0.3 | REQ-13 | UC-14 |
| OPP-01 | `GET /opportunities` | 机会管理 | v0.1 | REQ-01、REQ-04 | UC-04 |
| OPP-02 | `GET /opportunities/{opportunityId}` | 机会管理 | v0.1 | REQ-04、REQ-05 | UC-05 |
| OPP-03 | `POST /opportunities` | 机会管理 | v0.1 | REQ-01、REQ-02、REQ-18 | UC-17 |
| OPP-04 | `PATCH /opportunities/{opportunityId}` | 机会管理 | v0.2 | REQ-02、REQ-11、REQ-13、REQ-18 | UC-19 |
| OPP-05 | `POST /opportunities/{opportunityId}/withdraw` | 机会管理 | v0.2 | REQ-11、REQ-13 | UC-19 |
| OPP-06 | `POST /opportunities/{opportunityId}/unpublish` | 治理 | v0.3 | REQ-18 | UC-19、UC-24 |
| OPP-07 | `GET /me/opportunities` | 机会管理 | v0.1 | REQ-01、REQ-02 | UC-17、UC-19 |
| PREF-01 | `PUT /me/notification-preferences` | 通知 | v0.3 | REQ-13 | UC-14 |
| PREF-02 | `POST /me/email-verifications` | 通知 | v0.3 | REQ-13 | UC-14 |
| PREF-03 | `POST /me/email-verifications/confirm` | 通知 | v0.3 | REQ-13 | UC-14 |
| PROF-01 | `GET /me/profile` | 账号与偏好 | v0.1 | REQ-03 | UC-03 |
| PROF-02 | `PUT /me/profile` | 账号与偏好 | v0.1 | REQ-03 | UC-03 |
| QA-01 | `GET /opportunities/{opportunityId}/questions` | 机会管理 | v0.3 | REQ-14 | UC-15 |
| QA-02 | `POST /opportunities/{opportunityId}/questions` | 机会管理 | v0.3 | REQ-14、REQ-13 | UC-15 |
| QA-03 | `POST /questions/{questionId}/answers` | 机会管理 | v0.3 | REQ-14、REQ-13 | UC-15 |
| REC-01 | `GET /me/participations` | 记录 | v0.3 | REQ-11 | UC-13 |
| REC-02 | `GET /me/participations/export` | 记录 | v0.3 | REQ-11 | UC-13 |
| ROLE-01 | `POST /me/organizer-application` | 账号与偏好 | v0.1 | REQ-06 | UC-27 |
| ROLE-02 | `GET /me/organizer-application` | 账号与偏好 | v0.1 | REQ-06 | UC-27 |
| ROLE-03 | `GET /admin/organizer-applications` | 治理 | v0.1 | REQ-06、REQ-21 | UC-27 |
| ROLE-04 | `POST /admin/organizer-applications/{applicationId}/decision` | 治理 | v0.1 | REQ-06、REQ-21 | UC-27 |
| RPT-01 | `POST /opportunities/{opportunityId}/reports` | 治理 | v0.3 | REQ-18 | UC-16 |
| RPT-02 | `GET /admin/reports` | 治理 | v0.3 | REQ-18 | UC-24 |
| RPT-03 | `POST /admin/reports/{reportId}/decision` | 治理 | v0.3 | REQ-18、REQ-13 | UC-24 |
| STAT-01 | `GET /admin/statistics/operations` | 治理 | v0.3 | REQ-19 | UC-25 |
| SURVEY-01 | `POST /opportunities/surveys` | 机会管理 | v0.1 | REQ-01、REQ-02、REQ-15、REQ-18 | UC-18 |
| SURVEY-02 | `GET /opportunities/{opportunityId}/survey-redirect` | 机会管理 | v0.1 | REQ-15 | UC-12 |
| TPL-01 | `GET /opportunity-templates/{type}` | 机会管理 | v0.1 | REQ-02 | UC-17、UC-18 |
| USR-01 | `GET /admin/accounts` | 治理 | v0.3 | REQ-21 | UC-27 |
| USR-02 | `POST /admin/accounts/{accountId}/actions` | 治理 | v0.3 | REQ-21、REQ-06 | UC-27 |
| WL-01 | `POST /opportunities/{opportunityId}/waitlist` | 候补 | v0.2 | REQ-09、REQ-12、REQ-20 | UC-10 |
| WL-02 | `DELETE /opportunities/{opportunityId}/waitlist/me` | 候补 | v0.2 | REQ-09 | UC-10 |
| WL-03 | `GET /me/waitlist` | 候补 | v0.2 | REQ-09 | UC-10 |

## 4. 需求覆盖

| 需求 | 覆盖接口 |
| --- | --- |
| REQ-01 | ADM-02、OPP-01、OPP-03、OPP-07、SURVEY-01 |
| REQ-02 | OPP-03、OPP-04、OPP-07、SURVEY-01、TPL-01 |
| REQ-03 | APP-01、PROF-01、PROF-02 |
| REQ-04 | OPP-01、OPP-02 |
| REQ-05 | OPP-02 |
| REQ-06 | AUTH-01、AUTH-02、AUTH-03、AUTH-06、AUTH-07、ROLE-01、ROLE-02、ROLE-03、ROLE-04、USR-02 |
| REQ-07 | MATCH-01 |
| REQ-08 | APP-01、APP-02、APP-03、APP-04、INV-01、INV-03、LIST-01、LIST-02 |
| REQ-09 | APP-04、LIST-02、WL-01、WL-02、WL-03 |
| REQ-10 | AUTH-04、AUTH-05 |
| REQ-11 | ATT-02、OPP-04、OPP-05、REC-01、REC-02 |
| REQ-12 | APP-01、APP-03、ATT-01、EXP-01、EXP-02、INV-03、LIST-01、LIST-02、WL-01 |
| REQ-13 | NTF-01、NTF-02、NTF-03、NTF-04、OPP-04、OPP-05、PREF-01、PREF-02、PREF-03、QA-02、QA-03、RPT-03 |
| REQ-14 | QA-01、QA-02、QA-03 |
| REQ-15 | SURVEY-01、SURVEY-02 |
| REQ-16 | ATT-01、ATT-02 |
| REQ-17 | INV-01、INV-02、INV-03、INV-04、LIST-03 |
| REQ-18 | ADM-01、ADM-02、OPP-03、OPP-04、OPP-06、RPT-01、RPT-02、RPT-03、SURVEY-01 |
| REQ-19 | STAT-01 |
| REQ-20 | APP-01、INV-03、LIST-02、WL-01 |
| REQ-21 | AUTH-06、AUTH-07、ROLE-03、ROLE-04、USR-01、USR-02 |

## 5. 用例覆盖

| 用例 | 覆盖接口 |
| --- | --- |
| UC-01 | AUTH-01 |
| UC-02 | AUTH-02、AUTH-03、AUTH-04、AUTH-05、AUTH-06、AUTH-07 |
| UC-03 | PROF-01、PROF-02 |
| UC-04 | OPP-01 |
| UC-05 | OPP-02 |
| UC-06 | MATCH-01 |
| UC-07 | APP-01 |
| UC-08 | APP-01 |
| UC-09 | APP-04 |
| UC-10 | WL-01、WL-02、WL-03 |
| UC-11 | INV-02、INV-03、INV-04 |
| UC-12 | SURVEY-02 |
| UC-13 | APP-02、APP-03、REC-01、REC-02 |
| UC-14 | NTF-01、NTF-02、NTF-03、NTF-04、PREF-01、PREF-02、PREF-03 |
| UC-15 | QA-01、QA-02、QA-03 |
| UC-16 | RPT-01 |
| UC-17 | OPP-03、OPP-07、TPL-01 |
| UC-18 | SURVEY-01、TPL-01 |
| UC-19 | OPP-04、OPP-05、OPP-06、OPP-07 |
| UC-20 | APP-03、LIST-01、LIST-02 |
| UC-21 | INV-01、LIST-03 |
| UC-22 | ATT-01、ATT-02 |
| UC-23 | ADM-01、ADM-02 |
| UC-24 | OPP-06、RPT-02、RPT-03 |
| UC-25 | STAT-01 |
| UC-26 | EXP-01、EXP-02 |
| UC-27 | AUTH-06、ROLE-01、ROLE-02、ROLE-03、ROLE-04、USR-01、USR-02 |

## 6. 覆盖检查结果

| 检查项 | 结果 |
| --- | --- |
| 接口操作总数 | 62，与契约 §4、`openapi.yaml` 一致 |
| 需求覆盖 | REQ-01 ~ REQ-21 共 21 条，全部至少关联一个接口 |
| 用例覆盖 | UC-01 ~ UC-27 共 27 个，全部至少关联一个接口 |
| 孤立接口 | 0（每个接口至少一条 REQ 与一条 UC） |
| 用例密集度 | UC-07 与 UC-08 共用 `APP-01`；UC-13 由报名与记录两组接口共同支撑；其余用例均有专属接口 |
| 增量分布 | v0.1 18 个、v0.2 19 个、v0.3 25 个 |

## 7. 非功能需求与接口约束

| NFR | 落点接口或字段 | 契约约束 |
| --- | --- | --- |
| NFR-01 并发与一致性 | APP-01、WL-01、LIST-02、INV-01、INV-03 | `Idempotency-Key`、条件更新、`409 SEAT_FULL`/`STATE_CONFLICT`，预占与确认同事务 |
| NFR-02 响应时间 | OPP-01、APP-01 | 列表分页固定 20；报名接口 P95 ≤ 500ms，由压测验证，不在契约内固化 |
| NFR-03 隐私与审计 | APP-01、APP-03、LIST-01、EXP-01、EXP-02、USR-01 | 未确认不返回联系方式；越权 `403` 且留痕；导出记录操作人、时间、字段范围与条数 |
| NFR-04 外部依赖容错 | AUTH-05、PREF-02、NTF-01 | OAuth 回调超时 `504`；邮件走 Outbox，接口不等待投递结果 |
| NFR-05 测试门禁 | 全部写接口 | 并发、幂等与隐私用例可直接由 `x-api-id` 定位 |
| NFR-06 可部署性 | AUTH-02、AUTH-06 | 会话 Cookie 为 `Secure`、`HttpOnly`、`SameSite=Lax`；密钥不进入响应 |
| NFR-07 数据保留 | LIST-01、EXP-02 | 超期联系方式置空并返回 `contactExpired=true` |
| NFR-08 兼容性 | OPP-01、APP-01、ATT-01 | 前端 375px 宽度需完成主流程，接口不因终端差异返回不同结构 |

## 8. 未覆盖项与差异

| 项 | 说明 | 处理 |
| --- | --- | --- |
| 问卷题目与答卷 | SRS §2.2 明确平台不接收、不保存 | 不设接口，`SURVEY-02` 只返回跳转地址 |
| 参与者自助签到 | REQ-16 明确由组织者登记 | 不设参与者签到接口 |
| 组织者导出名单 | US-21 规定导出仅归运营者 | 不设组织者导出接口，`EXP-01` 校验运营者权限 |
| 审计查询界面 | SRS 未要求运营者查询审计 | 仅服务端写入；`USR-02`、`EXP-01` 返回 `auditId` 供对账 |
| 通知事件类型细分开关 | 当前版本不细分 | PREF-01 使用账号级总开关 |
| 定向邀请预占时点 | 发出时原子预占，接受时复核资格与时段 | 拒绝或过期只释放一次，见 D-01 |
| 候补确认时限 | 进入待组织者确认时计时，最晚到首次开始 | WL-03 返回实际截止时间，见 D-02 |
| 数据库实体与约束 | #59 尚未合入 | 待 `database.md` 合入后核对主外键、唯一约束与幂等键落点 |

## 9. 校验记录

| 检查项 | 方法 | 结果 |
| --- | --- | --- |
| YAML 可解析 | PyYAML 解析 `docs/design/openapi.yaml` | 通过，OpenAPI 版本 `3.0.3` |
| 路径与操作数 | 遍历 `paths` 的 HTTP 方法 | 62 个操作，与契约一致 |
| `operationId` 唯一 | 计数比对 | 无重复 |
| `x-api-id` 唯一且完整 | 计数比对 | 62 个编号无重复、无缺失 |
| `$ref` 可解析 | 解析 515 处内部引用 | 0 处失效 |
| 路径参数声明 | 校验 `{}` 占位符与 `parameters` 声明 | 全部已声明 |
| 401 覆盖 | 统计继承全局认证的 56 个操作 | 全部声明 `401`；`AUTH-03` 为可选认证，只返回 `204` |
| 400 覆盖 | 统计带请求体的写操作 | 全部声明 `400 BadRequest` |
| 429 覆盖 | 统计除 `AUTH-03` 外的 33 个写操作 | 全部声明 `429` 与 `Retry-After` |
| 500 覆盖 | 统计 62 个操作 | 全部声明 `500 InternalServerError` |
| 503 覆盖 | 依赖外部服务的 `AUTH-04`、`AUTH-05`、`PREF-02` | 已声明 `503 ServiceUnavailable` |
| 幂等头完整性 | 检查 12 个写接口（APP-01/04、INV-01/03/04、LIST-02、WL-01、ATT-01/02、RPT-01、EXP-01、USR-02） | 均已引用 `IdempotencyKey` |
| 模块与增量标注 | 遍历 `x-module`、`x-increment` | 62 个操作均有标注 |
| 需求覆盖 | 汇总 `x-requirements` | REQ-01 ~ REQ-21 全部覆盖 |
| 用例覆盖 | 汇总 `x-use-cases` | UC-01 ~ UC-27 全部覆盖 |
| 标签一致性 | `tags` 声明与操作引用比对 | 13 个标签全部声明且被使用 |
| Schema 数量 | 统计 `components.schemas` | 83 个 |

校验脚本为临时工具，未纳入版本库；如需在 CI 复现，可在流水线加入 `redocly lint` 或 `spectral lint`，命令与规则待 #38 部署流水线一并配置。
