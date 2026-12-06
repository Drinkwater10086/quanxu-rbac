package com.quanxu.rbac.dao;

import com.quanxu.rbac.model.UserRow;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class UserAdminDao {
    public List<UserRow> search(Connection connection, String keyword) throws SQLException {
        String sql = """
                SELECT u.id, u.username, u.status,
                       COALESCE(GROUP_CONCAT(r.name ORDER BY r.name SEPARATOR '、'), '') AS role_names
                FROM users u
                LEFT JOIN user_role ur ON ur.user_id = u.id
                LEFT JOIN role r ON r.id = ur.role_id
                WHERE ? = '' OR u.username LIKE CONCAT('%', ?, '%')
                GROUP BY u.id, u.username, u.status
                ORDER BY u.id
                """;
        List<UserRow> rows = new ArrayList<>();
        try (var statement = connection.prepareStatement(sql)) {
            statement.setString(1, keyword);
            statement.setString(2, keyword);
            try (var result = statement.executeQuery()) {
                while (result.next()) {
                    rows.add(new UserRow(result.getLong("id"), result.getString("username"),
                            result.getString("status"), result.getString("role_names")));
                }
            }
        }
        return List.copyOf(rows);
    }

    public Optional<String> findStatus(Connection connection, long userId) throws SQLException {
        try (var statement = connection.prepareStatement("SELECT status FROM users WHERE id = ?")) {
            statement.setLong(1, userId);
            try (var result = statement.executeQuery()) {
                return result.next() ? Optional.of(result.getString("status")) : Optional.empty();
            }
        }
    }

    public Optional<Long> findIdByUsername(Connection connection, String username) throws SQLException {
        try (var statement = connection.prepareStatement("SELECT id FROM users WHERE username = ?")) {
            statement.setString(1, username);
            try (var result = statement.executeQuery()) {
                return result.next() ? Optional.of(result.getLong("id")) : Optional.empty();
            }
        }
    }

    public long insert(Connection connection, String username, String passwordHash) throws SQLException {
        String sql = "INSERT INTO users (username, password_hash, status) VALUES (?, ?, 'ACTIVE')";
        try (var statement = connection.prepareStatement(sql,
                java.sql.Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, username);
            statement.setString(2, passwordHash);
            statement.executeUpdate();
            try (var keys = statement.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
            }
        }
        throw new SQLException("未能读取新增用户的主键。");
    }

    public void rename(Connection connection, long userId, String username) throws SQLException {
        try (var statement = connection.prepareStatement("UPDATE users SET username = ? WHERE id = ?")) {
            statement.setString(1, username);
            statement.setLong(2, userId);
            statement.executeUpdate();
        }
    }

    public void updateStatus(Connection connection, long userId, String status) throws SQLException {
        try (var statement = connection.prepareStatement("UPDATE users SET status = ? WHERE id = ?")) {
            statement.setString(1, status);
            statement.setLong(2, userId);
            statement.executeUpdate();
        }
    }
}
