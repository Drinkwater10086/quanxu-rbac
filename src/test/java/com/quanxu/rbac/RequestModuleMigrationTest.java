package com.quanxu.rbac;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.quanxu.rbac.service.MenuService;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("权限申请模块增量迁移")
class RequestModuleMigrationTest {
    private static final String MODULE_MENU_ROUTES =
            "('request.mine', 'review.pending', 'grant.manage', 'audit.view')";

    private static Fixture fixture;

    @BeforeAll
    static void init() {
        fixture = new Fixture();
    }

    @BeforeEach
    void reset() throws Exception {
        fixture.reset();
    }

    @Test
    @DisplayName("在管理员模块基线库上补齐权限码、角色关联与菜单，且可重复执行")
    void migrationAddsModuleRowsIdempotently() throws Exception {
        removeModuleSeedRows();
        assertEquals(0, fixture.count("SELECT COUNT(*) FROM permission WHERE code = 'REQUEST_SUBMIT'"));

        runMigrationTwice();

        assertEquals(1, fixture.count("SELECT COUNT(*) FROM permission WHERE code = 'REQUEST_SUBMIT'"));
        assertEquals(2, fixture.count("SELECT COUNT(*) FROM role_permission rp"
                + " JOIN permission p ON p.id = rp.permission_id WHERE p.code = 'REQUEST_SUBMIT'"));
        assertEquals(4, fixture.count("SELECT COUNT(*) FROM menu WHERE route IN " + MODULE_MENU_ROUTES));
        assertEquals(4, fixture.count("SELECT COUNT(*) FROM menu m"
                + " JOIN menu parent ON parent.id = m.parent_id"
                + " WHERE parent.parent_id IS NULL AND parent.route IS NULL AND parent.label = '权限管理'"
                + " AND m.route IN " + MODULE_MENU_ROUTES));
        assertEquals(1, indexCount());

        var aliceLabels = labels(fixture.menus.visibleMenus(fixture.alice()));
        assertTrue(aliceLabels.contains("我的申请"));
        assertFalse(aliceLabels.contains("权限审批"));

        var adminLabels = labels(fixture.menus.visibleMenus(fixture.admin()));
        assertTrue(adminLabels.containsAll(List.of("我的申请", "权限审批", "个人授权", "操作审计")));
    }

    @Test
    @DisplayName("已有自定义权限和菜单占用原固定 ID 时，迁移不覆盖原数据")
    void migrationPreservesCustomRowsWithCollidingIds() throws Exception {
        removeModuleSeedRows();
        // 模拟已有库：自定义权限占用 ID 7，自定义菜单占用 ID 8，并给 USER 角色授权。
        fixture.exec(
                "INSERT INTO permission (id, group_id, code, name)"
                        + " VALUES (7, 1, 'CUSTOM_REPORT', '自定义报表')",
                "INSERT INTO menu (id, parent_id, permission_id, label, route, sort_order)"
                        + " VALUES (8, NULL, 7, '自定义报表入口', 'custom.report', 50)",
                "INSERT INTO role_permission (role_id, permission_id) VALUES (2, 7)");

        runMigrationTwice();

        // 原有自定义数据保持完整。
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM permission"
                + " WHERE id = 7 AND code = 'CUSTOM_REPORT' AND name = '自定义报表' AND group_id = 1"));
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM menu"
                + " WHERE id = 8 AND route = 'custom.report' AND label = '自定义报表入口'"
                + " AND permission_id = 7"));
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM role_permission"
                + " WHERE role_id = 2 AND permission_id = 7"));

        // 新权限使用数据库分配的新 ID，未被授给原本的自定义权限。
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM permission"
                + " WHERE code = 'REQUEST_SUBMIT' AND id <> 7"));
        assertEquals(2, fixture.count("SELECT COUNT(*) FROM role_permission rp"
                + " JOIN permission p ON p.id = rp.permission_id WHERE p.code = 'REQUEST_SUBMIT'"));
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM role_permission rp"
                + " JOIN permission p ON p.id = rp.permission_id"
                + " WHERE p.code = 'REQUEST_SUBMIT' AND rp.role_id ="
                + " (SELECT id FROM role WHERE code = 'ADMIN')"));
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM role_permission rp"
                + " JOIN permission p ON p.id = rp.permission_id"
                + " WHERE p.code = 'REQUEST_SUBMIT' AND rp.role_id ="
                + " (SELECT id FROM role WHERE code = 'USER')"));

        // 四个菜单使用新 ID，未改写原有菜单路由。
        assertEquals(4, fixture.count("SELECT COUNT(*) FROM menu WHERE route IN " + MODULE_MENU_ROUTES));
        assertEquals(0, fixture.count("SELECT COUNT(*) FROM menu WHERE route IN " + MODULE_MENU_ROUTES
                + " AND id = 8"));
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM menu"
                + " WHERE route = 'custom.report' AND id = 8"));

        var aliceLabels = labels(fixture.menus.visibleMenus(fixture.alice()));
        assertTrue(aliceLabels.contains("我的申请"));
        assertTrue(aliceLabels.contains("自定义报表入口"), "原有自定义菜单仍应可见");

        var adminLabels = labels(fixture.menus.visibleMenus(fixture.admin()));
        assertTrue(adminLabels.containsAll(List.of("我的申请", "权限审批", "个人授权", "操作审计")));
    }

    private static void removeModuleSeedRows() throws Exception {
        fixture.exec(
                "DELETE FROM role_permission WHERE permission_id = 7",
                "DELETE FROM menu WHERE id BETWEEN 8 AND 11",
                "DELETE FROM menu WHERE id = 7",
                "DELETE FROM permission WHERE id = 7");
    }

    private static void runMigrationTwice() throws Exception {
        try (var connection = fixture.database.openConnection()) {
            TestDatabase.runScript(connection, Path.of("sql", "migrations", "001_request_module.sql"));
            TestDatabase.runScript(connection, Path.of("sql", "migrations", "001_request_module.sql"));
        }
    }

    private static int indexCount() throws Exception {
        return fixture.count("SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics"
                + " WHERE table_schema = DATABASE() AND table_name = 'permission_request'"
                + " AND index_name = 'idx_permission_request_applicant'");
    }

    private static List<String> labels(List<MenuService.Node> nodes) {
        List<String> labels = new ArrayList<>();
        for (var node : nodes) {
            labels.add(node.item().label());
            labels.addAll(labels(node.children()));
        }
        return labels;
    }
}
