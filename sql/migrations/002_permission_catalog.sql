-- 权限目录维护模块增量脚本：适用于已执行 schema.sql + seed.sql 的现有开发库，可重复执行。
-- 新增行由数据库分配主键；已存在的数据按权限码、角色码、菜单路由查找，不覆盖任何既有记录。
--
-- 重要：本脚本不依赖客户端「遇错停止」。
--   交互式 mysql> SOURCE 时客户端报错后仍会继续执行后面的语句，所以所有写入都用 @valid 门控：
--   校验不通过时，权限项、角色关联、菜单一条都不会写入，即使 COMMIT 也会被照常执行。
--
-- 父菜单「系统管理」的定位规则（按优先级）：
--   1. 用固定管理路由（admin.users / admin.roles / admin.assign）反查父项，新菜单与现有管理页同挂一处；
--      这些路由若分属不同父项则判为冲突。
--   2. 没有管理路由可锚定时，回退到「顶级 + 无路由 + 无权限保护 + 标签为系统管理」，
--      候选项必须唯一。
--   3. 仍然没有则新建。
--   4. 选中的父项自身不能被权限保护（permission_id 必须为空），否则管理员会被整条分支挡掉。

START TRANSACTION;

-- ---------- 1. 只读校验（不写任何业务数据） ----------

SET @security_group_id := (SELECT id FROM permission_group WHERE code = 'SECURITY' LIMIT 1);
SET @permission_manage_id := (SELECT id FROM permission WHERE code = 'PERMISSION_MANAGE' LIMIT 1);
SET @admin_role_id := (SELECT id FROM role WHERE code = 'ADMIN' LIMIT 1);

-- 锚点：已有管理路由归属的父项数量与代表父项
SET @anchor_parents := (
    SELECT COUNT(DISTINCT parent_id) FROM menu
    WHERE route IN ('admin.users', 'admin.roles', 'admin.assign')
      AND parent_id IS NOT NULL);
SET @anchor_parent := (
    SELECT parent_id FROM menu
    WHERE route IN ('admin.users', 'admin.roles', 'admin.assign')
      AND parent_id IS NOT NULL
    ORDER BY id LIMIT 1);

-- 回退候选：无权限保护的顶级「系统管理」
SET @fallback_candidates := IF(@anchor_parent IS NULL,
    (SELECT COUNT(*) FROM menu
     WHERE parent_id IS NULL AND route IS NULL
       AND permission_id IS NULL AND label = '系统管理'),
    0);

SET @system_parent_id := COALESCE(@anchor_parent, (
    SELECT MIN(id) FROM menu
    WHERE parent_id IS NULL AND route IS NULL
      AND permission_id IS NULL AND label = '系统管理'));

-- 选中父项的权限保护情况
SET @parent_gate := IF(@system_parent_id IS NULL, NULL,
    (SELECT permission_id FROM menu WHERE id = @system_parent_id));

-- 汇总校验结果，后续所有写入都以它为前提
SET @valid := (@security_group_id IS NOT NULL
          AND @anchor_parents <= 1
          AND @fallback_candidates <= 1
          AND @parent_gate IS NULL);

-- ---------- 2. 具名冲突（便于定位，校验失败也不会阻断门控） ----------

DROP TEMPORARY TABLE IF EXISTS catalog_guard_group;
CREATE TEMPORARY TABLE catalog_guard_group (
    ok TINYINT NOT NULL,
    CONSTRAINT security_permission_group_must_exist CHECK (ok = 1)
);
INSERT INTO catalog_guard_group (ok) VALUES (IF(@security_group_id IS NULL, 0, 1));

DROP TEMPORARY TABLE IF EXISTS catalog_guard_anchor;
CREATE TEMPORARY TABLE catalog_guard_anchor (
    distinct_parents INT NOT NULL,
    CONSTRAINT admin_routes_must_share_one_parent CHECK (distinct_parents <= 1)
);
INSERT INTO catalog_guard_anchor (distinct_parents) VALUES (@anchor_parents);

DROP TEMPORARY TABLE IF EXISTS catalog_guard_fallback;
CREATE TEMPORARY TABLE catalog_guard_fallback (
    candidates INT NOT NULL,
    CONSTRAINT system_menu_parent_must_be_unique CHECK (candidates <= 1)
);
INSERT INTO catalog_guard_fallback (candidates) VALUES (@fallback_candidates);

DROP TEMPORARY TABLE IF EXISTS catalog_guard_gate;
CREATE TEMPORARY TABLE catalog_guard_gate (
    unguarded TINYINT NOT NULL,
    CONSTRAINT system_menu_parent_must_not_require_permission CHECK (unguarded = 1)
);
INSERT INTO catalog_guard_gate (unguarded) VALUES (IF(@parent_gate IS NULL, 1, 0));

-- ---------- 3. 写入（全部受 @valid 门控） ----------

INSERT INTO permission (group_id, code, name)
SELECT @security_group_id, 'PERMISSION_MANAGE', '权限目录维护' FROM DUAL
WHERE @valid = 1 AND @security_group_id IS NOT NULL AND @permission_manage_id IS NULL;

SET @permission_manage_id := COALESCE(@permission_manage_id,
    (SELECT id FROM permission WHERE code = 'PERMISSION_MANAGE' LIMIT 1));

INSERT IGNORE INTO role_permission (role_id, permission_id)
SELECT @admin_role_id, @permission_manage_id FROM DUAL
WHERE @valid = 1 AND @admin_role_id IS NOT NULL AND @permission_manage_id IS NOT NULL;

INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT NULL, NULL, '系统管理', NULL, 20 FROM DUAL
WHERE @valid = 1 AND @system_parent_id IS NULL;

SET @system_parent_id := COALESCE(@system_parent_id, (
    SELECT MIN(id) FROM menu
    WHERE parent_id IS NULL AND route IS NULL
      AND permission_id IS NULL AND label = '系统管理'));

INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT @system_parent_id, @permission_manage_id, '权限目录', 'admin.permissions', 40 FROM DUAL
WHERE @valid = 1 AND @system_parent_id IS NOT NULL AND @permission_manage_id IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM menu WHERE route = 'admin.permissions');

DROP TEMPORARY TABLE IF EXISTS catalog_guard_group;
DROP TEMPORARY TABLE IF EXISTS catalog_guard_anchor;
DROP TEMPORARY TABLE IF EXISTS catalog_guard_fallback;
DROP TEMPORARY TABLE IF EXISTS catalog_guard_gate;

COMMIT;
