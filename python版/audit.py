# 负责人 肖航。按最新分工标注。
def audit(cursor, actor, action, kind, target, result="SUCCESS"):
    cursor.execute(
        """INSERT INTO audit_log(actor_id,action,target_type,target_id,result,occurred_at)
                 VALUES(%s,%s,%s,%s,%s,UTC_TIMESTAMP(6))""",
        (actor, action, kind, str(target) if target is not None else None, result),
    )
