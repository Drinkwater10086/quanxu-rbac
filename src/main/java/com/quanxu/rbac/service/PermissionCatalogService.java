package com.quanxu.rbac.service;

import com.quanxu.rbac.config.Database;
import com.quanxu.rbac.config.Transactions;
import com.quanxu.rbac.dao.PermissionDao;
import com.quanxu.rbac.model.PermissionGroup;
import com.quanxu.rbac.model.PermissionItem;
import java.io.IOException;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.List;

/**
 * 权限组与权限项的维护操作。
 *
 * <p>区分于 {@link RoleService}：那里只决定「角色拥有哪些权限」，这里维护权限目录本身。
 * 权限编码是业务校验使用的稳定标识，创建后不再修改，改名与调组不影响既有的
 * role_permission、menu、permission_request 引用。
 */
public final class PermissionCatalogService {
    public static final String PERMISSION = "PERMISSION_MANAGE";

    private final Database database;
    private final PermissionDao dao;
    private final PermissionService permissions;
    private final AuditService audit;

    public PermissionCatalogService(Database database, PermissionDao dao,
                                    PermissionService permissions, AuditService audit) {
        this.database = database;
        this.dao = dao;
        this.permissions = permissions;
        this.audit = audit;
    }

    public List<PermissionGroup> groups(Session session) throws IOException, SQLException {
        return Transactions.run(database, connection -> {
            permissions.requirePermission(connection, session, PERMISSION);
            return dao.groups(connection);
        });
    }

    /** groupId 为 null 时返回全部权限项。 */
    public List<PermissionItem> permissions(Session session, Long groupId)
            throws IOException, SQLException {
        return Transactions.run(database, connection -> {
            permissions.requirePermission(connection, session, PERMISSION);
            return groupId == null ? dao.permissions(connection)
                    : dao.permissionsInGroup(connection, groupId);
        });
    }

    public long createGroup(Session session, String code, String name)
            throws IOException, SQLException {
        String groupCode = requireCode(code, "权限组");
        String groupName = requireName(name, "权限组");
        try {
            return Transactions.run(database, connection -> {
                permissions.requirePermission(connection, session, PERMISSION);
                if (dao.groupExistsByCode(connection, groupCode, null)) {
                    throw new IllegalArgumentException("权限组编码已存在。");
                }
                long id = dao.insertGroup(connection, groupCode, groupName);
                audit.record(connection, session.userId(), "PERMISSION_GROUP_CREATE",
                        "PERMISSION_GROUP", Long.toString(id), "SUCCESS");
                return id;
            });
        } catch (SQLIntegrityConstraintViolationException exception) {
            throw new IllegalArgumentException("权限组编码已存在。");
        }
    }

    public void renameGroup(Session session, long groupId, String name)
            throws IOException, SQLException {
        String groupName = requireName(name, "权限组");
        Transactions.run(database, connection -> {
            permissions.requirePermission(connection, session, PERMISSION);
            if (dao.findGroup(connection, groupId).isEmpty()) {
                throw new IllegalArgumentException("目标权限组不存在。");
            }
            dao.renameGroup(connection, groupId, groupName);
            audit.record(connection, session.userId(), "PERMISSION_GROUP_RENAME",
                    "PERMISSION_GROUP", Long.toString(groupId), "SUCCESS");
            return null;
        });
    }

    public void deleteGroup(Session session, long groupId) throws IOException, SQLException {
        Transactions.run(database, connection -> {
            permissions.requirePermission(connection, session, PERMISSION);
            if (dao.findGroup(connection, groupId).isEmpty()) {
                throw new IllegalArgumentException("目标权限组不存在。");
            }
            int remaining = dao.countPermissionsInGroup(connection, groupId);
            if (remaining > 0) {
                throw new IllegalStateException("该权限组下仍有 " + remaining
                        + " 个权限项，不能删除。请先移动或删除这些权限项。");
            }
            dao.deleteGroup(connection, groupId);
            audit.record(connection, session.userId(), "PERMISSION_GROUP_DELETE",
                    "PERMISSION_GROUP", Long.toString(groupId), "SUCCESS");
            return null;
        });
    }

    public long createPermission(Session session, long groupId, String code, String name)
            throws IOException, SQLException {
        String permissionCode = requireCode(code, "权限");
        String permissionName = requireName(name, "权限");
        try {
            return Transactions.run(database, connection -> {
                permissions.requirePermission(connection, session, PERMISSION);
                if (dao.findGroup(connection, groupId).isEmpty()) {
                    throw new IllegalArgumentException("目标权限组不存在。");
                }
                if (dao.permissionExistsByCode(connection, permissionCode)) {
                    throw new IllegalArgumentException("权限编码已存在。");
                }
                long id = dao.insertPermission(connection, groupId, permissionCode, permissionName);
                audit.record(connection, session.userId(), "PERMISSION_CREATE", "PERMISSION",
                        Long.toString(id), "SUCCESS");
                return id;
            });
        } catch (SQLIntegrityConstraintViolationException exception) {
            throw new IllegalArgumentException("权限编码已存在。");
        }
    }

    /** 只改名称与所属组；编码保持稳定，已有角色授权、菜单和申请记录不受影响。 */
    public void updatePermission(Session session, long permissionId, long groupId, String name)
            throws IOException, SQLException {
        String permissionName = requireName(name, "权限");
        Transactions.run(database, connection -> {
            permissions.requirePermission(connection, session, PERMISSION);
            if (dao.findById(connection, permissionId).isEmpty()) {
                throw new IllegalArgumentException("目标权限项不存在。");
            }
            if (dao.findGroup(connection, groupId).isEmpty()) {
                throw new IllegalArgumentException("目标权限组不存在。");
            }
            dao.updatePermission(connection, permissionId, groupId, permissionName);
            audit.record(connection, session.userId(), "PERMISSION_UPDATE", "PERMISSION",
                    Long.toString(permissionId), "SUCCESS");
            return null;
        });
    }

    /**
     * 删除前先看引用：角色授权、菜单、历史申请任意一处存在就拒绝，
     * 避免级联清除已有的授权或历史记录。
     */
    public void deletePermission(Session session, long permissionId)
            throws IOException, SQLException {
        Transactions.run(database, connection -> {
            permissions.requirePermission(connection, session, PERMISSION);
            if (dao.findById(connection, permissionId).isEmpty()) {
                throw new IllegalArgumentException("目标权限项不存在。");
            }
            int roles = dao.countRoleReferences(connection, permissionId);
            int menus = dao.countMenuReferences(connection, permissionId);
            int requests = dao.countRequestReferences(connection, permissionId);
            if (roles + menus + requests > 0) {
                throw new IllegalStateException("该权限项仍被引用，不能删除：关联角色 " + roles
                        + " 个、菜单 " + menus + " 个、权限申请 " + requests
                        + " 条。请先解除这些关联，保留历史记录。");
            }
            dao.deletePermission(connection, permissionId);
            audit.record(connection, session.userId(), "PERMISSION_DELETE", "PERMISSION",
                    Long.toString(permissionId), "SUCCESS");
            return null;
        });
    }

    static String requireCode(String code, String label) {
        String normalized = code == null ? "" : code.strip().toUpperCase(java.util.Locale.ROOT);
        if (!normalized.matches("[A-Z][A-Z0-9_]{1,63}")) {
            throw new IllegalArgumentException(label
                    + "编码需以字母开头，只含大写字母、数字和下划线，长度 2-64。");
        }
        return normalized;
    }

    static String requireName(String name, String label) {
        String value = name == null ? "" : name.strip();
        if (value.isEmpty()) {
            throw new IllegalArgumentException(label + "名称不能为空。");
        }
        if (value.length() > 100) {
            throw new IllegalArgumentException(label + "名称不能超过 100 个字符。");
        }
        return value;
    }
}
