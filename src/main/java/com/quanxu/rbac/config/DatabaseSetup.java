package com.quanxu.rbac.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Set;

public final class DatabaseSetup {
    private DatabaseSetup() {}

    public static void initialize(Database database) throws IOException, SQLException {
        try (var connection = database.openForSetup(); var sql = connection.createStatement()) {
            // Connection close releases the named lock even if a script fails.
            try (var lock = sql.executeQuery("SELECT GET_LOCK(SHA2(CONCAT('quanxu:', DATABASE()),256), 4)")) {
                if (!lock.next() || lock.getInt(1) != 1) {
                    throw new IllegalStateException("初始化正在进行，请稍后重试。");
                }
            }
            var tables = new HashSet<String>();
            try (var rows = sql.executeQuery("SHOW TABLES")) {
                while (rows.next()) tables.add(rows.getString(1));
            }
            if (!tables.isEmpty()) {
                if (!tables.containsAll(Set.of("users","role","user_role","permission_group",
                        "permission","role_permission","menu","permission_request","personal_grant","audit_log"))) {
                    throw new IllegalStateException("库中已有其他表或建表未完成，已停止自动导入。请检查库名和表结构。");
                }
                try (var rows = sql.executeQuery("SELECT 1 FROM users LIMIT 1")) {
                    if (!rows.next()) throw new IllegalStateException("已有表但没有用户，请核对数据并手动导入，避免覆盖。");
                }
                return;
            }
            if (!connection.getMetaData().getURL().matches("jdbc:mysql://(127[.]0[.]0[.]1|localhost)(:[0-9]+)?/[A-Za-z0-9_]{1,64}([?].*)?")) {
                throw new IllegalStateException("仅本机空库支持自动导入演示数据。");
            }
            var scripts = new StringBuilder();
            for (String name : new String[]{"schema.sql","seed.sql","migrations/001_request_module.sql"}) {
                for (String line : Files.readAllLines(Path.of("sql", name))) {
                    if (!line.stripLeading().startsWith("--")) scripts.append(line).append('\n');
                }
            }
            // Bundled scripts use one statement terminator per line, no DELIMITER directives.
            for (String statement : scripts.toString().split(";[ \\t]*\\n")) {
                if (!statement.isBlank()) sql.execute(statement);
            }
        }
    }
}
