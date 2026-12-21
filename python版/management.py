"""管理表单及列表共用的数据接口。"""
import re
from core import Services, rows, audit, password_hash, ROUTES, U,R,A,P,Q,V,G,L,D

GROUP='groups'
ACCESS={U:U,R:R,P:P,GROUP:P,A:A}
TABLE={U:'users',R:'role',P:'permission',GROUP:'permission_group'}
LIST={
 U:('编号 用户名 状态','SELECT id,username,status FROM users ORDER BY id'),
 A:('编号 用户名 角色',"""SELECT u.id,u.username,GROUP_CONCAT(r.name ORDER BY r.id)
    FROM users u LEFT JOIN user_role ur ON u.id=ur.user_id LEFT JOIN role r ON r.id=ur.role_id
    GROUP BY u.id,u.username ORDER BY u.id"""),
 R:('编号 角色码 角色名 已配权限',"""SELECT r.id,r.code,r.name,GROUP_CONCAT(p.name ORDER BY p.id)
    FROM role r LEFT JOIN role_permission rp ON r.id=rp.role_id LEFT JOIN permission p ON p.id=rp.permission_id
    GROUP BY r.id,r.code,r.name ORDER BY r.id"""),
 P:('编号 权限码 名称 分组','SELECT p.id,p.code,p.name,g.name FROM permission p JOIN permission_group g ON g.id=p.group_id ORDER BY p.id'),
 GROUP:('编号 分组码 名称','SELECT id,code,name FROM permission_group ORDER BY id'),
 Q:('编号 权限 状态 理由 提交时间UTC 审批时间UTC',"""SELECT r.id,p.name,r.status,r.reason,r.submitted_at,r.reviewed_at
    FROM permission_request r JOIN permission p ON p.id=r.permission_id WHERE applicant_id=%s ORDER BY r.id DESC"""),
 V:('编号 申请人 权限 状态 理由 提交时间UTC',"""SELECT r.id,u.username,p.name,r.status,r.reason,r.submitted_at
    FROM permission_request r JOIN users u ON u.id=r.applicant_id JOIN permission p ON p.id=r.permission_id
    ORDER BY (r.status='PENDING') DESC,r.id DESC"""),
 G:('编号 申请人 权限 状态 生效UTC 到期UTC 撤销UTC',"""SELECT g.id,u.username,p.name,
    CASE WHEN r.status<>'APPROVED' THEN '未批准' WHEN g.revoked_at IS NOT NULL THEN '已撤销'
    WHEN g.expires_at<=UTC_TIMESTAMP(6) THEN '已过期' WHEN g.granted_at>UTC_TIMESTAMP(6) THEN '未生效'
    ELSE '有效' END,g.granted_at,g.expires_at,g.revoked_at FROM personal_grant g
    JOIN permission_request r ON r.id=g.request_id JOIN users u ON u.id=r.applicant_id
    JOIN permission p ON p.id=r.permission_id ORDER BY g.id DESC"""),
 L:('编号 操作者 操作 对象类型 对象编号 结果 时间UTC',"""SELECT a.id,COALESCE(u.username,'未确认'),a.action,a.target_type,a.target_id,a.result,a.occurred_at
    FROM audit_log a LEFT JOIN users u ON u.id=a.actor_id WHERE 1=1""")
}


class Manager(Services):
    def page(self,s,key,filters=None,opening=False):
        with self.checked(s,P if key==GROUP else key,opening) as (x,codes,_):
            if key==D:
                return []
            query=LIST[key][1]
            args=[s.user_id] if key==Q else []
            if key==L:
                for condition,value in zip(['u.username=%s','a.action=%s','a.target_type=%s',
                        'a.target_id=%s','a.result=%s','a.occurred_at>=%s','a.occurred_at<%s'],filters or []):
                    if value:
                        query+=' AND '+condition
                        args.append(value)
                query+=' ORDER BY a.id DESC LIMIT 200'
            return rows(x,query,tuple(args))

    def choices(self,s,key,ident=None):
        with self.checked(s,ACCESS.get(key,key)) as (x,codes,_):
            if key==Q:
                return [(i,n+' · '+c) for i,c,n in rows(x,'SELECT id,code,name FROM permission ORDER BY id') if c not in codes],set()
            if key==P:
                return rows(x,'SELECT id,name FROM permission_group ORDER BY id'),{
                    v[0] for v in rows(x,'SELECT group_id FROM permission WHERE id=%s',(ident,))}
            if key in (A,R):
                table,parent,child,options=self.relation(key)
                return rows(x,f"SELECT id,CONCAT(name,' · ',code) FROM {options} ORDER BY id"),{
                    v[0] for v in rows(x,f'SELECT {child} FROM {table} WHERE {parent}=%s',(ident,))}
            raise ValueError('未知操作')

    @staticmethod
    def relation(key):
        if key==A:
            return 'user_role','user_id','role_id','role'
        if key==R:
            return 'role_permission','role_id','permission_id','permission'
        raise ValueError('未知分配类型')

    def assign(self,s,key,ident,selected):
        table,parent,child,_=self.relation(key)
        with self.checked(s,key) as (x,codes,tree):
            source='users' if key==A else 'role'
            if not rows(x,f'SELECT id FROM {source} WHERE id=%s FOR UPDATE',(ident,)):
                raise ValueError('目标已不存在')
            if key==A and ident==s.user_id:
                raise PermissionError('请由另一位管理员调整本人的角色')
            if key==R and rows(x,"SELECT id FROM role WHERE id=%s AND code='ADMIN'",(ident,)):
                need={i for i,c in rows(x,'SELECT id,code FROM permission') if c in ROUTES.values()}
                if not need <= set(selected):
                    raise ValueError('系统管理员必须保留核心权限')
            x.execute(f'DELETE FROM {table} WHERE {parent}=%s',(ident,))
            for item in set(selected):
                x.execute(f'INSERT INTO {table}({parent},{child}) VALUES(%s,%s)',(ident,item))
            self.guard(x)
            audit(x,s.user_id,'ASSIGN',table,ident)

    @staticmethod
    def guard(x):
        if not rows(x,"""SELECT u.id FROM users u JOIN user_role ur ON u.id=ur.user_id
            JOIN role r ON r.id=ur.role_id WHERE r.code='ADMIN' AND u.status='ACTIVE' FOR UPDATE"""):
            raise ValueError('至少保留一位启用的系统管理员')

    def save(self,s,key,ident,code,name,extra=None):
        table=TABLE[key]
        code=code.strip()
        if not code or len(code)>80:
            raise ValueError('请填写有效账号或编码')
        with self.checked(s,ACCESS[key]) as (x,codes,tree):
            if ident is not None:
                prev=rows(x,f'SELECT * FROM {table} WHERE id=%s FOR UPDATE',(ident,))
                if not prev:
                    raise ValueError('记录已不存在')
                if key!=U and prev[0][-2]!=code:
                    raise ValueError('编码不可变更，请编辑名称')
            if key==U:
                if name not in ('ACTIVE','DISABLED') or (ident==s.user_id and name!='ACTIVE'):
                    raise ValueError('不能禁用当前账号')
                fields={'username':code,'status':name}
                if extra or ident is None:
                    if not extra or not 8<=len(extra)<=128:
                        raise ValueError('密码需 8 至 128 位')
                    fields['password_hash']=password_hash(extra)
            else:
                if not re.fullmatch('[A-Z][A-Z0-9_]{0,63}',code) or not 1<=len(name.strip())<=100:
                    raise ValueError('编码以大写字母开头，限大写字母、数字和下划线，最长64位。名称需1至100字')
                fields={'code':code,'name':name.strip()}
                if key==P:
                    fields['group_id']=extra
            if ident is None:
                x.execute(f"INSERT INTO {table} ({','.join(fields)}) VALUES ({','.join(['%s']*len(fields))})",tuple(fields.values()))
                ident=x.lastrowid
                action='CREATE'
            else:
                x.execute(f"UPDATE {table} SET "+','.join(f+'=%s' for f in fields)+' WHERE id=%s',(*fields.values(),ident))
                action='UPDATE'
            if key==U:
                self.guard(x)
            audit(x,s.user_id,action,table,ident)
            return ident

    def delete(self,s,key,ident):
        table=TABLE[key]
        with self.checked(s,ACCESS[key]) as (x,codes,tree):
            if key==U and ident==s.user_id:
                raise ValueError('不能删除当前账号')
            if key!=U:
                found=rows(x,f'SELECT code FROM {table} WHERE id=%s FOR UPDATE',(ident,))
                if found and found[0][0] in {'ADMIN','USER','SECURITY',*ROUTES.values()}:
                    raise ValueError('内置项不可删除')
            x.execute(f'DELETE FROM {table} WHERE id=%s',(ident,))
            if not x.rowcount:
                raise ValueError('记录已不存在')
            if key==U:
                self.guard(x)
            audit(x,s.user_id,'DELETE',table,ident)
