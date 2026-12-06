package com.quanxu.rbac.dao;

import com.quanxu.rbac.model.AuditLogFilter;
import com.quanxu.rbac.model.AuditLogView;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

public final class AuditLogDao {
    private static final int MAX_ROWS = 500;

    public List<AuditLogView> search(Connection connection, AuditLogFilter filter) throws SQLException {
        var sql = new StringBuilder("""
                SELECT l.id, u.username AS actor_name, l.action, l.target_type, l.target_id,
                       l.result, l.occurred_at
                FROM audit_log l
                LEFT JOIN users u ON u.id = l.actor_id
                WHERE 1 = 1
                """);
        List<Object> parameters = new ArrayList<>();
        if (filter.actorName() != null && !filter.actorName().isBlank()) {
            sql.append(" AND u.username = ?");
            parameters.add(filter.actorName().strip());
        }
        if (filter.action() != null && !filter.action().isBlank()) {
            sql.append(" AND l.action = ?");
            parameters.add(filter.action().strip());
        }
        if (filter.result() != null && !filter.result().isBlank()) {
            sql.append(" AND l.result = ?");
            parameters.add(filter.result().strip());
        }
        if (filter.fromUtc() != null) {
            sql.append(" AND l.occurred_at >= ?");
            parameters.add(filter.fromUtc());
        }
        if (filter.toUtc() != null) {
            sql.append(" AND l.occurred_at < ?");
            parameters.add(filter.toUtc());
        }
        sql.append(" ORDER BY l.occurred_at DESC, l.id DESC LIMIT ").append(MAX_ROWS);

        try (PreparedStatement statement = connection.prepareStatement(sql.toString())) {
            for (int index = 0; index < parameters.size(); index++) {
                Object value = parameters.get(index);
                if (value instanceof java.time.LocalDateTime time) {
                    statement.setTimestamp(index + 1, Timestamp.valueOf(time));
                } else {
                    statement.setString(index + 1, value.toString());
                }
            }
            try (var rows = statement.executeQuery()) {
                List<AuditLogView> items = new ArrayList<>();
                while (rows.next()) {
                    items.add(new AuditLogView(rows.getLong("id"), rows.getString("actor_name"),
                            rows.getString("action"), rows.getString("target_type"),
                            rows.getString("target_id"), rows.getString("result"),
                            rows.getObject("occurred_at", java.time.LocalDateTime.class)));
                }
                return List.copyOf(items);
            }
        }
    }
}
