package com.quanxu.rbac.service;

import com.quanxu.rbac.config.Database;
import com.quanxu.rbac.config.Transactions;
import com.quanxu.rbac.dao.PermissionDao;
import com.quanxu.rbac.dao.RoleDao;
import com.quanxu.rbac.model.PermissionGroup;
import com.quanxu.rbac.model.PermissionItem;
import com.quanxu.rbac.model.Role;
import java.io.IOException;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.Collection;
import java.util.List;
import java.util.Set;

public final class RoleService {
    public static final String PERMISSION = "ROLE_MANAGE";

    public record PermissionCatalog(List<PermissionGroup> groups, List<PermissionItem> items) {}

    private final Database database;
    private final RoleDao roleDao;
    private final PermissionDao permissionDao;
    private final PermissionService permissions;
    private final AuditService audit;

    public RoleService(Database database, RoleDao roleDao, PermissionDao permissionDao,
                       PermissionService permissions, AuditService audit) {
        this.database = database;
        this.roleDao = roleDao;
        this.permissionDao = permissionDao;
        this.permissions = permissions;
        this.audit = audit;
    }

    public List<Role> list(Session session) throws IOException, SQLException {
        return Transactions.run(database, connection -> {
            permissions.requirePermission(connection, session, PERMISSION);
            return roleDao.list(connection);
        });
    }

    public PermissionCatalog catalog(Session session) throws IOException, SQLException {
        return Transactions.run(database, connection -> {
            permissions.requirePermission(connection, session, PERMISSION);
            return new PermissionCatalog(permissionDao.groups(connection),
                    permissionDao.permissions(connection));
        });
    }

    public Set<Long> permissionIdsOf(Session session, long roleId) throws IOException, SQLException {
        return Transactions.run(database, connection -> {
            permissions.requirePermission(connection, session, PERMISSION);
            return roleDao.permissionIds(connection, roleId);
        });
    }

    public long createRole(Session session, String code, String name) throws IOException, SQLException {
        String normalizedCode = requireCode(code);
        String roleName = requireName(name);
        try {
            return Transactions.run(database, connection -> {
                permissions.requirePermission(connection, session, PERMISSION);
                if (roleDao.existsByCode(connection, normalizedCode)) {
                    throw new IllegalArgumentException("角色编码已存在。");
                }
                long id = roleDao.insert(connection, normalizedCode, roleName);
                audit.record(connection, session.userId(), "ROLE_CREATE", "ROLE",
                        Long.toString(id), "SUCCESS");
                return id;
            });
        } catch (SQLIntegrityConstraintViolationException exception) {
            throw new IllegalArgumentException("角色编码已存在。");
        }
    }

    public void renameRole(Session session, long roleId, String name) throws IOException, SQLException {
        String roleName = requireName(name);
        Transactions.run(database, connection -> {
            permissions.requirePermission(connection, session, PERMISSION);
            if (roleDao.find(connection, roleId).isEmpty()) {
                throw new IllegalArgumentException("目标角色不存在。");
            }
            roleDao.rename(connection, roleId, roleName);
            audit.record(connection, session.userId(), "ROLE_RENAME", "ROLE",
                    Long.toString(roleId), "SUCCESS");
            return null;
        });
    }

    public void deleteRole(Session session, long roleId) throws IOException, SQLException {
        Transactions.run(database, connection -> {
            permissions.requirePermission(connection, session, PERMISSION);
            if (roleDao.find(connection, roleId).isEmpty()) {
                throw new IllegalArgumentException("目标角色不存在。");
            }
            if (roleDao.isReferenced(connection, roleId)) {
                throw new IllegalStateException("该角色已被用户或权限引用，不能删除。请先解除关联。");
            }
            roleDao.delete(connection, roleId);
            audit.record(connection, session.userId(), "ROLE_DELETE", "ROLE",
                    Long.toString(roleId), "SUCCESS");
            return null;
        });
    }

    /** 全量替换角色权限：先校验所有权限项都存在，再删除后重建，任一步失败整笔回滚。 */
    public void replacePermissions(Session session, long roleId, Collection<Long> permissionIds)
            throws IOException, SQLException {
        Set<Long> requested = Set.copyOf(permissionIds);
        Transactions.run(database, connection -> {
            permissions.requirePermission(connection, session, PERMISSION);
            if (roleDao.find(connection, roleId).isEmpty()) {
                throw new IllegalArgumentException("目标角色不存在。");
            }
            if (permissionDao.countExisting(connection, requested) != requested.size()) {
                throw new IllegalArgumentException("包含不存在的权限项。");
            }
            roleDao.replacePermissions(connection, roleId, requested);
            audit.record(connection, session.userId(), "ROLE_PERMISSION_SET", "ROLE",
                    Long.toString(roleId), "SUCCESS");
            return null;
        });
    }

    static String requireCode(String code) {
        String normalized = code == null ? "" : code.strip().toUpperCase(java.util.Locale.ROOT);
        if (!normalized.matches("[A-Z][A-Z0-9_]{1,63}")) {
            throw new IllegalArgumentException("角色编码需以字母开头，只含大写字母、数字和下划线，长度 2-64。");
        }
        return normalized;
    }

    static String requireName(String name) {
        String value = name == null ? "" : name.strip();
        if (value.isEmpty()) {
            throw new IllegalArgumentException("角色名称不能为空。");
        }
        if (value.length() > 100) {
            throw new IllegalArgumentException("角色名称不能超过 100 个字符。");
        }
        return value;
    }
}
