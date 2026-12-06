package com.quanxu.rbac.service;

import com.quanxu.rbac.config.Database;
import com.quanxu.rbac.dao.SecurityDao;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Set;

public final class PermissionService {
    private final Database database;
    private final SecurityDao dao;

    public PermissionService(Database database, SecurityDao dao) {
        this.database = database;
        this.dao = dao;
    }

    public Set<String> effectivePermissions(Session session) throws IOException, SQLException {
        try (var connection = database.openConnection()) {
            return effectivePermissions(connection, session);
        }
    }

    public Set<String> effectivePermissions(Connection connection, Session session) throws SQLException {
        return dao.effectivePermissions(connection, session.userId());
    }

    public void requirePermission(Connection connection, Session session, String permissionCode)
            throws SQLException {
        if (!effectivePermissions(connection, session).contains(permissionCode)) {
            throw new SecurityException("当前账号没有此操作的权限。");
        }
    }
}
