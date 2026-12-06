package com.quanxu.rbac.ui;

import com.quanxu.rbac.model.PendingRequestView;
import com.quanxu.rbac.service.PermissionReviewService;
import com.quanxu.rbac.service.Session;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.nio.file.NoSuchFileException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.ExecutionException;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;
import javax.swing.table.DefaultTableModel;

public final class ReviewPanel extends JPanel {
    private static final String[] COLUMNS = {"编号", "申请人", "权限项", "理由", "提交时间"};

    private final Session session;
    private final PermissionReviewService service;

    private final JButton approveButton = new JButton("通过");
    private final JButton rejectButton = new JButton("拒绝");
    private final JButton refreshButton = new JButton("刷新");
    private final JTextField expiresField = new JTextField(16);
    private final JLabel statusLabel = new JLabel("正在加载……");
    private final DefaultTableModel tableModel = new DefaultTableModel(COLUMNS, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable table = new JTable(tableModel);

    public ReviewPanel(Session session, PermissionReviewService service) {
        super(new BorderLayout(8, 8));
        this.session = session;
        this.service = service;
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        expiresField.setToolTipText("留空表示永久有效，格式 yyyy-MM-dd HH:mm");

        approveButton.addActionListener(event -> decide(true));
        rejectButton.addActionListener(event -> decide(false));
        refreshButton.addActionListener(event -> reload());

        var top = new JPanel(new BorderLayout(6, 6));
        var expiry = new JPanel();
        expiry.add(new JLabel("授权到期时间（可选）"));
        expiry.add(expiresField);
        expiry.add(approveButton);
        expiry.add(rejectButton);
        expiry.add(refreshButton);
        top.add(expiry, BorderLayout.WEST);

        var bottom = new JPanel(new BorderLayout());
        bottom.add(statusLabel, BorderLayout.WEST);

        add(top, BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
        setPreferredSize(new Dimension(760, 460));

        reload();
    }

    private void decide(boolean approve) {
        int row = table.getSelectedRow();
        if (row < 0) {
            statusLabel.setText("请先在表格中选择一条待审批申请。");
            return;
        }
        long requestId = (long) tableModel.getValueAt(row, 0);
        LocalDateTime expiresAt;
        try {
            expiresAt = approve ? TimeSupport.parse(expiresField.getText()) : null;
        } catch (IllegalArgumentException exception) {
            statusLabel.setText(exception.getMessage());
            return;
        }
        int answer = JOptionPane.showConfirmDialog(this,
                (approve ? "通过" : "拒绝") + "申请 #" + requestId + "？", "确认",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (answer != JOptionPane.OK_OPTION) {
            return;
        }
        setBusy(false);
        statusLabel.setText(approve ? "正在通过……" : "正在拒绝……");
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                if (approve) {
                    service.approve(session, requestId, expiresAt);
                } else {
                    service.reject(session, requestId);
                }
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    statusLabel.setText("申请 #" + requestId + (approve ? " 已通过。" : " 已拒绝。"));
                    reload();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    statusLabel.setText("操作已中断。");
                } catch (ExecutionException exception) {
                    statusLabel.setText(describe(exception.getCause()));
                } finally {
                    setBusy(true);
                }
            }
        }.execute();
    }

    private void reload() {
        refreshButton.setEnabled(false);
        new SwingWorker<List<PendingRequestView>, Void>() {
            @Override
            protected List<PendingRequestView> doInBackground() throws Exception {
                return service.pendingRequests(session);
            }

            @Override
            protected void done() {
                try {
                    var rows = get();
                    tableModel.setRowCount(0);
                    for (var item : rows) {
                        tableModel.addRow(new Object[]{item.id(), item.applicantName(),
                                item.permissionName() + "（" + item.permissionCode() + "）",
                                item.reason(), TimeSupport.format(item.submittedAt())});
                    }
                    statusLabel.setText("待审批申请 " + rows.size() + " 条。");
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

    private void setBusy(boolean enabled) {
        approveButton.setEnabled(enabled);
        rejectButton.setEnabled(enabled);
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
}
