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
        // 模拟 PR #3 基线库：删掉本模块新增的种子行，只保留原有结构。
        fixture.exec(
                "DELETE FROM role_permission WHERE permission_id = 7",
                "DELETE FROM menu WHERE id BETWEEN 8 AND 11",
                "DELETE FROM menu WHERE id = 7",
                "DELETE FROM permission WHERE id = 7");
        assertEquals(0, fixture.count("SELECT COUNT(*) FROM permission WHERE code = 'REQUEST_SUBMIT'"));

        try (var connection = fixture.database.openConnection()) {
            TestDatabase.runScript(connection, Path.of("sql", "migrations", "001_request_module.sql"));
            TestDatabase.runScript(connection, Path.of("sql", "migrations", "001_request_module.sql"));
        }

        assertEquals(1, fixture.count("SELECT COUNT(*) FROM permission WHERE code = 'REQUEST_SUBMIT'"));
        assertEquals(2, fixture.count("SELECT COUNT(*) FROM role_permission WHERE permission_id = 7"));
        assertEquals(4, fixture.count("SELECT COUNT(*) FROM menu WHERE id BETWEEN 8 AND 11"));
        assertEquals(1, fixture.count("SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics"
                + " WHERE table_schema = DATABASE() AND table_name = 'permission_request'"
                + " AND index_name = 'idx_permission_request_applicant'"));

        var aliceLabels = labels(fixture.menus.visibleMenus(fixture.alice()));
        assertTrue(aliceLabels.contains("我的申请"));
        assertFalse(aliceLabels.contains("权限审批"));

        var adminLabels = labels(fixture.menus.visibleMenus(fixture.admin()));
        assertTrue(adminLabels.containsAll(List.of("我的申请", "权限审批", "个人授权", "操作审计")));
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
