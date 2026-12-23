"""保留旧入口，已有测试和脚本仍可按原名称导入。"""

from database import Database, rows, BASE
from authorized import Session, get_user_permissions as permissions
from passwords import matches, password_hash
from audit import audit
from approval import ApprovalService as Services
from menus import (
    ROUTES,
    menu_tree,
    flatten,
    USERS as U,
    ROLES as R,
    ASSIGN as A,
    PERMISSIONS as P,
    REQUESTS as Q,
    REVIEW as V,
    GRANTS as G,
    AUDIT as L,
    DEMO as D,
)
