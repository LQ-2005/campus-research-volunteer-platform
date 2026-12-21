# 后端启动与健康检查

需要 Java 21 和 Maven 3.6.3 或以上版本。在 `backend` 目录执行：

```bash
mvn test
mvn spring-boot:run
```

启动后访问 `http://localhost:8080/actuator/health`，正常响应为 `{"status":"UP"}`。此接口目前仅检查应用进程，尚未接入 PostgreSQL、Flyway 或其他外部服务。
