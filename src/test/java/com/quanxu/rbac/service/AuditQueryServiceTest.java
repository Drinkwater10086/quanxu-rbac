package com.quanxu.rbac.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.quanxu.rbac.Fixture;
import com.quanxu.rbac.dao.AuditLogDao;
import com.quanxu.rbac.model.AuditLogFilter;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("操作审计组合查询")
class AuditQueryServiceTest {
    private static Fixture fixture;
    private AuditQueryService service;

    @BeforeAll
    static void init() {
        fixture = new Fixture();
    }

    @BeforeEach
    void setUp() throws Exception {
        fixture.reset();
        service = new AuditQueryService(fixture.database, new AuditLogDao(), fixture.permissions);
    }

    @Test
    @DisplayName("按动作、结果、操作者和时间范围过滤")
    void filtersByActionResultActorAndTime() throws Exception {
        var admin = fixture.admin();
        fixture.exec(
                "INSERT INTO audit_log (actor_id, action, target_type, target_id, result, occurred_at)"
                        + " VALUES (1, 'TEST_AUDIT_FILTER', 'USER', 'a', 'SUCCESS', UTC_TIMESTAMP(6))",
                "INSERT INTO audit_log (actor_id, action, target_type, target_id, result, occurred_at)"
                        + " VALUES (1, 'TEST_AUDIT_FILTER', 'USER', 'b', 'DENIED', UTC_TIMESTAMP(6))");

        var all = service.search(admin, new AuditLogFilter(null, "TEST_AUDIT_FILTER", null, null, null));
        assertEquals(2, all.size());
        assertTrue(all.stream().allMatch(item -> "demo_admin".equals(item.actorName())));

        var denied = service.search(admin, new AuditLogFilter(null, "TEST_AUDIT_FILTER", "DENIED", null, null));
        assertEquals(1, denied.size());
        assertEquals("DENIED", denied.get(0).result());

        var byActor = service.search(admin, new AuditLogFilter("demo_admin", "TEST_AUDIT_FILTER", null, null, null));
        assertEquals(2, byActor.size());

        var future = LocalDateTime.now(ZoneOffset.UTC).plusDays(1);
        assertEquals(0, service.search(admin,
                new AuditLogFilter(null, "TEST_AUDIT_FILTER", null, future, null)).size());

        var past = LocalDateTime.now(ZoneOffset.UTC).minusDays(1);
        assertEquals(0, service.search(admin,
                new AuditLogFilter(null, "TEST_AUDIT_FILTER", null, null, past)).size());
    }

    @Test
    @DisplayName("普通账号没有审计查询权限")
    void ordinaryUserCannotQueryAuditLog() throws Exception {
        var alice = fixture.alice();
        assertThrows(SecurityException.class, () -> service.search(alice, AuditLogFilter.empty()));
    }
}
