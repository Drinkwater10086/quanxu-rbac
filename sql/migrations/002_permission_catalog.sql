-- 权限目录维护模块增量脚本：适用于已执行 schema.sql + seed.sql 的现有开发库，可重复执行。
-- 新增行由数据库分配主键；已存在的数据按权限码、角色码、菜单路由查找，不覆盖任何既有记录。
--
-- 父菜单「系统管理」的定位规则（按优先级）：
--   1. 用已有的固定管理路由（admin.users / admin.roles / admin.assign）反查其父项，
--      这样新菜单一定和现有的管理页面挂在同一处；这些路由若分属不同父项，脚本报冲突。
--   2. 没有管理路由可锚定时，退回到「顶级 + 无路由 + 无权限保护 + 标签为系统管理」的菜单，
--      必须唯一，多于一个时报冲突。
--   3. 仍然没有则新建。
-- 选中的父项自身不允许被权限保护（permission_id 非空），否则管理员会被整条分支挡掉，
-- 脚本在写入前用带 CHECK 的临时表明确失败，事务回滚、不留半套数据。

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

-- 3. 锚点一致性：已有的管理路由必须归属同一条父菜单
DROP TEMPORARY TABLE IF EXISTS catalog_anchor_guard;
CREATE TEMPORARY TABLE catalog_anchor_guard (
    distinct_parents INT NOT NULL,
    CONSTRAINT admin_routes_must_share_one_parent CHECK (distinct_parents <= 1)
);
INSERT INTO catalog_anchor_guard (distinct_parents)
SELECT COUNT(DISTINCT parent_id)
FROM menu
WHERE route IN ('admin.users', 'admin.roles', 'admin.assign')
  AND parent_id IS NOT NULL;

SET @system_parent_id := (
    SELECT parent_id FROM menu
    WHERE route IN ('admin.users', 'admin.roles', 'admin.assign')
      AND parent_id IS NOT NULL
    ORDER BY id LIMIT 1);

-- 4. 没有锚点时的回退：无权限保护的顶级「系统管理」必须唯一
DROP TEMPORARY TABLE IF EXISTS catalog_fallback_guard;
CREATE TEMPORARY TABLE catalog_fallback_guard (
    candidate_parents INT NOT NULL,
    CONSTRAINT system_menu_parent_must_be_unique CHECK (candidate_parents <= 1)
);
INSERT INTO catalog_fallback_guard (candidate_parents)
SELECT IF(@system_parent_id IS NULL,
          (SELECT COUNT(*) FROM menu
           WHERE parent_id IS NULL AND route IS NULL
             AND permission_id IS NULL AND label = '系统管理'),
          0);

SET @system_parent_id := COALESCE(@system_parent_id, (
    SELECT MIN(id) FROM menu
    WHERE parent_id IS NULL AND route IS NULL
      AND permission_id IS NULL AND label = '系统管理'));

-- 5. 选中的父项不能被权限保护，否则管理员看不到它下面的整条分支
DROP TEMPORARY TABLE IF EXISTS catalog_gate_guard;
CREATE TEMPORARY TABLE catalog_gate_guard (
    parent_is_unguarded TINYINT NOT NULL,
    CONSTRAINT system_menu_parent_must_not_require_permission CHECK (parent_is_unguarded = 1)
);
INSERT INTO catalog_gate_guard (parent_is_unguarded)
SELECT IF(@system_parent_id IS NULL, 1,
          IF((SELECT permission_id FROM menu WHERE id = @system_parent_id) IS NULL, 1, 0));

-- 6. 缺失时创建父菜单
INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT NULL, NULL, '系统管理', NULL, 20 FROM DUAL
WHERE @system_parent_id IS NULL;
SET @system_parent_id := COALESCE(@system_parent_id, (
    SELECT MIN(id) FROM menu
    WHERE parent_id IS NULL AND route IS NULL
      AND permission_id IS NULL AND label = '系统管理'));

-- 7. 菜单：按 route 幂等插入
INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT @system_parent_id, @permission_manage_id, '权限目录', 'admin.permissions', 40 FROM DUAL
WHERE @system_parent_id IS NOT NULL AND @permission_manage_id IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM menu WHERE route = 'admin.permissions');

DROP TEMPORARY TABLE IF EXISTS catalog_anchor_guard;
DROP TEMPORARY TABLE IF EXISTS catalog_fallback_guard;
DROP TEMPORARY TABLE IF EXISTS catalog_gate_guard;

COMMIT;
