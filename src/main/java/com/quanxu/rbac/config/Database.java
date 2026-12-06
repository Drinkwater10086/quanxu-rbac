package com.quanxu.rbac.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

public final class Database {
    private final Path configPath;

    public Database(Path configPath) {
        this.configPath = configPath;
    }

    public Connection openConnection() throws IOException, SQLException {
        var properties = new Properties();
        try (var reader = Files.newBufferedReader(configPath)) {
            properties.load(reader);
        }

        String url = properties.getProperty("db.url", "").strip();
        String user = properties.getProperty("db.user", "").strip();
        if (!url.startsWith("jdbc:mysql://") || user.isEmpty()
                || !properties.containsKey("db.password")) {
            throw new IllegalArgumentException("请检查 db.url、db.user 和 db.password。");
        }

        var credentials = new Properties();
        credentials.setProperty("user", user);
        credentials.setProperty("password", properties.getProperty("db.password"));
        credentials.setProperty("connectTimeout", "5000");
        credentials.setProperty("socketTimeout", "5000");
        return DriverManager.getConnection(url, credentials);
    }
}
