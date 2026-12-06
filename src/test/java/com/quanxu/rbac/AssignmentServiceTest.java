package com.quanxu.rbac;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.quanxu.rbac.service.Session;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("用户角色分配")
class AssignmentServiceTest {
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
    @DisplayName("同一角色重复提交只留一条关联")
    void repeatedRoleAssignmentKeepsSingleRow() throws Exception {
        long aliceId = fixture.userId("demo_alice");
        fixture.assignments.replaceUserRoles(admin, aliceId, List.of(2L, 2L, 2L));
        assertEquals(1, fixture.count(
                "SELECT COUNT(*) FROM user_role WHERE user_id = " + aliceId + " AND role_id = 2"));
        assertEquals(1, fixture.count(
                "SELECT COUNT(*) FROM user_role WHERE user_id = " + aliceId));
        assertEquals(Set.of(2L), fixture.assignments.roleIdsOf(admin, aliceId));
    }

    @Test
    @DisplayName("两位用户分配同一角色后权限集合相同")
    void twoUsersWithSameRoleSharePermissions() throws Exception {
        long aliceId = fixture.userId("demo_alice");
        long bobId = fixture.userId("demo_bob");
        fixture.assignments.replaceUserRoles(admin, aliceId, Set.of(2L));
        fixture.assignments.replaceUserRoles(admin, bobId, Set.of(2L));

        assertEquals(fixture.permissionsOf(fixture.alice()), fixture.permissionsOf(fixture.login(
                "demo_bob", Fixture.DEMO_PASSWORD)));
    }

    @Test
    @DisplayName("批量分配含无效角色时整笔回滚")
    void unknownRoleRollsBackWholeBatch() throws Exception {
        long aliceId = fixture.userId("demo_alice");
        fixture.assignments.replaceUserRoles(admin, aliceId, Set.of(2L));
        var failure = assertThrows(IllegalArgumentException.class,
                () -> fixture.assignments.replaceUserRoles(admin, aliceId, List.of(1L, 9999L)));
        assertEquals("包含不存在的角色。", failure.getMessage());
        assertEquals(Set.of(2L), fixture.assignments.roleIdsOf(admin, aliceId),
                "失败的批量分配不能留下半套变更");
        assertEquals(1, fixture.count(
                "SELECT COUNT(*) FROM user_role WHERE user_id = " + aliceId));
    }

    @Test
    @DisplayName("没有 ROLE_ASSIGN 的账号被拒绝，关联表不变")
    void assignmentRequiresRoleAssignPermission() throws Exception {
        Session alice = fixture.alice();
        long bobId = fixture.userId("demo_bob");
        assertThrows(SecurityException.class,
                () -> fixture.assignments.replaceUserRoles(alice, bobId, List.of(1L)));
        assertEquals(Set.of(2L), fixture.assignments.roleIdsOf(admin, bobId));
    }

    @Test
    @DisplayName("目标用户不存在被拒绝")
    void missingUserRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> fixture.assignments.replaceUserRoles(admin, 9999, List.of(1L)));
    }

    @Test
    @DisplayName("清空角色后用户不再拥有角色权限")
    void clearingRolesRemovesRolePermissions() throws Exception {
        long aliceId = fixture.userId("demo_alice");
        fixture.assignments.replaceUserRoles(admin, aliceId, Set.of(1L));
        assertTrue(fixture.permissionsOf(fixture.alice()).contains("USER_MANAGE"));

        fixture.assignments.replaceUserRoles(admin, aliceId, Set.of());
        assertEquals(Set.of(), fixture.assignments.roleIdsOf(admin, aliceId));
        assertTrue(fixture.permissionsOf(fixture.alice()).isEmpty());
    }

    @Test
    @DisplayName("分配后写审计日志，并可按账号读回当前角色")
    void assignmentWritesAuditAndReadsBack() throws Exception {
        long bobId = fixture.userId("demo_bob");
        fixture.assignments.replaceUserRoles(admin, bobId, Set.of(1L, 2L));
        assertEquals(Set.of(1L, 2L), fixture.assignments.roleIdsOf(admin, bobId));
        assertTrue(fixture.count("SELECT COUNT(*) FROM audit_log WHERE action = 'USER_ROLE_SET'"
                + " AND target_id = '" + bobId + "'") >= 1);
    }
}
