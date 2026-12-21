"""数据库、身份和业务规则。每次操作使用独立连接。"""
import base64
import configparser
import hashlib
import hmac
import os
import re
import sys
from contextlib import contextmanager
from dataclasses import dataclass
from pathlib import Path

import mysql.connector

BASE = Path(sys.executable).resolve().parent if getattr(sys,'frozen',False) else Path(__file__).resolve().parent
ROUTES = {
    'demo.access':'DEMO_ACCESS', 'admin.users':'USER_MANAGE',
    'admin.roles':'ROLE_MANAGE', 'admin.assign':'ROLE_ASSIGN',
    'admin.permissions':'PERMISSION_MANAGE', 'request.mine':'REQUEST_SUBMIT',
    'review.pending':'REQUEST_REVIEW', 'grant.manage':'REQUEST_REVIEW',
    'audit.view':'AUDIT_VIEW',
}
D = 'demo.access'
U,R,A,P = 'admin.users','admin.roles','admin.assign','admin.permissions'
Q,V,G,L = 'request.mine','review.pending','grant.manage','audit.view'


def rows(x, sql, params=()):
    x.execute(sql, params)
    return x.fetchall()


class Database:
    def __init__(self, path=BASE/'db.ini'):
        cfg = configparser.ConfigParser(interpolation=None)
        if not cfg.read(path, encoding='utf-8-sig') or 'mysql' not in cfg:
            raise ValueError('请先按 db.example.ini 填写 db.ini')
        opts = cfg['mysql']
        self.name = opts['database']
        if not re.fullmatch(r'[A-Za-z0-9_]{1,64}', self.name) or self.name.lower() in {
                'mysql','sys','performance_schema','information_schema'}:
            raise ValueError('请指定独立业务库，库名仅用字母、数字和下划线')
        self.options = dict(host=opts['host'], port=int(opts['port']), user=opts['user'],
                            password=opts['password'], connection_timeout=5, charset='utf8mb4')

    def connect(self, server=False):
        return mysql.connector.connect(**self.options, database=None if server else self.name)

    @contextmanager
    def transaction(self, server=False):
        with self.connect(server) as c, c.cursor(buffered=True) as x:
            try:
                c.autocommit = False
                x.execute('SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED')
                yield x
                c.commit()
            except Exception:
                c.rollback()
                raise

    def initialize(self):
        local = self.options['host'] in ('localhost','127.0.0.1')
        with self.transaction(True) as x:
            # 锁从检查库是否存在开始，一直持有到连接关闭。
            if rows(x,"SELECT GET_LOCK(SHA2(CONCAT('quanxu:',%s),256), 5)",(self.name,))[0][0] != 1:
                raise ValueError('另一窗口正在初始化，请稍后重试')
            quoted = f"`{self.name}`"
            try:
                x.execute(f'USE {quoted}')
            except mysql.connector.Error as e:
                if e.errno != 1049 or not local:
                    raise
                x.execute(f'CREATE DATABASE {quoted} CHARACTER SET utf8mb4')
                x.execute(f'USE {quoted}')
            tables = {r[0] for r in rows(x,'SHOW TABLES')}
            required = set('users role user_role permission_group permission role_permission menu permission_request personal_grant audit_log'.split())
            if tables:
                if not required <= tables or not rows(x,'SELECT 1 FROM users LIMIT 1'):
                    raise ValueError('已有库缺少必要表或用户，请检查库名，已停止自动导入')
                return
            if not local:
                raise ValueError('只自动初始化本机空库')
            for file in ['schema.sql','seed.sql','migrations/001_request_module.sql']:
                script = (BASE/'sql'/file).read_text(encoding='utf-8-sig')
                script = '\n'.join(line for line in script.splitlines() if not line.lstrip().startswith('--'))
                for stmt in re.split(r';[ \t]*(?:\n|$)',script):
                    if stmt.strip():
                        x.execute(stmt)


@dataclass(frozen=True)
class Session:
    user_id: int
    username: str


def password_hash(password, salt=None):
    salt = salt or os.urandom(16)
    digest = hashlib.pbkdf2_hmac('sha256',password.encode(),salt,600000,32)
    return 'pbkdf2-sha256$600000$' + '$'.join(base64.b64encode(v).decode() for v in (salt,digest))


def matches(password, encoded):
    try:
        algorithm, rounds, text, _ = encoded.split('$')
        salt = base64.b64decode(text,validate=True)
        return (algorithm == 'pbkdf2-sha256' and rounds == '600000' and len(salt)==16
                and hmac.compare_digest(password_hash(password,salt),encoded))
    except (ValueError, TypeError):
        return False


def audit(x, actor, action, kind, target, result='SUCCESS'):
    x.execute("""INSERT INTO audit_log(actor_id,action,target_type,target_id,result,occurred_at)
                 VALUES(%s,%s,%s,%s,%s,UTC_TIMESTAMP(6))""",
              (actor,action,kind,str(target) if target is not None else None,result))


def permissions(x, uid):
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
    return {r[0] for r in rows(x,sql,(uid,uid))}


def menu_tree(x, codes):
    children = {}
    for mid,parent,label,route,code in rows(x,"""SELECT m.id,m.parent_id,m.label,m.route,p.code
            FROM menu m LEFT JOIN permission p ON p.id=m.permission_id ORDER BY m.sort_order,m.id"""):
        children.setdefault(parent,[]).append((mid,label,route,code))

    def build(parent):
        result = []
        for mid,label,route,code in children.get(parent,[]):
            if code and code not in codes:
                continue
            sub = build(mid)
            if route and (route not in ROUTES or ROUTES[route]!=code):
                continue
            if route or sub:
                result.append((mid,label,route,sub))
        return result
    return build(None)


def flatten(tree):
    for mid,label,route,sub in tree:
        if route:
            yield route,mid
        yield from flatten(sub)


class Services:
    def __init__(self, db):
        self.db = db
        self.session = None

    def login(self, username, password):
        self.session = None
        with self.db.transaction() as x:
            found = rows(x,'SELECT id,username,password_hash,status FROM users WHERE username=%s',(username.strip(),))
            account = found[0] if found else None
            ok = account and account[3]=='ACTIVE' and matches(password,account[2])
            audit(x,account[0] if ok else None,'LOGIN','USER',account[0] if account else None,
                  'SUCCESS' if ok else 'DENIED')
        if ok:
            self.session = Session(account[0],account[1])
        return self.session

    def logout(self):
        self.session = None

    @contextmanager
    def checked(self, session, route=None, opening=False):
        if not session or session is not self.session:
            raise PermissionError('会话已结束，请重新登录')
        with self.db.transaction() as x:
            uid = session.user_id
            if not rows(x,"SELECT id FROM users WHERE id=%s AND status='ACTIVE' FOR UPDATE",(uid,)):
                raise PermissionError('账号已停用或不存在')
            codes = permissions(x,uid)
            tree = menu_tree(x,codes)
            if route:
                mid = dict(flatten(tree)).get(route)
                if mid is None or ROUTES[route] not in codes:
                    raise PermissionError('当前账号没有此操作权限，请刷新菜单')
                if opening:
                    audit(x,uid,'MENU_OPEN','MENU',mid)
            yield x,codes,tree

    def menus(self,s):
        with self.checked(s) as (_,codes,tree):
            return codes,tree

    def submit(self,s,pid,reason):
        reason = reason.strip()
        if not 1 <= len(reason) <= 500:
            raise ValueError('理由需填写 1 至 500 字')
        with self.checked(s,Q) as (x,codes,_):
            found = rows(x,'SELECT code FROM permission WHERE id=%s',(pid,))
            if not found or found[0][0] in codes:
                raise ValueError('权限不存在或已经拥有')
            if rows(x,"SELECT id FROM permission_request WHERE applicant_id=%s AND permission_id=%s AND status='PENDING'",(s.user_id,pid)):
                raise ValueError('已提交该权限，正在等待审批')
            x.execute("""INSERT INTO permission_request(applicant_id,permission_id,reason,submitted_at)
                         VALUES(%s,%s,%s,UTC_TIMESTAMP(6))""",(s.user_id,pid,reason))
            rid=x.lastrowid
            audit(x,s.user_id,'REQUEST_SUBMIT','REQUEST',rid)
            return rid

    def review(self,s,rid,approve,expiry=None):
        with self.checked(s,V) as (x,_,tree):
            found=rows(x,"SELECT applicant_id FROM permission_request WHERE id=%s AND status='PENDING' FOR UPDATE",(rid,))
            if not found:
                raise ValueError('申请已经处理或不存在')
            if found[0][0]==s.user_id:
                raise PermissionError('不能审批自己的申请')
            if approve and expiry and not rows(x,'SELECT %s > UTC_TIMESTAMP(6)',(expiry,))[0][0]:
                raise ValueError('到期时间必须晚于现在')
            status='APPROVED' if approve else 'REJECTED'
            x.execute("""UPDATE permission_request SET reviewer_id=%s,status=%s,reviewed_at=UTC_TIMESTAMP(6)
                         WHERE id=%s AND status='PENDING'""",(s.user_id,status,rid))
            if x.rowcount!=1:
                raise ValueError('申请状态已改变')
            if approve:
                x.execute('INSERT INTO personal_grant(request_id,granted_at,expires_at) VALUES(%s,UTC_TIMESTAMP(6),%s)',(rid,expiry))
                audit(x,s.user_id,'GRANT_CREATE','GRANT',x.lastrowid)
            audit(x,s.user_id,status,'REQUEST',rid)

    def revoke(self,s,gid):
        with self.checked(s,G) as (x,_,tree):
            x.execute("UPDATE personal_grant SET revoked_at=UTC_TIMESTAMP(6) WHERE id=%s AND revoked_at IS NULL",(gid,))
            if x.rowcount!=1:
                raise ValueError('该授权已被撤销或不存在')
            audit(x,s.user_id,'GRANT_REVOKE','GRANT',gid)
