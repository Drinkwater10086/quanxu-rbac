package com.quanxu.rbac;

import com.quanxu.rbac.config.Database;
import com.quanxu.rbac.ui.AppShell;
import java.nio.file.Path;
import javax.swing.SwingUtilities;

public final class App {
    private App() {}

    public static void main(String[] args) {
        var database = new Database(Path.of("config", "db.local.properties"));
        try {
            com.quanxu.rbac.config.DatabaseSetup.initialize(database);
        } catch (Exception error) {
            String reason = error instanceof java.sql.SQLException sql
                    ? switch (sql.getErrorCode()) {
                        case 1045 -> "MySQL 账号或密码错误。";
                        case 1044, 1142 -> "当前账号缺少建库、建表或数据访问权限。";
                        case 1049 -> "数据库不存在，请检查库名及建库权限。";
                        case 0 -> "请检查 MySQL 服务、端口及 JDBC 驱动。";
                        default -> "MySQL 错误码 " + sql.getErrorCode();
                    }
                    : error instanceof IllegalStateException ? error.getMessage()
                    : "请检查 config/db.local.properties 和 sql 目录中的脚本。";
            javax.swing.JOptionPane.showMessageDialog(null, reason, "权序 · 数据库初始化失败",
                    javax.swing.JOptionPane.ERROR_MESSAGE);
            return;
        }
        var shell = new AppShell(database);
        SwingUtilities.invokeLater(shell::start);
    }
}
