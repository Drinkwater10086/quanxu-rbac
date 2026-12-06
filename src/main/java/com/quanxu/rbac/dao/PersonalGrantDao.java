package com.quanxu.rbac.dao;

import com.quanxu.rbac.model.PersonalGrantView;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public final class PersonalGrantDao {
    /**
     * 为已通过的申请生成个人授权。request_id 唯一，重复写入会触发唯一约束。
     */
    public void insertForRequest(Connection connection, long requestId, LocalDateTime expiresAtUtc)
            throws SQLException {
        String sql = """
                INSERT INTO personal_grant (request_id, granted_at, expires_at)
                VALUES (?, UTC_TIMESTAMP(6), ?)
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, requestId);
            if (expiresAtUtc == null) {
                statement.setNull(2, Types.TIMESTAMP);
            } else {
                statement.setObject(2, expiresAtUtc);
            }
            statement.executeUpdate();
        }
    }

    public List<PersonalGrantView> findAll(Connection connection) throws SQLException {
        String sql = """
                SELECT g.id, g.request_id, u.username, p.code, p.name,
                       g.granted_at, g.expires_at, g.revoked_at
                FROM personal_grant g
                JOIN permission_request r ON r.id = g.request_id
                JOIN users u ON u.id = r.applicant_id
                JOIN permission p ON p.id = r.permission_id
                ORDER BY g.granted_at DESC, g.id DESC
                """;
        try (var statement = connection.prepareStatement(sql);
             var rows = statement.executeQuery()) {
            List<PersonalGrantView> items = new ArrayList<>();
            while (rows.next()) {
                items.add(new PersonalGrantView(rows.getLong("id"), rows.getLong("request_id"),
                        rows.getString("username"), rows.getString("code"), rows.getString("name"),
                        rows.getObject("granted_at", LocalDateTime.class),
                        rows.getObject("expires_at", LocalDateTime.class),
                        rows.getObject("revoked_at", LocalDateTime.class)));
            }
            return List.copyOf(items);
        }
    }

    /** 撤销仍有效的授权，返回受影响行数；已撤销的授权不会被再次更新。 */
    public int revoke(Connection connection, long grantId) throws SQLException {
        String sql = """
                UPDATE personal_grant
                SET revoked_at = UTC_TIMESTAMP(6)
                WHERE id = ? AND revoked_at IS NULL
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, grantId);
            return statement.executeUpdate();
        }
    }

    /**
     * 判断同一账号和权限是否已有有效个人授权。
     * 使用锁定读，避免在可重复读隔离级别下读到事务开始时的旧快照。
     */
    public boolean hasEffectiveGrant(Connection connection, long applicantId, long permissionId)
            throws SQLException {
        String sql = """
                SELECT 1
                FROM permission_request r
                JOIN personal_grant g ON g.request_id = r.id
                WHERE r.applicant_id = ? AND r.permission_id = ?
                  AND r.status = 'APPROVED'
                  AND g.revoked_at IS NULL
                  AND (g.expires_at IS NULL OR g.expires_at > UTC_TIMESTAMP(6))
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
}
