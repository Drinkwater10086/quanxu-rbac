package com.quanxu.rbac.dao;

import com.quanxu.rbac.model.Role;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public final class RoleDao {
    public List<Role> list(Connection connection) throws SQLException {
        List<Role> roles = new ArrayList<>();
        try (var statement = connection.prepareStatement(
                "SELECT id, code, name FROM role ORDER BY code");
             var result = statement.executeQuery()) {
            while (result.next()) {
                roles.add(new Role(result.getLong("id"), result.getString("code"),
                        result.getString("name")));
            }
        }
        return List.copyOf(roles);
    }

    public Optional<Role> find(Connection connection, long roleId) throws SQLException {
        try (var statement = connection.prepareStatement(
                "SELECT id, code, name FROM role WHERE id = ?")) {
            statement.setLong(1, roleId);
            try (var result = statement.executeQuery()) {
                return result.next()
                        ? Optional.of(new Role(result.getLong("id"), result.getString("code"),
                                result.getString("name")))
                        : Optional.empty();
            }
        }
    }

    public boolean existsByCode(Connection connection, String code) throws SQLException {
        try (var statement = connection.prepareStatement("SELECT 1 FROM role WHERE code = ?")) {
            statement.setString(1, code);
            try (var result = statement.executeQuery()) {
                return result.next();
            }
        }
    }

    public long insert(Connection connection, String code, String name) throws SQLException {
        try (var statement = connection.prepareStatement(
                "INSERT INTO role (code, name) VALUES (?, ?)",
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
        throw new SQLException("未能读取新增角色的主键。");
    }

    public void rename(Connection connection, long roleId, String name) throws SQLException {
        try (var statement = connection.prepareStatement("UPDATE role SET name = ? WHERE id = ?")) {
            statement.setString(1, name);
            statement.setLong(2, roleId);
            statement.executeUpdate();
        }
    }

    public boolean isReferenced(Connection connection, long roleId) throws SQLException {
        String sql = """
                SELECT EXISTS (SELECT 1 FROM user_role WHERE role_id = ?)
                    OR EXISTS (SELECT 1 FROM role_permission WHERE role_id = ?)
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, roleId);
            statement.setLong(2, roleId);
            try (var result = statement.executeQuery()) {
                return result.next() && result.getBoolean(1);
            }
        }
    }

    public void delete(Connection connection, long roleId) throws SQLException {
        try (var statement = connection.prepareStatement("DELETE FROM role WHERE id = ?")) {
            statement.setLong(1, roleId);
            statement.executeUpdate();
        }
    }

    /** 返回给定 ID 中确实存在的角色数量，用于在事务里校验批量关联目标。 */
    public int countExisting(Connection connection, Collection<Long> roleIds) throws SQLException {
        if (roleIds.isEmpty()) {
            return 0;
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(roleIds.size(), "?"));
        try (var statement = connection.prepareStatement(
                "SELECT COUNT(*) FROM role WHERE id IN (" + placeholders + ")")) {
            int index = 1;
            for (long roleId : roleIds) {
                statement.setLong(index++, roleId);
            }
            try (var result = statement.executeQuery()) {
                return result.next() ? result.getInt(1) : 0;
            }
        }
    }

    public Set<Long> permissionIds(Connection connection, long roleId) throws SQLException {
        Set<Long> ids = new LinkedHashSet<>();
        try (var statement = connection.prepareStatement(
                "SELECT permission_id FROM role_permission WHERE role_id = ? ORDER BY permission_id")) {
            statement.setLong(1, roleId);
            try (var result = statement.executeQuery()) {
                while (result.next()) {
                    ids.add(result.getLong(1));
                }
            }
        }
        return ids;
    }

    public void replacePermissions(Connection connection, long roleId, Collection<Long> permissionIds)
            throws SQLException {
        try (var delete = connection.prepareStatement(
                "DELETE FROM role_permission WHERE role_id = ?")) {
            delete.setLong(1, roleId);
            delete.executeUpdate();
        }
        if (permissionIds.isEmpty()) {
            return;
        }
        try (var insert = connection.prepareStatement(
                "INSERT INTO role_permission (role_id, permission_id) VALUES (?, ?)")) {
            for (long permissionId : new LinkedHashSet<>(permissionIds)) {
                insert.setLong(1, roleId);
                insert.setLong(2, permissionId);
                insert.addBatch();
            }
            insert.executeBatch();
        }
    }
}
