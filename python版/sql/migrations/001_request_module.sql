-- 权限申请模块增量脚本：适用于已执行 schema.sql + seed.sql 的现有开发库，可重复执行。
-- 新增行由数据库分配主键；已存在的数据按权限码、角色码、菜单路由查找，父级分组按标签查找，
-- 不覆盖任何既有记录的字段，可安全用于带有自定义数据的库。

-- 1. 申请人查询索引（已存在则跳过）
SET @index_exists := (
    SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'permission_request'
      AND index_name = 'idx_permission_request_applicant');
SET @ddl := IF(@index_exists = 0,
    'CREATE INDEX idx_permission_request_applicant ON permission_request (applicant_id, submitted_at)',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2. 权限码：按 code 幂等插入，主键交给数据库
SET @security_group_id := (SELECT id FROM permission_group WHERE code = 'SECURITY' LIMIT 1);
SET @request_submit_id := (SELECT id FROM permission WHERE code = 'REQUEST_SUBMIT' LIMIT 1);
INSERT INTO permission (group_id, code, name)
SELECT @security_group_id, 'REQUEST_SUBMIT', '权限申请' FROM DUAL
WHERE @request_submit_id IS NULL AND @security_group_id IS NOT NULL;
SET @request_submit_id := (SELECT id FROM permission WHERE code = 'REQUEST_SUBMIT' LIMIT 1);

-- 3. 角色关联：按角色码和权限码解析实际 ID
SET @admin_role_id := (SELECT id FROM role WHERE code = 'ADMIN' LIMIT 1);
SET @user_role_id := (SELECT id FROM role WHERE code = 'USER' LIMIT 1);
INSERT IGNORE INTO role_permission (role_id, permission_id)
SELECT @admin_role_id, @request_submit_id FROM DUAL
WHERE @admin_role_id IS NOT NULL AND @request_submit_id IS NOT NULL;
INSERT IGNORE INTO role_permission (role_id, permission_id)
SELECT @user_role_id, @request_submit_id FROM DUAL
WHERE @user_role_id IS NOT NULL AND @request_submit_id IS NOT NULL;

-- 4. 父级分组：跳过路由，按「顶级 + 无路由 + 标签」作为自然键；已存在则复用
SET @request_parent_id := (
    SELECT id FROM menu
    WHERE parent_id IS NULL AND route IS NULL AND label = '权限管理'
    ORDER BY id LIMIT 1);
INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT NULL, NULL, '权限管理', NULL, 30 FROM DUAL
WHERE @request_parent_id IS NULL;
SET @request_parent_id := (
    SELECT id FROM menu
    WHERE parent_id IS NULL AND route IS NULL AND label = '权限管理'
    ORDER BY id LIMIT 1);

-- 5. 四个菜单：按 route 幂等插入，已存在则保留原记录
SET @request_review_id := (SELECT id FROM permission WHERE code = 'REQUEST_REVIEW' LIMIT 1);
SET @audit_view_id := (SELECT id FROM permission WHERE code = 'AUDIT_VIEW' LIMIT 1);

SET @menu_exists := (SELECT id FROM menu WHERE route = 'request.mine' LIMIT 1);
INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT @request_parent_id, @request_submit_id, '我的申请', 'request.mine', 10 FROM DUAL
WHERE @menu_exists IS NULL AND @request_parent_id IS NOT NULL AND @request_submit_id IS NOT NULL;

SET @menu_exists := (SELECT id FROM menu WHERE route = 'review.pending' LIMIT 1);
INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT @request_parent_id, @request_review_id, '权限审批', 'review.pending', 20 FROM DUAL
WHERE @menu_exists IS NULL AND @request_parent_id IS NOT NULL AND @request_review_id IS NOT NULL;

SET @menu_exists := (SELECT id FROM menu WHERE route = 'grant.manage' LIMIT 1);
INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT @request_parent_id, @request_review_id, '个人授权', 'grant.manage', 30 FROM DUAL
WHERE @menu_exists IS NULL AND @request_parent_id IS NOT NULL AND @request_review_id IS NOT NULL;

SET @menu_exists := (SELECT id FROM menu WHERE route = 'audit.view' LIMIT 1);
INSERT INTO menu (parent_id, permission_id, label, route, sort_order)
SELECT @request_parent_id, @audit_view_id, '操作审计', 'audit.view', 40 FROM DUAL
WHERE @menu_exists IS NULL AND @request_parent_id IS NOT NULL AND @audit_view_id IS NOT NULL;
