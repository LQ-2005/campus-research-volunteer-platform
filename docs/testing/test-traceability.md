# 测试追溯矩阵

## 1. 文档信息

| 项目 | 内容 |
| --- | --- |
| 文档名称 | 测试追溯矩阵（test-traceability） |
| 文档编号 | TEST-03 |
| 版本 | v1.0 |
| 作者 | 冯昊天（`muMukefu`） |
| 评审人 | 罗强（`LQ-2005`） |
| 创建日期 | 2026-12-24 |
| 最后修订日期 | 2026-12-24 |
| 关联任务 | [#69](https://github.com/LQ-2005/campus-research-volunteer-platform/issues/69) |
| 上游文档 | [SRS v1.0](../requirements/SRS-v1.0.md)、[API 契约](../design/api-contract.md)、[ADR-003](../design/adr/ADR-003.md)、[数据库设计](../design/database.md) |
| 下游文档 | [test-plan.md](test-plan.md)、[test-cases.md](test-cases.md) |

本文件只记录编号之间的对应关系与检查结论，不重复用例内容。用例的前置条件、步骤、输入与预期结果见 [test-cases.md](test-cases.md)。

## 2. 追溯口径

| 概念 | 定义 |
| --- | --- |
| 覆盖 | 一条 REQ、UC 或 NFR 至少对应一条可执行用例，且用例的预期结果能判定该条目的验收标准 |
| 部分覆盖 | 条目在本版本只开放部分能力，未开放部分按契约 §3.9 以「拒绝且无副作用」断言 |
| 遗漏 | 无任何用例对应的 REQ、UC 或 NFR |
| 孤立 | 无 REQ、UC 或 NFR 对应的用例 |
| 结构性用例 | 锚定对象为接口契约、数据库设计或部署要求的用例，不对应单条 REQ/UC/NFR，单独登记，不计为孤立 |

追溯链条：`REQ / UC / NFR → 接口操作 → 测试用例 → 执行证据`。任一环节断开即在第 8、9 节登记。

## 3. 功能需求 → 测试用例

| 需求 | 名称 | 主要用例 | 版本 | 覆盖状态 |
| --- | --- | --- | --- | --- |
| REQ-01 | 统一活动发布入口 | `TC-API-OPP-003`、`TC-API-OPP-007`、`TC-API-OPP-001`、`TC-E2E-V01-001` | v0.1 | 覆盖 |
| REQ-02 | 发布模板 | `TC-UT-OPP-001`、`TC-UT-OPP-002`、`TC-API-TPL-001`、`TC-API-OPP-003`、`TC-API-OPP-004`、`TC-API-OPP-005` | v0.1 / v0.2 | 覆盖 |
| REQ-03 | 参与者偏好档案 | `TC-UT-PROF-001`、`TC-API-PROF-001`、`TC-API-PROF-002`、`TC-IT-OPP-001`、`TC-API-APP-001` | v0.1 / v0.2 | 覆盖 |
| REQ-04 | 检索、列表与详情展示 | `TC-API-OPP-001`、`TC-API-GEN-002`、`TC-E2E-V01-005` | v0.1 | 覆盖 |
| REQ-05 | 活动详情完整展示 | `TC-API-OPP-002`、`TC-E2E-V01-004` | v0.1 | 覆盖 |
| REQ-06 | 注册、登录与角色权限 | `TC-UT-AUTH-001`、`TC-API-AUTH-001`～`TC-API-AUTH-007`、`TC-API-ROLE-001`～`TC-API-ROLE-004`、`TC-E2E-V01-001`、`TC-E2E-V01-002` | v0.1 | 覆盖 |
| REQ-07 | 资格匹配 | `TC-API-MTC-001` | v0.2 | 覆盖 |
| REQ-08 | 报名、预约、确认与取消 | `TC-UT-APP-001`、`TC-UT-APP-002`、`TC-UT-APP-003`、`TC-API-APP-001`、`TC-API-APP-002`、`TC-API-APP-004`、`TC-API-LST-002`、`TC-API-IDM-001`、`TC-API-IDM-002`、`TC-API-IDM-006`、`TC-CON-APP-001`、`TC-CON-APP-002`、`TC-CON-APP-005`、`TC-IT-APP-003`、`TC-E2E-V02-001` | v0.2 | 覆盖 |
| REQ-09 | 候补队列与自动补位 | `TC-UT-WL-001`、`TC-UT-WL-002`、`TC-API-WL-001`～`TC-API-WL-003`、`TC-API-IDM-007`、`TC-CON-WL-001`、`TC-CON-WL-002`、`TC-E2E-V02-001` | v0.2 | 覆盖 |
| REQ-10 | GitHub OAuth 登录 | `TC-API-AUTH-004`、`TC-API-AUTH-005`、`TC-IT-AUTH-001`、`TC-FLT-AUTH-001`、`TC-FLT-AUTH-002` | v0.2 | 覆盖 |
| REQ-11 | 参与记录 | `TC-API-REC-001`、`TC-API-REC-002`、`TC-API-OPP-005`、`TC-E2E-V03-001` | v0.3 | 覆盖 |
| REQ-12 | 字段级隐私授权与访问审计 | `TC-API-APP-003`、`TC-API-LST-001`、`TC-API-LST-002`、`TC-API-EXP-001`、`TC-API-EXP-002`、`TC-PRV-LST-001`～`TC-PRV-LST-003`、`TC-PRV-EXP-001`、`TC-PRV-EXP-002`、`TC-PRV-APP-001`、`TC-PRV-APP-002`、`TC-IT-EXP-001` | v0.2 / v0.3 | 覆盖 |
| REQ-13 | 站内通知与主动邮件通知 | `TC-UT-NTF-001`、`TC-API-NTF-001`～`TC-API-NTF-004`、`TC-API-PREF-001`～`TC-API-PREF-003`、`TC-IT-APP-001`、`TC-IT-APP-002`、`TC-IT-NTF-001`、`TC-FLT-NTF-001`～`TC-FLT-NTF-004` | v0.3 | 覆盖 |
| REQ-14 | 问答 / 评论区 | `TC-API-QA-001`～`TC-API-QA-003` | v0.3 | 覆盖 |
| REQ-15 | 线上问卷链接入口 | `TC-UT-SURVEY-001`、`TC-API-SURVEY-001`、`TC-API-SURVEY-002`、`TC-E2E-V01-003` | v0.1 | 覆盖 |
| REQ-16 | 到场登记与完成确认 | `TC-API-ATT-001`、`TC-API-ATT-002`、`TC-API-IDM-008`、`TC-API-IDM-009`、`TC-E2E-V03-001` | v0.3 | 覆盖 |
| REQ-17 | 匿名候选池与定向邀请 | `TC-UT-INV-001`、`TC-API-LST-003`、`TC-API-INV-001`～`TC-API-INV-004`、`TC-API-IDM-003`～`TC-API-IDM-005`、`TC-CON-INV-001`、`TC-CON-INV-002`、`TC-E2E-V02-002` | v0.2 | 覆盖 |
| REQ-18 | 活动审核与举报处理 | `TC-API-ADM-001`、`TC-API-ADM-002`、`TC-API-RPT-001`～`TC-API-RPT-003`、`TC-API-OPP-006`、`TC-API-IDM-010`、`TC-E2E-V01-001` | v0.3（v0.1 无审核直接发布） | 部分覆盖：v0.1 只验证「发布即进入公开列表」 |
| REQ-19 | 去标识化运营统计 | `TC-API-STAT-001`、`TC-E2E-V03-002` | v0.3 | 覆盖 |
| REQ-20 | 同一时段重复报名拦截 | `TC-UT-APP-004`、`TC-API-APP-001`、`TC-API-INV-003`、`TC-CON-APP-004` | v0.2 | 覆盖 |
| REQ-21 | 平台账号与角色治理 | `TC-API-USR-001`、`TC-API-USR-002`、`TC-API-IDM-012`、`TC-API-ROLE-004`、`TC-UT-AUTH-001` | v0.1（资格） / v0.3（封禁与收回） | 部分覆盖：v0.1 只开放组织者资格审核，封禁与收回在 v0.3 |

功能需求覆盖：21 条，全部有用例锚点，遗漏 0 条。

## 4. 用例 → 测试用例

| 用例 | 名称 | 测试用例 | 版本 |
| --- | --- | --- | --- |
| UC-01 | 注册平台账号 | `TC-API-AUTH-001`、`TC-E2E-V01-001` | v0.1 |
| UC-02 | 登录系统 | `TC-API-AUTH-002`～`TC-API-AUTH-007`、`TC-IT-AUTH-001`、`TC-FLT-AUTH-001`、`TC-FLT-AUTH-002`、`TC-E2E-V01-001` | v0.1 / v0.2 |
| UC-03 | 维护个人偏好档案 | `TC-UT-PROF-001`、`TC-API-PROF-001`、`TC-API-PROF-002`、`TC-IT-OPP-001` | v0.1 |
| UC-04 | 浏览与筛选活动 | `TC-API-OPP-001`、`TC-API-GEN-002`、`TC-E2E-V01-005` | v0.1 |
| UC-05 | 查看活动详情 | `TC-API-OPP-002`、`TC-E2E-V01-004` | v0.1 |
| UC-06 | 查看匹配推荐 | `TC-API-MTC-001` | v0.2 |
| UC-07 | 报名参与活动 | `TC-UT-APP-001`、`TC-API-APP-001`、`TC-CON-APP-001`～`TC-CON-APP-003`、`TC-E2E-V02-001` | v0.2 |
| UC-08 | 拦截时段冲突报名 | `TC-UT-APP-004`、`TC-API-APP-001`、`TC-CON-APP-004` | v0.2 |
| UC-09 | 取消报名 | `TC-UT-APP-002`、`TC-API-APP-004`、`TC-API-IDM-002`、`TC-E2E-V02-001` | v0.2 |
| UC-10 | 加入候补队列 | `TC-UT-WL-001`、`TC-UT-WL-002`、`TC-API-WL-001`～`TC-API-WL-003`、`TC-API-IDM-007`、`TC-CON-WL-001`、`TC-CON-WL-002`、`TC-E2E-V02-001` | v0.2 |
| UC-11 | 接受定向邀请 | `TC-API-INV-002`～`TC-API-INV-004`、`TC-API-IDM-004`、`TC-API-IDM-005`、`TC-CON-INV-001`、`TC-E2E-V02-002` | v0.2 |
| UC-12 | 填写外部问卷 | `TC-UT-SURVEY-001`、`TC-API-SURVEY-002`、`TC-E2E-V01-003` | v0.1 |
| UC-13 | 查看报名状态与参与记录 | `TC-API-APP-002`、`TC-API-APP-003`、`TC-API-REC-001`、`TC-API-REC-002`、`TC-E2E-V03-001` | v0.3 |
| UC-14 | 接收站内通知 | `TC-API-NTF-001`～`TC-API-NTF-004`、`TC-API-PREF-001`～`TC-API-PREF-003`、`TC-IT-APP-001`、`TC-IT-APP-002`、`TC-IT-NTF-001`、`TC-FLT-NTF-001`、`TC-FLT-NTF-002` | v0.3 |
| UC-15 | 在活动详情页提问并查看回答 | `TC-API-QA-001`～`TC-API-QA-003` | v0.3 |
| UC-16 | 举报异常活动 | `TC-API-RPT-001`、`TC-API-IDM-010` | v0.3 |
| UC-17 | 发布调研或志愿活动 | `TC-UT-OPP-001`、`TC-UT-OPP-002`、`TC-API-TPL-001`、`TC-API-OPP-003`、`TC-API-OPP-007`、`TC-E2E-V01-001` | v0.1 |
| UC-18 | 发布外部问卷入口 | `TC-UT-SURVEY-001`、`TC-API-TPL-001`、`TC-API-SURVEY-001`、`TC-E2E-V01-001`、`TC-E2E-V01-003` | v0.1 |
| UC-19 | 变更或撤销活动 | `TC-API-OPP-004`、`TC-API-OPP-005`、`TC-API-OPP-006`、`TC-API-OPP-007` | v0.2 / v0.3 |
| UC-20 | 查看报名名单 | `TC-API-LST-001`、`TC-API-LST-002`、`TC-API-APP-003`、`TC-API-IDM-006`、`TC-PRV-LST-001`～`TC-PRV-LST-003`、`TC-E2E-V02-001` | v0.2 / v0.3 |
| UC-21 | 使用匿名候选池发起邀请 | `TC-UT-INV-001`、`TC-API-LST-003`、`TC-API-INV-001`、`TC-API-IDM-003`、`TC-CON-INV-002`、`TC-E2E-V02-002` | v0.2 |
| UC-22 | 登记到场并确认活动完成 | `TC-API-ATT-001`、`TC-API-ATT-002`、`TC-API-IDM-008`、`TC-API-IDM-009`、`TC-E2E-V03-001` | v0.3 |
| UC-23 | 审核活动发布 | `TC-API-ADM-001`、`TC-API-ADM-002`、`TC-E2E-V01-001` | v0.3 |
| UC-24 | 处理举报 | `TC-API-RPT-002`、`TC-API-RPT-003`、`TC-API-OPP-006` | v0.3 |
| UC-25 | 查看运营统计 | `TC-API-STAT-001`、`TC-E2E-V03-002` | v0.3 |
| UC-26 | 导出名单并留痕 | `TC-API-EXP-001`、`TC-API-EXP-002`、`TC-API-IDM-011`、`TC-PRV-EXP-001`、`TC-PRV-EXP-002`、`TC-IT-EXP-001`、`TC-E2E-V03-002` | v0.3 |
| UC-27 | 管理用户账号 | `TC-API-ROLE-001`～`TC-API-ROLE-004`、`TC-API-USR-001`、`TC-API-USR-002`、`TC-API-IDM-012`、`TC-UT-AUTH-001`、`TC-E2E-V01-001` | v0.1（资格） / v0.3（封禁） |

用例覆盖：27 个，全部有用例锚点，遗漏 0 个。

## 5. 非功能需求 → 测试用例

| 非功能需求 | 指标要点 | 测试用例 | 通过标准 | 覆盖状态 |
| --- | --- | --- | --- | --- |
| NFR-01 | 50 并发抢 10 席恰好 10 条；同一人并发只 1 条 | `TC-UT-APP-001`、`TC-CON-APP-001`、`TC-CON-APP-002`、`TC-CON-APP-003`、`TC-API-IDM-001` | 成功条数 = 10，`occupied` = 10，无超员与重复确认 | 覆盖 |
| NFR-02 | 列表 P95 ≤ 800ms（500 条、单页 20）；报名 P95 ≤ 500ms（20 QPS）；错误率 < 0.1% | `TC-API-GEN-002`、`TC-API-OPP-001`，压测脚本记录 P95 与错误率 | 达到 SRS §8 阈值 | 覆盖（性能实测在 E4 环境执行） |
| NFR-03 | 未确认阶段不返回隐私字段；三类角色越权 100% 返回 403 且 100% 留痕；导出记录完整 | `TC-UT-AUTH-001`、`TC-API-GEN-004`、`TC-PRV-LST-001`、`TC-PRV-LST-002`、`TC-PRV-EXP-001`、`TC-PRV-EXP-002`、`TC-PRV-GEN-001`、`TC-E2E-V01-002` | 命中率 100%，审计记录齐全 | 覆盖 |
| NFR-04 | 邮件不可用 30 分钟内成功率 100%；待发 100% 保留；同一事件投递 ≤ 1 次；OAuth 超时不产生半登录 | `TC-UT-NTF-001`、`TC-API-AUTH-005`、`TC-IT-APP-002`、`TC-IT-NTF-001`、`TC-FLT-NTF-001`～`TC-FLT-NTF-004`、`TC-FLT-AUTH-001` | 达到 SRS §8 指标 | 覆盖 |
| NFR-05 | 核心模块覆盖率 ≥ 70%；每 PR 通过 CI；并发与隐私用例必须自动化 | 全部 `TC-UT-*`（13 条）、`TC-CON-*`（9 条）、`TC-PRV-*`（8 条） + CI 门禁与覆盖率报告 | 覆盖率 ≥ 70%，CI 全绿 | 覆盖（流程性证据） |
| NFR-06 | `docker compose up` 后 5 分钟内可访问；密钥仅服务端注入；含健康检查 | `TC-IT-DEP-001` | 5 分钟内可访问且无密钥泄露 | 覆盖 |
| NFR-07 | 保留期后联系方式对所有角色失效；处置与审计记录可回溯 | `TC-API-LST-001`、`TC-API-EXP-002`、`TC-PRV-LST-003` | 接口不再返回联系方式，标记 `contactExpired=true` | 覆盖 |
| NFR-08 | Chrome、Edge、Firefox 最近两个大版本；375px 可完成主流程 | `TC-E2E-V03-003` | 三浏览器主流程可完成，窄屏无阻断 | 覆盖（手工清单 + 截图） |

非功能需求覆盖：8 条，遗漏 0 条。

## 6. 用例 → 需求反向索引

| 测试用例 | 锚定对象 |
| --- | --- |
| `TC-UT-AUTH-001` | REQ-06、UC-02、UC-27、NFR-03 |
| `TC-UT-PROF-001` | REQ-03、UC-03 |
| `TC-UT-OPP-001` | REQ-02、UC-17、UC-18 |
| `TC-UT-OPP-002` | REQ-02、UC-17 |
| `TC-UT-APP-001` | REQ-08、NFR-01、ADR-003 |
| `TC-UT-APP-002` | REQ-08、UC-09 |
| `TC-UT-APP-003` | REQ-08、REQ-09 |
| `TC-UT-APP-004` | REQ-20、UC-08 |
| `TC-UT-WL-001` | REQ-09、UC-10 |
| `TC-UT-WL-002` | REQ-09、UC-10 |
| `TC-UT-INV-001` | REQ-17、UC-21 |
| `TC-UT-NTF-001` | REQ-13、NFR-04 |
| `TC-UT-SURVEY-001` | REQ-15、UC-12、UC-18 |
| `TC-API-GEN-001` | 契约 §3.5（结构性用例，豁免） |
| `TC-API-GEN-002` | REQ-04、NFR-02 |
| `TC-API-GEN-003` | 契约 §3.9、SRS §2.3（结构性用例，豁免） |
| `TC-API-GEN-004` | SRS §9.4、NFR-03 |
| `TC-API-AUTH-001`～`TC-API-AUTH-007` | REQ-06、REQ-10、UC-01、UC-02、UC-27 |
| `TC-API-PROF-001`～`TC-API-PROF-002` | REQ-03、UC-03 |
| `TC-API-ROLE-001`～`TC-API-ROLE-004` | REQ-06、REQ-21、UC-27 |
| `TC-API-TPL-001` | REQ-02、UC-17、UC-18 |
| `TC-API-OPP-001` | REQ-04、UC-04、NFR-02 |
| `TC-API-OPP-002` | REQ-05、UC-05 |
| `TC-API-OPP-003` | REQ-01、REQ-02、UC-17 |
| `TC-API-OPP-004`～`TC-API-OPP-005` | REQ-02、REQ-11、UC-19 |
| `TC-API-OPP-006` | REQ-18、UC-19、UC-24 |
| `TC-API-OPP-007` | REQ-01、UC-17、UC-19 |
| `TC-API-SURVEY-001`～`TC-API-SURVEY-002` | REQ-15、UC-12、UC-18 |
| `TC-API-QA-001`～`TC-API-QA-003` | REQ-14、UC-15 |
| `TC-API-MTC-001` | REQ-07、UC-06 |
| `TC-API-APP-001` | REQ-03、REQ-08、REQ-12、REQ-20、UC-07 |
| `TC-API-APP-002`～`TC-API-APP-003` | REQ-08、REQ-12、UC-13、UC-20 |
| `TC-API-APP-004` | REQ-08、UC-09 |
| `TC-API-WL-001`～`TC-API-WL-003` | REQ-09、REQ-12、UC-10 |
| `TC-API-LST-001`～`TC-API-LST-002` | REQ-08、REQ-12、UC-20、NFR-07 |
| `TC-API-LST-003` | REQ-17、UC-21 |
| `TC-API-INV-001`～`TC-API-INV-004` | REQ-12、REQ-17、REQ-20、UC-11、UC-21 |
| `TC-API-ATT-001`～`TC-API-ATT-002` | REQ-16、UC-22 |
| `TC-API-REC-001`～`TC-API-REC-002` | REQ-11、UC-13 |
| `TC-API-NTF-001`～`TC-API-NTF-004` | REQ-13、UC-14 |
| `TC-API-PREF-001`～`TC-API-PREF-003` | REQ-13、UC-14 |
| `TC-API-RPT-001`～`TC-API-RPT-003` | REQ-18、UC-16、UC-24 |
| `TC-API-ADM-001`～`TC-API-ADM-002` | REQ-18、UC-23 |
| `TC-API-USR-001`～`TC-API-USR-002` | REQ-21、UC-27 |
| `TC-API-STAT-001` | REQ-19、UC-25 |
| `TC-API-EXP-001`～`TC-API-EXP-002` | REQ-12、UC-26 |
| `TC-API-IDM-001`～`TC-API-IDM-002` | REQ-08、NFR-01 |
| `TC-API-IDM-003`～`TC-API-IDM-005` | REQ-17、UC-11、UC-21 |
| `TC-API-IDM-006` | REQ-08、UC-20 |
| `TC-API-IDM-007` | REQ-09、UC-10 |
| `TC-API-IDM-008`～`TC-API-IDM-009` | REQ-16、UC-22 |
| `TC-API-IDM-010` | REQ-18、UC-16 |
| `TC-API-IDM-011` | REQ-12、UC-26 |
| `TC-API-IDM-012` | REQ-21、UC-27 |
| `TC-IT-DB-001` | 数据库设计、SRS §9.3（结构性用例，豁免） |
| `TC-IT-APP-001`～`TC-IT-APP-002` | REQ-13、NFR-04 |
| `TC-IT-APP-003` | REQ-08、REQ-09、ADR-003 |
| `TC-IT-AUTH-001` | REQ-10、UC-02 |
| `TC-IT-NTF-001` | REQ-13、NFR-04 |
| `TC-IT-EXP-001` | REQ-12、NFR-03、UC-26 |
| `TC-IT-OPP-001` | REQ-03、REQ-12 |
| `TC-IT-FE-001` | 契约、团队协作机制 §4.1（结构性用例，豁免） |
| `TC-IT-DEP-001` | NFR-06 |
| `TC-CON-APP-001`～`TC-CON-APP-003` | REQ-08、NFR-01、UC-07 |
| `TC-CON-APP-004` | REQ-20、ADR-003 |
| `TC-CON-APP-005` | REQ-08、ADR-003 |
| `TC-CON-WL-001`～`TC-CON-WL-002` | REQ-09、UC-10 |
| `TC-CON-INV-001`～`TC-CON-INV-002` | REQ-17、UC-11、UC-21 |
| `TC-PRV-LST-001`～`TC-PRV-LST-003` | REQ-12、NFR-03、NFR-07、UC-20 |
| `TC-PRV-EXP-001`～`TC-PRV-EXP-002` | REQ-12、NFR-03、UC-26 |
| `TC-PRV-GEN-001` | NFR-03、SRS §9.6 |
| `TC-PRV-APP-001`～`TC-PRV-APP-002` | REQ-12、UC-07、UC-10 |
| `TC-FLT-NTF-001`～`TC-FLT-NTF-004` | REQ-13、NFR-04、SRS §9.5 |
| `TC-FLT-AUTH-001`～`TC-FLT-AUTH-002` | REQ-10、NFR-04、UC-02 |
| `TC-FLT-APP-001` | REQ-08、NFR-04、ADR-003 |
| `TC-E2E-V01-001` | REQ-01、REQ-02、REQ-06、UC-01、UC-02、UC-17、UC-18、UC-23、UC-27 |
| `TC-E2E-V01-002` | REQ-06、NFR-03、SRS §9.4 |
| `TC-E2E-V01-003` | REQ-15、UC-12 |
| `TC-E2E-V01-004` | REQ-05、UC-05 |
| `TC-E2E-V01-005` | REQ-04、UC-04 |
| `TC-E2E-V02-001` | REQ-08、REQ-09、UC-07、UC-09、UC-10、UC-20 |
| `TC-E2E-V02-002` | REQ-17、UC-11、UC-21 |
| `TC-E2E-V03-001` | REQ-11、REQ-16、UC-13、UC-22 |
| `TC-E2E-V03-002` | REQ-12、REQ-19、UC-25、UC-26 |
| `TC-E2E-V03-003` | NFR-08、UC-04、UC-07、UC-22 |

## 7. 版本 × 类型覆盖统计

| 类型 | v0.1 | v0.2 | v0.3 | 合计 |
| --- | --- | --- | --- | --- |
| 单元测试 | 5 | 7 | 1 | 13 |
| 接口测试 | 22 | 26 | 30 | 78 |
| 集成测试 | 3 | 5 | 2 | 10 |
| 并发测试 | 0 | 9 | 0 | 9 |
| 隐私与审计测试 | 1 | 4 | 3 | 8 |
| 故障与容错测试 | 0 | 3 | 4 | 7 |
| 端到端与用户验收 | 5 | 2 | 3 | 10 |
| 合计 | 36 | 56 | 43 | 135 |

统计口径：按用例「版本」列的首个可执行增量归类，跨版本用例计入首个版本。v0.1 的 36 条为写满前置条件、步骤、输入与预期结果的完整用例。

## 8. 遗漏清单

| 类型 | 结果 |
| --- | --- |
| 功能需求无对应用例 | 无。REQ-01～REQ-21 全部有用例锚点 |
| 用例无对应用例 | 无。UC-01～UC-27 全部有用例锚点 |
| 非功能需求无对应用例 | 无。NFR-01～NFR-08 全部有用例锚点 |

需说明的两条部分覆盖：

- REQ-18 在 v0.1 只验证「发布即进入登录后的机会列表」，审核与举报处理在 v0.3 用例中验证，因此 v0.1 验收记录不得引用 v0.3 结论。
- REQ-21 在 v0.1 只验证组织者资格申请与审核，封禁、解封与资格收回在 v0.3 验证。

## 9. 孤立用例清单

| 用例 | 锚定对象 | 判定 |
| --- | --- | --- |
| `TC-API-GEN-001` | 契约 §3.5 错误模型 | 结构性用例，锚定契约而非单条需求，不计为孤立 |
| `TC-API-GEN-003` | 契约 §3.9 增量开关、SRS §2.3 | 结构性用例，验证版本边界，不计为孤立 |
| `TC-IT-DB-001` | 数据库设计、SRS §9.3 | 结构性用例，验证迁移与约束，不计为孤立 |
| `TC-IT-FE-001` | 契约、团队协作机制 §4.1 | 结构性用例，验证前后端契约一致，不计为孤立 |

除上述 4 条结构性用例外，无孤立用例。

## 10. 接口操作覆盖

| 分组 | 操作 | 用例 | 覆盖 |
| --- | --- | --- | --- |
| 账号与登录 | `AUTH-01`～`AUTH-07` | `TC-API-AUTH-001`～`TC-API-AUTH-007` | 7/7 |
| 档案与偏好 | `PROF-01`～`PROF-02` | `TC-API-PROF-001`～`TC-API-PROF-002` | 2/2 |
| 组织者资格 | `ROLE-01`～`ROLE-04` | `TC-API-ROLE-001`～`TC-API-ROLE-004` | 4/4 |
| 机会与模板 | `TPL-01`、`OPP-01`～`OPP-07` | `TC-API-TPL-001`、`TC-API-OPP-001`～`TC-API-OPP-007` | 8/8 |
| 外部问卷入口 | `SURVEY-01`～`SURVEY-02` | `TC-API-SURVEY-001`～`TC-API-SURVEY-002` | 2/2 |
| 问答 | `QA-01`～`QA-03` | `TC-API-QA-001`～`TC-API-QA-003` | 3/3 |
| 匹配与报名 | `MATCH-01`、`APP-01`～`APP-04` | `TC-API-MTC-001`、`TC-API-APP-001`～`TC-API-APP-004` | 5/5 |
| 候补 | `WL-01`～`WL-03` | `TC-API-WL-001`～`TC-API-WL-003` | 3/3 |
| 名单与邀请 | `LIST-01`～`LIST-03`、`INV-01`～`INV-04` | `TC-API-LST-001`～`TC-API-LST-003`、`TC-API-INV-001`～`TC-API-INV-004` | 7/7 |
| 到场与完成 | `ATT-01`～`ATT-02` | `TC-API-ATT-001`～`TC-API-ATT-002` | 2/2 |
| 参与记录 | `REC-01`～`REC-02` | `TC-API-REC-001`～`TC-API-REC-002` | 2/2 |
| 通知与偏好 | `NTF-01`～`NTF-04`、`PREF-01`～`PREF-03` | `TC-API-NTF-001`～`TC-API-NTF-004`、`TC-API-PREF-001`～`TC-API-PREF-003` | 7/7 |
| 举报、审核、治理、统计、导出 | `RPT-01`～`RPT-03`、`ADM-01`～`ADM-02`、`USR-01`～`USR-02`、`STAT-01`、`EXP-01`～`EXP-02` | `TC-API-RPT-001`～`TC-API-RPT-003`、`TC-API-ADM-001`～`TC-API-ADM-002`、`TC-API-USR-001`～`TC-API-USR-002`、`TC-API-STAT-001`、`TC-API-EXP-001`～`TC-API-EXP-002` | 10/10 |
| 幂等要求 | 12 个写操作 | `TC-API-IDM-001`～`TC-API-IDM-012` | 12/12 |
| 合计 | 62 个操作 | 62 条操作级用例 + 4 条通用 + 12 条幂等 | 62/62 |

## 11. 检查结论与维护规则

### 11.1 检查结论

- 功能需求 21 条、用例 27 个、非功能需求 8 条全部有用例锚点，无遗漏。
- 接口操作 62 个全部有对应操作级用例，无空档。
- 测试用例合计 135 条，其中 4 条为结构性用例，已在第 9 节说明锚定对象。
- REQ-18、REQ-21 存在版本性部分覆盖，已在第 3、8 节注明，不影响本版本验收范围。
- 本阶段全部用例状态为「待执行」，未执行结果不得写入验收结论。

### 11.2 维护规则

1. SRS 新增或修改 REQ、UC、NFR 时，必须同步在本文件补行并指明用例；未补行者不得合并。
2. 新增测试用例必须在本文件第 6 节反向索引中登记锚定对象，否则视为孤立用例。
3. 契约新增或调整接口操作时，同步更新第 10 节映射与对应操作级用例。
4. 版本范围调整（如能力从 v0.2 提前到 v0.1）时，同步更新第 7 节统计，并在 PR 中说明原因。
5. 本文件的编号变更需同时修改 [test-cases.md](test-cases.md) 与 [test-plan.md](test-plan.md) 中的引用。
