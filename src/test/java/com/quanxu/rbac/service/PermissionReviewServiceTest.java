package com.quanxu.rbac.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.quanxu.rbac.config.Database;
import com.quanxu.rbac.dao.PermissionDao;
import com.quanxu.rbac.dao.PermissionRequestDao;
import com.quanxu.rbac.dao.PersonalGrantDao;
import com.quanxu.rbac.dao.SecurityDao;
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

class PermissionReviewServiceTest {
    private static Database database;
    private static PermissionRequestService requestService;
    private static PermissionReviewService reviewService;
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
    }

    @Test
    void approveCreatesGrantAndPermissionBecomesEffective() throws Exception {
        var alice = session("demo_alice");
        var admin = session("demo_admin");
        var permission = firstRequestable(alice);
        Assumptions.assumeTrue(permission != null, "演示账号没有可申请的权限项，跳过");

        long requestId = requestService.submit(alice, permission.id(), "审批通过流程验证");
        createdRequestIds.add(requestId);
        assertTrue(requestService.myRequests(alice).stream()
                .anyMatch(item -> item.id() == requestId && "PENDING".equals(item.status())));

        reviewService.approve(admin, requestId, null);

        var approved = requestService.myRequests(alice).stream()
                .filter(item -> item.id() == requestId).findFirst().orElseThrow();
        assertEquals("APPROVED", approved.status());
        assertNotNull(approved.reviewedAt());
        assertEquals(1, grantCount(requestId));
        assertTrue(permissionService.effectivePermissions(alice).contains(permission.code()),
                "审批通过后个人授权应生效");
        assertEquals(1, auditCount("REQUEST_APPROVED", requestId));

        assertThrows(IllegalArgumentException.class, () -> reviewService.approve(admin, requestId, null));
        assertEquals(1, grantCount(requestId), "重复审批不应生成第二份授权");
    }

    @Test
    void rejectUpdatesStatusWithoutGrant() throws Exception {
        var alice = session("demo_alice");
        var admin = session("demo_admin");
        var permission = firstRequestable(alice);
        Assumptions.assumeTrue(permission != null, "演示账号没有可申请的权限项，跳过");

        long requestId = requestService.submit(alice, permission.id(), "审批拒绝流程验证");
        createdRequestIds.add(requestId);

        reviewService.reject(admin, requestId);

        var rejected = requestService.myRequests(alice).stream()
                .filter(item -> item.id() == requestId).findFirst().orElseThrow();
        assertEquals("REJECTED", rejected.status());
        assertEquals(0, grantCount(requestId));
        assertEquals(1, auditCount("REQUEST_REJECTED", requestId));
    }

    @Test
    void nonReviewerCannotListOrApprove() throws Exception {
        var alice = session("demo_alice");
        var admin = session("demo_admin");
        var permission = firstRequestable(alice);
        Assumptions.assumeTrue(permission != null, "演示账号没有可申请的权限项，跳过");

        long requestId = requestService.submit(alice, permission.id(), "越权校验验证");
        createdRequestIds.add(requestId);

        assertThrows(SecurityException.class, () -> reviewService.pendingRequests(alice));
        assertThrows(SecurityException.class, () -> reviewService.approve(alice, requestId, null));
        assertEquals(0, grantCount(requestId));
    }

    @Test
    void expiredGrantTimeIsRejected() throws Exception {
        var alice = session("demo_alice");
        var admin = session("demo_admin");
        var permission = firstRequestable(alice);
        Assumptions.assumeTrue(permission != null, "演示账号没有可申请的权限项，跳过");

        long requestId = requestService.submit(alice, permission.id(), "到期时间校验");
        createdRequestIds.add(requestId);

        var past = LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1);
        assertThrows(IllegalArgumentException.class, () -> reviewService.approve(admin, requestId, past));
        assertTrue(requestService.myRequests(alice).stream()
                .anyMatch(item -> item.id() == requestId && "PENDING".equals(item.status())));
    }

    @AfterEach
    void cleanUp() throws Exception {
        if (createdRequestIds.isEmpty()) {
            return;
        }
        try (Connection connection = database.openConnection()) {
            for (long requestId : createdRequestIds) {
                try (PreparedStatement grants = connection.prepareStatement(
                        "DELETE FROM personal_grant WHERE request_id = ?")) {
                    grants.setLong(1, requestId);
                    grants.executeUpdate();
                }
                try (PreparedStatement audits = connection.prepareStatement("""
                        DELETE FROM audit_log
                        WHERE target_type = 'PERMISSION_REQUEST' AND target_id = ?
                        """)) {
                    audits.setString(1, Long.toString(requestId));
                    audits.executeUpdate();
                }
                try (PreparedStatement requests = connection.prepareStatement(
                        "DELETE FROM permission_request WHERE id = ?")) {
                    requests.setLong(1, requestId);
                    requests.executeUpdate();
                }
            }
        } finally {
            createdRequestIds.clear();
        }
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

    private static com.quanxu.rbac.model.PermissionItem firstRequestable(Session session) throws Exception {
        var items = requestService.requestablePermissions(session);
        return items.isEmpty() ? null : items.get(0);
    }

    private static int grantCount(long requestId) throws Exception {
        try (Connection connection = database.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM personal_grant WHERE request_id = ?")) {
            statement.setLong(1, requestId);
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }

    private static int auditCount(String action, long requestId) throws Exception {
        try (Connection connection = database.openConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT COUNT(*) FROM audit_log
                     WHERE action = ? AND target_type = 'PERMISSION_REQUEST' AND target_id = ?
                     """)) {
            statement.setString(1, action);
            statement.setString(2, Long.toString(requestId));
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }
}
