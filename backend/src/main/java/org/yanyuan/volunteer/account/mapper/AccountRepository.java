package org.yanyuan.volunteer.account.mapper;

import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AccountRepository {
    private final JdbcTemplate jdbc;

    public AccountRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean insertAccount(UUID id, String emailKey, String passwordHash) {
        // 由唯一约束裁决并发请求，只有邮箱冲突才视为重复注册。
        return jdbc.update("""
                INSERT INTO account (id, email_key, password_hash) VALUES (?, ?, ?)
                ON CONFLICT (email_key) DO NOTHING
                """, id, emailKey, passwordHash) == 1;
    }

    public void assignParticipant(UUID id) {
        jdbc.update("""
                INSERT INTO role_assignment (account_id, role, effective_at)
                VALUES (?, 'PARTICIPANT', CURRENT_TIMESTAMP)
                """, id);
    }
}
