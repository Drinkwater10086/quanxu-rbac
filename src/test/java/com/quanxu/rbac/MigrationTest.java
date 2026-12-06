package com.quanxu.rbac;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.quanxu.rbac.service.Session;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("增量迁移")
class MigrationTest {
    private static final Path MIGRATION = Path.of("sql", "migrations", "001_admin_permissions.sql");
    private static Fixture fixture;
    private Session admin;

    @BeforeAll
    static void init() {
        fixture = new Fixture();
    }

    @BeforeEach
    void reset() throws Exception {
        fixture.reset();
        admin = fixture.admin();
    }

    /** 模拟“已执行 PR #2 建表与种子”的库：把本次新增的行删掉。 */
    private void rewindToBeforeAdminModule() throws Exception {
        fixture.exec(
                "DELETE FROM menu WHERE route IN ('admin.users', 'admin.roles', 'admin.assign')",
                "DELETE FROM menu WHERE parent_id IS NULL AND route IS NULL AND label = '系统管理'",
                "DELETE FROM role_permission WHERE permission_id IN"
                        + " (SELECT id FROM permission WHERE code IN ('USER_MANAGE', 'ROLE_MANAGE'))",
                "DELETE FROM permission WHERE code IN ('USER_MANAGE', 'ROLE_MANAGE')");
        assertEquals(4, fixture.count("SELECT COUNT(*) FROM permission"),
                "回退后应只剩 PR #2 的 4 个权限项");
        assertEquals(2, fixture.count("SELECT COUNT(*) FROM menu"),
                "回退后应只剩 PR #2 的 2 个菜单");
    }

    private void runMigration() throws Exception {
        assertTrue(Files.isRegularFile(MIGRATION), "增量脚本应存在：" + MIGRATION);
        try (Connection connection = fixture.database.openConnection()) {
            TestDatabase.runScript(connection, MIGRATION);
        }
    }

    @Test
    @DisplayName("在已有库上补齐权限项、角色授权和菜单")
    void migrationUpgradesExistingSchema() throws Exception {
        rewindToBeforeAdminModule();

        runMigration();

        assertEquals(6, fixture.count("SELECT COUNT(*) FROM permission"));
        assertEquals(6, fixture.count("SELECT COUNT(*) FROM menu"));
        assertEquals(2, fixture.count(
                "SELECT COUNT(*) FROM role_permission rp JOIN role r ON r.id = rp.role_id"
                        + " JOIN permission p ON p.id = rp.permission_id"
                        + " WHERE r.code = 'ADMIN' AND p.code IN ('USER_MANAGE', 'ROLE_MANAGE')"));
        assertEquals(3, fixture.count(
                "SELECT COUNT(*) FROM menu WHERE route IN ('admin.users', 'admin.roles', 'admin.assign')"));
    }

    @Test
    @DisplayName("迁移不动已有数据")
    void migrationKeepsExistingRows() throws Exception {
        rewindToBeforeAdminModule();
        int usersBefore = fixture.count("SELECT COUNT(*) FROM users");
        int rolesBefore = fixture.count("SELECT COUNT(*) FROM role");
        int auditBefore = fixture.count("SELECT COUNT(*) FROM audit_log");

        runMigration();

        assertEquals(usersBefore, fixture.count("SELECT COUNT(*) FROM users"));
        assertEquals(rolesBefore, fixture.count("SELECT COUNT(*) FROM role"));
        assertEquals(auditBefore, fixture.count("SELECT COUNT(*) FROM audit_log"));
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM role WHERE code = 'ADMIN'"));
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM permission WHERE code = 'DEMO_ACCESS'"));
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM menu WHERE route = 'demo.access'"));
    }

    @Test
    @DisplayName("重复执行没有副作用")
    void migrationIsIdempotent() throws Exception {
        rewindToBeforeAdminModule();
        runMigration();
        int permissions = fixture.count("SELECT COUNT(*) FROM permission");
        int menus = fixture.count("SELECT COUNT(*) FROM menu");
        int grants = fixture.count("SELECT COUNT(*) FROM role_permission");

        runMigration();

        assertEquals(permissions, fixture.count("SELECT COUNT(*) FROM permission"));
        assertEquals(menus, fixture.count("SELECT COUNT(*) FROM menu"));
        assertEquals(grants, fixture.count("SELECT COUNT(*) FROM role_permission"));
    }

    @Test
    @DisplayName("全新库跑完 seed 后再跑迁移也是空操作")
    void migrationOnFreshSchemaChangesNothing() throws Exception {
        int permissions = fixture.count("SELECT COUNT(*) FROM permission");
        int menus = fixture.count("SELECT COUNT(*) FROM menu");

        runMigration();

        assertEquals(permissions, fixture.count("SELECT COUNT(*) FROM permission"));
        assertEquals(menus, fixture.count("SELECT COUNT(*) FROM menu"));
    }

    @Test
    @DisplayName("存在两个同名顶级菜单时明确报错并整体回滚")
    void ambiguousParentMenuFailsLoudly() throws Exception {
        rewindToBeforeAdminModule();
        fixture.exec("""
                INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
                VALUES (NULL, NULL, '系统管理', NULL, 30)
                """,
                """
                INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
                VALUES (NULL, NULL, '系统管理', NULL, 40)
                """);
        assertEquals(2, fixture.count(
                "SELECT COUNT(*) FROM menu WHERE parent_id IS NULL AND route IS NULL"
                        + " AND label = '系统管理'"), "构造出两个同名父菜单");

        var failure = assertThrows(Exception.class, this::runMigration);
        assertTrue(failure.getMessage() != null
                        && failure.getMessage().contains("system_menu_parent_must_be_unique"),
                "错误信息应指向父菜单冲突，实际：" + failure.getMessage());

        assertEquals(4, fixture.count("SELECT COUNT(*) FROM permission"),
                "失败时不能写入新权限项");
        assertEquals(0, fixture.count("SELECT COUNT(*) FROM menu WHERE route LIKE 'admin.%'"),
                "失败时不能写入管理菜单");
    }

    @Test
    @DisplayName("清理掉重复父菜单后可以正常迁移")
    void migrationRecoversAfterCleaningDuplicateParent() throws Exception {
        rewindToBeforeAdminModule();
        fixture.exec("""
                INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
                VALUES (NULL, NULL, '系统管理', NULL, 30)
                """,
                """
                INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
                VALUES (NULL, NULL, '系统管理', NULL, 40)
                """);
        assertThrows(Exception.class, this::runMigration);

        fixture.exec("""
                DELETE FROM menu
                WHERE parent_id IS NULL AND route IS NULL AND label = '系统管理'
                  AND id > (SELECT MIN(id) FROM (SELECT id FROM menu
                                                 WHERE parent_id IS NULL AND route IS NULL
                                                   AND label = '系统管理') AS d)
                """);
        assertEquals(1, fixture.count(
                "SELECT COUNT(*) FROM menu WHERE parent_id IS NULL AND route IS NULL"
                        + " AND label = '系统管理'"));

        runMigration();

        assertEquals(6, fixture.count("SELECT COUNT(*) FROM permission"));
        assertEquals(3, fixture.count(
                "SELECT COUNT(*) FROM menu WHERE route IN ('admin.users', 'admin.roles', 'admin.assign')"));
    }
}
