package ru.suchet.access;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;

@Service
@Transactional(readOnly = true)
class AccessService {
    static final String ROOT_ADMIN = "admin";

    private final UserRepository users;
    private final BranchRepository branches;
    private final RegionRepository regions;

    AccessService(UserRepository users, BranchRepository branches, RegionRepository regions) {
        this.users = users;
        this.branches = branches;
        this.regions = regions;
    }

    Profile profile(String username) {
        AppUser user = account(username);
        Role role = user.role();
        return new Profile(user.username(), user.displayName(), role, role.label(), role.permissions());
    }

    List<BranchView> branches(String username) {
        AppUser user = account(username);
        List<Branch> visible = switch (user.role()) {
            case ADMIN -> branches.findAllByOrderByCodeAsc();
            case REGIONAL_MANAGER -> branches.findAllByRegion_CodeOrderByCodeAsc(user.regionCode());
            case STAFF, BRANCH_MANAGER, MAINTENANCE -> branches.findAllByCodeInOrderByCodeAsc(user.branchCodes());
        };
        return visible.stream().map(BranchView::from).toList();
    }

    BranchView branch(String username, String code) {
        AppUser user = account(username);
        return branches.findById(code)
                .filter(user::sees)
                .map(BranchView::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Отделение недоступно."));
    }

    AccessSettings settings(String actor) {
        requireAdministrator(actor);
        var accounts = users.findAllByOrderByUsernameAsc().stream()
                .map(user -> AccountView.from(user, actor))
                .toList();
        var regionOptions = regions.findAllByOrderByNameAsc().stream()
                .map(region -> new RegionView(region.code(), region.name()))
                .toList();
        return new AccessSettings(accounts, regionOptions);
    }

    @Transactional
    AccountView assign(String actor, String username, Assignment assignment) {
        requireAdministrator(actor);
        if (protectedAccount(username, actor)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Доступ этой учётной записи защищён.");
        }

        AppUser target = users.findById(username)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Учётная запись не найдена."));
        if (assignment.role() == null) {
            throw invalid("Выберите роль.");
        }
        Set<String> codes = assignment.branchCodes() == null ? Set.of() : assignment.branchCodes();
        if (codes.stream().anyMatch(code -> code == null || code.isBlank())) {
            throw invalid("Выберите существующие отделения.");
        }
        String region = assignment.regionCode();

        switch (assignment.role()) {
            case ADMIN -> requireScope(region == null && codes.isEmpty(), "Для администратора область не нужна.");
            case REGIONAL_MANAGER -> requireScope(region != null && codes.isEmpty() && regions.existsById(region),
                    "Для регионального менеджера выберите один регион.");
            case STAFF, BRANCH_MANAGER -> requireScope(region == null && codes.size() == 1,
                    "Для этой роли выберите одно отделение.");
            case MAINTENANCE -> requireScope(region == null && !codes.isEmpty(),
                    "Для эксплуатации выберите хотя бы одно отделение.");
        }
        if (!codes.isEmpty() && branches.findAllById(codes).size() != codes.size()) {
            throw invalid("Выберите существующие отделения.");
        }

        target.assign(assignment.role(), region, codes);
        return AccountView.from(target, actor);
    }

    private AppUser account(String username) {
        return users.findById(username)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    private void requireAdministrator(String actor) {
        if (!account(actor).role().permissions().contains(Role.Permission.MANAGE_ACCESS)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Доступно администратору.");
        }
    }

    private static boolean protectedAccount(String username, String actor) {
        return ROOT_ADMIN.equals(username) || username.equals(actor);
    }

    private static void requireScope(boolean valid, String message) {
        if (!valid) {
            throw invalid(message);
        }
    }

    private static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    record Profile(String username, String displayName, Role role, String roleLabel, List<Role.Permission> permissions) {}

    record BranchView(String code, String name, String address, String regionCode, String regionName) {
        private static BranchView from(Branch branch) {
            Region region = branch.region();
            return new BranchView(branch.code(), branch.name(), branch.address(), region.code(), region.name());
        }
    }

    record Assignment(Role role, String regionCode, Set<String> branchCodes) {}

    record AccountView(String username, String displayName, Role role, String regionCode, Set<String> branchCodes,
                       boolean editable) {
        private static AccountView from(AppUser user, String actor) {
            return new AccountView(user.username(), user.displayName(), user.role(), user.regionCode(),
                    user.branchCodes(), !protectedAccount(user.username(), actor));
        }
    }

    record RegionView(String code, String name) {}

    record AccessSettings(List<AccountView> accounts, List<RegionView> regions) {}
}
