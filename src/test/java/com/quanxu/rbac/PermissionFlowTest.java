package com.quanxu.rbac;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.quanxu.rbac.service.MenuService;
import com.quanxu.rbac.service.Session;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("登录、权限与菜单联动")
class PermissionFlowTest {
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

    private static List<String> labels(List<MenuService.Node> nodes) {
        List<String> labels = new java.util.ArrayList<>();
        for (var node : nodes) {
            labels.add(node.item().label());
            labels.addAll(labels(node.children()));
        }
        return labels;
    }

    @Test
    @DisplayName("管理员通过 ADMIN 角色获得全部种子权限码")
    void adminHasAllSeedPermissionCodes() throws Exception {
        Set<String> codes = fixture.permissionsOf(admin);
        assertTrue(codes.containsAll(Set.of("DEMO_ACCESS", "ROLE_ASSIGN", "REQUEST_REVIEW",
                "AUDIT_VIEW", "USER_MANAGE", "ROLE_MANAGE")), "实际为 " + codes);
    }

    @Test
    @DisplayName("给普通角色加上示范入口权限后，该角色用户刷新菜单即可见")
    void grantingRolePermissionMakesMenuVisible() throws Exception {
        Session alice = fixture.alice();
        assertFalse(labels(fixture.menus.visibleMenus(alice)).contains("示范入口"));

        fixture.roles.replacePermissions(admin, 2, Set.of(1L));
        assertTrue(labels(fixture.menus.visibleMenus(alice)).contains("示范入口"));
    }

    @Test
    @DisplayName("收回角色权限后菜单重新消失")
    void revokingRolePermissionHidesMenu() throws Exception {
        fixture.roles.replacePermissions(admin, 2, Set.of(1L));
        Session alice = fixture.alice();
        assertTrue(labels(fixture.menus.visibleMenus(alice)).contains("示范入口"));

        fixture.roles.replacePermissions(admin, 2, Set.of());
        assertFalse(labels(fixture.menus.visibleMenus(alice)).contains("示范入口"));
    }

    @Test
    @DisplayName("没有权限时打开路由被业务层拒绝")
    void openingRouteWithoutPermissionThrows() throws Exception {
        Session alice = fixture.alice();
        assertThrows(SecurityException.class, () -> fixture.menus.openRoute(alice, "demo.access"));
        assertEquals("示范入口", fixture.menus.openRoute(admin, "demo.access"));
    }

    @Test
    @DisplayName("个人授权生效，到期或撤销后失效")
    void personalGrantExpiresAndRevokes() throws Exception {
        Session alice = fixture.alice();
        assertFalse(fixture.permissionsOf(alice).contains("AUDIT_VIEW"));

        fixture.exec("""
                INSERT INTO permission_request
                    (applicant_id, reviewer_id, permission_id, status, reason, submitted_at, reviewed_at)
                VALUES (2, 1, 4, 'APPROVED', '联调授权', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
                """);
        fixture.exec("""
                INSERT INTO personal_grant (request_id, granted_at, expires_at)
                SELECT MAX(id), UTC_TIMESTAMP(6), DATE_ADD(UTC_TIMESTAMP(6), INTERVAL 1 DAY)
                FROM permission_request
                """);
        assertTrue(fixture.permissionsOf(alice).contains("AUDIT_VIEW"));

        fixture.exec("""
                UPDATE personal_grant SET expires_at = DATE_SUB(UTC_TIMESTAMP(6), INTERVAL 1 MINUTE)
                """);
        assertFalse(fixture.permissionsOf(alice).contains("AUDIT_VIEW"),
                "过期后不应再提供权限");

        fixture.exec("""
                UPDATE personal_grant
                SET expires_at = DATE_ADD(UTC_TIMESTAMP(6), INTERVAL 1 DAY),
                    revoked_at = UTC_TIMESTAMP(6)
                """);
        assertFalse(fixture.permissionsOf(alice).contains("AUDIT_VIEW"),
                "撤销后不应再提供权限");
    }

    @Test
    @DisplayName("角色与个人授权取并集")
    void roleAndGrantAreUnioned() throws Exception {
        fixture.roles.replacePermissions(admin, 2, Set.of(1L));
        fixture.exec("""
                INSERT INTO permission_request
                    (applicant_id, reviewer_id, permission_id, status, reason, submitted_at, reviewed_at)
                VALUES (2, 1, 4, 'APPROVED', '并集验证', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
                """);
        fixture.exec("""
                INSERT INTO personal_grant (request_id, granted_at)
                SELECT MAX(id), UTC_TIMESTAMP(6) FROM permission_request
                """);
        Set<String> codes = fixture.permissionsOf(fixture.alice());
        assertTrue(codes.contains("DEMO_ACCESS"), "角色提供");
        assertTrue(codes.contains("AUDIT_VIEW"), "个人授权提供");
    }

    @Test
    @DisplayName("停用账号无法登录，并留下 DENIED 审计")
    void disabledAccountCannotLogin() throws Exception {
        assertTrue(fixture.auth.login("demo_disabled", Fixture.DEMO_PASSWORD.toCharArray())
                .isEmpty());
        assertTrue(fixture.count("SELECT COUNT(*) FROM audit_log"
                + " WHERE action = 'LOGIN' AND result = 'DENIED'") >= 1);
    }

    @Test
    @DisplayName("错误密码被拒绝，正确密码成功")
    void wrongPasswordRejected() throws Exception {
        assertTrue(fixture.auth.login("demo_admin", "wrong-password".toCharArray()).isEmpty());
        assertTrue(fixture.auth.login("demo_admin", Fixture.DEMO_PASSWORD.toCharArray())
                .isPresent());
        assertTrue(fixture.count("SELECT COUNT(*) FROM audit_log"
                + " WHERE action = 'LOGIN' AND result = 'SUCCESS'") >= 1);
    }

    @Test
    @DisplayName("错误账号与错误密码走同一条拒绝路径")
    void unknownAccountRejected() throws Exception {
        assertTrue(fixture.auth.login("nobody", "whatever-2026".toCharArray()).isEmpty());
    }
}
