-- 权限申请模块增量脚本：适用于已执行 schema.sql + seed.sql 的现有开发库，可重复执行。
-- 保留现有数据，只补充申请入口权限码、角色关联、四个菜单和申请人查询索引。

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

INSERT INTO permission (id, group_id, code, name)
VALUES (7, 1, 'REQUEST_SUBMIT', '权限申请')
ON DUPLICATE KEY UPDATE group_id = VALUES(group_id), name = VALUES(name);

INSERT IGNORE INTO role_permission (role_id, permission_id) VALUES (1, 7), (2, 7);

INSERT INTO menu (id, parent_id, permission_id, label, route, sort_order) VALUES
    (7, NULL, NULL, '权限管理', NULL, 30),
    (8, 7, 7, '我的申请', 'request.mine', 10),
    (9, 7, 3, '权限审批', 'review.pending', 20),
    (10, 7, 3, '个人授权', 'grant.manage', 30),
    (11, 7, 4, '操作审计', 'audit.view', 40)
ON DUPLICATE KEY UPDATE
    parent_id = VALUES(parent_id),
    permission_id = VALUES(permission_id),
    label = VALUES(label),
    route = VALUES(route),
    sort_order = VALUES(sort_order);
