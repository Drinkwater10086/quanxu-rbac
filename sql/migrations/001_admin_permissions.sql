-- 增量迁移：为已执行过 PR #2 建表与种子的开发库补充
-- USER_MANAGE、ROLE_MANAGE 两个权限项和「系统管理」菜单组。
--
-- 特点：
--   1. 全部按业务码（permission.code、role.code、menu.route、menu.label）匹配，
--      不依赖自增主键，因此不会与已有记录的主键冲突。
--   2. 可重复执行：第二次运行不会插入任何行。
--   3. 只新增行，不修改、不删除已有数据。
--
-- 全新的库直接执行 sql/schema.sql + sql/seed.sql 即可，不需要本脚本。

START TRANSACTION;

INSERT INTO permission (group_id, code, name)
SELECT g.id, 'USER_MANAGE', '用户管理'
FROM permission_group g
WHERE g.code = 'SECURITY'
  AND NOT EXISTS (SELECT 1 FROM permission p WHERE p.code = 'USER_MANAGE');

INSERT INTO permission (group_id, code, name)
SELECT g.id, 'ROLE_MANAGE', '角色与权限配置'
FROM permission_group g
WHERE g.code = 'SECURITY'
  AND NOT EXISTS (SELECT 1 FROM permission p WHERE p.code = 'ROLE_MANAGE');

INSERT INTO role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM role r
JOIN permission p ON p.code IN ('USER_MANAGE', 'ROLE_MANAGE')
WHERE r.code = 'ADMIN'
  AND NOT EXISTS (
      SELECT 1 FROM role_permission rp
      WHERE rp.role_id = r.id AND rp.permission_id = p.id
  );

INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT NULL, NULL, '系统管理', NULL, 20
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM menu
    WHERE parent_id IS NULL AND route IS NULL AND label = '系统管理'
);

INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT parent.id, p.id, '用户管理', 'admin.users', 10
FROM menu parent
JOIN permission p ON p.code = 'USER_MANAGE'
WHERE parent.parent_id IS NULL AND parent.route IS NULL AND parent.label = '系统管理'
  AND NOT EXISTS (SELECT 1 FROM menu m WHERE m.route = 'admin.users');

INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT parent.id, p.id, '角色与权限', 'admin.roles', 20
FROM menu parent
JOIN permission p ON p.code = 'ROLE_MANAGE'
WHERE parent.parent_id IS NULL AND parent.route IS NULL AND parent.label = '系统管理'
  AND NOT EXISTS (SELECT 1 FROM menu m WHERE m.route = 'admin.roles');

INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT parent.id, p.id, '角色分配', 'admin.assign', 30
FROM menu parent
JOIN permission p ON p.code = 'ROLE_ASSIGN'
WHERE parent.parent_id IS NULL AND parent.route IS NULL AND parent.label = '系统管理'
  AND NOT EXISTS (SELECT 1 FROM menu m WHERE m.route = 'admin.assign');

COMMIT;
