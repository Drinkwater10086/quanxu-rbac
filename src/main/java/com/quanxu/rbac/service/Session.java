package com.quanxu.rbac.service;

public final class Session {
    private final long userId;
    private final String username;
    private volatile boolean active = true;

    Session(long userId, String username) {
        this.userId = userId;
        this.username = username;
    }

    public long userId() {
        if (!active) {
            throw new SecurityException("会话已结束。");
        }
        return userId;
    }

    public String username() {
        return username;
    }

    public void logout() {
        active = false;
    }
}
