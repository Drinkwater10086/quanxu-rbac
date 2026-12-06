package com.quanxu.rbac;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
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
}
