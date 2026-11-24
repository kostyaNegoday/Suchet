package ru.suchet.access;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "app_user")
class AppUser {
    @Id
    @Column(length = 80)
    private String username;

    @Column(name = "display_name", nullable = false, length = 160)
    private String displayName;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Role role;

    @Column(name = "region_code", length = 30)
    private String regionCode;

    @ElementCollection
    @CollectionTable(name = "user_branch", joinColumns = @JoinColumn(name = "username"))
    @Column(name = "branch_code", nullable = false, length = 30)
    private Set<String> branchCodes = new HashSet<>();

    protected AppUser() {}

    String username() { return username; }
    String displayName() { return displayName; }
    String passwordHash() { return passwordHash; }
    Role role() { return role; }
    String regionCode() { return regionCode; }
    Set<String> branchCodes() { return Set.copyOf(branchCodes); }

    void assign(Role role, String regionCode, Set<String> branchCodes) {
        this.role = role;
        this.regionCode = regionCode;
        this.branchCodes.clear();
        this.branchCodes.addAll(branchCodes);
    }

    boolean sees(Branch branch) {
        return switch (role) {
            case ADMIN -> true;
            case REGIONAL_MANAGER -> regionCode.equals(branch.region().code());
            case STAFF, BRANCH_MANAGER, MAINTENANCE -> branchCodes.contains(branch.code());
        };
    }
}
