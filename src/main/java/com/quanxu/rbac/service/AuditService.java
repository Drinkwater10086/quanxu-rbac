package com.quanxu.rbac.service;

import java.sql.Connection;
import java.sql.SQLException;

public final class AuditService {
    public void record(Connection connection, Long actorId, String action, String targetType,
                       String targetId, String result) throws SQLException {
        String sql = """
                INSERT INTO audit_log (actor_id, action, target_type, target_id, result, occurred_at)
                VALUES (?, ?, ?, ?, ?, UTC_TIMESTAMP(6))
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setObject(1, actorId, java.sql.Types.BIGINT);
            statement.setString(2, action);
            statement.setString(3, targetType);
            statement.setString(4, targetId);
            statement.setString(5, result);
            statement.executeUpdate();
        }
    }
}
