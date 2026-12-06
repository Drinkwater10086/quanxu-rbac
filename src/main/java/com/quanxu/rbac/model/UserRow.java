package com.quanxu.rbac.model;

public record UserRow(long id, String username, String status, String roleNames) {
    public boolean active() {
        return "ACTIVE".equals(status);
    }
}
