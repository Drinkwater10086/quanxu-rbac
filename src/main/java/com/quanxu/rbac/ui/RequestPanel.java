package com.quanxu.rbac.ui;

import com.quanxu.rbac.model.PermissionItem;
import com.quanxu.rbac.model.PermissionRequestView;
import com.quanxu.rbac.service.PermissionRequestService;
import com.quanxu.rbac.service.Session;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.nio.file.NoSuchFileException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.ExecutionException;
import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SwingWorker;
import javax.swing.table.DefaultTableModel;

public final class RequestPanel extends JPanel {
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String[] COLUMNS = {"编号", "权限项", "理由", "状态", "提交时间", "审批时间"};

    private final Session session;
    private final PermissionRequestService service;

    private final DefaultComboBoxModel<PermissionItem> permissionModel = new DefaultComboBoxModel<>();
    private final JComboBox<PermissionItem> permissionBox = new JComboBox<>(permissionModel);
    private final JTextArea reasonArea = new JTextArea(4, 40);
    private final JButton submitButton = new JButton("提交申请");
    private final JButton refreshButton = new JButton("刷新");
    private final JLabel statusLabel = new JLabel("正在加载……");
    private final DefaultTableModel tableModel = new DefaultTableModel(COLUMNS, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };

    public RequestPanel(Session session, PermissionRequestService service) {
        super(new BorderLayout(8, 8));
        this.session = session;
        this.service = service;
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        permissionBox.setRenderer((list, value, index, selected, focus) ->
                new JLabel(value == null ? "" : value.name() + "（" + value.code() + "）"));
        reasonArea.setLineWrap(true);
        reasonArea.setWrapStyleWord(true);
        var table = new JTable(tableModel);
        table.setFillsViewportHeight(true);

        submitButton.addActionListener(event -> submit());
        refreshButton.addActionListener(event -> reload());

        var form = new JPanel(new GridBagLayout());
        var constraints = new GridBagConstraints();
        constraints.insets = new Insets(4, 4, 4, 4);
        constraints.anchor = GridBagConstraints.WEST;
        constraints.gridx = 0;
        constraints.gridy = 0;
        form.add(new JLabel("申请人"), constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        form.add(new JLabel(session.username()), constraints);
        constraints.gridx = 0;
        constraints.gridy++;
        constraints.weightx = 0;
        constraints.fill = GridBagConstraints.NONE;
        form.add(new JLabel("权限项"), constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        form.add(permissionBox, constraints);
        constraints.gridx = 0;
        constraints.gridy++;
        constraints.weightx = 0;
        constraints.fill = GridBagConstraints.NONE;
        constraints.anchor = GridBagConstraints.NORTHWEST;
        form.add(new JLabel("申请理由"), constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.BOTH;
        var reasonScroll = new JScrollPane(reasonArea);
        reasonScroll.setPreferredSize(new Dimension(420, 90));
        form.add(reasonScroll, constraints);

        var buttons = new JPanel();
        buttons.add(submitButton);
        buttons.add(refreshButton);

        var top = new JPanel(new BorderLayout(0, 6));
        top.add(form, BorderLayout.CENTER);
        top.add(buttons, BorderLayout.SOUTH);

        var bottom = new JPanel(new BorderLayout());
        bottom.add(statusLabel, BorderLayout.WEST);

        add(top, BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);

        reload();
    }

    private void submit() {
        var selected = (PermissionItem) permissionBox.getSelectedItem();
        if (selected == null) {
            statusLabel.setText("请选择要申请的权限项。");
            return;
        }
        String reason = reasonArea.getText();
        submitButton.setEnabled(false);
        refreshButton.setEnabled(false);
        statusLabel.setText("正在提交……");
        new SwingWorker<Long, Void>() {
            @Override
            protected Long doInBackground() throws Exception {
                return service.submit(session, selected.id(), reason);
            }

            @Override
            protected void done() {
                try {
                    long requestId = get();
                    reasonArea.setText("");
                    statusLabel.setText("申请已提交，编号 " + requestId + "。");
                    reload();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    statusLabel.setText("提交已中断。");
                } catch (ExecutionException exception) {
                    statusLabel.setText(describe(exception.getCause()));
                } finally {
                    submitButton.setEnabled(true);
                    refreshButton.setEnabled(true);
                }
            }
        }.execute();
    }

    private void reload() {
        refreshButton.setEnabled(false);
        new SwingWorker<List<PermissionRequestView>, Void>() {
            @Override
            protected List<PermissionRequestView> doInBackground() throws Exception {
                var permissionItems = service.requestablePermissions(session);
                permissionModel.removeAllElements();
                permissionItems.forEach(permissionModel::addElement);
                return service.myRequests(session);
            }

            @Override
            protected void done() {
                try {
                    var rows = get();
                    tableModel.setRowCount(0);
                    for (var row : rows) {
                        tableModel.addRow(new Object[]{row.id(), row.permissionName() + "（" + row.permissionCode() + "）",
                                row.reason(), statusText(row.status()), format(row.submittedAt()),
                                format(row.reviewedAt())});
                    }
                    statusLabel.setText(permissionModel.getSize() == 0
                            ? "没有可申请的权限项。"
                            : "共 " + rows.size() + " 条申请记录。");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    statusLabel.setText("加载已中断。");
                } catch (ExecutionException exception) {
                    statusLabel.setText(describe(exception.getCause()));
                } finally {
                    refreshButton.setEnabled(true);
                }
            }
        }.execute();
    }

    private static String describe(Throwable cause) {
        if (cause instanceof SecurityException) {
            return "当前账号没有此操作的权限。";
        }
        if (cause instanceof IllegalArgumentException) {
            return cause.getMessage();
        }
        if (cause instanceof NoSuchFileException) {
            return "请先创建 config/db.local.properties。";
        }
        return "操作失败，请检查数据库连接及初始化脚本。";
    }

    private static String statusText(String status) {
        return switch (status) {
            case "PENDING" -> "待审批";
            case "APPROVED" -> "已通过";
            case "REJECTED" -> "已拒绝";
            default -> status;
        };
    }

    private static String format(LocalDateTime time) {
        return time == null ? "" : TIME_FORMAT.format(time);
    }
}
