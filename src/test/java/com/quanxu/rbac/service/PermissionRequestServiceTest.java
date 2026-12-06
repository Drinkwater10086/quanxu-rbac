package com.quanxu.rbac.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.quanxu.rbac.config.Database;
import com.quanxu.rbac.dao.PermissionDao;
import com.quanxu.rbac.dao.PermissionRequestDao;
import com.quanxu.rbac.model.PermissionItem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 集成测试：使用 config/db.local.properties 指向的开发库。
 * 未执行 sql/schema.sql 和 sql/seed.sql 时会自动跳过，不会破坏已有数据。
 */
class PermissionRequestServiceTest {
    private static Database database;
    private static PermissionRequestService service;

    private final List<Long> createdRequestIds = new ArrayList<>();

    @BeforeAll
    static void setUp() {
        Path config = Path.of("config", "db.local.properties");
        Assumptions.assumeTrue(Files.isRegularFile(config), "缺少 config/db.local.properties，跳过集成测试");
        database = new Database(config);
        service = new PermissionRequestService(database, new PermissionDao(),
                new PermissionRequestDao(), new AuditService());
    }

    @Test
    void submitCreatesPendingRequestAndSuccessAudit() throws Exception {
        long aliceId = requireUser("demo_alice");
        var session = new Session(aliceId, "demo_alice");
        PermissionItem permission = firstRequestable(session);
        Assumptions.assumeTrue(permission != null, "演示账号没有可申请的权限项，跳过");

        long requestId = service.submit(session, permission.id(), "  申请查看审批演示数据  ");
        createdRequestIds.add(requestId);

        var row = service.myRequests(session).stream()
                .filter(item -> item.id() == requestId)
                .findFirst()
                .orElseThrow(() -> new AssertionError("提交后未在「我的申请」中找到记录"));
        assertEquals("PENDING", row.status());
        assertEquals("申请查看审批演示数据", row.reason());
        assertEquals(permission.code(), row.permissionCode());
        assertNull(row.reviewedAt());
        assertEquals(1L, countSubmittedAudit(aliceId, requestId));
    }

    @Test
    void submitRejectsBlankReasonAndUnknownPermission() throws Exception {
        long aliceId = requireUser("demo_alice");
        var session = new Session(aliceId, "demo_alice");
        int before = countSubmittedAuditByActor(aliceId);

        assertThrows(IllegalArgumentException.class, () -> service.submit(session, 1L, "   "));
        assertThrows(IllegalArgumentException.class, () -> service.submit(session, 999_999L, "有效理由"));

        assertEquals(before, countSubmittedAuditByActor(aliceId), "失败提交不应写入成功审计");
    }

    @Test
    void myRequestsOnlyReturnsOwnRows() throws Exception {
        long aliceId = requireUser("demo_alice");
        long bobId = requireUser("demo_bob");
        var alice = new Session(aliceId, "demo_alice");
        var bob = new Session(bobId, "demo_bob");
        PermissionItem permission = firstRequestable(alice);
        Assumptions.assumeTrue(permission != null, "演示账号没有可申请的权限项，跳过");

        long requestId = service.submit(alice, permission.id(), "隔离验证：只应出现在申请人列表");
        createdRequestIds.add(requestId);

        assertTrue(service.myRequests(alice).stream().anyMatch(item -> item.id() == requestId));
        assertTrue(service.myRequests(bob).stream().noneMatch(item -> item.id() == requestId));
    }

    @AfterEach
    void cleanUp() throws Exception {
        if (createdRequestIds.isEmpty()) {
            return;
        }
        try (Connection connection = database.openConnection()) {
            for (long requestId : createdRequestIds) {
                try (PreparedStatement audit = connection.prepareStatement("""
                        DELETE FROM audit_log
                        WHERE action = ? AND target_type = 'PERMISSION_REQUEST' AND target_id = ?
                        """)) {
                    audit.setString(1, PermissionRequestService.ACTION_SUBMITTED);
                    audit.setString(2, Long.toString(requestId));
                    audit.executeUpdate();
                }
                try (PreparedStatement request = connection.prepareStatement(
                        "DELETE FROM permission_request WHERE id = ?")) {
                    request.setLong(1, requestId);
                    request.executeUpdate();
                }
            }
        } finally {
            createdRequestIds.clear();
        }
    }

    private static long requireUser(String username) throws Exception {
        try (Connection connection = database.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT id FROM users WHERE username = ?")) {
            statement.setString(1, username);
            try (ResultSet rows = statement.executeQuery()) {
                Assumptions.assumeTrue(rows.next(),
                        "开发库缺少演示账号 " + username + "，先执行 sql/seed.sql");
                return rows.getLong(1);
            }
        }
    }

    private static PermissionItem firstRequestable(Session session) throws Exception {
        var items = service.requestablePermissions(session);
        return items.isEmpty() ? null : items.get(0);
    }

    private static long countSubmittedAudit(long actorId, long requestId) throws Exception {
        try (Connection connection = database.openConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT COUNT(*) FROM audit_log
                     WHERE actor_id = ? AND action = ? AND target_type = 'PERMISSION_REQUEST'
                       AND target_id = ? AND result = 'SUCCESS'
                     """)) {
            statement.setLong(1, actorId);
            statement.setString(2, PermissionRequestService.ACTION_SUBMITTED);
            statement.setString(3, Long.toString(requestId));
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getLong(1);
            }
        }
    }

    private static int countSubmittedAuditByActor(long actorId) throws Exception {
        try (Connection connection = database.openConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT COUNT(*) FROM audit_log
                     WHERE actor_id = ? AND action = ? AND result = 'SUCCESS'
                     """)) {
            statement.setLong(1, actorId);
            statement.setString(2, PermissionRequestService.ACTION_SUBMITTED);
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }
}
