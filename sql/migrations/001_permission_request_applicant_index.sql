-- 按申请人查询申请列表的常用索引。
-- 适用于已执行 sql/schema.sql 的开发库；重复执行前先确认索引不存在。
CREATE INDEX idx_permission_request_applicant
    ON permission_request (applicant_id, submitted_at);
