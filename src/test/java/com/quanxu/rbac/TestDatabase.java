package com.quanxu.rbac;

import com.quanxu.rbac.config.Database;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import org.junit.jupiter.api.Assumptions;

/**
 * 集成测试用的可重建库。连接信息放在被 .gitignore 忽略的 config/db.test.properties；
 * 文件不存在时相关测试被跳过，而不是误报失败。
 */
public final class TestDatabase {
    public static final Path CONFIG = Path.of("config", "db.test.properties");
    private static final List<String> DROP_ORDER = List.of(
            "personal_grant", "permission_request", "audit_log", "menu",
            "role_permission", "permission", "permission_group",
            "user_role", "role", "users");

    private TestDatabase() {}

    public static Database open() {
        Assumptions.assumeTrue(Files.isRegularFile(CONFIG),
                "缺少 config/db.test.properties，跳过数据库集成测试。");
        return new Database(CONFIG);
    }

    public static void reset(Database database) throws Exception {
        try (Connection connection = database.openConnection()) {
            try (Statement statement = connection.createStatement()) {
                for (String table : DROP_ORDER) {
                    statement.execute("DROP TABLE IF EXISTS " + table);
                }
            }
            runScript(connection, Path.of("sql", "schema.sql"));
            runScript(connection, Path.of("sql", "seed.sql"));
        }
    }

    static void runScript(Connection connection, Path file) throws Exception {
        String text = Files.readString(file).replaceAll("(?m)^\\s*--.*$", "");
        try (Statement statement = connection.createStatement()) {
            for (String sql : text.split(";")) {
                if (!sql.isBlank()) {
                    statement.execute(sql);
                }
            }
        }
    }

    static int count(Database database, String sql) throws SQLException, java.io.IOException {
        try (Connection connection = database.openConnection();
             Statement statement = connection.createStatement();
             var result = statement.executeQuery(sql)) {
            return result.next() ? result.getInt(1) : -1;
        }
    }
}
