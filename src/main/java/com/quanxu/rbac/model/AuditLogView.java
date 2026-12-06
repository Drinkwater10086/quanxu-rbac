package com.quanxu.rbac.model;

import java.time.LocalDateTime;

public record AuditLogView(long id, String actorName, String action, String targetType, String targetId,
                           String result, LocalDateTime occurredAt) {
}
