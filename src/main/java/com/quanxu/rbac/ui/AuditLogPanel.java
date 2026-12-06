package com.quanxu.rbac.ui;

import com.quanxu.rbac.model.AuditLogFilter;
import com.quanxu.rbac.model.AuditLogView;
import com.quanxu.rbac.service.AuditQueryService;
import com.quanxu.rbac.service.Session;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.nio.file.NoSuchFileException;
import java.util.List;
import java.util.concurrent.ExecutionException;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.table.DefaultTableModel;

public final class AuditLogPanel extends JPanel {
    private static final String[] COLUMNS = {"编号", "操作者", "动作", "目标类型", "目标 ID", "结果", "时间"};
    private static final String[] RESULTS = {"全部", "SUCCESS", "DENIED", "FAILURE"};

    private final Session session;
    private final AuditQueryService service;

    private final JTextField actorField = new JTextField(12);
    private final JTextField actionField = new JTextField(12);
    private final JComboBox<String> resultBox = new JComboBox<>(RESULTS);
    private final JTextField fromField = new JTextField(12);
    private final JTextField toField = new JTextField(12);
    private final JButton searchButton = new JButton("查询");
    private final JLabel statusLabel = new JLabel("正在加载……");
    private final DefaultTableModel tableModel = new DefaultTableModel(COLUMNS, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };

    public AuditLogPanel(Session session, AuditQueryService service) {
        super(new BorderLayout(8, 8));
        this.session = session;
        this.service = service;
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        var table = new JTable(tableModel);
        table.setFillsViewportHeight(true);
        searchButton.addActionListener(event -> search());

        var form = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        form.add(new JLabel("操作者"));
        form.add(actorField);
        form.add(new JLabel("动作"));
        form.add(actionField);
        form.add(new JLabel("结果"));
        form.add(resultBox);
        form.add(new JLabel("开始"));
        form.add(fromField);
        form.add(new JLabel("结束"));
        form.add(toField);
        form.add(searchButton);
        fromField.setToolTipText("yyyy-MM-dd HH:mm，可留空");
        toField.setToolTipText("yyyy-MM-dd HH:mm，可留空");

        var bottom = new JPanel(new BorderLayout());
        bottom.add(statusLabel, BorderLayout.WEST);

        add(form, BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
        setPreferredSize(new Dimension(940, 480));

        search();
    }

    private void search() {
        AuditLogFilter filter;
        try {
            filter = new AuditLogFilter(actorField.getText(), actionField.getText(),
                    "全部".equals(resultBox.getSelectedItem()) ? null : (String) resultBox.getSelectedItem(),
                    TimeSupport.parse(fromField.getText()), TimeSupport.parse(toField.getText()));
        } catch (IllegalArgumentException exception) {
            statusLabel.setText(exception.getMessage());
            return;
        }
        searchButton.setEnabled(false);
        statusLabel.setText("正在查询……");
        new SwingWorker<List<AuditLogView>, Void>() {
            @Override
            protected List<AuditLogView> doInBackground() throws Exception {
                return service.search(session, filter);
            }

            @Override
            protected void done() {
                try {
                    var rows = get();
                    tableModel.setRowCount(0);
                    for (var item : rows) {
                        tableModel.addRow(new Object[]{item.id(),
                                item.actorName() == null ? "（系统）" : item.actorName(),
                                item.action(), item.targetType(),
                                item.targetId() == null ? "" : item.targetId(), item.result(),
                                TimeSupport.format(item.occurredAt())});
                    }
                    statusLabel.setText("共 " + rows.size() + " 条记录（最多显示 500 条）。");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    statusLabel.setText("查询已中断。");
                } catch (ExecutionException exception) {
                    statusLabel.setText(describe(exception.getCause()));
                } finally {
                    searchButton.setEnabled(true);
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
        return "查询失败，请检查数据库连接及初始化脚本。";
    }
}
