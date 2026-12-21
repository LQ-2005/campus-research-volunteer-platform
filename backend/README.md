# 后端启动与健康检查

需要 Java 21 和 Maven 3.6.3 或以上版本。在 `backend` 目录执行：

```bash
mvn test
mvn spring-boot:run
```

启动后访问 `http://localhost:8080/actuator/health`，正常响应为 `{"status":"UP"}`。此接口目前仅检查应用进程，尚未接入 PostgreSQL、Flyway 或其他外部服务。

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

各业务模块预留 `controller`、`service`、`mapper` 和 `entity` 目录，分别用于接口、业务处理、数据访问和业务实体。跨模块调用通过公开能力协作，数据写入职责以概要架构设计为准。当前目录为占位，尚未实现业务接口或数据库访问。

`src/main/resources/db/migration` 为后续 Flyway 迁移脚本预留。数据访问方案仍需在 Spring Data JPA 与 MyBatis-Plus 之间确定，因此目前未添加持久化、数据库驱动、Flyway 或 Spring Security 依赖，也没有配置数据库连接或认证。相关能力将在实现对应功能时接入。
