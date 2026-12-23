from dataclasses import dataclass
from contextlib import contextmanager
from database import rows
from passwords import matches
from audit import audit
from menus import menu_tree, flatten, ROUTES


@dataclass(frozen=True)
# 负责人 章景鸿。按最新分工标注。
class Session:
    user_id: int
    username: str


# 负责人 孔国涛。按最新分工标注。
def get_user_permissions(cursor, user_id):
    sql = """SELECT p.code FROM users u
        JOIN user_role ur ON ur.user_id=u.id
        JOIN role_permission rp ON rp.role_id=ur.role_id
        JOIN permission p ON p.id=rp.permission_id
        WHERE u.id=%s AND u.status='ACTIVE'
        UNION
        SELECT p.code FROM users u
        JOIN permission_request r ON r.applicant_id=u.id
        JOIN personal_grant g ON g.request_id=r.id
        JOIN permission p ON p.id=r.permission_id
        WHERE u.id=%s AND u.status='ACTIVE' AND r.status='APPROVED'
          AND g.revoked_at IS NULL AND g.granted_at<=UTC_TIMESTAMP(6)
          AND (g.expires_at IS NULL OR g.expires_at>UTC_TIMESTAMP(6))"""
    # 两段查询分别找角色权限和个人授权，使用同一个用户编号。
    user_permissions = set()
    for (code,) in rows(cursor, sql, (user_id, user_id)):
        user_permissions.add(code)
    return user_permissions


# 负责人 章景鸿、孔国涛、肖航（服务公共状态）。按最新分工标注。
class Services:
    # 负责人 章景鸿、孔国涛、肖航（服务公共状态）。按最新分工标注。
    def __init__(self, db):
        self.db = db
        self.session = None

    # 负责人 章景鸿。按最新分工标注。
    def login(self, username, password):
        self.session = None
        with self.db.transaction() as cursor:
            cursor.execute(
                "SELECT id,username,password_hash,status FROM users WHERE username=%s",
                (username.strip(),),
            )
            account = cursor.fetchone()
            if account is None:
                audit(cursor, None, "LOGIN", "USER", None, "DENIED")
                return None

            user_id, username, saved_password, status = account
            if status != "ACTIVE" or not matches(password, saved_password):
                audit(cursor, None, "LOGIN", "USER", user_id, "DENIED")
                return None

            audit(cursor, user_id, "LOGIN", "USER", user_id)
        # 等登录记录保存成功，再让窗口使用这次登录身份。
        self.session = Session(user_id, username)
        return self.session

    # 负责人 章景鸿。按最新分工标注。
    def logout(self):
        self.session = None

    @contextmanager
    # 负责人 肖航。按最新分工标注。
    def checked(self, session, route=None, opening=False):
        if not session or session is not self.session:
            raise PermissionError("会话已结束，请重新登录")
        with self.db.transaction() as cursor:
            user_id = session.user_id
            if not rows(
                cursor, "SELECT id FROM users WHERE id=%s AND status='ACTIVE' FOR UPDATE", (user_id,)
            ):
                raise PermissionError("账号已停用或不存在")
            # 旧菜单可能仍在屏幕上，每次操作都重新查询权限。
            user_permissions = get_user_permissions(cursor, user_id)
            visible_menus = menu_tree(cursor, user_permissions)
            if route:
                menu_id = flatten(visible_menus).get(route)
                if menu_id is None or ROUTES[route] not in user_permissions:
                    raise PermissionError("当前账号没有此操作权限，请刷新菜单")
                if opening:
                    audit(cursor, user_id, "MENU_OPEN", "MENU", menu_id)
            yield cursor, user_permissions, visible_menus

    # 负责人 肖航。按最新分工标注。
    def menus(self, session):
        with self.checked(session) as (_, user_permissions, visible_menus):
            return user_permissions, visible_menus
