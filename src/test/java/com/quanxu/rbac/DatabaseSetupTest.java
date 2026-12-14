package com.quanxu.rbac;

import com.quanxu.rbac.config.DatabaseSetup;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DatabaseSetupTest {
    @Test
    void repeatedStartPreservesEdits() throws Exception {
        var db = TestDatabase.open();
        TestDatabase.reset(db);
        try (var c = db.openConnection(); var s = c.createStatement()) {
            s.executeUpdate("UPDATE users SET username='retained' WHERE username='alice'");
            DatabaseSetup.initialize(db);
            assertEquals(1, TestDatabase.count(db, "SELECT COUNT(*) FROM users WHERE username='retained'"));
        } finally {
            TestDatabase.reset(db);
        }
    }
}
