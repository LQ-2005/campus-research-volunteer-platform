package org.yanyuan.volunteer.account.mapper;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class OAuthIdentityRepository {
    private final JdbcTemplate jdbc;
    public OAuthIdentityRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void lockSubject(String subject) {
        // 跨实例串行化同一外部身份的首次绑定；事务结束自动释放。
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> {}, "github:" + subject);
    }

    public Optional<UUID> findActiveAccount(String subject) {
        return jdbc.query("""
                SELECT a.id FROM oauth_identity i JOIN account a ON a.id = i.account_id
                WHERE i.provider = 'github' AND i.subject = ? AND i.revoked_at IS NULL
                FOR UPDATE OF a
                """, (rs, n) -> rs.getObject("id", UUID.class), subject).stream().findFirst();
    }

    public boolean hasRevokedBinding(String subject) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM oauth_identity
                    WHERE provider = 'github' AND subject = ? AND revoked_at IS NOT NULL)
                """, Boolean.class, subject));
    }

    public void bind(UUID accountId, String subject) {
        jdbc.update("INSERT INTO oauth_identity(id, account_id, provider, subject) VALUES (?, ?, 'github', ?)",
                UUID.randomUUID(), accountId, subject);
    }
}
