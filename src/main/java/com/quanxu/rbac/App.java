package com.quanxu.rbac;

import com.quanxu.rbac.config.Database;
import com.quanxu.rbac.dao.PermissionDao;
import com.quanxu.rbac.dao.PermissionRequestDao;
import com.quanxu.rbac.dao.PersonalGrantDao;
import com.quanxu.rbac.dao.SecurityDao;
import com.quanxu.rbac.service.AuditService;
import com.quanxu.rbac.service.AuthService;
import com.quanxu.rbac.service.MenuService;
import com.quanxu.rbac.service.PermissionRequestService;
import com.quanxu.rbac.service.PermissionReviewService;
import com.quanxu.rbac.service.PersonalGrantService;
import com.quanxu.rbac.service.PermissionService;
import com.quanxu.rbac.ui.LoginWindow;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.concurrent.ExecutionException;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;

public final class App {
    private static final Logger LOGGER = Logger.getLogger(App.class.getName());

    private App() {
    }

    public static void main(String[] args) {
        var database = new Database(Path.of("config", "db.local.properties"));
        var dao = new SecurityDao();
        var audit = new AuditService();
        var permissions = new PermissionService(database, dao);
        var auth = new AuthService(database, dao, audit);
        var menus = new MenuService(database, dao, permissions, audit);
        var requests = new PermissionRequestService(database, new PermissionDao(),
                new PermissionRequestDao(), audit);
        var reviews = new PermissionReviewService(database, new PermissionRequestDao(),
                new PersonalGrantDao(), permissions, audit);
        var grants = new PersonalGrantService(database, new PersonalGrantDao(), permissions, audit);
        SwingUtilities.invokeLater(() ->
                new LoginWindow(auth, menus, requests, reviews, grants,
                        () -> showConnectionWindow(database)).showLogin());
    }

    private static void showConnectionWindow(Database database) {
        var status = new JLabel("可检查本地数据库连接。");
        var checkButton = new JButton("检查数据库连接");
        checkButton.addActionListener(event -> {
            checkButton.setEnabled(false);
            status.setText("正在连接……");
            new SwingWorker<String, Void>() {
                @Override
                protected String doInBackground() {
                    try (var connection = database.openConnection()) {
                        return "数据库连接成功。";
                    } catch (NoSuchFileException exception) {
                        return "请先创建 config/db.local.properties。";
                    } catch (IOException | IllegalArgumentException exception) {
                        return "无法读取配置，请检查本地配置文件的格式和必填项。";
                    } catch (SQLException exception) {
                        String sqlState = exception.getSQLState();
                        String safeSqlState = sqlState != null && sqlState.matches("[0-9A-Z]{5}")
                                ? sqlState : "unavailable";
                        LOGGER.log(Level.WARNING,
                                "Database connection check failed (SQLState={0}, vendorCode={1})",
                                new Object[]{safeSqlState, Integer.toString(exception.getErrorCode())});
                        return "连接失败，请检查驱动、MySQL 服务和本地配置。";
                    }
                }

                @Override
                protected void done() {
                    try {
                        status.setText(get());
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        status.setText("连接检查已中断。");
                    } catch (ExecutionException exception) {
                        status.setText("连接检查发生异常。");
                    } finally {
                        checkButton.setEnabled(true);
                    }
                }
            }.execute();
        });

        var content = new JPanel(new BorderLayout(0, 12));
        content.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));
        content.add(status, BorderLayout.CENTER);
        content.add(checkButton, BorderLayout.SOUTH);

        var window = new JFrame("权序 · 用户角色权限管理系统");
        window.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        window.setContentPane(content);
        window.setSize(520, 160);
        window.setLocationRelativeTo(null);
        window.setVisible(true);
    }
}
