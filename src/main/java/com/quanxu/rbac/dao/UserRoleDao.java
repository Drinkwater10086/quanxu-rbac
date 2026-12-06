package com.quanxu.rbac.dao;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

public final class UserRoleDao {
    public Set<Long> roleIdsOf(Connection connection, long userId) throws SQLException {
        Set<Long> ids = new LinkedHashSet<>();
        try (var statement = connection.prepareStatement(
                "SELECT role_id FROM user_role WHERE user_id = ? ORDER BY role_id")) {
            statement.setLong(1, userId);
            try (var result = statement.executeQuery()) {
                while (result.next()) {
                    ids.add(result.getLong(1));
                }
            }
        }
        return ids;
    }

    public void replaceAll(Connection connection, long userId, Collection<Long> roleIds)
            throws SQLException {
        try (var delete = connection.prepareStatement("DELETE FROM user_role WHERE user_id = ?")) {
            delete.setLong(1, userId);
            delete.executeUpdate();
        }
        if (roleIds.isEmpty()) {
            return;
        }
        try (var insert = connection.prepareStatement(
                "INSERT INTO user_role (user_id, role_id) VALUES (?, ?)")) {
            for (long roleId : new LinkedHashSet<>(roleIds)) {
                insert.setLong(1, userId);
                insert.setLong(2, roleId);
                insert.addBatch();
            }
            insert.executeBatch();
        }
    }
}
