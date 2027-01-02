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

    public boolean insertAccount(UUID id, String emailKey, String passwordHash, String displayName) {
        // 由唯一约束裁决并发请求，只有邮箱冲突才视为重复注册。
        return jdbc.update("""
                INSERT INTO account (id, email_key, password_hash, display_name) VALUES (?, ?, ?, ?)
                ON CONFLICT (email_key) DO NOTHING
                """, id, emailKey, passwordHash, displayName) == 1;
    }

    public void lockAccounts(UUID operator, UUID applicant) {
        jdbc.queryForList("SELECT id FROM account WHERE id IN (?, ?) ORDER BY id FOR UPDATE",
                UUID.class, operator, applicant);
        jdbc.queryForList("""
                SELECT account_id FROM role_assignment WHERE account_id IN (?, ?)
                ORDER BY account_id, role FOR UPDATE
                """, UUID.class, operator, applicant);
    }

    // 名单审核按参与者账号行锁串行化跨活动时段复核，不校验会话与状态。
    public void lockParticipant(UUID accountId) {
        jdbc.query("SELECT id FROM account WHERE id = ? FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), accountId);
    }

    public void grantOrganizer(UUID applicant) {
        jdbc.update("""
                INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'ORGANIZER', now())
                ON CONFLICT (account_id, role) DO UPDATE SET status = 'ACTIVE', effective_at = now()
                WHERE role_assignment.status = 'REVOKED'
                """, applicant);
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
                  AND effective_at <= CURRENT_TIMESTAMP
                ORDER BY role
                """, (rs, rowNum) -> rs.getString("role"), account.accountId());
        return Optional.of(account.withRoles(roles));
    }

    public Optional<Boolean> lockEmailVerification(UUID accountId) {
        return jdbc.query("""
                SELECT email_verified_at IS NOT NULL AS verified
                FROM account WHERE id = ? AND status = 'ACTIVE' FOR UPDATE
                """, (rs, row) -> rs.getBoolean("verified"), accountId).stream().findFirst();
    }

    public void setMailEnabled(UUID accountId, boolean enabled) {
        jdbc.update("UPDATE account SET mail_enabled = ? WHERE id = ?", enabled, accountId);
    }

    public Optional<CurrentAccount> findCurrentAccount(UUID accountId) {
        // 一个查询快照读取账号与有效角色，不使用会话中缓存的角色。
        return jdbc.query("""
                SELECT a.id, a.display_name, a.status, a.email_verified_at IS NOT NULL AS email_verified,
                       a.mail_enabled,
                       EXISTS (
                           SELECT 1 FROM profile p WHERE p.account_id = a.id
                             AND p.student_no ~ '[^[:space:]]' AND p.name ~ '[^[:space:]]'
                             -- 12 字节 IV 和 16 字节认证标签之外还应有手机号内容。
                             AND octet_length(p.phone_cipher) > 28 AND p.class_name ~ '[^[:space:]]'
                             AND p.grade ~ '[^[:space:]]' AND p.major ~ '[^[:space:]]'
                             AND EXISTS (SELECT 1 FROM availability w
                                         WHERE w.account_id = a.id AND w.available)
                       ) AS profile_completed,
                       ARRAY(SELECT r.role FROM role_assignment r
                             WHERE r.account_id = a.id AND r.status = 'ACTIVE'
                               AND r.effective_at <= CURRENT_TIMESTAMP
                             ORDER BY r.role) AS roles
                FROM account a WHERE a.id = ?
                """, (rs, rowNum) -> new CurrentAccount(
                rs.getObject("id", UUID.class), rs.getString("display_name"), rs.getString("status"),
                List.of((String[]) rs.getArray("roles").getArray()),
                rs.getBoolean("email_verified"), rs.getBoolean("mail_enabled"),
                rs.getBoolean("profile_completed")), accountId)
                .stream().findFirst();
    }

    public record CurrentAccount(UUID accountId, String displayName, String accountStatus, List<String> roles,
                                 boolean emailVerified, boolean mailNotificationEnabled, boolean profileCompleted) {}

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
