package com.quanxu.rbac.model;

import java.time.LocalDateTime;

public record PermissionRequestView(long id, String permissionCode, String permissionName, String reason,
                                    String status, LocalDateTime submittedAt, LocalDateTime reviewedAt) {
}
