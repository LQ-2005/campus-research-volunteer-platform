# 顺序图完整索引

## 1. 文档信息

| 项目 | 内容 |
| --- | --- |
| 项目名称 | 研愿：校园调研与志愿活动平台 |
| 基线 | SRS v1.0，UC-01 ~ UC-27 |
| 关联 Issue | #56 |
| 更新日期 | 2026-12-08 |
| 源文件目录 | `models/` |
| 追溯矩阵 | `traceability.md` §5.3 |

共 27 张顺序图。每张图只对应一个主用例，标题和图例均写有用例编号；数据库只响应服务的读写请求，不主动发送业务消息。

## 2. 参与者与账号场景

| 模型编号 | 用例 | 顺序图 | 主要覆盖 |
| --- | --- | --- | --- |
| SQ-01 | UC-01 注册平台账号 | [SVG](../../models/sequence-account-register.svg) · [源文件](../../models/sequence-account-register.puml) | 唯一性、密码规则、账号与角色创建 |
| SQ-02 | UC-02 登录系统 | [SVG](../../models/sequence-login.svg) · [源文件](../../models/sequence-login.puml) | 密码登录、GitHub OAuth、超时与账户锁定 |
| SQ-03 | UC-03 维护个人偏好档案 | [SVG](../../models/sequence-profile-update.svg) · [源文件](../../models/sequence-profile-update.puml) | 档案保存、必填项与时段校验 |
| SQ-04 | UC-04 浏览与筛选活动 | [SVG](../../models/sequence-opportunity-search.svg) · [源文件](../../models/sequence-opportunity-search.puml) | 组合筛选、分页、空结果 |
| SQ-05 | UC-05 查看活动详情 | [SVG](../../models/sequence-opportunity-detail.svg) · [源文件](../../models/sequence-opportunity-detail.puml) | 完整字段、披露范围、下架与撤销 |
| SQ-06 | UC-06 查看匹配推荐 | [SVG](../../models/sequence-match-recommendation.svg) · [源文件](../../models/sequence-match-recommendation.puml) | 资格与时段硬过滤、兴趣技能排序 |
| SQ-07 | UC-07 报名参与活动 | [SVG](../../models/sequence-registration.svg) · [源文件](../../models/sequence-registration.puml) | 报名校验、原子占额、两种确认模式 |
| SQ-08 | UC-08 拦截时段冲突报名 | [SVG](../../models/sequence-schedule-conflict.svg) · [源文件](../../models/sequence-schedule-conflict.puml) | 已确认时段冲突与继续报名 |
| SQ-09 | UC-09 取消报名 | [SVG](../../models/sequence-cancel-registration.svg) · [源文件](../../models/sequence-cancel-registration.puml) | 活动开始限制、状态变更与释放名额 |
| SQ-10 | UC-10 加入候补队列 | [SVG](../../models/sequence-waitlist.svg) · [源文件](../../models/sequence-waitlist.puml) | 入队授权、补位复核与超时顺延 |
| SQ-11 | UC-11 接受定向邀请 | [SVG](../../models/sequence-invitation-accept.svg) · [源文件](../../models/sequence-invitation-accept.puml) | 预占转确认、授权、资格与时段复核、过期和拒绝 |
| SQ-12 | UC-12 填写外部问卷 | [SVG](../../models/sequence-survey-redirect.svg) · [源文件](../../models/sequence-survey-redirect.puml) | 目标人群、链接校验与外部跳转 |
| SQ-13 | UC-13 查看报名状态与参与记录 | [SVG](../../models/sequence-participation-record.svg) · [源文件](../../models/sequence-participation-record.puml) | 状态汇总、失效标注与本人记录导出 |
| SQ-14 | UC-14 接收站内通知 | [SVG](../../models/sequence-notification-delivery.svg) · [源文件](../../models/sequence-notification-delivery.puml) | 站内通知、Outbox、邮件故障与已读 |
| SQ-15 | UC-15 在活动详情页提问并查看回答 | [SVG](../../models/sequence-qa.svg) · [源文件](../../models/sequence-qa.puml) | 公开提问、截止限制、联系信息脱敏与回复通知 |
| SQ-16 | UC-16 举报异常活动 | [SVG](../../models/sequence-report-submit.svg) · [源文件](../../models/sequence-report-submit.puml) | 原因校验、重复举报合并与待处理记录 |

## 3. 组织者场景

| 模型编号 | 用例 | 顺序图 | 主要覆盖 |
| --- | --- | --- | --- |
| SQ-17 | UC-17 发布调研或志愿活动 | [SVG](../../models/sequence-publish-opportunity.svg) · [源文件](../../models/sequence-publish-opportunity.puml) | 模板、字段校验、审核开关与发布 |
| SQ-18 | UC-18 发布外部问卷入口 | [SVG](../../models/sequence-publish-survey.svg) · [源文件](../../models/sequence-publish-survey.puml) | URL 协议、目标人群、安全审核与发布 |
| SQ-19 | UC-19 变更或撤销活动 | [SVG](../../models/sequence-change-opportunity.svg) · [源文件](../../models/sequence-change-opportunity.puml) | 影响范围、审核、通知与历史保留 |
| SQ-20 | UC-20 查看报名名单 | [SVG](../../models/sequence-application-list.svg) · [源文件](../../models/sequence-application-list.puml) | 归属校验、字段披露、确认拒绝与审计 |
| SQ-21 | UC-21 使用匿名候选池发起邀请 | [SVG](../../models/sequence-candidate-invitation.svg) · [源文件](../../models/sequence-candidate-invitation.puml) | 去标识候选、整批预占及余量不足 |
| SQ-22 | UC-22 登记到场并确认活动完成 | [SVG](../../models/sequence-attendance-completion.svg) · [源文件](../../models/sequence-attendance-completion.puml) | 到场/缺席、完成确认、幂等与类型限制 |

## 4. 平台运营场景

| 模型编号 | 用例 | 顺序图 | 主要覆盖 |
| --- | --- | --- | --- |
| SQ-23 | UC-23 审核活动发布 | [SVG](../../models/sequence-admin-review.svg) · [源文件](../../models/sequence-admin-review.puml) | 完整性、重复提示、通过驳回与通知 |
| SQ-24 | UC-24 处理举报 | [SVG](../../models/sequence-report-handling.svg) · [源文件](../../models/sequence-report-handling.puml) | 处置动作、下架、反馈与留痕 |
| SQ-25 | UC-25 查看运营统计 | [SVG](../../models/sequence-operation-statistics.svg) · [源文件](../../models/sequence-operation-statistics.puml) | 聚合值、样本阈值与隐私边界 |
| SQ-26 | UC-26 导出名单并留痕 | [SVG](../../models/sequence-privacy-export.svg) · [源文件](../../models/sequence-privacy-export.puml) | 权限、字段范围、保留期与审计 |
| SQ-27 | UC-27 管理用户账号 | [SVG](../../models/sequence-account-governance.svg) · [源文件](../../models/sequence-account-governance.puml) | 封禁解封、资格授予收回与自处置拦截 |

## 5. 完整性检查

| 检查项 | 结果 |
| --- | --- |
| 顺序图数量 | 27 |
| 用例覆盖 | UC-01 ~ UC-27，每项恰好一张 |
| 用例标题 | 每张标题均含唯一 UC 编号 |
| 源文件和图片 | 27 个 `.puml` 与 27 个 `.svg` 一一对应 |
| 数据库约束 | 数据库只响应请求，不主动发布业务事件 |
| 异常路径 | 核心写入、权限、审核、通知和导出场景均含异常分支 |

