package com.quanxu.rbac;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.quanxu.rbac.service.Session;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("用户管理")
class UserAdminServiceTest {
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

    @Test
    @DisplayName("列表只返回展示字段，不含密码哈希")
    void listReturnsSeedUsersWithoutPasswordHash() throws Exception {
        List<com.quanxu.rbac.model.UserRow> rows = fixture.users.search(admin, "");
        assertEquals(4, rows.size());
        for (var row : rows) {
            assertFalse(row.username().contains("pbkdf2"), "列表不应含密码哈希");
            assertFalse(row.roleNames().contains("pbkdf2"));
            assertTrue("ACTIVE".equals(row.status()) || "DISABLED".equals(row.status()),
                    "状态只应是 ACTIVE 或 DISABLED");
        }
    }

    @Test
    @DisplayName("按账号关键字过滤")
    void keywordFiltersUsers() throws Exception {
        var rows = fixture.users.search(admin, "alice");
        assertEquals(1, rows.size());
        assertEquals("demo_alice", rows.get(0).username());
    }

    @Test
    @DisplayName("新增用户后可用同一密码登录")
    void createdUserCanLogIn() throws Exception {
        long id = fixture.users.createUser(admin, "  new_student  ", "Student-2026".toCharArray());
        assertTrue(id > 0);
        var session = fixture.auth.login("new_student", "Student-2026".toCharArray());
        assertTrue(session.isPresent(), "去掉两端空格后用新账号应能登录");
        assertEquals("new_student", session.get().username());
    }

    @Test
    @DisplayName("新增同名用户被拒绝，库里只保留一条")
    void duplicateUsernameRejectedAndKeptSingle() throws Exception {
        var failure = assertThrows(IllegalArgumentException.class,
                () -> fixture.users.createUser(admin, "demo_alice", "Another-2026".toCharArray()));
        assertEquals("用户名已存在。", failure.getMessage());
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM users WHERE username = 'demo_alice'"));
        assertEquals(4, fixture.count("SELECT COUNT(*) FROM users"));
    }

    @Test
    @DisplayName("空账号或过短密码被拒绝")
    void blankUsernameAndShortPasswordRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> fixture.users.createUser(admin, "   ", "Password-2026".toCharArray()));
        assertThrows(IllegalArgumentException.class,
                () -> fixture.users.createUser(admin, "someone", "short".toCharArray()));
    }

    @Test
    @DisplayName("停用后无法登录，重新启用后可登录")
    void disableBlocksLoginAndEnableRestores() throws Exception {
        long aliceId = fixture.userId("demo_alice");
        fixture.users.setStatus(admin, aliceId, false);
        assertTrue(fixture.auth.login("demo_alice", Fixture.DEMO_PASSWORD.toCharArray()).isEmpty());

        fixture.users.setStatus(admin, aliceId, true);
        assertTrue(fixture.auth.login("demo_alice", Fixture.DEMO_PASSWORD.toCharArray()).isPresent());
    }

    @Test
    @DisplayName("不能停用自己的账号")
    void cannotDisableSelf() throws Exception {
        long adminId = fixture.userId("demo_admin");
        var failure = assertThrows(IllegalArgumentException.class,
                () -> fixture.users.setStatus(admin, adminId, false));
        assertEquals("不能停用自己的账号。", failure.getMessage());
        assertEquals("ACTIVE", fixture.users.search(admin, "demo_admin").get(0).status());
    }

    @Test
    @DisplayName("改名撞到已有账号被拒绝")
    void renameToExistingUsernameRejected() throws Exception {
        long bobId = fixture.userId("demo_bob");
        assertThrows(IllegalArgumentException.class,
                () -> fixture.users.renameUser(admin, bobId, "demo_alice"));
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM users WHERE username = 'demo_bob'"));
    }

    @Test
    @DisplayName("改名成功后旧账号名不存在")
    void renameSucceeds() throws Exception {
        long bobId = fixture.userId("demo_bob");
        fixture.users.renameUser(admin, bobId, "demo_bobby");
        assertEquals(0, fixture.count("SELECT COUNT(*) FROM users WHERE username = 'demo_bob'"));
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM users WHERE username = 'demo_bobby'"));
    }

    @Test
    @DisplayName("没有 USER_MANAGE 的普通账号被业务层拒绝")
    void searchRequiresUserManagePermission() throws Exception {
        Session alice = fixture.alice();
        assertThrows(SecurityException.class, () -> fixture.users.search(alice, ""));
        assertThrows(SecurityException.class,
                () -> fixture.users.createUser(alice, "sneaky", "Password-2026".toCharArray()));
        assertEquals(0, fixture.count("SELECT COUNT(*) FROM users WHERE username = 'sneaky'"));
    }

    @Test
    @DisplayName("退出登录后的旧会话不能继续操作")
    void staleSessionRejected() throws Exception {
        Session adminSession = fixture.admin();
        adminSession.logout();
        assertThrows(SecurityException.class, adminSession::userId);
        assertThrows(SecurityException.class, () -> fixture.users.search(adminSession, ""));
    }

    @Test
    @DisplayName("新增操作写入审计日志")
    void createWritesAudit() throws Exception {
        long before = fixture.count("SELECT COUNT(*) FROM audit_log WHERE action = 'USER_CREATE'");
        fixture.users.createUser(admin, "audited_user", "Password-2026".toCharArray());
        assertEquals(before + 1,
                fixture.count("SELECT COUNT(*) FROM audit_log WHERE action = 'USER_CREATE'"));
        assertNotEquals(0, fixture.count(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'USER_CREATE' AND result = 'SUCCESS'"));
    }
}
