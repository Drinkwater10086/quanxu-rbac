package com.quanxu.rbac;

import com.quanxu.rbac.config.Database;
import com.quanxu.rbac.ui.AppShell;
import java.nio.file.Path;
import javax.swing.SwingUtilities;

public final class App {
    private App() {}

    public static void main(String[] args) {
        var database = new Database(Path.of("config", "db.local.properties"));
        var shell = new AppShell(database);
        SwingUtilities.invokeLater(shell::start);
    }
}
