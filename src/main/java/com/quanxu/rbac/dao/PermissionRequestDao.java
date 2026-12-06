package com.quanxu.rbac.dao;

import com.quanxu.rbac.model.PendingRequestView;
import com.quanxu.rbac.model.PermissionRequestView;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class PermissionRequestDao {
    public record PendingTarget(long applicantId, long permissionId) {}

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

    /** 锁定待审批申请行，返回申请人及权限项，用于在审批事务内做重复授权检查。 */
    public Optional<PendingTarget> lockPendingTarget(Connection connection, long requestId)
            throws SQLException {
        String sql = """
                SELECT applicant_id, permission_id
                FROM permission_request
                WHERE id = ? AND status = 'PENDING'
                FOR UPDATE
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, requestId);
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return Optional.empty();
                }
                return Optional.of(new PendingTarget(rows.getLong("applicant_id"),
                        rows.getLong("permission_id")));
            }
        }
    }

    public boolean hasPending(Connection connection, long applicantId, long permissionId)
            throws SQLException {
        String sql = """
                SELECT 1 FROM permission_request
                WHERE applicant_id = ? AND permission_id = ? AND status = 'PENDING'
                LIMIT 1
                FOR UPDATE
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, applicantId);
            statement.setLong(2, permissionId);
            try (var rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    /** 锁定账号行，把同一账号的提交与审批串行化。 */
    public void lockApplicant(Connection connection, long applicantId) throws SQLException {
        try (var statement = connection.prepareStatement("SELECT id FROM users WHERE id = ? FOR UPDATE")) {
            statement.setLong(1, applicantId);
            try (var rows = statement.executeQuery()) {
                rows.next();
            }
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
