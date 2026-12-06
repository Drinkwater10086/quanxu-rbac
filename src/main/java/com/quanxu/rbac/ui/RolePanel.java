package com.quanxu.rbac.ui;

import com.quanxu.rbac.model.PermissionItem;
import com.quanxu.rbac.model.Role;
import com.quanxu.rbac.service.RoleService;
import com.quanxu.rbac.service.Session;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.table.DefaultTableModel;

public final class RolePanel extends JPanel {
    private final Session session;
    private final RoleService roles;
    private final DefaultTableModel roleModel = new DefaultTableModel(
            new Object[]{"编码", "名称"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable roleTable = new JTable(roleModel);
    private final JPanel permissionBox = new JPanel();
    private final JLabel status = new JLabel(" ");
    private final JButton save = new JButton("保存权限配置");
    private final Map<Long, JCheckBox> boxes = new LinkedHashMap<>();
    private final SelectionGate gate = new SelectionGate();
    private List<Role> rows = List.of();
    private Long loadedRoleId;

    public RolePanel(Session session, RoleService roles) {
        super(new BorderLayout(8, 8));
        this.session = session;
        this.roles = roles;
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        roleTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        roleTable.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                loadPermissions();
            }
        });

        var create = new JButton("新建角色");
        create.addActionListener(event -> createRole(create));
        var rename = new JButton("重命名");
        rename.addActionListener(event -> renameRole(rename));
        var delete = new JButton("删除");
        delete.addActionListener(event -> deleteRole(delete));

        var roleButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        roleButtons.add(create);
        roleButtons.add(rename);
        roleButtons.add(delete);

        var left = new JPanel(new BorderLayout(0, 6));
        left.add(roleButtons, BorderLayout.NORTH);
        left.add(new JScrollPane(roleTable), BorderLayout.CENTER);
        left.add(status, BorderLayout.SOUTH);

        save.setEnabled(false);
        save.addActionListener(event -> savePermissions());
        var rightTop = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        rightTop.add(new JLabel("勾选该角色拥有的权限项："));
        var right = new JPanel(new BorderLayout(0, 6));
        right.add(rightTop, BorderLayout.NORTH);
        right.add(new JScrollPane(permissionBox), BorderLayout.CENTER);
        right.add(save, BorderLayout.SOUTH);

        var split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
        split.setResizeWeight(0.4);
        add(split, BorderLayout.CENTER);
        setPreferredSize(new Dimension(900, 480));
        reload(null);
    }

    JTable roleTable() {
        return roleTable;
    }

    JButton saveButton() {
        return save;
    }

    Long loadedRoleId() {
        return loadedRoleId;
    }

    String statusText() {
        return status.getText();
    }

    private void reload(JButton trigger) {
        gate.invalidate();
        loadedRoleId = null;
        save.setEnabled(false);
        TaskRunner.run(this, trigger, () -> roles.list(session), result -> {
            rows = result;
            roleModel.setRowCount(0);
            for (Role role : rows) {
                roleModel.addRow(new Object[]{role.code(), role.name()});
            }
            if (!rows.isEmpty()) {
                roleTable.setRowSelectionInterval(0, 0);
            } else {
                gate.invalidate();
                loadedRoleId = null;
                save.setEnabled(false);
                permissionBox.removeAll();
                permissionBox.revalidate();
                permissionBox.repaint();
            }
            status.setText("共 " + rows.size() + " 个角色。");
        });
    }

    private Role selectedRole() {
        int index = roleTable.getSelectedRow();
        if (index < 0 || index >= rows.size()) {
            return null;
        }
        return rows.get(index);
    }

    private void loadPermissions() {
        Role role = selectedRole();
        // 角色切换后，上一角色的勾选和在途请求一律作废。
        gate.invalidate();
        loadedRoleId = null;
        save.setEnabled(false);
        permissionBox.removeAll();
        boxes.clear();
        permissionBox.revalidate();
        permissionBox.repaint();
        if (role == null) {
            return;
        }
        long token = gate.begin();
        TaskRunner.run(this, null, () -> {
            var catalog = roles.catalog(session);
            var selected = roles.permissionIdsOf(session, role.id());
            return Map.entry(catalog, selected);
        }, result -> {
            if (!gate.isCurrent(token)) {
                return;
            }
            gate.complete(token);
            loadedRoleId = role.id();
            renderBoxes(result.getKey().groups(), result.getKey().items(), result.getValue());
            save.setEnabled(true);
        });
    }

    private void renderBoxes(List<com.quanxu.rbac.model.PermissionGroup> groups,
                             List<PermissionItem> permissions, java.util.Set<Long> selected) {
        permissionBox.removeAll();
        permissionBox.setLayout(new BoxLayout(permissionBox, BoxLayout.Y_AXIS));
        boxes.clear();
        for (var group : groups) {
            var title = new JLabel(group.name() + "（" + group.code() + "）");
            title.setBorder(BorderFactory.createEmptyBorder(8, 4, 4, 4));
            permissionBox.add(title);
            var grid = new JPanel(new GridLayout(0, 2, 6, 2));
            for (PermissionItem item : permissions) {
                if (item.groupId() != group.id()) {
                    continue;
                }
                var box = new JCheckBox(item.name() + "（" + item.code() + "）");
                box.setName(Long.toString(item.id()));
                box.setSelected(selected.contains(item.id()));
                boxes.put(item.id(), box);
                grid.add(box);
            }
            permissionBox.add(grid);
        }
        permissionBox.revalidate();
        permissionBox.repaint();
    }

    private void createRole(JButton trigger) {
        var code = new javax.swing.JTextField();
        var name = new javax.swing.JTextField();
        var form = new JPanel(new GridLayout(2, 2, 8, 8));
        form.add(new JLabel("编码"));
        form.add(code);
        form.add(new JLabel("名称"));
        form.add(name);
        if (JOptionPane.showConfirmDialog(this, form, "新建角色",
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return;
        }
        TaskRunner.run(this, trigger, () -> roles.createRole(session, code.getText(), name.getText()),
                id -> {
                    status.setText("角色已创建（ID " + id + "）。");
                    reload(null);
                });
    }

    private void renameRole(JButton trigger) {
        Role role = selectedRole();
        if (role == null) {
            JOptionPane.showMessageDialog(this, "请先选择一个角色。");
            return;
        }
        String name = JOptionPane.showInputDialog(this, "新的角色名称", role.name());
        if (name == null) {
            return;
        }
        TaskRunner.run(this, trigger, () -> {
            roles.renameRole(session, role.id(), name);
            return null;
        }, ignored -> {
            status.setText("角色已重命名。");
            reload(null);
        });
    }

    private void deleteRole(JButton trigger) {
        Role role = selectedRole();
        if (role == null) {
            JOptionPane.showMessageDialog(this, "请先选择一个角色。");
            return;
        }
        if (JOptionPane.showConfirmDialog(this, "删除角色 " + role.code() + "？", "删除",
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return;
        }
        TaskRunner.run(this, trigger, () -> {
            roles.deleteRole(session, role.id());
            return null;
        }, ignored -> {
            status.setText("角色已删除。");
            reload(null);
        });
    }

    /** 包内可见，便于测试在“加载未完成”时直接触发保存路径。 */
    void savePermissions() {
        Role role = selectedRole();
        if (role == null) {
            status.setText("请先选择角色。");
            return;
        }
        if (!gate.isFresh() || !Long.valueOf(role.id()).equals(loadedRoleId)) {
            status.setText("该角色的权限仍在加载，请稍后再保存。");
            return;
        }
        var selected = new LinkedHashSet<Long>();
        boxes.forEach((id, box) -> {
            if (box.isSelected()) {
                selected.add(id);
            }
        });
        TaskRunner.run(this, save, () -> {
            roles.replacePermissions(session, role.id(), new ArrayList<>(selected));
            return null;
        }, ignored -> status.setText("已保存 " + selected.size() + " 项权限，"
                + "相关账号刷新菜单后生效。"));
    }
}
