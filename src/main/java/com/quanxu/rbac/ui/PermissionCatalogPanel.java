package com.quanxu.rbac.ui;

import com.quanxu.rbac.model.PermissionGroup;
import com.quanxu.rbac.model.PermissionItem;
import com.quanxu.rbac.service.PermissionCatalogService;
import com.quanxu.rbac.service.Session;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.table.DefaultTableModel;

/** 权限目录维护：左侧权限组，右侧该组下的权限项。 */
public final class PermissionCatalogPanel extends JPanel {
    private final Session session;
    private final PermissionCatalogService catalog;
    private final DefaultTableModel groupModel = new DefaultTableModel(
            new Object[]{"编码", "名称"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable groupTable = new JTable(groupModel);
    private final DefaultTableModel permissionModel = new DefaultTableModel(
            new Object[]{"编码", "名称"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable permissionTable = new JTable(permissionModel);
    private final JLabel status = new JLabel(" ");
    private final JButton addPermission = new JButton("新增权限");
    private final JButton editPermission = new JButton("编辑权限");
    private final JButton deletePermission = new JButton("删除权限");
    private final SelectionGate gate = new SelectionGate();
    private List<PermissionGroup> groups = List.of();
    private List<PermissionItem> items = List.of();
    private Long loadedGroupId;

    public PermissionCatalogPanel(Session session, PermissionCatalogService catalog) {
        super(new BorderLayout(8, 8));
        this.session = session;
        this.catalog = catalog;
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        groupTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        groupTable.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                loadPermissionsOfSelection();
            }
        });
        permissionTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);

        var addGroup = new JButton("新增组");
        addGroup.addActionListener(event -> createGroup(addGroup));
        var renameGroup = new JButton("改名");
        renameGroup.addActionListener(event -> renameGroup(renameGroup));
        var deleteGroup = new JButton("删除组");
        deleteGroup.addActionListener(event -> deleteGroup(deleteGroup));
        var groupButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        groupButtons.add(addGroup);
        groupButtons.add(renameGroup);
        groupButtons.add(deleteGroup);

        var left = new JPanel(new BorderLayout(0, 6));
        left.add(groupButtons, BorderLayout.NORTH);
        left.add(new JScrollPane(groupTable), BorderLayout.CENTER);

        addPermission.addActionListener(event -> createPermission(addPermission));
        editPermission.addActionListener(event -> editPermission(editPermission));
        deletePermission.addActionListener(event -> deletePermission(deletePermission));
        setPermissionActionsEnabled(false);
        var permissionButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        permissionButtons.add(addPermission);
        permissionButtons.add(editPermission);
        permissionButtons.add(deletePermission);

        var right = new JPanel(new BorderLayout(0, 6));
        var rightTop = new JPanel(new BorderLayout());
        rightTop.add(new JLabel("该组下的权限项："), BorderLayout.WEST);
        rightTop.add(permissionButtons, BorderLayout.EAST);
        right.add(rightTop, BorderLayout.NORTH);
        right.add(new JScrollPane(permissionTable), BorderLayout.CENTER);

        var split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
        split.setResizeWeight(0.36);
        add(split, BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);
        setPreferredSize(new Dimension(920, 480));
        reload(null);
    }

    JTable groupTable() {
        return groupTable;
    }

    JTable permissionTable() {
        return permissionTable;
    }

    JButton addPermissionButton() {
        return addPermission;
    }

    Long loadedGroupId() {
        return loadedGroupId;
    }

    String statusText() {
        return status.getText();
    }

    private void setPermissionActionsEnabled(boolean enabled) {
        addPermission.setEnabled(enabled);
        editPermission.setEnabled(enabled);
        deletePermission.setEnabled(enabled);
    }

    private void reload(JButton trigger) {
        gate.invalidate();
        loadedGroupId = null;
        setPermissionActionsEnabled(false);
        TaskRunner.run(this, trigger, () -> catalog.groups(session), result -> {
            groups = result;
            groupModel.setRowCount(0);
            for (PermissionGroup group : groups) {
                groupModel.addRow(new Object[]{group.code(), group.name()});
            }
            if (groups.isEmpty()) {
                permissionModel.setRowCount(0);
                items = List.of();
                status.setText("当前没有权限组，请先新增。");
                return;
            }
            status.setText("共 " + groups.size() + " 个权限组。");
            groupTable.setRowSelectionInterval(0, 0);
        });
    }

    private PermissionGroup selectedGroup() {
        int index = groupTable.getSelectedRow();
        if (index < 0 || index >= groups.size()) {
            return null;
        }
        return groups.get(index);
    }

    private void loadPermissionsOfSelection() {
        PermissionGroup group = selectedGroup();
        gate.invalidate();
        loadedGroupId = null;
        setPermissionActionsEnabled(false);
        permissionModel.setRowCount(0);
        items = List.of();
        if (group == null) {
            return;
        }
        long token = gate.begin();
        TaskRunner.run(this, null, () -> catalog.permissions(session, group.id()), result -> {
            if (!gate.isCurrent(token)) {
                return;
            }
            gate.complete(token);
            loadedGroupId = group.id();
            items = result;
            permissionModel.setRowCount(0);
            for (PermissionItem item : items) {
                permissionModel.addRow(new Object[]{item.code(), item.name()});
            }
            setPermissionActionsEnabled(true);
            status.setText("权限组 " + group.code() + " 下有 " + items.size() + " 个权限项。");
        });
    }

    private void createGroup(JButton trigger) {
        var code = new JTextField();
        var name = new JTextField();
        var form = new JPanel(new GridLayout(2, 2, 8, 8));
        form.add(new JLabel("编码"));
        form.add(code);
        form.add(new JLabel("名称"));
        form.add(name);
        if (JOptionPane.showConfirmDialog(this, form, "新增权限组",
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return;
        }
        TaskRunner.run(this, trigger,
                () -> catalog.createGroup(session, code.getText(), name.getText()), id -> {
                    status.setText("权限组已创建（ID " + id + "）。");
                    reload(null);
                });
    }

    private void renameGroup(JButton trigger) {
        PermissionGroup group = selectedGroup();
        if (group == null) {
            JOptionPane.showMessageDialog(this, "请先选择一个权限组。");
            return;
        }
        String name = JOptionPane.showInputDialog(this, "新的权限组名称", group.name());
        if (name == null) {
            return;
        }
        TaskRunner.run(this, trigger, () -> {
            catalog.renameGroup(session, group.id(), name);
            return null;
        }, ignored -> {
            status.setText("权限组已改名。");
            reload(null);
        });
    }

    private void deleteGroup(JButton trigger) {
        PermissionGroup group = selectedGroup();
        if (group == null) {
            JOptionPane.showMessageDialog(this, "请先选择一个权限组。");
            return;
        }
        if (JOptionPane.showConfirmDialog(this, "删除权限组 " + group.code() + "？", "删除权限组",
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return;
        }
        TaskRunner.run(this, trigger, () -> {
            catalog.deleteGroup(session, group.id());
            return null;
        }, ignored -> {
            status.setText("权限组已删除。");
            reload(null);
        });
    }

    private void createPermission(JButton trigger) {
        PermissionGroup group = selectedGroup();
        if (group == null) {
            JOptionPane.showMessageDialog(this, "请先选择一个权限组。");
            return;
        }
        var code = new JTextField();
        var name = new JTextField();
        var form = new JPanel(new GridLayout(3, 2, 8, 8));
        form.add(new JLabel("所属组"));
        form.add(new JLabel(group.name() + "（" + group.code() + "）"));
        form.add(new JLabel("编码"));
        form.add(code);
        form.add(new JLabel("名称"));
        form.add(name);
        if (JOptionPane.showConfirmDialog(this, form, "新增权限项",
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return;
        }
        TaskRunner.run(this, trigger,
                () -> catalog.createPermission(session, group.id(), code.getText(), name.getText()),
                id -> {
                    status.setText("权限项已创建（ID " + id + "）。角色页面重新打开后即可勾选。");
                    loadPermissionsOfSelection();
                });
    }

    private PermissionItem selectedPermission() {
        int index = permissionTable.getSelectedRow();
        if (index < 0 || index >= items.size()) {
            return null;
        }
        return items.get(index);
    }

    private void editPermission(JButton trigger) {
        PermissionItem item = selectedPermission();
        if (item == null) {
            JOptionPane.showMessageDialog(this, "请先选择一个权限项。");
            return;
        }
        var name = new JTextField(item.name());
        var groupBox = new JComboBox<String>();
        for (PermissionGroup group : groups) {
            groupBox.addItem(group.code() + " · " + group.name());
            if (group.id() == item.groupId()) {
                groupBox.setSelectedIndex(groupBox.getItemCount() - 1);
            }
        }
        var form = new JPanel(new GridLayout(3, 2, 8, 8));
        form.add(new JLabel("编码（不可修改）"));
        form.add(new JLabel(item.code()));
        form.add(new JLabel("名称"));
        form.add(name);
        form.add(new JLabel("所属组"));
        form.add(groupBox);
        if (JOptionPane.showConfirmDialog(this, form, "编辑权限项",
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return;
        }
        int selectedIndex = groupBox.getSelectedIndex();
        if (selectedIndex < 0 || selectedIndex >= groups.size()) {
            return;
        }
        long groupId = groups.get(selectedIndex).id();
        TaskRunner.run(this, trigger, () -> {
            catalog.updatePermission(session, item.id(), groupId, name.getText());
            return null;
        }, ignored -> {
            status.setText("权限项已更新；编码保持不变，已有授权与申请记录不受影响。");
            loadPermissionsOfSelection();
        });
    }

    private void deletePermission(JButton trigger) {
        PermissionItem item = selectedPermission();
        if (item == null) {
            JOptionPane.showMessageDialog(this, "请先选择一个权限项。");
            return;
        }
        if (JOptionPane.showConfirmDialog(this, "删除权限项 " + item.code() + "？", "删除权限项",
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return;
        }
        TaskRunner.run(this, trigger, () -> {
            catalog.deletePermission(session, item.id());
            return null;
        }, ignored -> {
            status.setText("权限项已删除。");
            loadPermissionsOfSelection();
        });
    }
}
