from menus import ROUTES, USERS, ROLES, ASSIGN, PERMISSIONS, REQUESTS, REVIEW, GRANTS, AUDIT, DEMO

GROUP = "groups"
ACCESS = {USERS: USERS, ROLES: ROLES, PERMISSIONS: PERMISSIONS, GROUP: PERMISSIONS, ASSIGN: ASSIGN}
TABLE = {USERS: "users", ROLES: "role", PERMISSIONS: "permission", GROUP: "permission_group"}
LIST = {
    USERS: ("编号 用户名 状态", "SELECT id,username,status FROM users ORDER BY id"),
    ASSIGN: (
        "编号 用户名 角色",
        """SELECT u.id,u.username,GROUP_CONCAT(r.name ORDER BY r.id)
    FROM users u LEFT JOIN user_role ur ON u.id=ur.user_id LEFT JOIN role r ON r.id=ur.role_id
    GROUP BY u.id,u.username ORDER BY u.id""",
    ),
    ROLES: (
        "编号 角色码 角色名 已配权限",
        """SELECT r.id,r.code,r.name,GROUP_CONCAT(p.name ORDER BY p.id)
    FROM role r LEFT JOIN role_permission rp ON r.id=rp.role_id LEFT JOIN permission p ON p.id=rp.permission_id
    GROUP BY r.id,r.code,r.name ORDER BY r.id""",
    ),
    PERMISSIONS: (
        "编号 权限码 名称 分组",
        "SELECT p.id,p.code,p.name,g.name FROM permission p JOIN permission_group g ON g.id=p.group_id ORDER BY p.id",
    ),
    GROUP: ("编号 分组码 名称", "SELECT id,code,name FROM permission_group ORDER BY id"),
    REQUESTS: (
        "编号 权限 状态 理由 提交时间UTC 审批时间UTC",
        """SELECT r.id,p.name,r.status,r.reason,r.submitted_at,r.reviewed_at
    FROM permission_request r JOIN permission p ON p.id=r.permission_id WHERE applicant_id=%s ORDER BY r.id DESC""",
    ),
    REVIEW: (
        "编号 申请人 权限 状态 理由 提交时间UTC",
        """SELECT r.id,u.username,p.name,r.status,r.reason,r.submitted_at
    FROM permission_request r JOIN users u ON u.id=r.applicant_id JOIN permission p ON p.id=r.permission_id
    ORDER BY (r.status='PENDING') DESC,r.id DESC""",
    ),
    GRANTS: (
        "编号 申请人 权限 状态 生效UTC 到期UTC 撤销UTC",
        """SELECT g.id,u.username,p.name,
    CASE WHEN r.status<>'APPROVED' THEN '未批准' WHEN g.revoked_at IS NOT NULL THEN '已撤销'
    WHEN g.expires_at<=UTC_TIMESTAMP(6) THEN '已过期' WHEN g.granted_at>UTC_TIMESTAMP(6) THEN '未生效'
    ELSE '有效' END,g.granted_at,g.expires_at,g.revoked_at FROM personal_grant g
    JOIN permission_request r ON r.id=g.request_id JOIN users u ON u.id=r.applicant_id
    JOIN permission p ON p.id=r.permission_id ORDER BY g.id DESC""",
    ),
    AUDIT: (
        "编号 操作者 操作 对象类型 对象编号 结果 时间UTC",
        """SELECT a.id,COALESCE(u.username,'未确认'),a.action,a.target_type,a.target_id,a.result,a.occurred_at
    FROM audit_log a LEFT JOIN users u ON u.id=a.actor_id WHERE 1=1""",
    ),
}
