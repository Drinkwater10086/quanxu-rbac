package com.quanxu.rbac.ui;

import com.quanxu.rbac.model.UserRow;
import com.quanxu.rbac.service.Session;
import com.quanxu.rbac.service.UserAdminService;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.table.DefaultTableModel;

public final class UserPanel extends JPanel {
    private final Session session;
    private final UserAdminService users;
    private final DefaultTableModel model = new DefaultTableModel(
            new Object[]{"账号", "状态", "角色"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable table = new JTable(model);
    private final JTextField keyword = new JTextField(16);
    private final JLabel status = new JLabel(" ");
    private List<UserRow> rows = List.of();

    public UserPanel(Session session, UserAdminService users) {
        super(new BorderLayout(8, 8));
        this.session = session;
        this.users = users;
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getColumnModel().getColumn(0).setPreferredWidth(200);

        var search = new JButton("查询");
        search.addActionListener(event -> reload(search));
        keyword.addActionListener(event -> search.doClick());

        var add = new JButton("新增用户");
        add.addActionListener(event -> addUser(add));
        var rename = new JButton("修改账号名");
        rename.addActionListener(event -> renameUser(rename));
        var enable = new JButton("启用");
        enable.addActionListener(event -> changeStatus(enable, true));
        var disable = new JButton("停用");
        disable.addActionListener(event -> changeStatus(disable, false));

        var actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        actions.add(add);
        actions.add(rename);
        actions.add(enable);
        actions.add(disable);

        var top = new JPanel(new BorderLayout(8, 0));
        var query = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        query.add(new JLabel("账号包含"));
        query.add(keyword);
        query.add(search);
        top.add(query, BorderLayout.WEST);
        top.add(actions, BorderLayout.EAST);

        var bottom = new JPanel(new BorderLayout());
        bottom.add(status, BorderLayout.WEST);

        add(top, BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
        setPreferredSize(new Dimension(880, 460));
        reload(null);
    }

    private void reload(JButton trigger) {
        TaskRunner.run(this, trigger, () -> users.search(session, keyword.getText()), result -> {
            rows = result;
            model.setRowCount(0);
            for (UserRow row : rows) {
                model.addRow(new Object[]{row.username(), row.active() ? "启用" : "停用",
                        row.roleNames()});
            }
            status.setText("共 " + rows.size() + " 个账号。");
        });
    }

    private UserRow selected() {
        int index = table.getSelectedRow();
        if (index < 0 || index >= rows.size()) {
            JOptionPane.showMessageDialog(this, "请先选择一个账号。", "提示",
                    JOptionPane.INFORMATION_MESSAGE);
            return null;
        }
        return rows.get(index);
    }

    private void addUser(JButton trigger) {
        var name = new JTextField();
        var password = new JPasswordField();
        var form = new JPanel(new GridLayout(2, 2, 8, 8));
        form.add(new JLabel("账号"));
        form.add(name);
        form.add(new JLabel("初始密码"));
        form.add(password);
        if (JOptionPane.showConfirmDialog(this, form, "新增用户",
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return;
        }
        char[] secret = password.getPassword();
        TaskRunner.run(this, trigger, () -> {
            try {
                return users.createUser(session, name.getText(), secret);
            } finally {
                java.util.Arrays.fill(secret, '\0');
            }
        }, id -> {
            status.setText("已新增账号 " + name.getText().strip() + "（ID " + id + "）。");
            reload(null);
        });
    }

    private void renameUser(JButton trigger) {
        UserRow row = selected();
        if (row == null) {
            return;
        }
        String name = JOptionPane.showInputDialog(this, "新的账号名", row.username());
        if (name == null) {
            return;
        }
        TaskRunner.run(this, trigger, () -> {
            users.renameUser(session, row.id(), name);
            return null;
        }, ignored -> {
            status.setText("账号已重命名。");
            reload(null);
        });
    }

    private void changeStatus(JButton trigger, boolean active) {
        UserRow row = selected();
        if (row == null) {
            return;
        }
        String action = active ? "启用" : "停用";
        if (JOptionPane.showConfirmDialog(this, action + "账号 " + row.username() + "？",
                action, JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return;
        }
        TaskRunner.run(this, trigger, () -> {
            users.setStatus(session, row.id(), active);
            return null;
        }, ignored -> {
            status.setText("账号已" + action + "。");
            reload(null);
        });
    }
}
