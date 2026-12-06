package com.quanxu.rbac.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.quanxu.rbac.Fixture;
import com.quanxu.rbac.service.Session;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 复现评审指出的竞态：切换选中行后、新数据回来之前按保存，
 * 不能把上一行（账号/角色）的勾选写给当前行。
 */
@DisplayName("面板切换竞态")
class AdminPanelRaceTest {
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
    @DisplayName("切换账号后立即保存不会写入上一个账号的角色")
    void assignmentPanelIgnoresSaveWhileSwitchingUser() throws Exception {
        var panel = onEdt(() -> new AssignmentPanel(admin, fixture.assignments));
        waitUntil(() -> onEdt(panel::saveButton).isEnabled(), "初始账号的角色应加载完成");

        long bobId = fixture.userId("demo_bob");
        int bobRow = onEdt(() -> rowOf(panel.userTable(), "demo_bob"));

        // 同一个 EDT 事件内完成“切换到 Bob”和“立刻点保存”，
        // 此时 Bob 的角色还没回来，保存必须被挡下。
        String status = onEdt(() -> {
            panel.userTable().setRowSelectionInterval(bobRow, bobRow);
            assertTrue(!panel.saveButton().isEnabled(), "切到 Bob 后、数据回来前保存按钮应禁用");
            panel.saveRoles();
            return panel.statusText();
        });
        assertTrue(status.contains("仍在加载"), "应提示数据尚未就绪，实际提示：" + status);

        Thread.sleep(1500);
        assertEquals(Set.of(2L), fixture.assignments.roleIdsOf(admin, bobId),
                "Bob 的角色不能被上一个账号的旧勾选覆盖");
    }

    @Test
    @DisplayName("切换角色后立即保存不会写入上一个角色的权限")
    void rolePanelIgnoresSaveWhileSwitchingRole() throws Exception {
        fixture.roles.replacePermissions(admin, 2, Set.of(1L));
        var panel = onEdt(() -> new RolePanel(admin, fixture.roles));
        waitUntil(() -> onEdt(panel::saveButton).isEnabled(), "初始角色的权限应加载完成");

        int userRoleRow = onEdt(() -> rowOf(panel.roleTable(), "USER"));

        String status = onEdt(() -> {
            panel.roleTable().setRowSelectionInterval(userRoleRow, userRoleRow);
            assertTrue(!panel.saveButton().isEnabled(), "切到 USER 后、权限回来前保存按钮应禁用");
            panel.savePermissions();
            return panel.statusText();
        });
        assertTrue(status.contains("仍在加载"), "应提示数据尚未就绪，实际提示：" + status);

        Thread.sleep(1500);
        assertEquals(Set.of(1L), fixture.roles.permissionIdsOf(admin, 2),
                "USER 角色的权限不能被 ADMIN 角色的旧勾选覆盖");
    }

    @Test
    @DisplayName("加载完成后保存属于当前选中项")
    void saveTargetsCurrentSelectionAfterLoad() throws Exception {
        var panel = onEdt(() -> new AssignmentPanel(admin, fixture.assignments));
        waitUntil(() -> onEdt(panel::saveButton).isEnabled(), "初始账号的角色应加载完成");

        long bobId = fixture.userId("demo_bob");
        int bobRow = onEdt(() -> rowOf(panel.userTable(), "demo_bob"));
        onEdt(() -> {
            panel.userTable().setRowSelectionInterval(bobRow, bobRow);
            return null;
        });
        waitUntil(() -> onEdt(panel::saveButton).isEnabled(), "Bob 的角色应加载完成");

        assertEquals(bobId, onEdt(panel::loadedUserId), "加载完成后的数据必须属于当前选中的账号");
        onEdt(() -> {
            panel.saveRoles();
            return null;
        });
        Thread.sleep(1500);
        assertEquals(Set.of(2L), fixture.assignments.roleIdsOf(admin, bobId),
                "Bob 本来就有普通用户角色，保存后应保持不变");
    }

    private static int rowOf(JTable table, String value) {
        for (int row = 0; row < table.getRowCount(); row++) {
            if (value.equals(table.getValueAt(row, 0))) {
                return row;
            }
        }
        throw new IllegalStateException("表格中找不到 " + value);
    }

    private static <T> T onEdt(Callable<T> operation) throws Exception {
        var reference = new AtomicReference<T>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                reference.set(operation.call());
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
        });
        return reference.get();
    }

    private static void waitUntil(Callable<Boolean> condition, String message) throws Exception {
        long deadline = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < deadline) {
            if (Boolean.TRUE.equals(condition.call())) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("等待超时：" + message);
    }
}
