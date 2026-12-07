package com.quanxu.rbac;

import com.quanxu.rbac.config.Database;
import com.quanxu.rbac.dao.PermissionDao;
import com.quanxu.rbac.dao.RoleDao;
import com.quanxu.rbac.dao.SecurityDao;
import com.quanxu.rbac.dao.UserAdminDao;
import com.quanxu.rbac.dao.UserRoleDao;
import com.quanxu.rbac.service.AssignmentService;
import com.quanxu.rbac.service.AuditService;
import com.quanxu.rbac.service.AuthService;
import com.quanxu.rbac.service.MenuService;
import com.quanxu.rbac.service.PermissionCatalogService;
import com.quanxu.rbac.service.PermissionService;
import com.quanxu.rbac.service.RoleService;
import com.quanxu.rbac.service.Session;
import com.quanxu.rbac.service.UserAdminService;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Set;
import org.junit.jupiter.api.Assertions;

/** 把真实数据库与真实 Service 装配起来，供各测试类复用。 */
public final class Fixture {
    /** 仅供 seed.sql 里四个演示账号使用的口令；新建账号仍要求至少 8 位。 */
    public static final String DEMO_PASSWORD = "123456";

    public final Database database;
    public final UserAdminDao userDao = new UserAdminDao();
    public final RoleDao roleDao = new RoleDao();
    public final PermissionDao permissionDao = new PermissionDao();
    public final UserRoleDao userRoleDao = new UserRoleDao();
    public final PermissionService permissions;
    public final AuthService auth;
    public final MenuService menus;
    public final UserAdminService users;
    public final RoleService roles;
    public final AssignmentService assignments;
    public final PermissionCatalogService catalog;

    public Fixture() {
        database = TestDatabase.open();
        var securityDao = new SecurityDao();
        var audit = new AuditService();
        permissions = new PermissionService(database, securityDao);
        auth = new AuthService(database, securityDao, audit);
        menus = new MenuService(database, securityDao, permissions, audit);
        users = new UserAdminService(database, userDao, permissions, audit);
        roles = new RoleService(database, roleDao, permissionDao, permissions, audit);
        assignments = new AssignmentService(database, userRoleDao, userDao, roleDao, permissions,
                audit);
        catalog = new PermissionCatalogService(database, permissionDao, permissions, audit);
    }

    public void reset() throws Exception {
        TestDatabase.reset(database);
    }

    public Session login(String username, String password) throws Exception {
        var session = auth.login(username, password.toCharArray());
        Assertions.assertTrue(session.isPresent(), "演示账号应能登录：" + username);
        return session.get();
    }

    public Session admin() throws Exception {
        return login("admin", DEMO_PASSWORD);
    }

    public Session alice() throws Exception {
        return login("alice", DEMO_PASSWORD);
    }

    public long userId(String username) throws SQLException, java.io.IOException {
        try (Connection connection = database.openConnection()) {
            return userDao.findIdByUsername(connection, username)
                    .orElseThrow(() -> new IllegalStateException("找不到账号 " + username));
        }
    }

    public Set<String> permissionsOf(Session session) throws Exception {
        return permissions.effectivePermissions(session);
    }

    public int count(String sql) throws SQLException, java.io.IOException {
        return TestDatabase.count(database, sql);
    }

    /** 直接执行几条 SQL，用于造个人授权、过期等前置状态。 */
    public void exec(String... statements) throws SQLException, java.io.IOException {
        try (Connection connection = database.openConnection();
             var statement = connection.createStatement()) {
            for (String sql : statements) {
                statement.execute(sql);
            }
        }
    }
}
