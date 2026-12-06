package com.quanxu.rbac;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.quanxu.rbac.model.PermissionGroup;
import com.quanxu.rbac.model.PermissionItem;
import com.quanxu.rbac.service.Session;
import java.sql.Connection;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("权限组与权限项维护")
class PermissionCatalogServiceTest {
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

    private long permissionId(String code) throws Exception {
        try (Connection connection = fixture.database.openConnection()) {
            return fixture.permissionDao.permissions(connection).stream()
                    .filter(item -> item.code().equals(code))
                    .map(PermissionItem::id)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("找不到权限 " + code));
        }
    }

    @Test
    @DisplayName("新增权限组与权限项后，角色页面可直接勾选")
    void newGroupAndPermissionAppearInRoleCatalog() throws Exception {
        long groupId = fixture.catalog.createGroup(admin, " finance ", "财务");
        long permissionId = fixture.catalog.createPermission(admin, groupId, "finance_report", "财务报表");

        assertTrue(permissionId > 0);
        var catalog = fixture.roles.catalog(admin);
        assertTrue(catalog.groups().stream().anyMatch(group -> group.code().equals("FINANCE")),
                "组编码应归一为大写");
        var created = catalog.items().stream()
                .filter(item -> item.code().equals("FINANCE_REPORT"))
                .findFirst()
                .orElseThrow();
        assertEquals(groupId, created.groupId(), "权限项应归到新建的组下");
        assertEquals("财务报表", created.name());

        // 角色页面能把新权限项授给角色，并立刻出现在有效权限里
        fixture.roles.replacePermissions(admin, 2, java.util.Set.of(permissionId));
        assertTrue(fixture.permissionsOf(fixture.alice()).contains("FINANCE_REPORT"));
    }

    @Test
    @DisplayName("重复的组编码与权限编码被拒绝，库里不新增")
    void duplicateCodesRejected() throws Exception {
        long groupId = fixture.catalog.createGroup(admin, "FINANCE", "财务");
        int groupsBefore = fixture.count("SELECT COUNT(*) FROM permission_group");

        var groupFailure = assertThrows(IllegalArgumentException.class,
                () -> fixture.catalog.createGroup(admin, "finance", "另一个财务组"));
        assertEquals("权限组编码已存在。", groupFailure.getMessage());
        assertEquals(groupsBefore, fixture.count("SELECT COUNT(*) FROM permission_group"));

        fixture.catalog.createPermission(admin, groupId, "FINANCE_REPORT", "财务报表");
        int permissionsBefore = fixture.count("SELECT COUNT(*) FROM permission");
        var permissionFailure = assertThrows(IllegalArgumentException.class,
                () -> fixture.catalog.createPermission(admin, groupId, "finance_report", "重复编码"));
        assertEquals("权限编码已存在。", permissionFailure.getMessage());
        assertEquals(permissionsBefore, fixture.count("SELECT COUNT(*) FROM permission"));
    }

    @Test
    @DisplayName("给权限项选择不存在的组被拒绝且不写入")
    void permissionWithMissingGroupRejected() throws Exception {
        int before = fixture.count("SELECT COUNT(*) FROM permission");
        var failure = assertThrows(IllegalArgumentException.class,
                () -> fixture.catalog.createPermission(admin, 9999, "ORPHAN_PERMISSION", "孤儿权限"));
        assertEquals("目标权限组不存在。", failure.getMessage());
        assertEquals(before, fixture.count("SELECT COUNT(*) FROM permission"));
    }

    @Test
    @DisplayName("名称空白或编码格式非法被拒绝")
    void blankNameAndBadCodeRejected() throws Exception {
        assertThrows(IllegalArgumentException.class,
                () -> fixture.catalog.createGroup(admin, "BLANK", "   "));
        assertThrows(IllegalArgumentException.class,
                () -> fixture.catalog.createGroup(admin, "1BAD", "非法编码"));
        long groupId = fixture.catalog.createGroup(admin, "OPS", "运维");
        assertThrows(IllegalArgumentException.class,
                () -> fixture.catalog.createPermission(admin, groupId, "OK_CODE", "  "));
    }

    @Test
    @DisplayName("删除被角色或菜单引用的权限项被拒绝，关联与历史可查")
    void deleteReferencedPermissionRejected() throws Exception {
        long demoAccess = permissionId("DEMO_ACCESS");
        int before = fixture.count("SELECT COUNT(*) FROM permission");

        var failure = assertThrows(IllegalStateException.class,
                () -> fixture.catalog.deletePermission(admin, demoAccess));
        assertTrue(failure.getMessage().contains("关联角色"), "应说明角色引用：" + failure.getMessage());
        assertTrue(failure.getMessage().contains("菜单"), "应说明菜单引用：" + failure.getMessage());
        assertEquals(before, fixture.count("SELECT COUNT(*) FROM permission"));
        assertEquals(1, fixture.count("SELECT COUNT(*) FROM menu WHERE route = 'demo.access'"),
                "菜单仍在，未被级联删除");
    }

    @Test
    @DisplayName("删除被权限申请引用的权限项被拒绝，历史记录保留")
    void deletePermissionReferencedByRequestRejected() throws Exception {
        long groupId = fixture.catalog.createGroup(admin, "TEMP_GROUP", "临时");
        long permissionId = fixture.catalog.createPermission(admin, groupId, "TEMP_APPLY", "临时可申请");
        fixture.exec("""
                INSERT INTO permission_request
                    (applicant_id, permission_id, status, reason, submitted_at)
                VALUES (2, %d, 'PENDING', '测试申请', UTC_TIMESTAMP(6))
                """.formatted(permissionId));

        var failure = assertThrows(IllegalStateException.class,
                () -> fixture.catalog.deletePermission(admin, permissionId));
        assertTrue(failure.getMessage().contains("权限申请"),
                "应说明申请引用：" + failure.getMessage());
        assertEquals(1, fixture.count(
                "SELECT COUNT(*) FROM permission_request WHERE permission_id = " + permissionId));
        assertEquals(1, fixture.count(
                "SELECT COUNT(*) FROM permission WHERE id = " + permissionId));
    }

    @Test
    @DisplayName("删除未被引用的权限项成功")
    void deleteUnreferencedPermissionSucceeds() throws Exception {
        long groupId = fixture.catalog.createGroup(admin, "TEMP_GROUP", "临时");
        long permissionId = fixture.catalog.createPermission(admin, groupId, "TEMP_UNUSED", "没人用");
        fixture.catalog.deletePermission(admin, permissionId);
        assertEquals(0, fixture.count("SELECT COUNT(*) FROM permission WHERE id = " + permissionId));
    }

    @Test
    @DisplayName("组内还有权限项时不能删除组；清空后可删")
    void deleteGroupRespectsContainedPermissions() throws Exception {
        long groupId = fixture.catalog.createGroup(admin, "TEMP_GROUP", "临时");
        long permissionId = fixture.catalog.createPermission(admin, groupId, "TEMP_ITEM", "临时项");

        var failure = assertThrows(IllegalStateException.class,
                () -> fixture.catalog.deleteGroup(admin, groupId));
        assertTrue(failure.getMessage().contains("仍有"), "应提示组内仍有权限项：" + failure.getMessage());
        assertEquals(1, fixture.count(
                "SELECT COUNT(*) FROM permission_group WHERE id = " + groupId));

        fixture.catalog.deletePermission(admin, permissionId);
        fixture.catalog.deleteGroup(admin, groupId);
        assertEquals(0, fixture.count(
                "SELECT COUNT(*) FROM permission_group WHERE id = " + groupId));
    }

    @Test
    @DisplayName("权限组改名后编码不变")
    void renameGroupKeepsCode() throws Exception {
        long groupId = fixture.catalog.createGroup(admin, "OPS", "运维");
        fixture.catalog.renameGroup(admin, groupId, "运维保障");
        List<PermissionGroup> groups = fixture.catalog.groups(admin);
        var group = groups.stream().filter(item -> item.id() == groupId).findFirst().orElseThrow();
        assertEquals("OPS", group.code());
        assertEquals("运维保障", group.name());
    }

    @Test
    @DisplayName("权限项移到别的组后编码不变，仍能被申请")
    void movingPermissionKeepsCodeAndRemainsRequestable() throws Exception {
        long source = fixture.catalog.createGroup(admin, "SOURCE", "来源组");
        long target = fixture.catalog.createGroup(admin, "TARGET", "目标组");
        long permissionId = fixture.catalog.createPermission(admin, source, "MOVABLE", "可移动权限");
        fixture.exec("""
                INSERT INTO permission_request
                    (applicant_id, permission_id, status, reason, submitted_at)
                VALUES (2, %d, 'PENDING', '移组前提交', UTC_TIMESTAMP(6))
                """.formatted(permissionId));

        fixture.catalog.updatePermission(admin, permissionId, target, "可移动权限（已移组）");

        var moved = fixture.catalog.permissions(admin, target).stream()
                .filter(item -> item.id() == permissionId)
                .findFirst()
                .orElseThrow();
        assertEquals("MOVABLE", moved.code(), "编码必须保持稳定");
        assertEquals("可移动权限（已移组）", moved.name());
        assertEquals(0, fixture.catalog.permissions(admin, source).size(), "来源组已无该权限");

        // 审批同学依赖的「可申请列表」仍能按新分组找到它
        try (Connection connection = fixture.database.openConnection()) {
            var requestable = fixture.permissionDao.requestable(connection, fixture.userId("demo_alice"));
            assertTrue(requestable.stream().anyMatch(item -> item.id() == permissionId),
                    "移组后仍应出现在可申请列表中");
        }
        // 移组前的申请记录仍然指向同一个权限项
        assertEquals(1, fixture.count(
                "SELECT COUNT(*) FROM permission_request WHERE permission_id = " + permissionId));
    }

    @Test
    @DisplayName("编辑到不存在的组被拒绝")
    void moveToMissingGroupRejected() throws Exception {
        long groupId = fixture.catalog.createGroup(admin, "OPS", "运维");
        long permissionId = fixture.catalog.createPermission(admin, groupId, "OPS_ITEM", "运维项");
        assertThrows(IllegalArgumentException.class,
                () -> fixture.catalog.updatePermission(admin, permissionId, 9999, "改名"));
        assertThrows(IllegalArgumentException.class,
                () -> fixture.catalog.updatePermission(admin, 9999, groupId, "改名"));
    }

    @Test
    @DisplayName("普通用户调用维护操作被拒绝，数据无变化")
    void maintenanceRequiresPermissionManage() throws Exception {
        Session alice = fixture.alice();
        int groups = fixture.count("SELECT COUNT(*) FROM permission_group");
        int permissions = fixture.count("SELECT COUNT(*) FROM permission");

        assertThrows(SecurityException.class, () -> fixture.catalog.groups(alice));
        assertThrows(SecurityException.class,
                () -> fixture.catalog.createGroup(alice, "HACKER", "越权组"));
        assertThrows(SecurityException.class,
                () -> fixture.catalog.createPermission(alice, 1, "HACKER_PERM", "越权权限"));
        assertThrows(SecurityException.class,
                () -> fixture.catalog.deletePermission(alice, permissionId("DEMO_ACCESS")));

        assertEquals(groups, fixture.count("SELECT COUNT(*) FROM permission_group"));
        assertEquals(permissions, fixture.count("SELECT COUNT(*) FROM permission"));
    }

    @Test
    @DisplayName("维护操作写审计日志")
    void maintenanceWritesAudit() throws Exception {
        long groupId = fixture.catalog.createGroup(admin, "AUDITED", "审计组");
        long permissionId = fixture.catalog.createPermission(admin, groupId, "AUDITED_ITEM", "审计项");
        assertEquals(1, fixture.count(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'PERMISSION_GROUP_CREATE'"));
        assertEquals(1, fixture.count(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'PERMISSION_CREATE'"
                        + " AND target_id = '" + permissionId + "'"));
    }
}
