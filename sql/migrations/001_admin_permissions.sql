-- 增量迁移：为已执行过 PR #2 建表与种子的开发库补充
-- USER_MANAGE、ROLE_MANAGE 两个权限项和「系统管理」菜单组。
--
-- 设计要点：
--   1. 按业务码匹配（permission.code、role.code、menu.route、menu.label），
--      不依赖自增主键，避免与已有记录主键冲突。
--   2. 可重复执行：第二次运行不会插入任何行。
--   3. 只新增行，不修改、不删除已有数据。
--   4. 子菜单的父项必须唯一。若历史库里存在多个同名顶级「系统管理」菜单，
--      父项无法唯一确定，脚本会在写入前用带 CHECK 的临时表明确失败
--      （错误名 system_menu_parent_must_be_unique），事务回滚、不留半套数据，
--      由维护者先清理重复父菜单后重跑。
--
-- 全新的库直接执行 sql/schema.sql + sql/seed.sql 即可，不需要本脚本。

START TRANSACTION;

-- 0. 前置校验：顶级「系统管理」菜单最多只能有一个。
DROP TEMPORARY TABLE IF EXISTS migration_guard;
CREATE TEMPORARY TABLE migration_guard (
    system_menu_parents INT NOT NULL,
    CONSTRAINT system_menu_parent_must_be_unique CHECK (system_menu_parents <= 1)
);
INSERT INTO migration_guard (system_menu_parents)
SELECT COUNT(*)
FROM menu
WHERE parent_id IS NULL AND route IS NULL AND label = '系统管理';

-- 1. 父菜单不存在时创建；已存在则保持不变。
INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT NULL, NULL, '系统管理', NULL, 20
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM menu
    WHERE parent_id IS NULL AND route IS NULL AND label = '系统管理'
);

-- 2. 权限项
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

-- 3. 角色授权
INSERT INTO role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM role r
JOIN permission p ON p.code IN ('USER_MANAGE', 'ROLE_MANAGE')
WHERE r.code = 'ADMIN'
  AND NOT EXISTS (
      SELECT 1 FROM role_permission rp
      WHERE rp.role_id = r.id AND rp.permission_id = p.id
  );

-- 4. 子菜单：父项取最小的那个顶级「系统管理」ID，即使历史数据里出现了
--    重复父菜单也不会写成多行；真正阻断重复的情况由第 0 步的校验负责。
INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT (SELECT MIN(m.id) FROM menu m
        WHERE m.parent_id IS NULL AND m.route IS NULL AND m.label = '系统管理'),
       p.id, '用户管理', 'admin.users', 10
FROM permission p
WHERE p.code = 'USER_MANAGE'
  AND NOT EXISTS (SELECT 1 FROM menu x WHERE x.route = 'admin.users');

INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT (SELECT MIN(m.id) FROM menu m
        WHERE m.parent_id IS NULL AND m.route IS NULL AND m.label = '系统管理'),
       p.id, '角色与权限', 'admin.roles', 20
FROM permission p
WHERE p.code = 'ROLE_MANAGE'
  AND NOT EXISTS (SELECT 1 FROM menu x WHERE x.route = 'admin.roles');

INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT (SELECT MIN(m.id) FROM menu m
        WHERE m.parent_id IS NULL AND m.route IS NULL AND m.label = '系统管理'),
       p.id, '角色分配', 'admin.assign', 30
FROM permission p
WHERE p.code = 'ROLE_ASSIGN'
  AND NOT EXISTS (SELECT 1 FROM menu x WHERE x.route = 'admin.assign');

DROP TEMPORARY TABLE IF EXISTS migration_guard;

COMMIT;
