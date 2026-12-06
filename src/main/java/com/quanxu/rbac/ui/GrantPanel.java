package com.quanxu.rbac.ui;

import com.quanxu.rbac.model.PersonalGrantView;
import com.quanxu.rbac.service.PersonalGrantService;
import com.quanxu.rbac.service.Session;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.nio.file.NoSuchFileException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.ExecutionException;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;
import javax.swing.table.DefaultTableModel;

public final class GrantPanel extends JPanel {
    private static final String[] COLUMNS = {"编号", "申请人", "权限项", "授权时间", "到期时间", "状态", "撤销时间"};

    private final Session session;
    private final PersonalGrantService service;

    private final JButton revokeButton = new JButton("撤销授权");
    private final JButton refreshButton = new JButton("刷新");
    private final JLabel statusLabel = new JLabel("正在加载……");
    private final DefaultTableModel tableModel = new DefaultTableModel(COLUMNS, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable table = new JTable(tableModel);

    public GrantPanel(Session session, PersonalGrantService service) {
        super(new BorderLayout(8, 8));
        this.session = session;
        this.service = service;
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);

        revokeButton.addActionListener(event -> revoke());
        refreshButton.addActionListener(event -> reload());

        var top = new JPanel();
        top.add(revokeButton);
        top.add(refreshButton);

        var bottom = new JPanel(new BorderLayout());
        bottom.add(statusLabel, BorderLayout.WEST);

        add(top, BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
        setPreferredSize(new Dimension(820, 460));

        reload();
    }

    private void revoke() {
        int row = table.getSelectedRow();
        if (row < 0) {
            statusLabel.setText("请先在表格中选择一条授权记录。");
            return;
        }
        long grantId = (long) tableModel.getValueAt(row, 0);
        int answer = JOptionPane.showConfirmDialog(this, "撤销授权 #" + grantId + "？", "确认",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (answer != JOptionPane.OK_OPTION) {
            return;
        }
        revokeButton.setEnabled(false);
        statusLabel.setText("正在撤销……");
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                service.revoke(session, grantId);
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    statusLabel.setText("授权 #" + grantId + " 已撤销。");
                    reload();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    statusLabel.setText("操作已中断。");
                } catch (ExecutionException exception) {
                    statusLabel.setText(describe(exception.getCause()));
                } finally {
                    revokeButton.setEnabled(true);
                }
            }
        }.execute();
    }

    private void reload() {
        refreshButton.setEnabled(false);
        new SwingWorker<List<PersonalGrantView>, Void>() {
            @Override
            protected List<PersonalGrantView> doInBackground() throws Exception {
                return service.grants(session);
            }

            @Override
            protected void done() {
                try {
                    var rows = get();
                    tableModel.setRowCount(0);
                    for (var item : rows) {
                        tableModel.addRow(new Object[]{item.id(), item.username(),
                                item.permissionName() + "（" + item.permissionCode() + "）",
                                TimeSupport.format(item.grantedAt()), TimeSupport.format(item.expiresAt()),
                                stateText(item), TimeSupport.format(item.revokedAt())});
                    }
                    statusLabel.setText("个人授权 " + rows.size() + " 条。");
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

    private static String stateText(PersonalGrantView grant) {
        if (grant.revokedAt() != null) {
            return "已撤销";
        }
        if (grant.expiresAt() != null && !grant.expiresAt().isAfter(LocalDateTime.now(ZoneOffset.UTC))) {
            return "已过期";
        }
        return "有效";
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
