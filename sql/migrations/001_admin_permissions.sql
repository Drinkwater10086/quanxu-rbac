-- 增量迁移：为已执行过 PR #2 建表与种子的开发库补充
-- USER_MANAGE、ROLE_MANAGE 两个权限项和「系统管理」菜单组。
--
-- 设计要点：
--   1. 按业务码匹配（permission.code、role.code、menu.route、menu.label），
--      不依赖自增主键，避免与已有记录主键冲突。
--   2. 可重复执行：第二次运行不会插入任何行。
--   3. 只新增行，不修改、不删除已有数据。
--   4. 不依赖客户端「遇错停止」。交互式 mysql> SOURCE 报错后仍会继续执行后面的语句，
--      所以先完成全部只读校验并汇总成 @valid，父菜单、权限项、角色关联、子菜单
--      四类写入全部以 @valid = 1 为前提；校验不通过时即使执行到 COMMIT 也不会新增记录。
--   5. 具名 CHECK 只用于报错定位：
--      system_menu_parent_must_be_unique          顶级「系统管理」必须唯一
--      system_menu_parent_must_not_require_permission  选中的父项不能被权限保护
--      security_permission_group_must_exist       SECURITY 权限组必须存在
--
-- 全新的库直接执行 sql/schema.sql + sql/seed.sql 即可，不需要本脚本。

START TRANSACTION;

-- ---------- 1. 只读校验 ----------

SET @security_group_id := (SELECT id FROM permission_group WHERE code = 'SECURITY' LIMIT 1);
SET @system_parents := (SELECT COUNT(*) FROM menu
    WHERE parent_id IS NULL AND route IS NULL AND label = '系统管理');
SET @system_parent_id := (SELECT MIN(id) FROM menu
    WHERE parent_id IS NULL AND route IS NULL AND label = '系统管理');
SET @parent_gate := IF(@system_parent_id IS NULL, NULL,
    (SELECT permission_id FROM menu WHERE id = @system_parent_id));

SET @valid := (@security_group_id IS NOT NULL
          AND @system_parents <= 1
          AND @parent_gate IS NULL);

-- ---------- 2. 具名冲突（只负责报错，不承担阻断） ----------

DROP TEMPORARY TABLE IF EXISTS admin_guard_group;
CREATE TEMPORARY TABLE admin_guard_group (
    ok TINYINT NOT NULL,
    CONSTRAINT security_permission_group_must_exist CHECK (ok = 1)
);
INSERT INTO admin_guard_group (ok) VALUES (IF(@security_group_id IS NULL, 0, 1));

DROP TEMPORARY TABLE IF EXISTS admin_guard_parent;
CREATE TEMPORARY TABLE admin_guard_parent (
    parents INT NOT NULL,
    CONSTRAINT system_menu_parent_must_be_unique CHECK (parents <= 1)
);
INSERT INTO admin_guard_parent (parents) VALUES (@system_parents);

DROP TEMPORARY TABLE IF EXISTS admin_guard_gate;
CREATE TEMPORARY TABLE admin_guard_gate (
    unguarded TINYINT NOT NULL,
    CONSTRAINT system_menu_parent_must_not_require_permission CHECK (unguarded = 1)
);
INSERT INTO admin_guard_gate (unguarded) VALUES (IF(@parent_gate IS NULL, 1, 0));

-- ---------- 3. 写入（全部受 @valid 门控） ----------

INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT NULL, NULL, '系统管理', NULL, 20 FROM DUAL
WHERE @valid = 1 AND @system_parent_id IS NULL;

SET @system_parent_id := COALESCE(@system_parent_id, (
    SELECT MIN(id) FROM menu
    WHERE parent_id IS NULL AND route IS NULL AND label = '系统管理'));

INSERT INTO permission (group_id, code, name)
SELECT @security_group_id, 'USER_MANAGE', '用户管理' FROM DUAL
WHERE @valid = 1 AND @security_group_id IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM permission p WHERE p.code = 'USER_MANAGE');

INSERT INTO permission (group_id, code, name)
SELECT @security_group_id, 'ROLE_MANAGE', '角色与权限配置' FROM DUAL
WHERE @valid = 1 AND @security_group_id IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM permission p WHERE p.code = 'ROLE_MANAGE');

INSERT IGNORE INTO role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM role r
JOIN permission p ON p.code IN ('USER_MANAGE', 'ROLE_MANAGE')
WHERE @valid = 1
  AND r.code = 'ADMIN'
  AND NOT EXISTS (
      SELECT 1 FROM role_permission rp
      WHERE rp.role_id = r.id AND rp.permission_id = p.id
  );

INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT @system_parent_id, p.id, '用户管理', 'admin.users', 10
FROM permission p
WHERE @valid = 1 AND @system_parent_id IS NOT NULL AND p.code = 'USER_MANAGE'
  AND NOT EXISTS (SELECT 1 FROM menu x WHERE x.route = 'admin.users');

INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT @system_parent_id, p.id, '角色与权限', 'admin.roles', 20
FROM permission p
WHERE @valid = 1 AND @system_parent_id IS NOT NULL AND p.code = 'ROLE_MANAGE'
  AND NOT EXISTS (SELECT 1 FROM menu x WHERE x.route = 'admin.roles');

INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT @system_parent_id, p.id, '角色分配', 'admin.assign', 30
FROM permission p
WHERE @valid = 1 AND @system_parent_id IS NOT NULL AND p.code = 'ROLE_ASSIGN'
  AND NOT EXISTS (SELECT 1 FROM menu x WHERE x.route = 'admin.assign');

DROP TEMPORARY TABLE IF EXISTS admin_guard_group;
DROP TEMPORARY TABLE IF EXISTS admin_guard_parent;
DROP TEMPORARY TABLE IF EXISTS admin_guard_gate;

COMMIT;
