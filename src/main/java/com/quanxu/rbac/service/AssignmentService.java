package com.quanxu.rbac.service;

import com.quanxu.rbac.config.Database;
import com.quanxu.rbac.config.Transactions;
import com.quanxu.rbac.dao.RoleDao;
import com.quanxu.rbac.dao.UserAdminDao;
import com.quanxu.rbac.dao.UserRoleDao;
import com.quanxu.rbac.model.Role;
import java.io.IOException;
import java.sql.SQLException;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class AssignmentService {
    public static final String PERMISSION = "ROLE_ASSIGN";

    private final Database database;
    private final UserRoleDao userRoleDao;
    private final UserAdminDao userDao;
    private final RoleDao roleDao;
    private final PermissionService permissions;
    private final AuditService audit;

    public AssignmentService(Database database, UserRoleDao userRoleDao, UserAdminDao userDao,
                             RoleDao roleDao, PermissionService permissions, AuditService audit) {
        this.database = database;
        this.userRoleDao = userRoleDao;
        this.userDao = userDao;
        this.roleDao = roleDao;
        this.permissions = permissions;
        this.audit = audit;
    }

    public List<Role> assignableRoles(Session session) throws IOException, SQLException {
        return Transactions.run(database, connection -> {
            permissions.requirePermission(connection, session, PERMISSION);
            return roleDao.list(connection);
        });
    }

    /** 分配面板需要选目标账号，因此这里按 ROLE_ASSIGN 授权，而不是 USER_MANAGE。 */
    public List<com.quanxu.rbac.model.UserRow> assignableUsers(Session session, String keyword)
            throws IOException, SQLException {
        String filter = keyword == null ? "" : keyword.strip();
        return Transactions.run(database, connection -> {
            permissions.requirePermission(connection, session, PERMISSION);
            return userDao.search(connection, filter);
        });
    }

    public Set<Long> roleIdsOf(Session session, long userId) throws IOException, SQLException {
        return Transactions.run(database, connection -> {
            permissions.requirePermission(connection, session, PERMISSION);
            return userRoleDao.roleIdsOf(connection, userId);
        });
    }

    /**
     * 全量替换用户的角色集合。重复 ID 先去重（组合主键兜底），
     * 任一角色不存在则整笔回滚，不会留下半套关联。
     */
    public void replaceUserRoles(Session session, long userId, Collection<Long> roleIds)
            throws IOException, SQLException {
        Set<Long> requested = new LinkedHashSet<>(roleIds);
        Transactions.run(database, connection -> {
            permissions.requirePermission(connection, session, PERMISSION);
            if (userDao.findStatus(connection, userId).isEmpty()) {
                throw new IllegalArgumentException("目标用户不存在。");
            }
            if (roleDao.countExisting(connection, requested) != requested.size()) {
                throw new IllegalArgumentException("包含不存在的角色。");
            }
            userRoleDao.replaceAll(connection, userId, requested);
            audit.record(connection, session.userId(), "USER_ROLE_SET", "USER",
                    Long.toString(userId), "SUCCESS");
            return null;
        });
    }
}
