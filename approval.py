from authorized import Services
from database import rows
from audit import audit
from menus import REQUESTS, REVIEW, GRANTS


# 负责人 肖航。按最新分工标注。
class ApprovalService(Services):
    # 负责人 肖航。按最新分工标注。
    def submit(self, session, permission_id, reason):
        reason = reason.strip()
        if not 1 <= len(reason) <= 500:
            raise ValueError("理由需填写 1 至 500 字")
        with self.checked(session, REQUESTS) as (cursor, user_permissions, _):
            found = rows(cursor, "SELECT code FROM permission WHERE id=%s", (permission_id,))
            if not found or found[0][0] in user_permissions:
                raise ValueError("权限不存在或已经拥有")
            if rows(
                cursor,
                "SELECT id FROM permission_request WHERE applicant_id=%s AND permission_id=%s AND status='PENDING'",
                (session.user_id, permission_id),
            ):
                raise ValueError("已提交该权限，正在等待审批")
            cursor.execute(
                """INSERT INTO permission_request(applicant_id,permission_id,reason,submitted_at)
                         VALUES(%s,%s,%s,UTC_TIMESTAMP(6))""",
                (session.user_id, permission_id, reason),
            )
            request_id = cursor.lastrowid
            audit(cursor, session.user_id, "REQUEST_SUBMIT", "REQUEST", request_id)
            return request_id

    # 负责人 肖航。按最新分工标注。
    def review(self, session, request_id, approve, expiry=None):
        with self.checked(session, REVIEW) as (cursor, _, visible_menus):
            found = rows(
                cursor,
                "SELECT applicant_id FROM permission_request WHERE id=%s AND status='PENDING' FOR UPDATE",
                (request_id,),
            )
            if not found:
                raise ValueError("申请已经处理或不存在")
            (applicant_id,) = found[0]
            if applicant_id == session.user_id:
                raise PermissionError("不能审批自己的申请")
            if approve and expiry and not rows(cursor, "SELECT %s > UTC_TIMESTAMP(6)", (expiry,))[0][0]:
                raise ValueError("到期时间必须晚于现在")
            status = "APPROVED" if approve else "REJECTED"
            cursor.execute(
                """UPDATE permission_request SET reviewer_id=%s,status=%s,reviewed_at=UTC_TIMESTAMP(6)
                         WHERE id=%s AND status='PENDING'""",
                (session.user_id, status, request_id),
            )
            if cursor.rowcount != 1:
                raise ValueError("申请状态已改变")
            # 同一次提交保存审批结果、授权和日志，任一步失败都撤销。
            if approve:
                cursor.execute(
                    "INSERT INTO personal_grant(request_id,granted_at,expires_at) VALUES(%s,UTC_TIMESTAMP(6),%s)",
                    (request_id, expiry),
                )
                audit(cursor, session.user_id, "GRANT_CREATE", "GRANT", cursor.lastrowid)
            audit(cursor, session.user_id, status, "REQUEST", request_id)

    # 负责人 肖航。按最新分工标注。
    def revoke(self, session, grant_id):
        with self.checked(session, GRANTS) as (cursor, _, visible_menus):
            cursor.execute(
                "UPDATE personal_grant SET revoked_at=UTC_TIMESTAMP(6) WHERE id=%s AND revoked_at IS NULL",
                (grant_id,),
            )
            if cursor.rowcount != 1:
                raise ValueError("该授权已被撤销或不存在")
            audit(cursor, session.user_id, "GRANT_REVOKE", "GRANT", grant_id)
