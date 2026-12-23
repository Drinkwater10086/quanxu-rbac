from database import rows

ROUTES = {
    "files.read": "FILE_READ",
    "demo.access": "DEMO_ACCESS",
    "admin.users": "USER_MANAGE",
    "admin.roles": "ROLE_MANAGE",
    "admin.assign": "ROLE_ASSIGN",
    "admin.permissions": "PERMISSION_MANAGE",
    "request.mine": "REQUEST_SUBMIT",
    "review.pending": "REQUEST_REVIEW",
    "grant.manage": "REQUEST_REVIEW",
    "audit.view": "AUDIT_VIEW",
}
DEMO = "demo.access"
USERS, ROLES, ASSIGN, PERMISSIONS = "admin.users", "admin.roles", "admin.assign", "admin.permissions"
REQUESTS, REVIEW, GRANTS, AUDIT = "request.mine", "review.pending", "grant.manage", "audit.view"


# 负责人 肖航。按最新分工标注。
def menu_tree(cursor, user_permissions):
    children = {}
    for menu_id, parent, label, route, code in rows(
        cursor,
        """SELECT m.id,m.parent_id,m.label,m.route,p.code
            FROM menu m LEFT JOIN permission p ON p.id=m.permission_id ORDER BY m.sort_order,m.id""",
    ):
        children.setdefault(parent, []).append((menu_id, label, route, code))

    # 负责人 肖航。按最新分工标注。
    def build(parent):
        result = []
        for menu_id, label, route, code in children.get(parent, []):
            if code and code not in user_permissions:
                continue
            child_menus = build(menu_id)
            if route and (route not in ROUTES or ROUTES[route] != code):
                continue
            if route or child_menus:
                result.append((menu_id, label, route, child_menus))
        return result

    return build(None)


# 负责人 肖航。按最新分工标注。
def flatten(visible_menus):
    """将可见菜单整理为页面名到菜单编号的对照表。"""
    pages = {}
    for menu_id, label, route, child_menus in visible_menus:
        if route:
            pages[route] = menu_id
        pages.update(flatten(child_menus))
    return pages
