package com.quanxu.rbac.ui;

import java.awt.Component;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import javax.swing.JButton;
import javax.swing.JOptionPane;
import javax.swing.SwingWorker;

/** 把阻塞的数据库操作放到后台线程，异常统一转成面向使用者的提示。 */
final class TaskRunner {
    private TaskRunner() {}

    static <T> void run(Component parent, JButton trigger, Callable<T> work, Consumer<T> done) {
        if (trigger != null) {
            trigger.setEnabled(false);
        }
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return work.call();
            }

            @Override
            protected void done() {
                if (trigger != null) {
                    trigger.setEnabled(true);
                }
                try {
                    done.accept(get());
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    JOptionPane.showMessageDialog(parent, describe(exception.getCause()),
                            "操作失败", JOptionPane.WARNING_MESSAGE);
                }
            }
        }.execute();
    }

    private static String describe(Throwable cause) {
        if (cause instanceof SecurityException || cause instanceof IllegalArgumentException
                || cause instanceof IllegalStateException) {
            String message = cause.getMessage();
            if (message != null && !message.isBlank()) {
                return message;
            }
        }
        return "操作失败，请检查数据库连接及初始化脚本。";
    }
}
