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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("角色与权限配置")
class RoleServiceTest {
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
    @DisplayName("新增角色时编码归一为大写")
    void createRoleNormalizesCode() throws Exception {
        long id = fixture.roles.createRole(admin, " auditor ", "审计员");
        assertTrue(id > 0);
        List<com.quanxu.rbac.model.Role> roles = fixture.roles.list(admin);
        assertTrue(roles.stream().anyMatch(role -> role.code().equals("AUDITOR")
                && role.name().equals("审计员")));
    }

    @Test
    @DisplayName("新增同码角色被拒绝，库里只保留一条")
    void duplicateRoleCodeRejected() throws Exception {
        fixture.roles.createRole(admin, "AUDITOR", "审计员");
        var failure = assertThrows(IllegalArgumentException.class,
                () -> fixture.roles.createRole(admin, "auditor", "另一个审计员"));
        assertEquals("角色编码已存在。", failure.getMessage());
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM role WHERE code = 'AUDITOR'"));
    }

    @ParameterizedTest(name = "非法编码 \"{0}\" 被拒绝")
    @ValueSource(strings = {"1ABC", "A", "BAD CODE", "", "角色"})
    @DisplayName("非法角色编码被拒绝")
    void invalidRoleCodeRejected(String code) {
        assertThrows(IllegalArgumentException.class,
                () -> fixture.roles.createRole(admin, code, "名称"));
    }

    @Test
    @DisplayName("删除未被引用的角色成功")
    void deleteUnreferencedRoleSucceeds() throws Exception {
        long id = fixture.roles.createRole(admin, "TEMP_ROLE", "临时角色");
        fixture.roles.deleteRole(admin, id);
        assertEquals(0, fixture.count("SELECT COUNT(*) FROM role WHERE id = " + id));
    }

    @Test
    @DisplayName("删除被用户引用的角色被拒绝，角色仍在")
    void deleteReferencedRoleRejected() throws Exception {
        long userId = fixture.count("SELECT COUNT(*) FROM role WHERE id = 2");
        assertEquals(1, userId);
        var failure = assertThrows(IllegalStateException.class,
                () -> fixture.roles.deleteRole(admin, 2));
        assertTrue(failure.getMessage().contains("不能删除"));
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM role WHERE id = 2"));
    }

    @Test
    @DisplayName("配置角色权限后可以读回")
    void replacePermissionsPersists() throws Exception {
        Set<Long> wanted = Set.of(1L, 5L);
        fixture.roles.replacePermissions(admin, 2, wanted);
        assertEquals(wanted, fixture.roles.permissionIdsOf(admin, 2));
    }

    @Test
    @DisplayName("批量配置含无效权限项时整笔回滚，原配置不变")
    void unknownPermissionRollsBackWholeBatch() throws Exception {
        fixture.roles.replacePermissions(admin, 2, Set.of(1L));
        var failure = assertThrows(IllegalArgumentException.class,
                () -> fixture.roles.replacePermissions(admin, 2, Set.of(1L, 5L, 9999L)));
        assertEquals("包含不存在的权限项。", failure.getMessage());
        assertEquals(Set.of(1L), fixture.roles.permissionIdsOf(admin, 2),
                "失败的批量配置不能留下半套变更");
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM role_permission WHERE role_id = 2"));
    }

    @Test
    @DisplayName("清空角色权限")
    void clearPermissionsRemovesAll() throws Exception {
        fixture.roles.replacePermissions(admin, 2, Set.of(1L, 5L));
        assertEquals(Set.of(1L, 5L), fixture.roles.permissionIdsOf(admin, 2));

        fixture.roles.replacePermissions(admin, 2, Set.of());
        assertEquals(Set.of(), fixture.roles.permissionIdsOf(admin, 2));
        assertEquals(0, fixture.count("SELECT COUNT(*) FROM role_permission WHERE role_id = 2"));
    }

    @Test
    @DisplayName("管理员清空自己所属角色的权限后会立刻失去该权限（自锁风险）")
    void clearingOwnRolePermissionsLocksAdminOut() throws Exception {
        fixture.roles.replacePermissions(admin, 1, Set.of());
        admin.logout();
        Session lockedOut = fixture.admin();
        assertThrows(SecurityException.class, () -> fixture.roles.list(lockedOut),
                "角色 1 不再提供 ROLE_MANAGE，管理员应被业务层拒绝");
    }

    @Test
    @DisplayName("对不存在的角色配置权限被拒绝")
    void missingRoleRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> fixture.roles.replacePermissions(admin, 9999, Set.of(1L)));
    }

    @Test
    @DisplayName("没有 ROLE_MANAGE 的普通账号被拒绝")
    void configurationRequiresRoleManagePermission() throws Exception {
        Session alice = fixture.alice();
        assertThrows(SecurityException.class, () -> fixture.roles.createRole(alice, "HACKER", "越权"));
        assertThrows(SecurityException.class,
                () -> fixture.roles.replacePermissions(alice, 2, Set.of(5L)));
        // USER 角色在种子数据中固有 REQUEST_SUBMIT，越权配置不应把 USER_MANAGE(5) 写进去。
        assertEquals(0, fixture.count(
                "SELECT COUNT(*) FROM role_permission WHERE role_id = 2 AND permission_id = 5"));
    }
}
