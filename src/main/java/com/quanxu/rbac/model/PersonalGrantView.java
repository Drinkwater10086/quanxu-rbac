package com.quanxu.rbac.model;

import java.time.LocalDateTime;

public record PersonalGrantView(long id, long requestId, String username, String permissionCode,
                                String permissionName, LocalDateTime grantedAt, LocalDateTime expiresAt,
                                LocalDateTime revokedAt) {
}
