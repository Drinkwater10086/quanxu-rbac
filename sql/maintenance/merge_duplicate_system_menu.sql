-- 维护脚本：合并重复的顶级「系统管理」菜单，供执行 001_admin_permissions.sql 之前使用。
--
-- 背景：如果开发库里存在多条 parent_id 为空、route 为空、label 为「系统管理」的菜单，
-- 001_admin_permissions.sql 会因为父项无法唯一确定而主动失败。
--
-- 本脚本保留 id 最小的一条作为父菜单，把其余同名父菜单下的子项改挂到它上面，
-- 再删除已经变空的重复父菜单。整个过程在一个事务里完成，子菜单不会丢失。
--
-- 如果你们想保留另一条，把下面的 MIN(id) 改成具体 id，例如 SET @keep := 5;
-- 执行前建议先人工确认：
--   SELECT p.id AS parent_id, p.label, c.id AS child_id, c.label AS child_label, c.route
--   FROM menu p LEFT JOIN menu c ON c.parent_id = p.id
--   WHERE p.parent_id IS NULL AND p.route IS NULL AND p.label = '系统管理'
--   ORDER BY p.id, c.id;

START TRANSACTION;

SET @keep := (
    SELECT MIN(id) FROM menu
    WHERE parent_id IS NULL AND route IS NULL AND label = '系统管理'
);

DROP TEMPORARY TABLE IF EXISTS duplicate_system_menu;
CREATE TEMPORARY TABLE duplicate_system_menu (id BIGINT PRIMARY KEY);

INSERT INTO duplicate_system_menu (id)
SELECT id FROM menu
WHERE parent_id IS NULL AND route IS NULL AND label = '系统管理'
  AND id <> @keep;

-- 先把重复父项下的子菜单改挂到保留的父菜单，避免删除时触发 menu.parent_id 外键错误 1451。
UPDATE menu
SET parent_id = @keep
WHERE parent_id IN (SELECT id FROM duplicate_system_menu);

DELETE FROM menu WHERE id IN (SELECT id FROM duplicate_system_menu);

DROP TEMPORARY TABLE IF EXISTS duplicate_system_menu;

COMMIT;
