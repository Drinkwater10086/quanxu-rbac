package com.quanxu.rbac.ui;

import com.quanxu.rbac.service.AssignmentService;
import com.quanxu.rbac.service.AuditQueryService;
import com.quanxu.rbac.service.MenuService;
import com.quanxu.rbac.service.PermissionCatalogService;
import com.quanxu.rbac.service.PermissionRequestService;
import com.quanxu.rbac.service.PermissionReviewService;
import com.quanxu.rbac.service.PersonalGrantService;
import com.quanxu.rbac.service.RoleService;
import com.quanxu.rbac.service.Session;
import com.quanxu.rbac.service.UserAdminService;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JOptionPane;

/** 登录后的主窗口：菜单来自权限数据，点开路由时按同一规则再校验一次。 */
public final class MainWindow {
    private final JFrame window = new JFrame("权序 · 用户角色权限管理系统");
    private final Session session;
    private final MenuService menus;
    private final UserAdminService users;
    private final RoleService roles;
    private final AssignmentService assignments;
    private final PermissionRequestService requests;
    private final PermissionReviewService reviews;
    private final PersonalGrantService grants;
    private final AuditQueryService audits;
    private final PermissionCatalogService permissionCatalog;
    private final Runnable onLogout;

    private final JPanel content = new JPanel(new BorderLayout());
    private final JLabel status = new JLabel(" ");
    private final JButton refresh = new JButton("刷新菜单");
    private final JButton logout = new JButton("退出登录");

    public MainWindow(Session session, MenuService menus, UserAdminService users, RoleService roles,
                      AssignmentService assignments, PermissionRequestService requests,
                      PermissionReviewService reviews, PersonalGrantService grants,
                      AuditQueryService audits, PermissionCatalogService permissionCatalog,
                      Runnable onLogout) {
        this.session = session;
        this.menus = menus;
        this.users = users;
        this.roles = roles;
        this.assignments = assignments;
        this.requests = requests;
        this.reviews = reviews;
        this.grants = grants;
        this.audits = audits;
        this.permissionCatalog = permissionCatalog;
        this.onLogout = onLogout;
        window.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        window.setSize(1000, 640);
        window.setLocationRelativeTo(null);

        refresh.addActionListener(event -> reloadMenus());
        logout.addActionListener(event -> {
            session.logout();
            window.dispose();
            onLogout.run();
        });

        var header = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        header.add(new JLabel("当前账号：" + session.username()));
        var actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actions.add(refresh);
        actions.add(logout);

        var root = new JPanel(new BorderLayout(0, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        var top = new JPanel(new BorderLayout());
        top.add(header, BorderLayout.WEST);
        top.add(actions, BorderLayout.EAST);
        root.add(top, BorderLayout.NORTH);
        root.add(content, BorderLayout.CENTER);
        root.add(status, BorderLayout.SOUTH);
        window.setContentPane(root);
        content.add(hero());
    }

    public void show() {
        window.setVisible(true);
        reloadMenus();
    }

    public void dispose() {
        window.dispose();
    }

    private JPanel hero() {
        var panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));
        panel.add(new JLabel("请从上方菜单选择功能。菜单项由当前账号的有效权限决定。"),
                BorderLayout.NORTH);
        return panel;
    }

    private void reloadMenus() {
        TaskRunner.run(window.getRootPane(), refresh, () -> menus.visibleMenus(session), nodes -> {
            window.setJMenuBar(buildBar(nodes));
            window.revalidate();
            window.repaint();
            status.setText(nodes.isEmpty() ? "当前没有可用菜单。" : "菜单已按最新权限刷新。");
        });
    }

    private JMenuBar buildBar(List<MenuService.Node> nodes) {
        var bar = new JMenuBar();
        if (nodes.isEmpty()) {
            return bar;
        }
        for (var node : nodes) {
            bar.add(component(node));
        }
        return bar;
    }

    private JMenuItem component(MenuService.Node node) {
        if (node.children().isEmpty()) {
            return leaf(node, node.item().label());
        }
        var menu = new JMenu(node.item().label());
        if (node.item().route() != null && node.item().permissionCode() != null) {
            menu.add(leaf(node, "打开"));
            menu.addSeparator();
        }
        for (var child : node.children()) {
            menu.add(component(child));
        }
        return menu;
    }

    private JMenuItem leaf(MenuService.Node node, String label) {
        var item = new JMenuItem(label);
        item.addActionListener(event -> open(node));
        return item;
    }

    private void open(MenuService.Node node) {
        String route = node.item().route();
        TaskRunner.run(window.getRootPane(), null, () -> menus.openRoute(session, route),
                title -> {
                    JPanel panel = panelFor(route);
                    content.removeAll();
                    content.add(panel, BorderLayout.CENTER);
                    content.revalidate();
                    content.repaint();
                    status.setText(title + " · 权限校验通过");
                });
    }

    private JPanel panelFor(String route) {
        return switch (route) {
            case "demo.access" -> demoPanel();
            case "admin.users" -> new UserPanel(session, users);
            case "admin.roles" -> new RolePanel(session, roles);
            case "admin.assign" -> new AssignmentPanel(session, assignments);
            case "admin.permissions" -> new PermissionCatalogPanel(session, permissionCatalog);
            case "request.mine" -> new RequestPanel(session, requests);
            case "review.pending" -> new ReviewPanel(session, reviews);
            case "grant.manage" -> new GrantPanel(session, grants);
            case "audit.view" -> new AuditLogPanel(session, audits);
            default -> {
                var panel = new JPanel(new BorderLayout());
                panel.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));
                panel.add(new JLabel("该入口由其他模块提供，当前尚未接入。"), BorderLayout.NORTH);
                yield panel;
            }
        };
    }

    private JPanel demoPanel() {
        var panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));
        var result = new JPanel(new GridLayout(0, 1, 0, 8));
        result.add(new JLabel("已通过权限校验"));
        result.add(new JLabel("当前账号  " + session.username()));
        panel.add(result, BorderLayout.NORTH);
        return panel;
    }
}
