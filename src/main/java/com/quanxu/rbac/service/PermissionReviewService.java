package com.quanxu.rbac.service;

import com.quanxu.rbac.config.Database;
import com.quanxu.rbac.dao.PermissionRequestDao;
import com.quanxu.rbac.dao.PersonalGrantDao;
import com.quanxu.rbac.model.PendingRequestView;
import java.io.IOException;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

public final class PermissionReviewService {
    public static final String PERMISSION_CODE = "REQUEST_REVIEW";
    public static final String ACTION_APPROVED = "REQUEST_APPROVED";
    public static final String ACTION_REJECTED = "REQUEST_REJECTED";

    private final Database database;
    private final PermissionRequestDao requests;
    private final PersonalGrantDao grants;
    private final PermissionService permissions;
    private final AuditService audit;

    public PermissionReviewService(Database database, PermissionRequestDao requests, PersonalGrantDao grants,
                                   PermissionService permissions, AuditService audit) {
        this.database = database;
        this.requests = requests;
        this.grants = grants;
        this.permissions = permissions;
        this.audit = audit;
    }

    public List<PendingRequestView> pendingRequests(Session session) throws IOException, SQLException {
        try (var connection = database.openConnection()) {
            permissions.requirePermission(connection, session, PERMISSION_CODE);
            return requests.findPending(connection);
        }
    }

    /**
     * 通过申请：条件更新 PENDING 状态、写入唯一个人授权、记录成功审计，三者共用同一事务。
     *
     * @param expiresAtUtc 个人授权到期时间（UTC），为空表示永久有效
     */
    public void approve(Session session, long requestId, LocalDateTime expiresAtUtc)
            throws IOException, SQLException {
        if (expiresAtUtc != null && !expiresAtUtc.isAfter(LocalDateTime.now(ZoneOffset.UTC))) {
            throw new IllegalArgumentException("授权到期时间必须晚于当前时间。");
        }
        long reviewerId = session.userId();
        try (var connection = database.openConnection()) {
            boolean originalAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                permissions.requirePermission(connection, session, PERMISSION_CODE);
                int updated = requests.approve(connection, requestId, reviewerId);
                if (updated != 1) {
                    throw new IllegalArgumentException("申请不存在或已被处理。");
                }
                grants.insertForRequest(connection, requestId, expiresAtUtc);
                audit.record(connection, reviewerId, ACTION_APPROVED, "PERMISSION_REQUEST",
                        Long.toString(requestId), "SUCCESS");
                connection.commit();
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(originalAutoCommit);
            }
        }
    }

    /** 拒绝申请：只推进申请状态并记录审计，不生成个人授权。 */
    public void reject(Session session, long requestId) throws IOException, SQLException {
        long reviewerId = session.userId();
        try (var connection = database.openConnection()) {
            boolean originalAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                permissions.requirePermission(connection, session, PERMISSION_CODE);
                int updated = requests.reject(connection, requestId, reviewerId);
                if (updated != 1) {
                    throw new IllegalArgumentException("申请不存在或已被处理。");
                }
                audit.record(connection, reviewerId, ACTION_REJECTED, "PERMISSION_REQUEST",
                        Long.toString(requestId), "SUCCESS");
                connection.commit();
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(originalAutoCommit);
            }
        }
    }
}
