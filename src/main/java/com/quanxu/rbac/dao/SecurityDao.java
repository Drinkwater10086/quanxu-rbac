package com.quanxu.rbac.dao;

import com.quanxu.rbac.model.MenuItem;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public final class SecurityDao {
    public record Account(long id, String username, String passwordHash, boolean active) {}

    public Optional<Account> findAccount(Connection connection, String username) throws SQLException {
        try (var statement = connection.prepareStatement(
                "SELECT id, username, password_hash, status FROM users WHERE username = ?")) {
            statement.setString(1, username);
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return Optional.empty();
                }
                return Optional.of(new Account(rows.getLong("id"), rows.getString("username"),
                        rows.getString("password_hash"), "ACTIVE".equals(rows.getString("status"))));
            }
        }
    }

    public Set<String> effectivePermissions(Connection connection, long userId) throws SQLException {
        String sql = """
                SELECT p.code
                FROM users u
                JOIN user_role ur ON ur.user_id = u.id
                JOIN role_permission rp ON rp.role_id = ur.role_id
                JOIN permission p ON p.id = rp.permission_id
                WHERE u.id = ? AND u.status = 'ACTIVE'
                UNION
                SELECT p.code
                FROM users u
                JOIN permission_request r ON r.applicant_id = u.id
                JOIN personal_grant g ON g.request_id = r.id
                JOIN permission p ON p.id = r.permission_id
                WHERE u.id = ? AND u.status = 'ACTIVE' AND r.status = 'APPROVED'
                  AND g.revoked_at IS NULL AND g.granted_at <= UTC_TIMESTAMP(6)
                  AND (g.expires_at IS NULL OR g.expires_at > UTC_TIMESTAMP(6))
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setLong(2, userId);
            try (var rows = statement.executeQuery()) {
                Set<String> codes = new HashSet<>();
                while (rows.next()) {
                    codes.add(rows.getString("code"));
                }
                return Set.copyOf(codes);
            }
        }
    }

    public List<MenuItem> menus(Connection connection) throws SQLException {
        String sql = """
                SELECT m.id, m.parent_id, m.label, m.route, p.code
                FROM menu m LEFT JOIN permission p ON p.id = m.permission_id
                ORDER BY m.sort_order, m.id
                """;
        try (var statement = connection.prepareStatement(sql); var rows = statement.executeQuery()) {
            List<MenuItem> items = new ArrayList<>();
            while (rows.next()) {
                items.add(new MenuItem(rows.getLong("id"), rows.getObject("parent_id", Long.class),
                        rows.getString("label"), rows.getString("route"), rows.getString("code")));
            }
            return List.copyOf(items);
        }
    }
}
