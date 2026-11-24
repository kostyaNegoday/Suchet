package ru.suchet.access;

import java.security.Principal;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
class AccessController {
    private final AccessService access;
    private final boolean demoEnabled;

    AccessController(AccessService access, @Value("${suchet.demo.enabled}") boolean demoEnabled) {
        this.access = access;
        this.demoEnabled = demoEnabled;
    }

    @GetMapping("/auth/csrf")
    ResponseEntity<CsrfView> csrf(CsrfToken token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new CsrfView(token.getHeaderName(), token.getToken()));
    }

    @GetMapping("/auth/options")
    AuthOptions authOptions() {
        return new AuthOptions(demoEnabled);
    }

    @GetMapping("/auth/me")
    AccessService.Profile profile(Principal principal) {
        return access.profile(principal.getName());
    }

    @GetMapping("/branches")
    List<AccessService.BranchView> branches(Principal principal) {
        return access.branches(principal.getName());
    }

    @GetMapping("/branches/{code}")
    AccessService.BranchView branch(Principal principal, @PathVariable String code) {
        return access.branch(principal.getName(), code);
    }

    @GetMapping("/admin/access")
    AccessService.AccessSettings settings(Principal principal) {
        return access.settings(principal.getName());
    }

    @PutMapping("/admin/access/{username}")
    AccessService.AccountView assign(Principal principal, @PathVariable String username,
                                     @RequestBody AccessService.Assignment assignment) {
        return access.assign(principal.getName(), username, assignment);
    }

    record CsrfView(String headerName, String token) {}

    record AuthOptions(boolean demoEnabled) {}
}
