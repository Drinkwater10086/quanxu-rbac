package com.quanxu.rbac;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
