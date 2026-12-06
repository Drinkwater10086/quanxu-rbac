package com.quanxu.rbac.model;

public record MenuItem(long id, Long parentId, String label, String route, String permissionCode) {}
