package com.quanxu.rbac.ui;

import com.quanxu.rbac.model.Role;
import com.quanxu.rbac.model.UserRow;
import com.quanxu.rbac.service.AssignmentService;
import com.quanxu.rbac.service.Session;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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

public final class AssignmentPanel extends JPanel {
    private final Session session;
    private final AssignmentService assignments;
    private final DefaultTableModel userModel = new DefaultTableModel(
            new Object[]{"账号", "状态", "角色"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable userTable = new JTable(userModel);
    private final JPanel roleBox = new JPanel();
    private final JLabel status = new JLabel(" ");
    private final JButton save = new JButton("保存角色分配");
    private final Map<Long, JCheckBox> boxes = new LinkedHashMap<>();
    private final SelectionGate gate = new SelectionGate();
    private List<UserRow> users = List.of();
    private List<Role> roles = List.of();
    private Long loadedUserId;

    public AssignmentPanel(Session session, AssignmentService assignments) {
        super(new BorderLayout(8, 8));
        this.session = session;
        this.assignments = assignments;
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        userTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        userTable.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                loadRolesOfSelection();
            }
        });

        var reload = new JButton("刷新账号");
        reload.addActionListener(event -> loadUsers(reload));
        var userTop = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        userTop.add(reload);
        var left = new JPanel(new BorderLayout(0, 6));
        left.add(userTop, BorderLayout.NORTH);
        left.add(new JScrollPane(userTable), BorderLayout.CENTER);

        roleBox.setLayout(new BoxLayout(roleBox, BoxLayout.Y_AXIS));
        save.setEnabled(false);
        save.addActionListener(event -> saveRoles());
        var right = new JPanel(new BorderLayout(0, 6));
        right.add(new JLabel("为该账号勾选角色："), BorderLayout.NORTH);
        right.add(new JScrollPane(roleBox), BorderLayout.CENTER);
        right.add(save, BorderLayout.SOUTH);

        var split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
        split.setResizeWeight(0.55);
        add(split, BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);
        setPreferredSize(new Dimension(900, 480));
        loadUsers(null);
    }

    JTable userTable() {
        return userTable;
    }

    JButton saveButton() {
        return save;
    }

    Long loadedUserId() {
        return loadedUserId;
    }

    String statusText() {
        return status.getText();
    }

    private void loadUsers(JButton trigger) {
        // 列表整体刷新会让旧的选中失效，先关掉保存，避免刷新途中误存。
        gate.invalidate();
        loadedUserId = null;
        save.setEnabled(false);
        TaskRunner.run(this, trigger, () -> {
            var userRows = assignments.assignableUsers(session, "");
            var roleRows = assignments.assignableRoles(session);
            return Map.entry(userRows, roleRows);
        }, result -> {
            users = result.getKey();
            roles = result.getValue();
            userModel.setRowCount(0);
            for (UserRow user : users) {
                userModel.addRow(new Object[]{user.username(), user.active() ? "启用" : "停用",
                        user.roleNames()});
            }
            roleBox.removeAll();
            boxes.clear();
            for (Role role : roles) {
                var box = new JCheckBox(role.name() + "（" + role.code() + "）");
                box.setSelected(false);
                box.setEnabled(false);
                boxes.put(role.id(), box);
                roleBox.add(box);
            }
            roleBox.revalidate();
            roleBox.repaint();
            if (users.isEmpty()) {
                gate.invalidate();
                loadedUserId = null;
                save.setEnabled(false);
                status.setText("当前没有可分配的账号。");
                return;
            }
            status.setText("共 " + users.size() + " 个账号、" + roles.size() + " 个角色。");
            userTable.setRowSelectionInterval(0, 0);
        });
    }

    private UserRow selectedUser() {
        int index = userTable.getSelectedRow();
        if (index < 0 || index >= users.size()) {
            return null;
        }
        return users.get(index);
    }

    private void loadRolesOfSelection() {
        UserRow user = selectedUser();
        // 选中变化先关闭保存，并让上一行的在途请求作废。
        gate.invalidate();
        loadedUserId = null;
        save.setEnabled(false);
        boxes.values().forEach(box -> {
            box.setSelected(false);
            box.setEnabled(false);
        });
        if (user == null) {
            return;
        }
        long token = gate.begin();
        TaskRunner.run(this, null, () -> assignments.roleIdsOf(session, user.id()), selected -> {
            if (!gate.isCurrent(token)) {
                return;
            }
            gate.complete(token);
            loadedUserId = user.id();
            boxes.forEach((id, box) -> {
                box.setSelected(selected.contains(id));
                box.setEnabled(true);
            });
            save.setEnabled(true);
            status.setText("账号 " + user.username() + " 当前有 " + selected.size() + " 个角色。");
        });
    }

    /** 包内可见，便于测试在“加载未完成”时直接触发保存路径。 */
    void saveRoles() {
        UserRow user = selectedUser();
        if (user == null) {
            status.setText("请先选择一个账号。");
            return;
        }
        if (!gate.isFresh() || !Long.valueOf(user.id()).equals(loadedUserId)) {
            status.setText("该账号的角色仍在加载，请稍后再保存。");
            return;
        }
        var selected = new ArrayList<Long>();
        boxes.forEach((id, box) -> {
            if (box.isSelected()) {
                selected.add(id);
            }
        });
        TaskRunner.run(this, save, () -> {
            assignments.replaceUserRoles(session, user.id(), selected);
            return null;
        }, ignored -> {
            status.setText("已为 " + user.username() + " 保存 " + selected.size() + " 个角色。");
            loadUsers(null);
        });
    }
}
