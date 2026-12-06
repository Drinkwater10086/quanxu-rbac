package com.quanxu.rbac.service;

import com.quanxu.rbac.config.Database;
import com.quanxu.rbac.dao.PersonalGrantDao;
import com.quanxu.rbac.model.PersonalGrantView;
import java.io.IOException;
import java.sql.SQLException;
import java.util.List;

public final class PersonalGrantService {
    public static final String ACTION_REVOKED = "GRANT_REVOKED";

    private final Database database;
    private final PersonalGrantDao grants;
    private final PermissionService permissions;
    private final AuditService audit;

    public PersonalGrantService(Database database, PersonalGrantDao grants, PermissionService permissions,
                                AuditService audit) {
        this.database = database;
        this.grants = grants;
        this.permissions = permissions;
        this.audit = audit;
    }

    /** 与审批共用 REQUEST_REVIEW 权限：能审批的人才能查看和撤销个人授权。 */
    public List<PersonalGrantView> grants(Session session) throws IOException, SQLException {
        try (var connection = database.openConnection()) {
            permissions.requirePermission(connection, session, PermissionReviewService.PERMISSION_CODE);
            return grants.findAll(connection);
        }
    }

    public void revoke(Session session, long grantId) throws IOException, SQLException {
        long actorId = session.userId();
        try (var connection = database.openConnection()) {
            boolean originalAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                permissions.requirePermission(connection, session, PermissionReviewService.PERMISSION_CODE);
                if (grants.revoke(connection, grantId) != 1) {
                    throw new IllegalArgumentException("授权不存在或已被撤销。");
                }
                audit.record(connection, actorId, ACTION_REVOKED, "PERSONAL_GRANT",
                        Long.toString(grantId), "SUCCESS");
                connection.commit();
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(originalAutoCommit);
            }
        }
    }
}
