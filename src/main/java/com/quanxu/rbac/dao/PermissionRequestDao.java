package com.quanxu.rbac.dao;

import com.quanxu.rbac.model.PendingRequestView;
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

    public List<PendingRequestView> findPending(Connection connection) throws SQLException {
        String sql = """
                SELECT r.id, u.username, p.code, p.name, r.reason, r.submitted_at
                FROM permission_request r
                JOIN users u ON u.id = r.applicant_id
                JOIN permission p ON p.id = r.permission_id
                WHERE r.status = 'PENDING'
                ORDER BY r.submitted_at, r.id
                """;
        try (var statement = connection.prepareStatement(sql);
             var rows = statement.executeQuery()) {
            List<PendingRequestView> items = new ArrayList<>();
            while (rows.next()) {
                items.add(new PendingRequestView(rows.getLong("id"), rows.getString("username"),
                        rows.getString("code"), rows.getString("name"), rows.getString("reason"),
                        rows.getObject("submitted_at", java.time.LocalDateTime.class)));
            }
            return List.copyOf(items);
        }
    }

    public int approve(Connection connection, long requestId, long reviewerId) throws SQLException {
        return decide(connection, requestId, reviewerId, "APPROVED");
    }

    public int reject(Connection connection, long requestId, long reviewerId) throws SQLException {
        return decide(connection, requestId, reviewerId, "REJECTED");
    }

    private int decide(Connection connection, long requestId, long reviewerId, String status)
            throws SQLException {
        String sql = """
                UPDATE permission_request
                SET status = ?, reviewer_id = ?, reviewed_at = UTC_TIMESTAMP(6)
                WHERE id = ? AND status = 'PENDING'
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setString(1, status);
            statement.setLong(2, reviewerId);
            statement.setLong(3, requestId);
            return statement.executeUpdate();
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
