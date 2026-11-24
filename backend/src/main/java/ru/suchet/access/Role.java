package ru.suchet.access;

import java.util.List;

public enum Role {
    STAFF("Сотрудник отделения", Permission.REPORT_READINGS),
    BRANCH_MANAGER("Руководитель отделения", Permission.EDIT_BRANCH, Permission.REVIEW_WORK),
    MAINTENANCE("Служба эксплуатации", Permission.MANAGE_METERS, Permission.MANAGE_WORK),
    REGIONAL_MANAGER("Региональный менеджер", Permission.COMPARE_BRANCHES, Permission.ASSIGN_WORK),
    ADMIN("Администратор", Permission.MANAGE_ACCESS, Permission.MANAGE_CATALOGS);

    private final String label;
    private final List<Permission> permissions;

    Role(String label, Permission... permissions) {
        this.label = label;
        this.permissions = List.of(permissions);
    }

    String label() {
        return label;
    }

    List<Permission> permissions() {
        return permissions;
    }

    public enum Permission {
        REPORT_READINGS, EDIT_BRANCH, REVIEW_WORK, MANAGE_METERS, MANAGE_WORK,
        COMPARE_BRANCHES, ASSIGN_WORK, MANAGE_ACCESS, MANAGE_CATALOGS
    }
}
