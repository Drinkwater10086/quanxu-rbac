package com.quanxu.rbac.dao;

import com.quanxu.rbac.model.PermissionRequestView;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

public final class PermissionRequestDao {
    public long insertPending(Connection connection, long applicantId, long permissionId, String reason)
            throws SQLException {
        String sql = """
                INSERT INTO permission_request (applicant_id, permission_id, status, reason, submitted_at)
                VALUES (?, ?, 'PENDING', ?, UTC_TIMESTAMP(6))
                """;
        try (var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, applicantId);
            statement.setLong(2, permissionId);
            statement.setString(3, reason);
            statement.executeUpdate();
            try (var keys = statement.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("创建权限申请后未能取得主键。");
                }
                return keys.getLong(1);
            }
        }
    }

    public List<PermissionRequestView> findByApplicant(Connection connection, long applicantId)
            throws SQLException {
        String sql = """
                SELECT r.id, p.code, p.name, r.reason, r.status, r.submitted_at, r.reviewed_at
                FROM permission_request r
                JOIN permission p ON p.id = r.permission_id
                WHERE r.applicant_id = ?
                ORDER BY r.submitted_at DESC, r.id DESC
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, applicantId);
            try (var rows = statement.executeQuery()) {
                List<PermissionRequestView> items = new ArrayList<>();
                while (rows.next()) {
                    items.add(new PermissionRequestView(rows.getLong("id"), rows.getString("code"),
                            rows.getString("name"), rows.getString("reason"), rows.getString("status"),
                            rows.getObject("submitted_at", java.time.LocalDateTime.class),
                            rows.getObject("reviewed_at", java.time.LocalDateTime.class)));
                }
                return List.copyOf(items);
            }
        }
    }
}
