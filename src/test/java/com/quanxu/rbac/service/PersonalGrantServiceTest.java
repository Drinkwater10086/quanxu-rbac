package com.quanxu.rbac.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.quanxu.rbac.Fixture;
import com.quanxu.rbac.dao.PermissionRequestDao;
import com.quanxu.rbac.dao.PersonalGrantDao;
import com.quanxu.rbac.model.PersonalGrantView;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("个人授权到期与撤销")
class PersonalGrantServiceTest {
    private static Fixture fixture;
    private PermissionRequestService requests;
    private PermissionReviewService reviews;
    private PersonalGrantService grants;

    @BeforeAll
    static void init() {
        fixture = new Fixture();
    }

    @BeforeEach
    void setUp() throws Exception {
        fixture.reset();
        var audit = new AuditService();
        var requestDao = new PermissionRequestDao();
        var grantDao = new PersonalGrantDao();
        requests = new PermissionRequestService(fixture.database, fixture.permissionDao, fixture.permissions, requestDao, audit);
        reviews = new PermissionReviewService(fixture.database, requestDao, grantDao,
                fixture.permissions, audit);
        grants = new PersonalGrantService(fixture.database, grantDao, fixture.permissions, audit);
    }

    @Test
    @DisplayName("撤销后个人来源不再提供权限，重复撤销被拒绝")
    void revokeRemovesPersonalPermission() throws Exception {
        var alice = fixture.alice();
        var admin = fixture.admin();
        var permission = requests.requestablePermissions(alice).get(0);
        long requestId = requests.submit(alice, permission.id(), "撤销验证");
        reviews.approve(admin, requestId, null);
        assertTrue(fixture.permissionsOf(alice).contains(permission.code()));

        PersonalGrantView grant = grantOf(requestId);
        grants.revoke(admin, grant.id());

        assertFalse(fixture.permissionsOf(alice).contains(permission.code()),
                "撤销后个人来源不应再提供该权限");
        assertNotNull(grantOf(requestId).revokedAt());
        assertThrows(IllegalArgumentException.class, () -> grants.revoke(admin, grant.id()));
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM audit_log WHERE action = 'GRANT_REVOKED'"
                + " AND target_id = '" + grant.id() + "'"));
    }

    @Test
    @DisplayName("授权到期后个人来源失效")
    void expiredGrantStopsProvidingPermission() throws Exception {
        var alice = fixture.alice();
        var admin = fixture.admin();
        var permission = requests.requestablePermissions(alice).get(0);
        long requestId = requests.submit(alice, permission.id(), "到期验证");
        reviews.approve(admin, requestId, LocalDateTime.now(ZoneOffset.UTC).plusHours(1));
        assertTrue(fixture.permissionsOf(alice).contains(permission.code()));

        fixture.exec("UPDATE personal_grant SET expires_at = UTC_TIMESTAMP(6) - INTERVAL 1 SECOND"
                + " WHERE request_id = " + requestId);

        assertFalse(fixture.permissionsOf(alice).contains(permission.code()),
                "到期后个人来源不应再提供该权限");
    }

    @Test
    @DisplayName("普通账号不能查看或撤销个人授权")
    void nonReviewerCannotReadOrRevokeGrants() throws Exception {
        var alice = fixture.alice();
        var admin = fixture.admin();
        var permission = requests.requestablePermissions(alice).get(0);
        long requestId = requests.submit(alice, permission.id(), "越权验证");
        reviews.approve(admin, requestId, null);
        PersonalGrantView grant = grantOf(requestId);

        assertThrows(SecurityException.class, () -> grants.grants(alice));
        assertThrows(SecurityException.class, () -> grants.revoke(alice, grant.id()));
        assertTrue(fixture.permissionsOf(alice).contains(permission.code()));
    }

    private PersonalGrantView grantOf(long requestId) throws Exception {
        var admin = fixture.admin();
        return grants.grants(admin).stream()
                .filter(item -> item.requestId() == requestId)
                .findFirst()
                .orElseThrow(() -> new AssertionError("未找到申请对应的个人授权"));
    }
}
