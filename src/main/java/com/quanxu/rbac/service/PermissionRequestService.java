package com.quanxu.rbac.service;

import com.quanxu.rbac.config.Database;
import com.quanxu.rbac.dao.PermissionDao;
import com.quanxu.rbac.dao.PermissionRequestDao;
import com.quanxu.rbac.model.PermissionItem;
import com.quanxu.rbac.model.PermissionRequestView;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

public final class PermissionRequestService {
    public static final String ACTION_SUBMITTED = "REQUEST_SUBMITTED";
    private static final int MAX_REASON_LENGTH = 500;

    private final Database database;
    private final PermissionDao permissions;
    private final PermissionRequestDao requests;
    private final AuditService audit;

    public PermissionRequestService(Database database, PermissionDao permissions,
                                    PermissionRequestDao requests, AuditService audit) {
        this.database = database;
        this.permissions = permissions;
        this.requests = requests;
        this.audit = audit;
    }

    public List<PermissionItem> requestablePermissions(Session session) throws IOException, SQLException {
        try (var connection = database.openConnection()) {
            return permissions.requestable(connection, session.userId());
        }
    }

    public List<PermissionRequestView> myRequests(Session session) throws IOException, SQLException {
        long applicantId = session.userId();
        try (var connection = database.openConnection()) {
            return requests.findByApplicant(connection, applicantId);
        }
    }

    /**
     * 提交一份权限申请。申请人取自可信会话，不接受界面传入的用户 ID。
     * 权限项校验、申请写入与成功审计在同一个事务中完成。
     */
    public long submit(Session session, long permissionId, String reason) throws IOException, SQLException {
        String text = reason == null ? "" : reason.strip();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("请填写申请理由。");
        }
        if (text.length() > MAX_REASON_LENGTH) {
            throw new IllegalArgumentException("申请理由不能超过 500 个字符。");
        }
        long applicantId = session.userId();
        try (var connection = database.openConnection()) {
            boolean originalAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                permissions.findById(connection, permissionId)
                        .orElseThrow(() -> new IllegalArgumentException("选择的权限项不存在。"));
                long requestId = requests.insertPending(connection, applicantId, permissionId, text);
                audit.record(connection, applicantId, ACTION_SUBMITTED, "PERMISSION_REQUEST",
                        Long.toString(requestId), "SUCCESS");
                connection.commit();
                return requestId;
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(originalAutoCommit);
            }
        }
    }
}
