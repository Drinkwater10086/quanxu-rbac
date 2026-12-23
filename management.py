from approval import ApprovalService
from database import rows
from file_demo import read_notice, write_notice
from audit import audit
from passwords import password_hash
import re
from queries import GROUP, ACCESS, TABLE, LIST
from menus import ROUTES, USERS, ROLES, ASSIGN, PERMISSIONS, REQUESTS, REVIEW, GRANTS, AUDIT, DEMO


# 负责人 孔国涛、肖航（管理分支归孔国涛，申请审计及文件分支归肖航）。按最新分工标注。
class Manager(ApprovalService):
    # 负责人 肖航。按最新分工标注。
    def save_notice(self, session, original, content):
        with self.checked(session, "files.read") as (cursor, permissions, _):
            if "FILE_WRITE" not in permissions:
                raise PermissionError("没有文件修改权限，请重新打开示例文件夹")
            write_notice(original, content)
            audit(cursor, session.user_id, "FILE_WRITE", "FILE", "公告.txt")

    # 负责人 孔国涛、肖航（管理分支归孔国涛，申请审计及文件分支归肖航）。按最新分工标注。
    def page(self, session, key, filters=None, opening=False):
        with self.checked(session, PERMISSIONS if key == GROUP else key, opening) as (
            cursor,
            user_permissions,
            _,
        ):
            if key == DEMO:
                return []
            if key == "files.read":
                content = read_notice()
                audit(cursor, session.user_id, "FILE_READ", "FILE", "公告.txt")
                return content, "FILE_WRITE" in user_permissions
            query = LIST[key][1]
            args = [session.user_id] if key == REQUESTS else []
            if key == AUDIT:
                for condition, value in zip(
                    [
                        "u.username=%s",
                        "a.action=%s",
                        "a.target_type=%s",
                        "a.target_id=%s",
                        "a.result=%s",
                        "a.occurred_at>=%s",
                        "a.occurred_at<%s",
                    ],
                    filters or [],
                ):
                    if value:
                        query += " AND " + condition
                        args.append(value)
                query += " ORDER BY a.id DESC LIMIT 200"
            return rows(cursor, query, tuple(args))

    # 负责人 孔国涛、肖航（管理分支归孔国涛，申请审计及文件分支归肖航）。按最新分工标注。
    def choices(self, session, key, record_id=None):
        with self.checked(session, ACCESS.get(key, key)) as (cursor, user_permissions, _):
            if key == REQUESTS:
                options = []
                for permission_id, code, name in rows(
                    cursor, "SELECT id,code,name FROM permission ORDER BY id"
                ):
                    if code not in user_permissions:
                        options.append((permission_id, name + " · " + code))
                return options, set()
            if key == PERMISSIONS:
                return rows(cursor, "SELECT id,name FROM permission_group ORDER BY id"), {
                    v[0]
                    for v in rows(cursor, "SELECT group_id FROM permission WHERE id=%s", (record_id,))
                }
            if key in (ASSIGN, ROLES):
                table, parent, child, options = self.relation(key)
                return rows(cursor, f"SELECT id,CONCAT(name,' · ',code) FROM {options} ORDER BY id"), {
                    v[0]
                    for v in rows(cursor, f"SELECT {child} FROM {table} WHERE {parent}=%s", (record_id,))
                }
            raise ValueError("未知操作")

    @staticmethod
    # 负责人 孔国涛。按最新分工标注。
    def relation(key):
        if key == ASSIGN:
            return "user_role", "user_id", "role_id", "role"
        if key == ROLES:
            return "role_permission", "role_id", "permission_id", "permission"
        raise ValueError("未知分配类型")

    # 负责人 孔国涛。按最新分工标注。
    def assign(self, session, key, record_id, selected):
        table, parent, child, _ = self.relation(key)
        with self.checked(session, key) as (cursor, user_permissions, tree):
            source = "users" if key == ASSIGN else "role"
            if not rows(cursor, f"SELECT id FROM {source} WHERE id=%s FOR UPDATE", (record_id,)):
                raise ValueError("目标已不存在")
            if key == ASSIGN and record_id == session.user_id:
                raise PermissionError("请由另一位管理员调整本人的角色")
            if key == ROLES and rows(
                cursor, "SELECT id FROM role WHERE id=%s AND code='ADMIN'", (record_id,)
            ):
                required_permissions = {
                    i for i, c in rows(cursor, "SELECT id,code FROM permission") if c in ROUTES.values()
                }
                required_permissions.update(item[0] for item in rows(cursor,"SELECT id FROM permission WHERE code='FILE_WRITE'"))
                if not required_permissions <= set(selected):
                    raise ValueError("系统管理员必须保留核心权限")
            cursor.execute(f"DELETE FROM {table} WHERE {parent}=%s", (record_id,))
            for item in set(selected):
                cursor.execute(f"INSERT INTO {table}({parent},{child}) VALUES(%s,%s)", (record_id, item))
            self.guard(cursor)
            audit(cursor, session.user_id, "ASSIGN", table, record_id)

    @staticmethod
    # 负责人 孔国涛。按最新分工标注。
    def guard(cursor):
        if not rows(
            cursor,
            """SELECT u.id FROM users u JOIN user_role ur ON u.id=ur.user_id
            JOIN role r ON r.id=ur.role_id WHERE r.code='ADMIN' AND u.status='ACTIVE' FOR UPDATE""",
        ):
            raise ValueError("至少保留一位启用的系统管理员")

    # 负责人 孔国涛。按最新分工标注。
    def save(self, session, key, record_id, code, name, extra=None):
        table = TABLE[key]
        code = code.strip()
        if not code or len(code) > 80:
            raise ValueError("请填写有效账号或编码")
        with self.checked(session, ACCESS[key]) as (cursor, user_permissions, tree):
            if record_id is not None:
                field = "username" if key == USERS else "code"
                existing = rows(
                    cursor, f"SELECT {field} FROM {table} WHERE id=%s FOR UPDATE", (record_id,)
                )
                if not existing:
                    raise ValueError("记录已不存在")
                if key != USERS and existing[0][0] != code:
                    raise ValueError("编码不可变更，请编辑名称")
            if key == USERS:
                if name not in ("ACTIVE", "DISABLED") or (
                    record_id == session.user_id and name != "ACTIVE"
                ):
                    raise ValueError("不能禁用当前账号")
                fields = {"username": code, "status": name}
                if extra or record_id is None:
                    if not extra or not 8 <= len(extra) <= 128:
                        raise ValueError("密码需 8 至 128 位")
                    fields["password_hash"] = password_hash(extra)
            else:
                if not re.fullmatch("[A-Z][A-Z0-9_]{0,63}", code) or not 1 <= len(name.strip()) <= 100:
                    raise ValueError(
                        "编码以大写字母开头，限大写字母、数字和下划线，最长64位。名称需1至100字"
                    )
                fields = {"code": code, "name": name.strip()}
                if key == PERMISSIONS:
                    fields["group_id"] = extra
            if record_id is None:
                cursor.execute(
                    f"INSERT INTO {table} ({','.join(fields)}) VALUES ({','.join(['%s'] * len(fields))})",
                    tuple(fields.values()),
                )
                record_id = cursor.lastrowid
                action = "CREATE"
            else:
                cursor.execute(
                    f"UPDATE {table} SET " + ",".join(f + "=%s" for f in fields) + " WHERE id=%s",
                    (*fields.values(), record_id),
                )
                action = "UPDATE"
            if key == USERS:
                self.guard(cursor)
            audit(cursor, session.user_id, action, table, record_id)
            return record_id

    # 负责人 孔国涛。按最新分工标注。
    def delete(self, session, key, record_id):
        table = TABLE[key]
        with self.checked(session, ACCESS[key]) as (cursor, user_permissions, tree):
            if key == USERS and record_id == session.user_id:
                raise ValueError("不能删除当前账号")
            if key != USERS:
                found = rows(cursor, f"SELECT code FROM {table} WHERE id=%s FOR UPDATE", (record_id,))
                if found and found[0][0] in {"ADMIN", "USER", "SECURITY", "FILE_WRITE", *ROUTES.values()}:
                    raise ValueError("内置项不可删除")
            cursor.execute(f"DELETE FROM {table} WHERE id=%s", (record_id,))
            if not cursor.rowcount:
                raise ValueError("记录已不存在")
            if key == USERS:
                self.guard(cursor)
            audit(cursor, session.user_id, "DELETE", table, record_id)
