-- 权限目录维护模块增量脚本：适用于已执行 schema.sql + seed.sql 的现有开发库，可重复执行。
-- 新增行由数据库分配主键；已存在的数据按权限码、角色码、菜单路由查找，
-- 父级分组按「顶级 + 无路由 + 标签」查找，不覆盖任何既有记录，可安全用于带自定义数据的库。

START TRANSACTION;

-- 1. 权限码：按 code 幂等插入
SET @security_group_id := (SELECT id FROM permission_group WHERE code = 'SECURITY' LIMIT 1);
SET @permission_manage_id := (SELECT id FROM permission WHERE code = 'PERMISSION_MANAGE' LIMIT 1);
INSERT INTO permission (group_id, code, name)
SELECT @security_group_id, 'PERMISSION_MANAGE', '权限目录维护' FROM DUAL
WHERE @permission_manage_id IS NULL AND @security_group_id IS NOT NULL;
SET @permission_manage_id := (SELECT id FROM permission WHERE code = 'PERMISSION_MANAGE' LIMIT 1);

-- 2. 角色关联：只有 ADMIN 需要维护权限目录
SET @admin_role_id := (SELECT id FROM role WHERE code = 'ADMIN' LIMIT 1);
INSERT IGNORE INTO role_permission (role_id, permission_id)
SELECT @admin_role_id, @permission_manage_id FROM DUAL
WHERE @admin_role_id IS NOT NULL AND @permission_manage_id IS NOT NULL;

-- 3. 父级分组「系统管理」：已存在则复用，缺失则创建
SET @system_parent_id := (
    SELECT id FROM menu
    WHERE parent_id IS NULL AND route IS NULL AND label = '系统管理'
    ORDER BY id LIMIT 1);
INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT NULL, NULL, '系统管理', NULL, 20 FROM DUAL
WHERE @system_parent_id IS NULL;
SET @system_parent_id := (
    SELECT id FROM menu
    WHERE parent_id IS NULL AND route IS NULL AND label = '系统管理'
    ORDER BY id LIMIT 1);

-- 4. 菜单：按 route 幂等插入
INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT @system_parent_id, @permission_manage_id, '权限目录', 'admin.permissions', 40 FROM DUAL
WHERE @system_parent_id IS NOT NULL AND @permission_manage_id IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM menu WHERE route = 'admin.permissions');

COMMIT;
