package com.quanxu.rbac.dao;

import com.quanxu.rbac.model.PermissionGroup;
import com.quanxu.rbac.model.PermissionItem;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class PermissionDao {
    /**
     * 列出当前用户可以申请的权限项：排除角色已授予的权限，以及有效个人授权已覆盖的权限。
     * 「能否申请自己已拥有的权限」属于待统一的小组规则，这里按最小可用假设先过滤。
     */
    public List<PermissionItem> requestable(Connection connection, long userId) throws SQLException {
        String sql = """
                SELECT p.id, p.group_id, p.code, p.name
                FROM permission p
                WHERE NOT EXISTS (
                        SELECT 1
                        FROM user_role ur
                        JOIN role_permission rp ON rp.role_id = ur.role_id
                        WHERE ur.user_id = ? AND rp.permission_id = p.id)
                  AND NOT EXISTS (
                        SELECT 1
                        FROM permission_request r
                        JOIN personal_grant grant_row ON grant_row.request_id = r.id
                        WHERE r.applicant_id = ? AND r.permission_id = p.id
                          AND r.status = 'APPROVED'
                          AND grant_row.revoked_at IS NULL
                          AND (grant_row.expires_at IS NULL OR grant_row.expires_at > UTC_TIMESTAMP(6)))
                ORDER BY p.group_id, p.code
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setLong(2, userId);
            try (var rows = statement.executeQuery()) {
                List<PermissionItem> items = new ArrayList<>();
                while (rows.next()) {
                    items.add(new PermissionItem(rows.getLong("id"), rows.getLong("group_id"),
                            rows.getString("code"), rows.getString("name")));
                }
                return List.copyOf(items);
            }
        }
    }

    public Optional<PermissionItem> findById(Connection connection, long permissionId) throws SQLException {
        String sql = "SELECT id, group_id, code, name FROM permission WHERE id = ?";
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, permissionId);
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return Optional.empty();
                }
                return Optional.of(new PermissionItem(rows.getLong("id"), rows.getLong("group_id"),
                        rows.getString("code"), rows.getString("name")));
            }
        }
    }

    public List<PermissionGroup> groups(Connection connection) throws SQLException {
        List<PermissionGroup> groups = new ArrayList<>();
        try (var statement = connection.prepareStatement(
                "SELECT id, code, name FROM permission_group ORDER BY code");
             var result = statement.executeQuery()) {
            while (result.next()) {
                groups.add(new PermissionGroup(result.getLong("id"), result.getString("code"),
                        result.getString("name")));
            }
        }
        return List.copyOf(groups);
    }

    public List<PermissionItem> permissions(Connection connection) throws SQLException {
        List<PermissionItem> items = new ArrayList<>();
        try (var statement = connection.prepareStatement(
                "SELECT id, group_id, code, name FROM permission ORDER BY group_id, code");
             var result = statement.executeQuery()) {
            while (result.next()) {
                items.add(new PermissionItem(result.getLong("id"), result.getLong("group_id"),
                        result.getString("code"), result.getString("name")));
            }
        }
        return List.copyOf(items);
    }

    /** 返回给定 ID 中确实存在的数量，用于在事务里校验外键目标。 */
    public int countExisting(Connection connection, java.util.Collection<Long> ids) throws SQLException {
        if (ids.isEmpty()) {
            return 0;
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        try (var statement = connection.prepareStatement(
                "SELECT COUNT(*) FROM permission WHERE id IN (" + placeholders + ")")) {
            int index = 1;
            for (long id : ids) {
                statement.setLong(index++, id);
            }
            try (var result = statement.executeQuery()) {
                return result.next() ? result.getInt(1) : 0;
            }
        }
    }
}
