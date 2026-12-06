package com.quanxu.rbac.model;

import java.time.LocalDateTime;

/**
 * 审计查询条件，时间范围为 UTC，采用左闭右开区间。
 */
public record AuditLogFilter(String actorName, String action, String result,
                             LocalDateTime fromUtc, LocalDateTime toUtc) {
    public static AuditLogFilter empty() {
        return new AuditLogFilter(null, null, null, null, null);
    }
}
