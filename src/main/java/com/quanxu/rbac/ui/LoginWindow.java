package com.quanxu.rbac.ui;

import com.quanxu.rbac.service.AuthService;
import com.quanxu.rbac.service.Session;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.nio.file.NoSuchFileException;
import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingWorker;

public final class LoginWindow {
    private final JFrame window = new JFrame("权序 · 用户角色权限管理系统");
    private final AuthService auth;
    private final Runnable checkConnection;
    private final Consumer<Session> onLoggedIn;

    public LoginWindow(AuthService auth, Runnable checkConnection, Consumer<Session> onLoggedIn) {
        this.auth = auth;
        this.checkConnection = checkConnection;
        this.onLoggedIn = onLoggedIn;
        window.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        window.setSize(520, 250);
        window.setLocationRelativeTo(null);
    }

    public void showLogin() {
        var username = new JTextField();
        var password = new JPasswordField();
        var status = new JLabel("请输入账号和密码。");
        var login = new JButton("登录");
        var connection = new JButton("检查数据库连接");
        connection.addActionListener(event -> checkConnection.run());
        login.addActionListener(event -> {
            String name = username.getText();
            char[] secret = password.getPassword();
            password.setText("");
            runTask(login, status, () -> {
                try {
                    return auth.login(name, secret);
                } finally {
                    Arrays.fill(secret, '\0');
                }
            }, result -> {
                if (result.isPresent()) {
                    window.setVisible(false);
                    onLoggedIn.accept(result.get());
                } else {
                    status.setText("登录失败，请检查账号和密码。");
                }
            });
        });
        var fields = new JPanel(new GridLayout(2, 2, 8, 8));
        fields.add(new JLabel("账号"));
        fields.add(username);
        fields.add(new JLabel("密码"));
        fields.add(password);
        var buttons = new JPanel();
        buttons.add(login);
        buttons.add(connection);
        var content = new JPanel(new BorderLayout(8, 8));
        content.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));
        content.add(fields, BorderLayout.NORTH);
        content.add(status, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        window.getRootPane().setDefaultButton(login);
        window.setContentPane(content);
        window.setVisible(true);
        window.revalidate();
        window.repaint();
    }

    private static <T> void runTask(JButton button, JLabel status, Callable<T> operation,
                                    Consumer<T> success) {
        button.setEnabled(false);
        status.setText("正在处理……");
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return operation.call();
            }

            @Override
            protected void done() {
                button.setEnabled(true);
                try {
                    success.accept(get());
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    status.setText("操作已中断。");
                } catch (ExecutionException exception) {
                    Throwable cause = exception.getCause();
                    if (cause instanceof SecurityException) {
                        status.setText("当前账号没有此操作的权限。");
                    } else if (cause instanceof NoSuchFileException) {
                        status.setText("请先创建 config/db.local.properties。");
                    } else {
                        status.setText("操作失败，请检查数据库连接及初始化脚本。");
                    }
                }
            }
        }.execute();
    }
}
