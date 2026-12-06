package com.quanxu.rbac.service;

import com.quanxu.rbac.config.Database;
import com.quanxu.rbac.dao.SecurityDao;
import com.quanxu.rbac.model.MenuItem;
import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class MenuService {
    public record Node(MenuItem item, List<Node> children) {}

    private final Database database;
    private final SecurityDao dao;
    private final PermissionService permissions;
    private final AuditService audit;

    public MenuService(Database database, SecurityDao dao, PermissionService permissions, AuditService audit) {
        this.database = database;
        this.dao = dao;
        this.permissions = permissions;
        this.audit = audit;
    }

    public List<Node> visibleMenus(Session session) throws IOException, SQLException {
        try (var connection = database.openConnection()) {
            return visibleTree(dao.menus(connection), permissions.effectivePermissions(connection, session));
        }
    }

    public String openRoute(Session session, String route) throws IOException, SQLException {
        try (var connection = database.openConnection()) {
            var visible = visibleTree(dao.menus(connection), permissions.effectivePermissions(connection, session));
            MenuItem item = findRoute(visible, route);
            if (item == null) {
                throw new SecurityException("当前账号没有此操作的权限。");
            }
            audit.record(connection, session.userId(), "MENU_OPEN", "MENU", Long.toString(item.id()), "SUCCESS");
            return item.label();
        }
    }

    static List<Node> visibleTree(List<MenuItem> items, Set<String> codes) {
        Map<Long, List<MenuItem>> children = new HashMap<>();
        for (MenuItem item : items) {
            children.computeIfAbsent(item.parentId(), key -> new ArrayList<>()).add(item);
        }
        return buildLevel(children, null, codes);
    }

    private static List<Node> buildLevel(Map<Long, List<MenuItem>> children, Long parentId, Set<String> codes) {
        List<Node> visible = new ArrayList<>();
        for (MenuItem item : children.getOrDefault(parentId, List.of())) {
            if (item.permissionCode() != null && !codes.contains(item.permissionCode())) {
                continue;
            }
            var descendants = buildLevel(children, item.id(), codes);
            if ((item.route() != null && item.permissionCode() != null) || !descendants.isEmpty()) {
                visible.add(new Node(item, descendants));
            }
        }
        return List.copyOf(visible);
    }

    private static MenuItem findRoute(List<Node> nodes, String route) {
        for (Node node : nodes) {
            if (node.item().permissionCode() != null && route.equals(node.item().route())) {
                return node.item();
            }
            MenuItem descendant = findRoute(node.children(), route);
            if (descendant != null) {
                return descendant;
            }
        }
        return null;
    }
}
