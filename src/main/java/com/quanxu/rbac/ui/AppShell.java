package com.quanxu.rbac.ui;

import com.quanxu.rbac.config.Database;
import com.quanxu.rbac.dao.AuditLogDao;
import com.quanxu.rbac.dao.PermissionDao;
import com.quanxu.rbac.dao.PermissionRequestDao;
import com.quanxu.rbac.dao.PersonalGrantDao;
import com.quanxu.rbac.dao.RoleDao;
import com.quanxu.rbac.dao.SecurityDao;
import com.quanxu.rbac.dao.UserAdminDao;
import com.quanxu.rbac.dao.UserRoleDao;
import com.quanxu.rbac.service.AssignmentService;
import com.quanxu.rbac.service.AuditQueryService;
import com.quanxu.rbac.service.AuditService;
import com.quanxu.rbac.service.AuthService;
import com.quanxu.rbac.service.MenuService;
import com.quanxu.rbac.service.PermissionCatalogService;
import com.quanxu.rbac.service.PermissionRequestService;
import com.quanxu.rbac.service.PermissionReviewService;
import com.quanxu.rbac.service.PermissionService;
import com.quanxu.rbac.service.PersonalGrantService;
import com.quanxu.rbac.service.RoleService;
import com.quanxu.rbac.service.Session;
import com.quanxu.rbac.service.UserAdminService;
import java.awt.BorderLayout;
import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.sql.SQLException;
import java.util.concurrent.ExecutionException;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingWorker;

/** 负责装配依赖以及登录窗口与主窗口之间的切换。 */
public final class AppShell {
    private static final Logger LOGGER = Logger.getLogger(AppShell.class.getName());

    private final Database database;
    private final AuthService auth;
    private final MenuService menus;
    private final UserAdminService users;
    private final RoleService roles;
    private final AssignmentService assignments;
    private final PermissionRequestService requests;
    private final PermissionReviewService reviews;
    private final PersonalGrantService grants;
    private final AuditQueryService audits;
    private final PermissionCatalogService permissionCatalog;
    private LoginWindow login;

    public AppShell(Database database) {
        this.database = database;
        var securityDao = new SecurityDao();
        var audit = new AuditService();
        var permissions = new PermissionService(database, securityDao);
        var requestDao = new PermissionRequestDao();
        var grantDao = new PersonalGrantDao();
        this.auth = new AuthService(database, securityDao, audit);
        this.menus = new MenuService(database, securityDao, permissions, audit);
        this.users = new UserAdminService(database, new UserAdminDao(), permissions, audit);
        this.roles = new RoleService(database, new RoleDao(), new PermissionDao(), permissions, audit);
        this.assignments = new AssignmentService(database, new UserRoleDao(), new UserAdminDao(),
                new RoleDao(), permissions, audit);
        this.requests = new PermissionRequestService(database, new PermissionDao(), permissions, requestDao, audit);
        this.reviews = new PermissionReviewService(database, requestDao, grantDao, permissions, audit);
        this.grants = new PersonalGrantService(database, grantDao, permissions, audit);
        this.audits = new AuditQueryService(database, new AuditLogDao(), permissions);
        this.permissionCatalog = new PermissionCatalogService(database, new PermissionDao(),
                permissions, audit);
    }

    public void start() {
        login = new LoginWindow(auth, this::showConnectionWindow, this::openMain);
        login.showLogin();
    }

    private void openMain(Session session) {
        new MainWindow(session, menus, users, roles, assignments, requests, reviews, grants, audits,
                permissionCatalog, this::showLogin).show();
    }

    private void showLogin() {
        login.showLogin();
    }

    private void showConnectionWindow() {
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

        var window = new JFrame("权序 · 数据库连接检查");
        window.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        window.setContentPane(content);
        window.setSize(520, 160);
        window.setLocationRelativeTo(null);
        window.setVisible(true);
    }
}
