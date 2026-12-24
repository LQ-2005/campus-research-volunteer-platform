# 研愿平台设计规约与课堂评审

第 15 周评审稿 · 整理人罗强 · [迭代与验收](../planning/iteration-plan.md) · [风险预案](../planning/risk-management.md)

## 从需求找到实现和测试

| 要核对的问题 | 材料入口 | 检查重点 |
| --- | --- | --- |
| 谁能做什么 | [SRS v1.0](../requirements/SRS-v1.0.md)、[需求追溯](../requirements/traceability.md)、[顺序图索引](../requirements/sequence-model-index.md) | 三类角色、21 项功能需求、27 个用例，保留失败路径 |
| 请求经过哪些模块 | [概要架构](architecture.md)、[详细设计](detailed-design.md)、[构件图](../../models/component.svg)、[设计类图](../../models/design-class.svg) | 八个模块、调用方向、事务边界与异常 |
| 前后端依据什么联调 | [接口约定](api-contract.md)、[OpenAPI](openapi.yaml)、[接口追溯](api-traceability.md) | 62 个操作。GitHub 登录从 v0.2 开放，运营者查看名单和组织者决定报名分别授权 |
| 数据如何保存和恢复 | [数据库概要](database.md)、[数据字典](data-dictionary.md)、[部署图](../../models/deployment.svg)、[部署说明](deployment.md) | 主外键、迁移与回滚、邮箱验证、启动顺序、健康检查和密钥边界 |
| 如何判断完成 | [测试计划](../testing/test-plan.md)、[测试用例](../testing/test-cases.md)、[测试追溯](../testing/test-traceability.md) | 核对各版接口、用例与 8 项非功能指标。135 条为设计数量，执行结论以实际证据为准 |

## 三项技术选择

| 决策记录 | 选择 | 理由 | 放弃的方案及代价 |
| --- | --- | --- | --- |
| [ADR-001](adr/ADR-001.md) | Vue 3 前端，Spring Boot 模块化单体 | 两名开发者可独立推进前后端，跨模块共享本地事务 | 暂不拆微服务，减少部署和分布式事务成本，接受后端整体发布 |
| [ADR-002](adr/ADR-002.md) | 平台管理账号、角色和会话，GitHub 提供外部身份，邮件异步出队 | 第三方故障时仍能密码登录、查看站内消息 | 放弃依赖单一外部登录和同步发信，需维护绑定关系与投递状态 |
| [ADR-003](adr/ADR-003.md) | PostgreSQL 条件更新、唯一约束与本地事务 | 预占、确认和释放有共同的数据库依据，重复请求不重复扣减 | 放弃先查余量再无条件写入，热点活动须压测锁等待 |

## 课堂讲解提纲（约 8 分钟）

| 时间 | 展示材料 | 讲解与验证 |
| --- | --- | --- |
| 0～1 分钟 | SRS、迭代计划 | 组织者获批后发布，参与者找到合适机会。第 16 周先验证这条故事，随后验收预约、记录和治理 |
| 1～2 分钟 | 构件图、ADR-001 | 沿浏览器、Nginx、应用、PostgreSQL 说明调用方向。以报名和名额同事务为例解释为什么保留一个后端 |
| 2～4 分钟 | 详细设计 `3、接口契约 | 从 UC-27 的 ROLE-01、ROLE-04 到 UC-17 的 OPP-03，再到 UC-04/05 的 OPP-01、OPP-02。换普通账号直接发布，按 TC-E2E-V01-002 核对 403、零新增和审计 |
| 4～5 分钟 | 数据字典、ADR-003 | 最后一席由甲预占，乙入队。甲取消触发一次补位，审核确认不重复扣减。用 TC-E2E-V02-001 和 50 人抢 10 席说明如何证明 |
| 5～6 分钟 | 部署图、ADR-002 | 数据库不对公网开放。演示图上指出邮件服务失联时的站内记录、待发任务及未知受理处理 |
| 6～7 分钟 | 测试追溯、首轮验收步骤 | 区分设计覆盖和实际通过。核对同一 SHA 的 CI、可运行 Tag、干净部署及复演记录 |
| 7～8 分钟 | 风险预案、下方记录 | 请教师确认首轮范围、候补审核默认时长和验收环境。记录需修改项及负责人，供应商能力由技术验证 |

<a id="review"></a>
## 评审记录

仓库记录见 [#76 数据与部署](https://github.com/LQ-2005/campus-research-volunteer-platform/pull/76)、[#77 详细设计与契约](https://github.com/LQ-2005/campus-research-volunteer-platform/pull/77)、[#78 测试与计划整合](https://github.com/LQ-2005/campus-research-volunteer-platform/pull/78)。[#70](https://github.com/LQ-2005/campus-research-volunteer-platform/issues/70) 的三份文件在 #78 中独立提交，由罗强统一处理，本轮未另行安排交叉复核。

| 项目 | 实际记录 |
| --- | --- |
| 课堂日期、出席人、评审版本 | 待课堂填写 |
| 教师意见及结论 | 待记录原意，逐条关联文档章节或用例 |
| 修改负责人、期限、复核证据 | 待课堂明确后回填 Issue 与提交链接 |
| 签字材料 | 待实际签字后由罗强归档，按访问权限登记存放位置 |

课后按意见更新规约和计划。确认设计基线后，付艺豪和张纪昆开始前后端实施，张纪昆接入 CI，冯昊天维护独立验收脚本。罗强归档评审、贡献与 AI 辅助修订记录。
