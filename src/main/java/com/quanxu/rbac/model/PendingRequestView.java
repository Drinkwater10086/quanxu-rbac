package com.quanxu.rbac.model;

import java.time.LocalDateTime;

public record PendingRequestView(long id, String applicantName, String permissionCode, String permissionName,
                                 String reason, LocalDateTime submittedAt) {
}
