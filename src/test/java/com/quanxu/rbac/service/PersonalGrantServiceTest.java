package com.quanxu.rbac.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.quanxu.rbac.config.Database;
import com.quanxu.rbac.dao.PermissionDao;
import com.quanxu.rbac.dao.PermissionRequestDao;
import com.quanxu.rbac.dao.PersonalGrantDao;
import com.quanxu.rbac.dao.SecurityDao;
import com.quanxu.rbac.model.PermissionItem;
import com.quanxu.rbac.model.PersonalGrantView;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class PersonalGrantServiceTest {
    private static Database database;
    private static PermissionRequestService requestService;
    private static PermissionReviewService reviewService;
    private static PersonalGrantService grantService;
    private static PermissionService permissionService;

    private final List<Long> createdRequestIds = new ArrayList<>();

    @BeforeAll
    static void setUp() {
        Path config = Path.of("config", "db.local.properties");
        Assumptions.assumeTrue(Files.isRegularFile(config), "缺少 config/db.local.properties，跳过集成测试");
        database = new Database(config);
        var securityDao = new SecurityDao();
        var requestDao = new PermissionRequestDao();
        var audit = new AuditService();
        permissionService = new PermissionService(database, securityDao);
        requestService = new PermissionRequestService(database, new PermissionDao(), requestDao, audit);
        reviewService = new PermissionReviewService(database, requestDao, new PersonalGrantDao(),
                permissionService, audit);
        grantService = new PersonalGrantService(database, new PersonalGrantDao(), permissionService, audit);
    }

    @Test
    void revokeRemovesPersonalPermission() throws Exception {
        var alice = session("demo_alice");
        var admin = session("demo_admin");
        PermissionItem permission = firstRequestable(alice);
        Assumptions.assumeTrue(permission != null, "演示账号没有可申请的权限项，跳过");

        long requestId = approveNewRequest(alice, admin, permission, null);
        assertTrue(permissionService.effectivePermissions(alice).contains(permission.code()));

        PersonalGrantView grant = grantOf(requestId);
        grantService.revoke(admin, grant.id());

        assertFalse(permissionService.effectivePermissions(alice).contains(permission.code()),
                "撤销后个人来源不应再提供该权限");
        assertNotNull(grantOf(requestId).revokedAt());
        assertThrows(IllegalArgumentException.class, () -> grantService.revoke(admin, grant.id()));
        assertEquals(1, auditCount("GRANT_REVOKED", grant.id()));
    }

    @Test
    void expiredGrantStopsProvidingPermission() throws Exception {
        var alice = session("demo_alice");
        var admin = session("demo_admin");
        PermissionItem permission = firstRequestable(alice);
        Assumptions.assumeTrue(permission != null, "演示账号没有可申请的权限项，跳过");

        long requestId = approveNewRequest(alice, admin, permission,
                LocalDateTime.now(ZoneOffset.UTC).plusHours(1));
        assertTrue(permissionService.effectivePermissions(alice).contains(permission.code()));

        try (Connection connection = database.openConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     UPDATE personal_grant SET expires_at = UTC_TIMESTAMP(6) - INTERVAL 1 SECOND
                     WHERE request_id = ?
                     """)) {
            statement.setLong(1, requestId);
            statement.executeUpdate();
        }

        assertFalse(permissionService.effectivePermissions(alice).contains(permission.code()),
                "到期后个人来源不应再提供该权限");
    }

    @Test
    void nonReviewerCannotReadOrRevokeGrants() throws Exception {
        var alice = session("demo_alice");
        var admin = session("demo_admin");
        PermissionItem permission = firstRequestable(alice);
        Assumptions.assumeTrue(permission != null, "演示账号没有可申请的权限项，跳过");

        long requestId = approveNewRequest(alice, admin, permission, null);
        PersonalGrantView grant = grantOf(requestId);

        assertThrows(SecurityException.class, () -> grantService.grants(alice));
        assertThrows(SecurityException.class, () -> grantService.revoke(alice, grant.id()));
        assertTrue(permissionService.effectivePermissions(alice).contains(permission.code()));
    }

    @AfterEach
    void cleanUp() throws Exception {
        if (createdRequestIds.isEmpty()) {
            return;
        }
        try (Connection connection = database.openConnection()) {
            for (long requestId : createdRequestIds) {
                List<Long> grantIds = new ArrayList<>();
                try (PreparedStatement statement = connection.prepareStatement(
                        "SELECT id FROM personal_grant WHERE request_id = ?")) {
                    statement.setLong(1, requestId);
                    try (ResultSet rows = statement.executeQuery()) {
                        while (rows.next()) {
                            grantIds.add(rows.getLong(1));
                        }
                    }
                }
                for (long grantId : grantIds) {
                    try (PreparedStatement statement = connection.prepareStatement("""
                            DELETE FROM audit_log WHERE target_type = 'PERSONAL_GRANT' AND target_id = ?
                            """)) {
                        statement.setString(1, Long.toString(grantId));
                        statement.executeUpdate();
                    }
                }
                try (PreparedStatement statement = connection.prepareStatement("""
                        DELETE FROM audit_log WHERE target_type = 'PERMISSION_REQUEST' AND target_id = ?
                        """)) {
                    statement.setString(1, Long.toString(requestId));
                    statement.executeUpdate();
                }
                try (PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM personal_grant WHERE request_id = ?")) {
                    statement.setLong(1, requestId);
                    statement.executeUpdate();
                }
                try (PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM permission_request WHERE id = ?")) {
                    statement.setLong(1, requestId);
                    statement.executeUpdate();
                }
            }
        } finally {
            createdRequestIds.clear();
        }
    }

    private long approveNewRequest(Session applicant, Session reviewer, PermissionItem permission,
                                   LocalDateTime expiresAt) throws Exception {
        long requestId = requestService.submit(applicant, permission.id(), "个人授权验证");
        createdRequestIds.add(requestId);
        reviewService.approve(reviewer, requestId, expiresAt);
        return requestId;
    }

    private PersonalGrantView grantOf(long requestId) throws Exception {
        var admin = session("demo_admin");
        return grantService.grants(admin).stream()
                .filter(item -> item.requestId() == requestId)
                .findFirst()
                .orElseThrow(() -> new AssertionError("未找到申请对应的个人授权"));
    }

    private static Session session(String username) throws Exception {
        try (Connection connection = database.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT id, username FROM users WHERE username = ?")) {
            statement.setString(1, username);
            try (ResultSet rows = statement.executeQuery()) {
                Assumptions.assumeTrue(rows.next(),
                        "开发库缺少演示账号 " + username + "，先执行 sql/seed.sql");
                return new Session(rows.getLong("id"), rows.getString("username"));
            }
        }
    }

    private static PermissionItem firstRequestable(Session session) throws Exception {
        var items = requestService.requestablePermissions(session);
        return items.isEmpty() ? null : items.get(0);
    }

    private static int auditCount(String action, long grantId) throws Exception {
        try (Connection connection = database.openConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT COUNT(*) FROM audit_log
                     WHERE action = ? AND target_type = 'PERSONAL_GRANT' AND target_id = ?
                     """)) {
            statement.setString(1, action);
            statement.setString(2, Long.toString(grantId));
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }
}
