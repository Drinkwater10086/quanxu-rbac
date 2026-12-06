package com.quanxu.rbac.service;

import com.quanxu.rbac.config.Database;
import com.quanxu.rbac.dao.AuditLogDao;
import com.quanxu.rbac.model.AuditLogFilter;
import com.quanxu.rbac.model.AuditLogView;
import java.io.IOException;
import java.sql.SQLException;
import java.util.List;

public final class AuditQueryService {
    public static final String PERMISSION_CODE = "AUDIT_VIEW";

    private final Database database;
    private final AuditLogDao dao;
    private final PermissionService permissions;

    public AuditQueryService(Database database, AuditLogDao dao, PermissionService permissions) {
        this.database = database;
        this.dao = dao;
        this.permissions = permissions;
    }

    public List<AuditLogView> search(Session session, AuditLogFilter filter)
            throws IOException, SQLException {
        try (var connection = database.openConnection()) {
            permissions.requirePermission(connection, session, PERMISSION_CODE);
            return dao.search(connection, filter);
        }
    }
}
