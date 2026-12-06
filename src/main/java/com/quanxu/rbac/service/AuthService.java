package com.quanxu.rbac.service;

import com.quanxu.rbac.config.Database;
import com.quanxu.rbac.dao.SecurityDao;
import java.io.IOException;
import java.sql.SQLException;
import java.util.Optional;

public final class AuthService {
    private final Database database;
    private final SecurityDao dao;
    private final AuditService audit;
    private final String unknownAccountHash = PasswordHasher.hash("invalid-login".toCharArray());

    public AuthService(Database database, SecurityDao dao, AuditService audit) {
        this.database = database;
        this.dao = dao;
        this.audit = audit;
    }

    public Optional<Session> login(String username, char[] password) throws IOException, SQLException {
        try (var connection = database.openConnection()) {
            if (username.isBlank() || password.length == 0) {
                audit.record(connection, null, "LOGIN", "USER", null, "DENIED");
                return Optional.empty();
            }
            var account = dao.findAccount(connection, username.strip()).orElse(null);
            boolean passwordMatches = PasswordHasher.matches(password,
                    account == null ? unknownAccountHash : account.passwordHash());
            boolean allowed = account != null && account.active() && passwordMatches;
            Long accountId = account == null ? null : account.id();
            audit.record(connection, allowed ? accountId : null, "LOGIN", "USER",
                    accountId == null ? null : accountId.toString(), allowed ? "SUCCESS" : "DENIED");
            return allowed ? Optional.of(new Session(account.id(), account.username())) : Optional.empty();
        }
    }
}
