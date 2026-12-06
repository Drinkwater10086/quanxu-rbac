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

    public List<PermissionItem> permissionsInGroup(Connection connection, long groupId)
            throws SQLException {
        List<PermissionItem> items = new ArrayList<>();
        try (var statement = connection.prepareStatement(
                "SELECT id, group_id, code, name FROM permission WHERE group_id = ? ORDER BY code")) {
            statement.setLong(1, groupId);
            try (var result = statement.executeQuery()) {
                while (result.next()) {
                    items.add(new PermissionItem(result.getLong("id"), result.getLong("group_id"),
                            result.getString("code"), result.getString("name")));
                }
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

    // ---------- 权限组维护 ----------

    public Optional<PermissionGroup> findGroup(Connection connection, long groupId)
            throws SQLException {
        try (var statement = connection.prepareStatement(
                "SELECT id, code, name FROM permission_group WHERE id = ?")) {
            statement.setLong(1, groupId);
            try (var result = statement.executeQuery()) {
                return result.next()
                        ? Optional.of(new PermissionGroup(result.getLong("id"),
                                result.getString("code"), result.getString("name")))
                        : Optional.empty();
            }
        }
    }

    public boolean groupExistsByCode(Connection connection, String code, Long excludeId)
            throws SQLException {
        String sql = "SELECT 1 FROM permission_group WHERE code = ?"
                + (excludeId == null ? "" : " AND id <> ?");
        try (var statement = connection.prepareStatement(sql)) {
            statement.setString(1, code);
            if (excludeId != null) {
                statement.setLong(2, excludeId);
            }
            try (var result = statement.executeQuery()) {
                return result.next();
            }
        }
    }

    public long insertGroup(Connection connection, String code, String name) throws SQLException {
        try (var statement = connection.prepareStatement(
                "INSERT INTO permission_group (code, name) VALUES (?, ?)",
                java.sql.Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, code);
            statement.setString(2, name);
            statement.executeUpdate();
            try (var keys = statement.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
            }
        }
        throw new SQLException("未能读取新增权限组的主键。");
    }

    public void renameGroup(Connection connection, long groupId, String name) throws SQLException {
        try (var statement = connection.prepareStatement(
                "UPDATE permission_group SET name = ? WHERE id = ?")) {
            statement.setString(1, name);
            statement.setLong(2, groupId);
            statement.executeUpdate();
        }
    }

    public int countPermissionsInGroup(Connection connection, long groupId) throws SQLException {
        try (var statement = connection.prepareStatement(
                "SELECT COUNT(*) FROM permission WHERE group_id = ?")) {
            statement.setLong(1, groupId);
            try (var result = statement.executeQuery()) {
                return result.next() ? result.getInt(1) : 0;
            }
        }
    }

    public void deleteGroup(Connection connection, long groupId) throws SQLException {
        try (var statement = connection.prepareStatement(
                "DELETE FROM permission_group WHERE id = ?")) {
            statement.setLong(1, groupId);
            statement.executeUpdate();
        }
    }

    // ---------- 权限项维护 ----------

    public boolean permissionExistsByCode(Connection connection, String code) throws SQLException {
        try (var statement = connection.prepareStatement(
                "SELECT 1 FROM permission WHERE code = ?")) {
            statement.setString(1, code);
            try (var result = statement.executeQuery()) {
                return result.next();
            }
        }
    }

    public long insertPermission(Connection connection, long groupId, String code, String name)
            throws SQLException {
        try (var statement = connection.prepareStatement(
                "INSERT INTO permission (group_id, code, name) VALUES (?, ?, ?)",
                java.sql.Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, groupId);
            statement.setString(2, code);
            statement.setString(3, name);
            statement.executeUpdate();
            try (var keys = statement.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
            }
        }
        throw new SQLException("未能读取新增权限项的主键。");
    }

    /** 权限项的编码是业务校验用的稳定标识，这里只改名称和分组。 */
    public void updatePermission(Connection connection, long permissionId, long groupId, String name)
            throws SQLException {
        try (var statement = connection.prepareStatement(
                "UPDATE permission SET group_id = ?, name = ? WHERE id = ?")) {
            statement.setLong(1, groupId);
            statement.setString(2, name);
            statement.setLong(3, permissionId);
            statement.executeUpdate();
        }
    }

    public int countRoleReferences(Connection connection, long permissionId) throws SQLException {
        return countBy(connection,
                "SELECT COUNT(*) FROM role_permission WHERE permission_id = ?", permissionId);
    }

    public int countMenuReferences(Connection connection, long permissionId) throws SQLException {
        return countBy(connection,
                "SELECT COUNT(*) FROM menu WHERE permission_id = ?", permissionId);
    }

    /** 申请记录属于历史数据，删除权限项前必须确认不会牵连它们。 */
    public int countRequestReferences(Connection connection, long permissionId) throws SQLException {
        return countBy(connection,
                "SELECT COUNT(*) FROM permission_request WHERE permission_id = ?", permissionId);
    }

    public void deletePermission(Connection connection, long permissionId) throws SQLException {
        try (var statement = connection.prepareStatement("DELETE FROM permission WHERE id = ?")) {
            statement.setLong(1, permissionId);
            statement.executeUpdate();
        }
    }

    private int countBy(Connection connection, String sql, long id) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (var result = statement.executeQuery()) {
                return result.next() ? result.getInt(1) : 0;
            }
        }
    }
}
