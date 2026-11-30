package ru.suchet.access;

import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Login policy for accounts seeded only to support the local demonstration. */
@Component
class AuthAccountPolicy {
    private static final Set<String> DEMO_USERS = Set.of(
            "staff", "manager", "maintenance", "regional", "staff-scenario", "maintenance-scenario");

    private final boolean demoEnabled;
    private final boolean rootAdminEnabled;

    AuthAccountPolicy(@Value("${suchet.demo.enabled:false}") boolean demoEnabled,
                      @Value("${suchet.admin.password:}") String adminPassword) {
        this.demoEnabled = demoEnabled;
        this.rootAdminEnabled = demoEnabled || !adminPassword.isBlank();
    }

    boolean enabled(String username) {
        if (AccessService.ROOT_ADMIN.equals(username)) return rootAdminEnabled;
        return demoEnabled || !DEMO_USERS.contains(username);
    }

}
