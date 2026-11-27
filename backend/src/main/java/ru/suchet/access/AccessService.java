package ru.suchet.access;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@Transactional(readOnly = true)
public class AccessService {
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

    List<BranchView> branches(String username, String query, String region, String type) {
        String search = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        return visibleBranches(account(username)).stream()
                .filter(branch -> region == null || region.equals(branch.region().code()))
                .filter(branch -> type == null || type.equals(branch.type().code()))
                .filter(branch -> branch.code().toLowerCase(Locale.ROOT).contains(search)
                        || branch.address().toLowerCase(Locale.ROOT).contains(search))
                .map(BranchView::from)
                .toList();
    }

    public List<String> visibleBranchCodes(String username, String region) {
        return visibleBranchCodes(username, region, null);
    }

    public List<String> visibleBranchCodes(String username, String region, String type) {
        return visibleBranches(account(username)).stream()
                .filter(branch -> region == null || region.equals(branch.region().code()))
                .filter(branch -> type == null || type.equals(branch.type().code()))
                .map(Branch::code).toList();
    }

    private List<Branch> visibleBranches(AppUser user) {
        return switch (user.role()) {
            case ADMIN -> branches.findAllByOrderByCodeAsc();
            case REGIONAL_MANAGER -> branches.findAllByRegion_CodeOrderByCodeAsc(user.regionCode());
            case STAFF, BRANCH_MANAGER, MAINTENANCE -> branches.findAllByCodeInOrderByCodeAsc(user.branchCodes());
        };
    }

    BranchView branch(String username, String code) {
        return BranchView.from(visibleBranch(account(username), code));
    }

    public void requireBranch(String username, String code) {
        visibleBranch(account(username), code);
    }

    public void requireBranchPermission(String username, String code, Role.Permission permission) {
        AppUser user = account(username);
        visibleBranch(user, code);
        requirePermission(user, permission);
    }

    public void requirePermission(String username, Role.Permission permission) {
        requirePermission(account(username), permission);
    }

    public boolean isAdministrator(String username) {
        return account(username).role() == Role.ADMIN;
    }

    public List<Worker> workExecutors(String username, String code) {
        AppUser actor = account(username);
        Branch branch = visibleBranch(actor, code);
        requirePermission(actor, Role.Permission.ASSIGN_WORK);
        return users.findAllByOrderByUsernameAsc().stream()
                .filter(user -> user.role() == Role.MAINTENANCE && user.sees(branch))
                .map(user -> new Worker(user.username(), user.displayName()))
                .toList();
    }

    public record Worker(String username, String displayName) {}

    private static void requirePermission(AppUser user, Role.Permission permission) {
        if (user.role() != Role.ADMIN && !user.role().permissions().contains(permission)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Недостаточно прав для этого действия.");
        }
    }

    private Branch visibleBranch(AppUser user, String code) {
        return branches.findById(code)
                .filter(user::sees)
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

    record BranchView(String code, String name, String address, String regionCode, String regionName,
                      String typeCode, String typeName, BigDecimal area, Integer floors, String openingHours,
                      String responsiblePeople, boolean hasPhoto, String directorySource, LocalDate directoryAsOf) {
        private static BranchView from(Branch branch) {
            Region region = branch.region();
            BranchType type = branch.type();
            return new BranchView(branch.code(), branch.name(), branch.address(), region.code(), region.name(),
                    type.code(), type.name(), branch.area(), branch.floors(), branch.openingHours(),
                    branch.responsiblePeople(), branch.photoId() != null,
                    branch.directorySource(), branch.directoryAsOf());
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
