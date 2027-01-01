package org.yanyuan.volunteer.governance.mapper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class DecisionRepository {
    private final NamedParameterJdbcTemplate jdbc;

    public DecisionRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public UUID save(UUID operator, UUID request, String action, String reason) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO decision(id, operator_id, request_id, action, reason, conclusion)
                VALUES (:id, :operator, :request, :action, :reason, :reason)
                """, Map.of("id", id, "operator", operator, "request", request, "action", action, "reason", reason));
        return id;
    }

    public Map<UUID, String> conclusions(List<UUID> ids) {
        Map<UUID, String> result = new HashMap<>();
        jdbc.query("SELECT request_id, conclusion FROM decision WHERE request_id IN (:ids)",
                Map.of("ids", ids), rs -> {
                    result.put(rs.getObject("request_id", UUID.class), rs.getString("conclusion"));
                });
        return result;
    }
}
