package com.quanxu.rbac.dao;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDateTime;

public final class PersonalGrantDao {
    /**
     * 为已通过的申请生成个人授权。request_id 唯一，重复写入会触发唯一约束。
     */
    public void insertForRequest(Connection connection, long requestId, LocalDateTime expiresAtUtc)
            throws SQLException {
        String sql = """
                INSERT INTO personal_grant (request_id, granted_at, expires_at)
                VALUES (?, UTC_TIMESTAMP(6), ?)
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, requestId);
            if (expiresAtUtc == null) {
                statement.setNull(2, Types.TIMESTAMP);
            } else {
                statement.setObject(2, expiresAtUtc);
            }
            statement.executeUpdate();
        }
    }
}
