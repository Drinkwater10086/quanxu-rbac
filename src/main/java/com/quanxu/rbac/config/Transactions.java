package com.quanxu.rbac.config;

import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;

/** 把「取连接、提交、回滚」集中在一处，Service 只关心业务语句。 */
public final class Transactions {
    public interface Work<T> {
        T apply(Connection connection) throws IOException, SQLException;
    }

    private Transactions() {}

    public static <T> T run(Database database, Work<T> work) throws IOException, SQLException {
        try (var connection = database.openConnection()) {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                T result = work.apply(connection);
                connection.commit();
                return result;
            } catch (IOException | SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(previousAutoCommit);
            }
        }
    }
}
