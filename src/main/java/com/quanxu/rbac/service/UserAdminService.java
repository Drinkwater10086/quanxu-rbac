package com.quanxu.rbac.service;

import com.quanxu.rbac.config.Database;
import com.quanxu.rbac.config.Transactions;
import com.quanxu.rbac.dao.UserAdminDao;
import com.quanxu.rbac.model.UserRow;
import java.io.IOException;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.List;

public final class UserAdminService {
    public static final String PERMISSION = "USER_MANAGE";

    private final Database database;
    private final UserAdminDao dao;
    private final PermissionService permissions;
    private final AuditService audit;

    public UserAdminService(Database database, UserAdminDao dao, PermissionService permissions,
                            AuditService audit) {
        this.database = database;
        this.dao = dao;
        this.permissions = permissions;
        this.audit = audit;
    }

    /** 列表只取展示字段，密码哈希不出现在任何返回类型里。 */
    public List<UserRow> search(Session session, String keyword) throws IOException, SQLException {
        String filter = keyword == null ? "" : keyword.strip();
        return Transactions.run(database, connection -> {
            permissions.requirePermission(connection, session, PERMISSION);
            return dao.search(connection, filter);
        });
    }

    public long createUser(Session session, String username, char[] password)
            throws IOException, SQLException {
        String name = requireUsername(username);
        requirePassword(password);
        try {
            return Transactions.run(database, connection -> {
                permissions.requirePermission(connection, session, PERMISSION);
                if (dao.findIdByUsername(connection, name).isPresent()) {
                    throw new IllegalArgumentException("用户名已存在。");
                }
                long id = dao.insert(connection, name, PasswordHasher.hash(password));
                audit.record(connection, session.userId(), "USER_CREATE", "USER",
                        Long.toString(id), "SUCCESS");
                return id;
            });
        } catch (SQLIntegrityConstraintViolationException exception) {
            // 并发下唯一索引先发现重名，界面仍给出同样的提示。
            throw new IllegalArgumentException("用户名已存在。");
        }
    }

    public void renameUser(Session session, long userId, String username)
            throws IOException, SQLException {
        String name = requireUsername(username);
        try {
            Transactions.run(database, connection -> {
                permissions.requirePermission(connection, session, PERMISSION);
                if (dao.findStatus(connection, userId).isEmpty()) {
                    throw new IllegalArgumentException("目标用户不存在。");
                }
                var existing = dao.findIdByUsername(connection, name);
                if (existing.isPresent() && existing.get() != userId) {
                    throw new IllegalArgumentException("用户名已存在。");
                }
                dao.rename(connection, userId, name);
                audit.record(connection, session.userId(), "USER_RENAME", "USER",
                        Long.toString(userId), "SUCCESS");
                return null;
            });
        } catch (SQLIntegrityConstraintViolationException exception) {
            throw new IllegalArgumentException("用户名已存在。");
        }
    }

    public void setStatus(Session session, long userId, boolean active)
            throws IOException, SQLException {
        if (!active && userId == session.userId()) {
            throw new IllegalArgumentException("不能停用自己的账号。");
        }
        Transactions.run(database, connection -> {
            permissions.requirePermission(connection, session, PERMISSION);
            if (dao.findStatus(connection, userId).isEmpty()) {
                throw new IllegalArgumentException("目标用户不存在。");
            }
            dao.updateStatus(connection, userId, active ? "ACTIVE" : "DISABLED");
            audit.record(connection, session.userId(), active ? "USER_ENABLE" : "USER_DISABLE",
                    "USER", Long.toString(userId), "SUCCESS");
            return null;
        });
    }

    static String requireUsername(String username) {
        String name = username == null ? "" : username.strip();
        if (name.isEmpty()) {
            throw new IllegalArgumentException("用户名不能为空。");
        }
        if (name.length() > 80) {
            throw new IllegalArgumentException("用户名不能超过 80 个字符。");
        }
        return name;
    }

    static void requirePassword(char[] password) {
        if (password == null || password.length < 8) {
            throw new IllegalArgumentException("密码至少 8 位。");
        }
    }
}
