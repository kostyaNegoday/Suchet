package ru.suchet.access;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AuthAccountPolicyTest {
    @Test
    void explicitDemoModeKeepsLocalAccountsAndSharedAdminAvailable() {
        AuthAccountPolicy policy = new AuthAccountPolicy(true, "");

        assertTrue(policy.enabled("staff"));
        assertTrue(policy.enabled("staff-scenario"));
        assertTrue(policy.enabled("admin"));
    }

    @Test
    void nonDemoModeDisablesSeededUsersAndRequiresConfiguredRootPassword() {
        AuthAccountPolicy withoutAdminPassword = new AuthAccountPolicy(false, "");
        AuthAccountPolicy withAdminPassword = new AuthAccountPolicy(false, "separate-strong-password");

        assertFalse(withoutAdminPassword.enabled("staff"));
        assertFalse(withoutAdminPassword.enabled("maintenance-scenario"));
        assertFalse(withoutAdminPassword.enabled("admin"));
        assertTrue(withAdminPassword.enabled("admin"));
        assertTrue(withAdminPassword.enabled("ordinary-user"));
        assertFalse(withAdminPassword.enabled("regional"));
    }
}
