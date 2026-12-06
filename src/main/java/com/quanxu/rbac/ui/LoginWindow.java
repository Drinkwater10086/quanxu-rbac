package com.quanxu.rbac.ui;

import com.quanxu.rbac.service.AuthService;
import com.quanxu.rbac.service.MenuService;
import com.quanxu.rbac.service.PermissionRequestService;
import com.quanxu.rbac.service.PermissionReviewService;
import com.quanxu.rbac.service.PersonalGrantService;
import com.quanxu.rbac.service.Session;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.nio.file.NoSuchFileException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingWorker;

public final class LoginWindow {
    private final JFrame window = new JFrame("权序 · 用户角色权限管理系统");
    private final AuthService auth;
    private final MenuService menus;
    private final PermissionRequestService requests;
    private final PermissionReviewService reviews;
    private final PersonalGrantService grants;
    private final Runnable checkConnection;
    private Session session;

    public LoginWindow(AuthService auth, MenuService menus, PermissionRequestService requests,
                       PermissionReviewService reviews, PersonalGrantService grants, Runnable checkConnection) {
        this.auth = auth;
        this.menus = menus;
        this.requests = requests;
        this.reviews = reviews;
        this.grants = grants;
        this.checkConnection = checkConnection;
        window.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        window.setSize(520, 250);
        window.setLocationRelativeTo(null);
    }

    public void showLogin() {
        window.setJMenuBar(null);
        var username = new JTextField();
        var password = new JPasswordField();
        var status = new JLabel("请输入账号和密码。");
        var login = new JButton("登录");
        var connection = new JButton("检查数据库连接");
        connection.addActionListener(event -> checkConnection.run());
        login.addActionListener(event -> {
            String name = username.getText();
            char[] secret = password.getPassword();
            password.setText("");
            runTask(login, status, () -> {
                try {
                    return auth.login(name, secret);
                } finally {
                    Arrays.fill(secret, '\0');
                }
            }, result -> {
                if (result.isPresent()) {
                    showMain(result.get());
                } else {
                    status.setText("登录失败，请检查账号和密码。");
                }
            });
        });
        var fields = new JPanel(new GridLayout(2, 2, 8, 8));
        fields.add(new JLabel("账号"));
        fields.add(username);
        fields.add(new JLabel("密码"));
        fields.add(password);
        var buttons = new JPanel();
        buttons.add(login);
        buttons.add(connection);
        var content = new JPanel(new BorderLayout(8, 8));
        content.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));
        content.add(fields, BorderLayout.NORTH);
        content.add(status, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        window.getRootPane().setDefaultButton(login);
        window.setContentPane(content);
        window.setVisible(true);
        window.revalidate();
        window.repaint();
    }

    private void showMain(Session current) {
        session = current;
        var status = new JLabel();
        var refresh = new JButton("刷新菜单");
        var requestButton = new JButton("权限申请");
        var reviewButton = new JButton("审批");
        var grantButton = new JButton("个人授权");
        var logout = new JButton("退出登录");
        requestButton.addActionListener(event -> openRequestWindow(current));
        reviewButton.addActionListener(event -> openReviewWindow(current));
        grantButton.addActionListener(event -> openGrantWindow(current));
        logout.addActionListener(event -> {
            current.logout();
            session = null;
            showLogin();
        });
        refresh.addActionListener(event -> {
            window.setJMenuBar(null);
            window.revalidate();
            window.repaint();
            runTask(refresh, status, () -> menus.visibleMenus(current), nodes -> {
                if (session == current) {
                    renderMenus(current, nodes, status, refresh);
                }
            });
        });
        var buttons = new JPanel();
        buttons.add(refresh);
        buttons.add(requestButton);
        buttons.add(reviewButton);
        buttons.add(grantButton);
        buttons.add(logout);
        var content = new JPanel(new BorderLayout(8, 8));
        content.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));
        content.add(new JLabel("当前账号  " + current.username()), BorderLayout.NORTH);
        content.add(status, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        window.getRootPane().setDefaultButton(null);
        window.setContentPane(content);
        window.revalidate();
        window.repaint();
        refresh.doClick();
    }

    private void openRequestWindow(Session current) {
        if (session != current) {
            return;
        }
        var frame = new JFrame("权限申请 · " + current.username());
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        frame.setContentPane(new RequestPanel(current, requests));
        frame.pack();
        frame.setLocationRelativeTo(window);
        frame.setVisible(true);
    }

    private void openReviewWindow(Session current) {
        if (session != current) {
            return;
        }
        var frame = new JFrame("权限审批 · " + current.username());
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        frame.setContentPane(new ReviewPanel(current, reviews));
        frame.pack();
        frame.setLocationRelativeTo(window);
        frame.setVisible(true);
    }

    private void openGrantWindow(Session current) {
        if (session != current) {
            return;
        }
        var frame = new JFrame("个人授权 · " + current.username());
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        frame.setContentPane(new GrantPanel(current, grants));
        frame.pack();
        frame.setLocationRelativeTo(window);
        frame.setVisible(true);
    }

    private void renderMenus(Session current, List<MenuService.Node> nodes, JLabel status, JButton refresh) {
        var bar = new JMenuBar();
        for (var node : nodes) {
            if (node.children().isEmpty()) {
                var menu = new JMenu(node.item().label());
                menu.add(action(current, node, "打开", status, refresh));
                bar.add(menu);
            } else {
                bar.add(menuComponent(current, node, status, refresh));
            }
        }
        window.setJMenuBar(bar);
        window.revalidate();
        window.repaint();
        status.setText(nodes.isEmpty() ? "当前没有可用菜单。" : "请选择菜单。");
    }

    private JMenuItem menuComponent(Session current, MenuService.Node node, JLabel status, JButton refresh) {
        if (node.children().isEmpty()) {
            return action(current, node, node.item().label(), status, refresh);
        }
        var menu = new JMenu(node.item().label());
        if (node.item().route() != null && node.item().permissionCode() != null) {
            menu.add(action(current, node, "打开", status, refresh));
        }
        for (var child : node.children()) {
            menu.add(menuComponent(current, child, status, refresh));
        }
        return menu;
    }

    private JMenuItem action(Session current, MenuService.Node node, String label, JLabel status, JButton refresh) {
        var item = new JMenuItem(label);
        item.addActionListener(event -> {
            if (session == current && refresh.isEnabled()) {
                runTask(refresh, status, () -> menus.openRoute(current, node.item().route()),
                        title -> status.setText(title + " · 权限校验通过"));
            }
        });
        return item;
    }

    private static <T> void runTask(JButton button, JLabel status, Callable<T> operation, Consumer<T> success) {
        button.setEnabled(false);
        status.setText("正在处理……");
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return operation.call();
            }

            @Override
            protected void done() {
                button.setEnabled(true);
                try {
                    success.accept(get());
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    status.setText("操作已中断。");
                } catch (ExecutionException exception) {
                    Throwable cause = exception.getCause();
                    if (cause instanceof SecurityException) {
                        status.setText("当前账号没有此操作的权限。");
                    } else if (cause instanceof NoSuchFileException) {
                        status.setText("请先创建 config/db.local.properties。");
                    } else {
                        status.setText("操作失败，请检查数据库连接及初始化脚本。");
                    }
                }
            }
        }.execute();
    }
}
