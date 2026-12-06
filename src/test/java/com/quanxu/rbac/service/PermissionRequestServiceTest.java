package com.quanxu.rbac.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.quanxu.rbac.Fixture;
import com.quanxu.rbac.dao.PermissionRequestDao;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("权限申请的提交与我的申请")
class PermissionRequestServiceTest {
    private static Fixture fixture;
    private PermissionRequestService service;

    @BeforeAll
    static void init() {
        fixture = new Fixture();
    }

    @BeforeEach
    void setUp() throws Exception {
        fixture.reset();
        service = new PermissionRequestService(fixture.database, fixture.permissionDao,
                fixture.permissions, new PermissionRequestDao(), new AuditService());
    }

    @Test
    @DisplayName("提交申请写入待审批记录和成功审计，申请人来自会话")
    void submitCreatesPendingRequestAndAudit() throws Exception {
        var alice = fixture.alice();
        var permission = service.requestablePermissions(alice).get(0);

        long requestId = service.submit(alice, permission.id(), "  申请查看审批演示数据  ");

        var row = service.myRequests(alice).stream()
                .filter(item -> item.id() == requestId)
                .findFirst()
                .orElseThrow(() -> new AssertionError("提交后未在「我的申请」中找到记录"));
        assertEquals("PENDING", row.status());
        assertEquals("申请查看审批演示数据", row.reason());
        assertEquals(permission.code(), row.permissionCode());
        assertNull(row.reviewedAt());
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM audit_log WHERE action = 'REQUEST_SUBMITTED'"
                + " AND target_type = 'PERMISSION_REQUEST' AND target_id = '" + requestId + "'"));
    }

    @Test
    @DisplayName("空理由和不存在的权限项被拒绝，且不写成功审计")
    void rejectsBlankReasonAndUnknownPermission() throws Exception {
        var alice = fixture.alice();

        assertThrows(IllegalArgumentException.class, () -> service.submit(alice, 1L, "   "));
        assertThrows(IllegalArgumentException.class, () -> service.submit(alice, 999_999L, "有效理由"));
        assertEquals(0, fixture.count("SELECT COUNT(*) FROM audit_log"
                + " WHERE action = 'REQUEST_SUBMITTED'"));
    }

    @Test
    @DisplayName("两个同角色账号只能看到各自的申请")
    void myRequestsOnlyReturnsOwnRows() throws Exception {
        var alice = fixture.alice();
        var bob = fixture.login("demo_bob", Fixture.DEMO_PASSWORD);
        var permission = service.requestablePermissions(alice).get(0);

        long requestId = service.submit(alice, permission.id(), "隔离验证");

        assertTrue(service.myRequests(alice).stream().anyMatch(item -> item.id() == requestId));
        assertFalse(service.myRequests(bob).stream().anyMatch(item -> item.id() == requestId));
    }

    @Test
    @DisplayName("已通过角色拥有的权限不出现在可申请列表")
    void requestableExcludesRolePermissions() throws Exception {
        var alice = fixture.alice();
        assertTrue(service.requestablePermissions(alice).stream()
                .noneMatch(item -> "REQUEST_SUBMIT".equals(item.code())),
                "USER 角色已有权限申请入口，不应再次出现在可申请列表");
    }

    @Test
    @DisplayName("账号被停用后，旧会话的三个入口都被拒绝且不写数据")
    void disabledAccountIsRejectedForAllEntries() throws Exception {
        var alice = fixture.alice();
        fixture.exec("UPDATE users SET status = 'DISABLED' WHERE id = " + fixture.userId("demo_alice"));

        assertThrows(SecurityException.class, () -> service.requestablePermissions(alice));
        assertThrows(SecurityException.class, () -> service.myRequests(alice));
        assertThrows(SecurityException.class, () -> service.submit(alice, 1L, "停用后提交"));
        assertEquals(0, fixture.count("SELECT COUNT(*) FROM permission_request"));
        assertEquals(0, fixture.count("SELECT COUNT(*) FROM audit_log"
                + " WHERE action = 'REQUEST_SUBMITTED'"));
    }

    @Test
    @DisplayName("申请入口权限被收回后，旧会话同样被拒绝")
    void revokedSubmitPermissionIsRejected() throws Exception {
        var alice = fixture.alice();
        fixture.exec("DELETE FROM role_permission WHERE role_id = 2 AND permission_id = 7");

        assertThrows(SecurityException.class, () -> service.requestablePermissions(alice));
        assertThrows(SecurityException.class, () -> service.myRequests(alice));
        assertThrows(SecurityException.class, () -> service.submit(alice, 1L, "收回权限后提交"));
        assertEquals(0, fixture.count("SELECT COUNT(*) FROM permission_request"));
        assertEquals(0, fixture.count("SELECT COUNT(*) FROM audit_log"
                + " WHERE action = 'REQUEST_SUBMITTED'"));
    }

    @Test
    @DisplayName("同一账号与权限已有待审批申请时不能重复提交")
    void duplicatePendingRequestIsRejected() throws Exception {
        var alice = fixture.alice();
        var permission = service.requestablePermissions(alice).get(0);
        service.submit(alice, permission.id(), "第一次提交");

        assertThrows(IllegalArgumentException.class,
                () -> service.submit(alice, permission.id(), "第二次提交"));
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM permission_request"
                + " WHERE applicant_id = " + fixture.userId("demo_alice")));
    }

    @Test
    @DisplayName("普通用户只看到我的申请，管理员看到审批、授权与审计菜单")
    void menusExposeRequestModule() throws Exception {
        var aliceLabels = labels(fixture.menus.visibleMenus(fixture.alice()));
        assertTrue(aliceLabels.contains("我的申请"));
        assertFalse(aliceLabels.contains("权限审批"));
        assertFalse(aliceLabels.contains("操作审计"));

        var adminLabels = labels(fixture.menus.visibleMenus(fixture.admin()));
        assertTrue(adminLabels.containsAll(
                List.of("我的申请", "权限审批", "个人授权", "操作审计")));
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
