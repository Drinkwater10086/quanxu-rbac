package com.quanxu.rbac.dao;

import com.quanxu.rbac.model.PermissionGroup;
import com.quanxu.rbac.model.PermissionItem;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public final class PermissionDao {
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
