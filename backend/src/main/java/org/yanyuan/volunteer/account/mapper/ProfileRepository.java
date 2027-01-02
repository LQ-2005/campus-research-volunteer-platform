package org.yanyuan.volunteer.account.mapper;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.yanyuan.volunteer.account.dto.Profile;

@Repository
public class ProfileRepository {
    private final JdbcTemplate jdbc;

    public ProfileRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean matchesAudience(UUID accountId, List<String> grades, List<String> majors) {
        return jdbc.query("SELECT grade, major FROM profile WHERE account_id = ?", rs -> {
            if (!rs.next()) return false;
            return matches(grades, rs.getString("grade")) && matches(majors, rs.getString("major"));
        }, accountId);
    }

    private static boolean matches(List<String> allowed, String value) {
        return allowed.isEmpty() || (value != null && allowed.contains(value));
    }

    public boolean lockAccount(UUID id) {
        return !jdbc.query("SELECT id FROM account WHERE id = ? AND status = 'ACTIVE' FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), id).isEmpty();
    }

    public void saveBasic(UUID id, Profile.Basic basic, byte[] encryptedPhone) {
        jdbc.update("""
                INSERT INTO profile(account_id, student_no, name, phone_cipher, class_name, grade, major)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (account_id) DO UPDATE SET
                    student_no = EXCLUDED.student_no, name = EXCLUDED.name, phone_cipher = EXCLUDED.phone_cipher,
                    class_name = EXCLUDED.class_name, grade = EXCLUDED.grade, major = EXCLUDED.major,
                    updated_at = clock_timestamp()
                """, id, basic.studentNo(), basic.name(), encryptedPhone, basic.className(), basic.grade(), basic.major());
    }

    public void replaceTags(UUID id, List<String> interests, List<String> skills) {
        jdbc.update("DELETE FROM profile_tag WHERE account_id = ?", id);
        insertTags(id, "INTEREST", interests);
        insertTags(id, "SKILL", skills);
    }

    private void insertTags(UUID id, String kind, List<String> tags) {
        if (tags.isEmpty()) return;
        jdbc.batchUpdate("INSERT INTO profile_tag(account_id, kind, tag) VALUES (?, ?, ?)",
                tags, 100, (ps, tag) -> {
                    ps.setObject(1, id);
                    ps.setString(2, kind);
                    ps.setString(3, tag);
                });
    }

    public void replaceAvailability(UUID id, List<Profile.Window> windows) {
        jdbc.update("DELETE FROM availability WHERE account_id = ?", id);
        if (windows.isEmpty()) return;
        jdbc.batchUpdate("""
                INSERT INTO availability(id, account_id, starts_at, ends_at, available)
                VALUES (?, ?, ?, ?, ?)
                """, windows, 100, (ps, window) -> {
            ps.setObject(1, UUID.randomUUID());
            ps.setObject(2, id);
            ps.setTimestamp(3, Timestamp.from(window.startAt()));
            ps.setTimestamp(4, Timestamp.from(window.endAt()));
            ps.setBoolean(5, window.available());
        });
    }

    public Optional<Details> findDetails(UUID accountId) {
        return jdbc.query("""
                SELECT coalesce(student_no, '') AS student_no, coalesce(name, '') AS name, phone_cipher,
                       coalesce(class_name, '') AS class_name, coalesce(grade, '') AS grade,
                       coalesce(major, '') AS major,
                       ARRAY(SELECT tag FROM profile_tag WHERE account_id = p.account_id
                             AND kind = 'INTEREST' ORDER BY tag) AS interests,
                       ARRAY(SELECT tag FROM profile_tag WHERE account_id = p.account_id
                             AND kind = 'SKILL' ORDER BY tag) AS skills
                FROM profile p WHERE account_id = ?
                """, (rs, row) -> new Details(rs.getString("student_no"), rs.getString("name"),
                rs.getBytes("phone_cipher"), rs.getString("class_name"), rs.getString("grade"),
                rs.getString("major"), List.of((String[]) rs.getArray("interests").getArray()),
                List.of((String[]) rs.getArray("skills").getArray())), accountId).stream().findFirst();
    }

    public List<Profile.Window> findAvailability(UUID accountId) {
        return jdbc.query("""
                SELECT starts_at, ends_at, available FROM availability
                WHERE account_id = ? ORDER BY starts_at, ends_at, id
                """, (rs, row) -> new Profile.Window(rs.getTimestamp("starts_at").toInstant(),
                rs.getTimestamp("ends_at").toInstant(), rs.getBoolean("available")), accountId);
    }

    public record Details(String studentNo, String name, byte[] phoneCipher, String className, String grade,
                          String major, List<String> interests, List<String> skills) {
        @Override public String toString() { return "Details[redacted]"; }
    }
}
