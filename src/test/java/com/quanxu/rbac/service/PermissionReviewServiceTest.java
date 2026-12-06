package com.quanxu.rbac.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.quanxu.rbac.Fixture;
import com.quanxu.rbac.dao.PermissionRequestDao;
import com.quanxu.rbac.dao.PersonalGrantDao;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("权限审批通过与拒绝")
class PermissionReviewServiceTest {
    private static Fixture fixture;
    private PermissionRequestService requests;
    private PermissionReviewService reviews;

    @BeforeAll
    static void init() {
        fixture = new Fixture();
    }

    @BeforeEach
    void setUp() throws Exception {
        fixture.reset();
        var requestDao = new PermissionRequestDao();
        var audit = new AuditService();
        requests = new PermissionRequestService(fixture.database, fixture.permissionDao, requestDao, audit);
        reviews = new PermissionReviewService(fixture.database, requestDao, new PersonalGrantDao(),
                fixture.permissions, audit);
    }

    @Test
    @DisplayName("通过后生成唯一个人授权并立即生效，重复审批被拒绝")
    void approveCreatesGrantAndPermissionBecomesEffective() throws Exception {
        var alice = fixture.alice();
        var admin = fixture.admin();
        var permission = requests.requestablePermissions(alice).get(0);
        long requestId = requests.submit(alice, permission.id(), "审批通过流程验证");

        reviews.approve(admin, requestId, null);

        var approved = requests.myRequests(alice).stream()
                .filter(item -> item.id() == requestId).findFirst().orElseThrow();
        assertEquals("APPROVED", approved.status());
        assertNotNull(approved.reviewedAt());
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM personal_grant WHERE request_id = " + requestId));
        assertTrue(fixture.permissionsOf(alice).contains(permission.code()),
                "审批通过后个人授权应生效");

        assertThrows(IllegalArgumentException.class, () -> reviews.approve(admin, requestId, null));
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM personal_grant WHERE request_id = " + requestId),
                "重复审批不应生成第二份授权");
    }

    @Test
    @DisplayName("拒绝只更新状态并记录审计，不生成个人授权")
    void rejectUpdatesStatusWithoutGrant() throws Exception {
        var alice = fixture.alice();
        var admin = fixture.admin();
        var permission = requests.requestablePermissions(alice).get(0);
        long requestId = requests.submit(alice, permission.id(), "审批拒绝流程验证");

        reviews.reject(admin, requestId);

        var rejected = requests.myRequests(alice).stream()
                .filter(item -> item.id() == requestId).findFirst().orElseThrow();
        assertEquals("REJECTED", rejected.status());
        assertEquals(0, fixture.count("SELECT COUNT(*) FROM personal_grant WHERE request_id = " + requestId));
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM audit_log WHERE action = 'REQUEST_REJECTED'"
                + " AND target_id = '" + requestId + "'"));
    }

    @Test
    @DisplayName("普通账号不能查看待审批列表或审批")
    void nonReviewerCannotListOrApprove() throws Exception {
        var alice = fixture.alice();
        var permission = requests.requestablePermissions(alice).get(0);
        long requestId = requests.submit(alice, permission.id(), "越权校验验证");

        assertThrows(SecurityException.class, () -> reviews.pendingRequests(alice));
        assertThrows(SecurityException.class, () -> reviews.approve(alice, requestId, null));
        assertEquals(0, fixture.count("SELECT COUNT(*) FROM personal_grant WHERE request_id = " + requestId));
    }

    @Test
    @DisplayName("到期时间早于当前时刻时拒绝审批，申请保持待审批")
    void expiredGrantTimeIsRejected() throws Exception {
        var alice = fixture.alice();
        var admin = fixture.admin();
        var permission = requests.requestablePermissions(alice).get(0);
        long requestId = requests.submit(alice, permission.id(), "到期时间校验");

        var past = LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1);
        assertThrows(IllegalArgumentException.class, () -> reviews.approve(admin, requestId, past));
        assertTrue(requests.myRequests(alice).stream()
                .anyMatch(item -> item.id() == requestId && "PENDING".equals(item.status())));
    }
}
