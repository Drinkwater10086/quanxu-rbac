package com.quanxu.rbac;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.quanxu.rbac.service.MenuService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("权限目录模块增量迁移")
class PermissionCatalogMigrationTest {
    private static final Path MIGRATION =
            Path.of("sql", "migrations", "002_permission_catalog.sql");
    private static Fixture fixture;

    @BeforeAll
    static void init() {
        fixture = new Fixture();
    }

    @BeforeEach
    void reset() throws Exception {
        fixture.reset();
    }

    /** 模拟尚未执行 002 的已有库：把该模块新增的行删掉。 */
    private void removeModuleSeedRows() throws Exception {
        fixture.exec(
                "DELETE FROM menu WHERE route = 'admin.permissions'",
                "DELETE FROM role_permission WHERE permission_id IN"
                        + " (SELECT id FROM permission WHERE code = 'PERMISSION_MANAGE')",
                "DELETE FROM permission WHERE code = 'PERMISSION_MANAGE'");
        assertEquals(0, fixture.count(
                "SELECT COUNT(*) FROM permission WHERE code = 'PERMISSION_MANAGE'"));
    }

    private void runMigration() throws Exception {
        assertTrue(Files.isRegularFile(MIGRATION), "增量脚本应存在：" + MIGRATION);
        try (Connection connection = fixture.database.openConnection()) {
            TestDatabase.runScript(connection, MIGRATION);
        }
    }

    /**
     * 模拟交互式 {@code mysql> SOURCE}：客户端遇到错误后仍会继续执行后面的语句。
     * 这里逐条执行、忽略单条错误，用来验证「报错后不写入」不依赖客户端中止。
     */
    private int runMigrationIgnoringErrors() throws Exception {
        String text = Files.readString(MIGRATION).replaceAll("(?m)^\\s*--.*$", "");
        int errors = 0;
        try (Connection connection = fixture.database.openConnection();
             var statement = connection.createStatement()) {
            for (String sql : text.split(";")) {
                if (sql.isBlank()) {
                    continue;
                }
                try {
                    statement.execute(sql);
                } catch (java.sql.SQLException exception) {
                    errors++;
                }
            }
        }
        return errors;
    }

    @Test
    @DisplayName("已有库补齐权限码、ADMIN 授权与菜单，且可重复执行")
    void migrationAddsCatalogRowsIdempotently() throws Exception {
        removeModuleSeedRows();
        int permissionsBefore = fixture.count("SELECT COUNT(*) FROM permission");
        int menusBefore = fixture.count("SELECT COUNT(*) FROM menu");

        runMigration();
        runMigration();

        assertEquals(permissionsBefore + 1, fixture.count("SELECT COUNT(*) FROM permission"));
        assertEquals(1, fixture.count(
                "SELECT COUNT(*) FROM permission WHERE code = 'PERMISSION_MANAGE'"));
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM role_permission rp"
                + " JOIN role r ON r.id = rp.role_id"
                + " JOIN permission p ON p.id = rp.permission_id"
                + " WHERE r.code = 'ADMIN' AND p.code = 'PERMISSION_MANAGE'"));
        assertEquals(menusBefore + 1, fixture.count("SELECT COUNT(*) FROM menu"));
        assertEquals(1, fixture.count(
                "SELECT COUNT(*) FROM menu WHERE route = 'admin.permissions'"));
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM menu m"
                + " JOIN menu parent ON parent.id = m.parent_id"
                + " WHERE m.route = 'admin.permissions' AND parent.parent_id IS NULL"
                + " AND parent.route IS NULL AND parent.label = '系统管理'"),
                "新菜单应挂在「系统管理」下");
    }

    @Test
    @DisplayName("已有库里父菜单缺失时迁移会自行创建")
    void migrationCreatesMissingParentMenu() throws Exception {
        removeModuleSeedRows();
        // 「系统管理」缺失时，它下面的子菜单也要一起清掉，否则自引用外键不允许删父项。
        fixture.exec(
                "DELETE FROM menu WHERE route IN ('admin.users', 'admin.roles', 'admin.assign')",
                "DELETE FROM menu WHERE parent_id IS NULL AND route IS NULL AND label = '系统管理'");

        runMigration();

        assertEquals(1, fixture.count("SELECT COUNT(*) FROM menu WHERE route = 'admin.permissions'"));
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM menu m"
                + " JOIN menu parent ON parent.id = m.parent_id"
                + " WHERE m.route = 'admin.permissions' AND parent.label = '系统管理'"));
    }

    @Test
    @DisplayName("迁移不改动已有的自定义权限与菜单")
    void migrationPreservesCustomRows() throws Exception {
        removeModuleSeedRows();
        fixture.exec("""
                INSERT INTO permission (group_id, code, name)
                SELECT id, 'CUSTOM_REPORT', '自定义报表' FROM permission_group WHERE code = 'SECURITY'
                """,
                """
                INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
                SELECT NULL, id, '自定义报表入口', 'custom.report', 50
                FROM permission WHERE code = 'CUSTOM_REPORT'
                """);

        runMigration();

        assertEquals(1, fixture.count(
                "SELECT COUNT(*) FROM permission WHERE code = 'CUSTOM_REPORT' AND name = '自定义报表'"));
        assertEquals(1, fixture.count(
                "SELECT COUNT(*) FROM menu WHERE route = 'custom.report'"));
        assertEquals(1, fixture.count(
                "SELECT COUNT(*) FROM permission WHERE code = 'PERMISSION_MANAGE'"));
    }

    @Test
    @DisplayName("全新库跑完 seed 后再执行迁移是空操作")
    void migrationOnFreshSchemaChangesNothing() throws Exception {
        int permissions = fixture.count("SELECT COUNT(*) FROM permission");
        int menus = fixture.count("SELECT COUNT(*) FROM menu");
        int grants = fixture.count("SELECT COUNT(*) FROM role_permission");

        runMigration();

        assertEquals(permissions, fixture.count("SELECT COUNT(*) FROM permission"));
        assertEquals(menus, fixture.count("SELECT COUNT(*) FROM menu"));
        assertEquals(grants, fixture.count("SELECT COUNT(*) FROM role_permission"));
    }

    private long queryLong(String sql) throws Exception {
        try (Connection connection = fixture.database.openConnection();
             var statement = connection.createStatement();
             var result = statement.executeQuery(sql)) {
            return result.next() ? result.getLong(1) : -1;
        }
    }

    /**
     * 造一个「同名、id 更小、受自定义权限保护」的顶级「系统管理」，
     * 原来的父菜单仍保留 admin.* 子菜单。
     */
    private void createGatedDuplicateParent() throws Exception {
        fixture.exec("""
                INSERT INTO permission (group_id, code, name)
                SELECT id, 'CUSTOM_GUARD', '自定义保护' FROM permission_group WHERE code = 'SECURITY'
                """);
        long guardPermission = queryLong("SELECT id FROM permission WHERE code = 'CUSTOM_GUARD'");
        // 腾出 id 2，让新父菜单的 id 小于原来的「系统管理」
        fixture.exec("DELETE FROM menu WHERE route = 'demo.access'");
        fixture.exec("INSERT INTO menu (id, parent_id, permission_id, label, route, sort_order)"
                + " VALUES (2, NULL, " + guardPermission + ", '系统管理', NULL, 5)");
        assertEquals(2, fixture.count(
                "SELECT COUNT(*) FROM menu WHERE parent_id IS NULL AND route IS NULL"
                        + " AND label = '系统管理'"), "应存在两个同名顶级菜单");
    }

    private static List<String> labels(List<MenuService.Node> nodes) {
        List<String> labels = new ArrayList<>();
        for (var node : nodes) {
            labels.add(node.item().label());
            labels.addAll(labels(node.children()));
        }
        return labels;
    }

    @Test
    @DisplayName("两个同名父项时按已有管理路由锚定，管理员升级后能看到权限目录")
    void migrationAnchorsParentOnExistingAdminRoutes() throws Exception {
        removeModuleSeedRows();
        createGatedDuplicateParent();
        long adminParent = queryLong("SELECT parent_id FROM menu WHERE route = 'admin.users'");
        long gatedParent = queryLong(
                "SELECT id FROM menu WHERE parent_id IS NULL AND route IS NULL"
                        + " AND permission_id IS NOT NULL AND label = '系统管理'");
        assertTrue(gatedParent < adminParent, "受保护的父项 id 应更小，才可能被按 id 误选");

        runMigration();

        assertEquals(adminParent,
                queryLong("SELECT parent_id FROM menu WHERE route = 'admin.permissions'"),
                "新菜单必须挂在 admin.* 所在的那条父菜单下");
        assertTrue(labels(fixture.menus.visibleMenus(fixture.admin())).contains("权限目录"),
                "管理员升级后应能看到权限目录入口");
    }

    @Test
    @DisplayName("管理路由分属不同父项时明确报冲突")
    void migrationFailsWhenAdminRoutesHaveDifferentParents() throws Exception {
        removeModuleSeedRows();
        createGatedDuplicateParent();
        long gatedParent = queryLong(
                "SELECT id FROM menu WHERE parent_id IS NULL AND route IS NULL"
                        + " AND permission_id IS NOT NULL AND label = '系统管理'");
        fixture.exec("UPDATE menu SET parent_id = " + gatedParent + " WHERE route = 'admin.roles'");

        var failure = assertThrows(Exception.class, this::runMigration);
        assertTrue(failure.getMessage() != null
                        && failure.getMessage().contains("admin_routes_must_share_one_parent"),
                "应指向管理路由父项不一致，实际：" + failure.getMessage());
        assertEquals(0, fixture.count(
                "SELECT COUNT(*) FROM menu WHERE route = 'admin.permissions'"));
    }

    @Test
    @DisplayName("锚定的父菜单被权限保护时明确报错，不把入口挂到看不见的地方")
    void migrationFailsWhenAnchoredParentIsPermissionGated() throws Exception {
        removeModuleSeedRows();
        createGatedDuplicateParent();
        long gatedParent = queryLong(
                "SELECT id FROM menu WHERE parent_id IS NULL AND route IS NULL"
                        + " AND permission_id IS NOT NULL AND label = '系统管理'");
        fixture.exec("UPDATE menu SET parent_id = " + gatedParent
                + " WHERE route IN ('admin.users', 'admin.roles', 'admin.assign')");

        var failure = assertThrows(Exception.class, this::runMigration);
        assertTrue(failure.getMessage() != null && failure.getMessage()
                        .contains("system_menu_parent_must_not_require_permission"),
                "应提示父菜单被权限保护，实际：" + failure.getMessage());
        assertEquals(0, fixture.count(
                "SELECT COUNT(*) FROM menu WHERE route = 'admin.permissions'"));
    }

    @Test
    @DisplayName("客户端遇错继续执行时，冲突场景也不写入任何记录")
    void conflictWritesNothingEvenIfClientContinues() throws Exception {
        removeModuleSeedRows();
        createGatedDuplicateParent();
        long gatedParent = queryLong(
                "SELECT id FROM menu WHERE parent_id IS NULL AND route IS NULL"
                        + " AND permission_id IS NOT NULL AND label = '系统管理'");
        fixture.exec("UPDATE menu SET parent_id = " + gatedParent + " WHERE route = 'admin.roles'");

        int errors = runMigrationIgnoringErrors();

        assertTrue(errors >= 1, "应至少报出一个冲突");
        assertEquals(0, fixture.count(
                "SELECT COUNT(*) FROM permission WHERE code = 'PERMISSION_MANAGE'"),
                "报错后不应写入权限项");
        assertEquals(0, fixture.count(
                "SELECT COUNT(*) FROM menu WHERE route = 'admin.permissions'"),
                "报错后不应写入菜单");
        assertEquals(0, fixture.count("SELECT COUNT(*) FROM role_permission rp"
                + " JOIN permission p ON p.id = rp.permission_id"
                + " WHERE p.code = 'PERMISSION_MANAGE'"),
                "报错后不应写入角色关联");
    }

    @Test
    @DisplayName("客户端遇错继续执行时，正常场景仍能完整写入")
    void validRunWritesEverythingEvenIfClientContinues() throws Exception {
        removeModuleSeedRows();

        int errors = runMigrationIgnoringErrors();

        assertEquals(0, errors, "正常场景不应报错");
        assertEquals(1, fixture.count(
                "SELECT COUNT(*) FROM permission WHERE code = 'PERMISSION_MANAGE'"));
        assertEquals(1, fixture.count(
                "SELECT COUNT(*) FROM menu WHERE route = 'admin.permissions'"));
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM role_permission rp"
                + " JOIN role r ON r.id = rp.role_id"
                + " JOIN permission p ON p.id = rp.permission_id"
                + " WHERE r.code = 'ADMIN' AND p.code = 'PERMISSION_MANAGE'"));
    }
}
