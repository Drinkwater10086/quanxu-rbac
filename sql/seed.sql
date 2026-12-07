-- Apply once to a disposable development schema after schema.sql.
START TRANSACTION;

INSERT INTO users (id, username, password_hash, status) VALUES
    (1, 'admin', 'pbkdf2-sha256$600000$lcYzMBm7pFFqwo+Ythsv3w==$5POFHiEKWLGxSIUV9QnVcSowYq0oA1EkkOI8sr+nn1E=', 'ACTIVE'),
    (2, 'alice', 'pbkdf2-sha256$600000$6LE9IVwmiYjCjL6qvzO+RQ==$MZo4Q/XmNEDbIEZFNEXEenMnA0/U12F8ylv/cLnNTVs=', 'ACTIVE'),
    (3, 'bob', 'pbkdf2-sha256$600000$ukyUNlimBAP1To8Pzc6aoQ==$MSWnOoXY6Q/LvwiC4Rzywl2J5spgLvsrdfrVwHQRQII=', 'ACTIVE'),
    (4, 'disabled', 'pbkdf2-sha256$600000$TSYL1xkizbIkZF/sElGhEA==$zpg2pce3PqUuBP9b4+mlhzqT5e/wffrIGd+vhRDmgns=', 'DISABLED');

INSERT INTO role (id, code, name) VALUES
    (1, 'ADMIN', '系统管理员'),
    (2, 'USER', '普通用户');
INSERT INTO user_role (user_id, role_id) VALUES (1, 1), (2, 2), (3, 2), (4, 2);

INSERT INTO permission_group (id, code, name) VALUES (1, 'SECURITY', '安全管理');
INSERT INTO permission (id, group_id, code, name) VALUES
    (1, 1, 'DEMO_ACCESS', '示范入口'),
    (2, 1, 'ROLE_ASSIGN', '角色分配'),
    (3, 1, 'REQUEST_REVIEW', '权限审批'),
    (4, 1, 'AUDIT_VIEW', '审计查询'),
    (5, 1, 'USER_MANAGE', '用户管理'),
    (6, 1, 'ROLE_MANAGE', '角色与权限配置'),
    (7, 1, 'REQUEST_SUBMIT', '权限申请'),
    (8, 1, 'PERMISSION_MANAGE', '权限目录维护');
INSERT INTO role_permission (role_id, permission_id)
    VALUES (1, 1), (1, 2), (1, 3), (1, 4), (1, 5), (1, 6), (1, 7), (1, 8), (2, 7);

INSERT INTO menu (id, parent_id, permission_id, label, route, sort_order)
    VALUES (1, NULL, NULL, '权限验证', NULL, 10);
INSERT INTO menu (id, parent_id, permission_id, label, route, sort_order)
    VALUES (2, 1, 1, '示范入口', 'demo.access', 10);
INSERT INTO menu (id, parent_id, permission_id, label, route, sort_order)
    VALUES (3, NULL, NULL, '系统管理', NULL, 20);
INSERT INTO menu (id, parent_id, permission_id, label, route, sort_order)
    VALUES (4, 3, 5, '用户管理', 'admin.users', 10);
INSERT INTO menu (id, parent_id, permission_id, label, route, sort_order)
    VALUES (5, 3, 6, '角色与权限', 'admin.roles', 20);
INSERT INTO menu (id, parent_id, permission_id, label, route, sort_order)
    VALUES (6, 3, 2, '角色分配', 'admin.assign', 30);
INSERT INTO menu (id, parent_id, permission_id, label, route, sort_order)
    VALUES (7, NULL, NULL, '权限管理', NULL, 30);
INSERT INTO menu (id, parent_id, permission_id, label, route, sort_order)
    VALUES (8, 7, 7, '我的申请', 'request.mine', 10);
INSERT INTO menu (id, parent_id, permission_id, label, route, sort_order)
    VALUES (9, 7, 3, '权限审批', 'review.pending', 20);
INSERT INTO menu (id, parent_id, permission_id, label, route, sort_order)
    VALUES (10, 7, 3, '个人授权', 'grant.manage', 30);
INSERT INTO menu (id, parent_id, permission_id, label, route, sort_order)
    VALUES (11, 7, 4, '操作审计', 'audit.view', 40);
INSERT INTO menu (id, parent_id, permission_id, label, route, sort_order)
    VALUES (12, 3, 8, '权限目录', 'admin.permissions', 40);

COMMIT;
