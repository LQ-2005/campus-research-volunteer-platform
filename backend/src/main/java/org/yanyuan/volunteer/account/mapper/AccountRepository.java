package org.yanyuan.volunteer.account.mapper;

import java.util.UUID;
import java.util.List;
import java.util.Optional;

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

    public Optional<LoginAccount> findLoginAccount(String emailKey) {
        var accounts = jdbc.query("""
                SELECT id, password_hash, status
                FROM account
                WHERE email_key = ?
                """, (rs, rowNum) -> new LoginAccount(
                rs.getObject("id", UUID.class),
                rs.getString("password_hash"),
                rs.getString("status")), emailKey);
        if (accounts.isEmpty()) {
            return Optional.empty();
        }

        LoginAccount account = accounts.getFirst();
        List<String> roles = jdbc.query("""
                SELECT role
                FROM role_assignment
                WHERE account_id = ? AND status = 'ACTIVE'
                ORDER BY role
                """, (rs, rowNum) -> rs.getString("role"), account.accountId());
        return Optional.of(account.withRoles(roles));
    }

    public record LoginAccount(
            UUID accountId,
            String passwordHash,
            String accountStatus,
            List<String> roles) {
        public LoginAccount(UUID accountId, String passwordHash, String accountStatus) {
            this(accountId, passwordHash, accountStatus, List.of());
        }

        public LoginAccount withRoles(List<String> roles) {
            return new LoginAccount(accountId, passwordHash, accountStatus, List.copyOf(roles));
        }
    }
}
