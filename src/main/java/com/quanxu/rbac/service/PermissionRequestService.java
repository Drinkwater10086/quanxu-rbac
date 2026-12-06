package com.quanxu.rbac.service;

import com.quanxu.rbac.config.Database;
import com.quanxu.rbac.config.Transactions;
import com.quanxu.rbac.dao.PermissionDao;
import com.quanxu.rbac.dao.PermissionRequestDao;
import com.quanxu.rbac.model.PermissionItem;
import com.quanxu.rbac.model.PermissionRequestView;
import java.io.IOException;
import java.sql.SQLException;
import java.util.List;

public final class PermissionRequestService {
    public static final String PERMISSION_CODE = "REQUEST_SUBMIT";
    public static final String ACTION_SUBMITTED = "REQUEST_SUBMITTED";
    private static final int MAX_REASON_LENGTH = 500;

    private final Database database;
    private final PermissionDao permissionDao;
    private final PermissionService permissions;
    private final PermissionRequestDao requests;
    private final AuditService audit;

    public PermissionRequestService(Database database, PermissionDao permissionDao,
                                    PermissionService permissions, PermissionRequestDao requests,
                                    AuditService audit) {
        this.database = database;
        this.permissionDao = permissionDao;
        this.permissions = permissions;
        this.requests = requests;
        this.audit = audit;
    }

    /** 候选权限列表：必须先拥有 REQUEST_SUBMIT，停用账号或权限收回后旧会话同样被拒绝。 */
    public List<PermissionItem> requestablePermissions(Session session) throws IOException, SQLException {
        try (var connection = database.openConnection()) {
            permissions.requirePermission(connection, session, PERMISSION_CODE);
            return permissionDao.requestable(connection, session.userId());
        }
    }

    /** 我的申请：申请人取自会话，且同样需要 REQUEST_SUBMIT。 */
    public List<PermissionRequestView> myRequests(Session session) throws IOException, SQLException {
        long applicantId = session.userId();
        try (var connection = database.openConnection()) {
            permissions.requirePermission(connection, session, PERMISSION_CODE);
            return requests.findByApplicant(connection, applicantId);
        }
    }

    /**
     * 提交一份权限申请。申请人取自可信会话，不接受界面传入的用户 ID。
     * 权限校验、账号锁定、重复申请检查、申请写入与成功审计都在同一个事务内完成。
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
        return Transactions.run(database, connection -> {
            permissions.requirePermission(connection, session, PERMISSION_CODE);
            requests.lockApplicant(connection, applicantId);
            var permission = permissionDao.findById(connection, permissionId)
                    .orElseThrow(() -> new IllegalArgumentException("选择的权限项不存在。"));
            if (permissions.effectivePermissions(connection, session).contains(permission.code())) {
                throw new IllegalArgumentException("该账号已拥有此权限，无需重复申请。");
            }
            if (requests.hasPending(connection, applicantId, permissionId)) {
                throw new IllegalArgumentException("该权限已有待审批的申请，请等待处理。");
            }
            long requestId = requests.insertPending(connection, applicantId, permissionId, text);
            audit.record(connection, applicantId, ACTION_SUBMITTED, "PERMISSION_REQUEST",
                    Long.toString(requestId), "SUCCESS");
            return requestId;
        });
    }
}
