package ru.suchet.monitoring;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import ru.suchet.access.AccessService;
import ru.suchet.access.Role.Permission;
import ru.suchet.monitoring.MonitoringData.Group;
import ru.suchet.monitoring.MonitoringData.Site;
import ru.suchet.monitoring.MonitoringData.Snapshot;

@Service
class EnergyAnalytics {
    // International Table calorie, converted from joules to kWh (NIST SP 811).
    private static final BigDecimal KWH_PER_GCAL = new BigDecimal("1163");
    private final AccessService access;
    private final MonitoringData readings;
    private final JdbcClient db;

    EnergyAnalytics(AccessService access, MonitoringData readings, JdbcClient db) {
        this.access = access;
        this.readings = readings;
        this.db = db;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Report report(String username, YearMonth month, String region, String type, String branch) {
        access.requirePermission(username, Permission.COMPARE_BRANCHES);
        if (branch != null) access.requireBranch(username, branch);
        var codes = access.visibleBranchCodes(username, region, type).stream()
                .filter(code -> branch == null || branch.equals(code)).toList();
        var from = month.minusMonths(11).atDay(1);
        var to = month.plusMonths(1).atDay(1);
        var snapshot = readings.loadMonthlyEnergy(codes, from, to);
        var activity = loadActivity(codes, from, month.atDay(1));
        var groups = snapshot.groups.keySet().stream().collect(Collectors.groupingBy(Group::branchCode));
        var today = LocalDate.now();
        var trend = new ArrayList<Month>(12);
        List<BranchMonth> current = List.of();
        for (int i = 0; i < 12; i++) {
            var start = from.plusMonths(i);
            var end = start.plusMonths(1);
            boolean closed = !end.isAfter(today);
            var branches = snapshot.sites.values().stream().map(site -> observe(site, start, end, closed, snapshot,
                    groups.getOrDefault(site.code(), List.of()), activity.get(new Key(site.code(), start)))).toList();
            trend.add(summarize(start, branches));
            if (i == 11) current = branches;
        }
        return new Report(month.toString(), List.copyOf(trend), current);
    }

    private Map<Key, Activity> loadActivity(List<String> codes, LocalDate from, LocalDate to) {
        if (codes.isEmpty()) return Map.of();
        return db.sql("""
                SELECT branch_code, month, visitors, shipments, cargo_kg, heated_area, gas_kwh_per_m3, gas_source, demo
                FROM branch_activity WHERE branch_code IN (:codes) AND month BETWEEN :first AND :last
                """).param("codes", codes).param("first", from).param("last", to)
                .query(Activity.class).list().stream()
                .collect(Collectors.toMap(row -> new Key(row.branchCode(), row.month()), row -> row));
    }

    private static BranchMonth observe(Site site, LocalDate start, LocalDate end, boolean closed, Snapshot snapshot,
                                      List<Group> groups, Activity activity) {
        BigDecimal area = activity != null && activity.heatedArea() != null ? activity.heatedArea() : site.area();
        var visitors = activity == null ? null : decimal(activity.visitors());
        var shipments = activity == null ? null : decimal(activity.shipments());
        var kg = activity == null ? null : activity.cargoKg();
        boolean hasHeat = groups.stream().anyMatch(group -> group.resource().equals("HEAT") && snapshot.overlaps(group, start, end));
        BigDecimal electric = null, heat = null, gas = null, gasKwh = null;
        int missing = 0;
        boolean demo = activity != null && activity.demo();
        for (var group : groups) {
            if (!snapshot.overlaps(group, start, end)) continue;
            var period = snapshot.observe(group, start, end);
            demo |= period.demo();
            if (!period.complete()) {
                missing++;
                continue;
            }
            var amount = period.consumption();
            switch (group.resource()) {
                case "ELECTRICITY" -> electric = add(electric, amount);
                case "HEAT" -> heat = add(heat, group.unit().equals("GCAL") ? amount.multiply(KWH_PER_GCAL) : amount);
                case "GAS" -> gas = add(gas, amount);
                default -> throw new IllegalStateException("Unexpected energy resource: " + group.resource());
            }
        }
        // A known gas factor can be used when there is no heat meter within the same boundary.
        if (gas != null && !hasHeat && activity != null && activity.gasKwhPerM3() != null) {
            gasKwh = gas.multiply(activity.gasKwhPerM3());
        }
        var measured = add(add(electric, heat), gasKwh);
        boolean gasExcluded = gas != null && gasKwh == null;
        var energy = missing == 0 && closed ? measured : null;
        return new BranchMonth(site, energy, electric, heat, gas, gasKwh, gasExcluded, area,
                activity != null && activity.heatedArea() != null, visitors, shipments, kg,
                divide(energy, area), divide(energy, visitors), divide(energy, shipments), divide(energy, kg), demo,
                energy != null ? null : !closed ? "Месяц ещё не закрыт."
                        : missing > 0 ? "Есть пропущенные показания." : "Нет учтённой энергии.");
    }

    private static Month summarize(LocalDate start, List<BranchMonth> branches) {
        var measured = branches.stream().filter(branch -> branch.energyKwh() != null).toList();
        return new Month(YearMonth.from(start).toString(), sum(measured.stream().map(BranchMonth::energyKwh).toList()),
                sum(measured.stream().map(BranchMonth::electricityKwh).toList()),
                sum(measured.stream().map(BranchMonth::heatKwh).toList()), sum(measured.stream().map(BranchMonth::gasKwh).toList()),
                sum(branches.stream().map(BranchMonth::gasM3).toList()),
                ratio(measured, BranchMonth::area), ratio(measured, BranchMonth::visitors),
                ratio(measured, BranchMonth::shipments), ratio(measured, BranchMonth::cargoKg),
                measured.size(), branches.size(), branches.stream().filter(BranchMonth::gasExcluded).count(),
                measured.stream().anyMatch(BranchMonth::demo));
    }

    private static BigDecimal ratio(List<BranchMonth> branches, java.util.function.Function<BranchMonth, BigDecimal> denominator) {
        var eligible = branches.stream().filter(branch -> positive(denominator.apply(branch))).toList();
        return divide(sum(eligible.stream().map(BranchMonth::energyKwh).toList()),
                sum(eligible.stream().map(denominator).toList()));
    }

    private static BigDecimal sum(List<BigDecimal> values) {
        return values.stream().filter(Objects::nonNull).reduce(BigDecimal::add).orElse(null);
    }

    private static BigDecimal add(BigDecimal first, BigDecimal second) {
        return first == null ? second : second == null ? first : first.add(second);
    }

    private static boolean positive(BigDecimal value) { return value != null && value.signum() > 0; }
    private static BigDecimal decimal(Long value) { return value == null ? null : BigDecimal.valueOf(value); }
    private static BigDecimal divide(BigDecimal energy, BigDecimal denominator) {
        return energy != null && positive(denominator) ? energy.divide(denominator, 8, RoundingMode.HALF_UP) : null;
    }

    record Key(String branchCode, LocalDate month) {}
    record Activity(String branchCode, LocalDate month, Long visitors, Long shipments, BigDecimal cargoKg,
                    BigDecimal heatedArea, BigDecimal gasKwhPerM3, String gasSource, boolean demo) {}
    record BranchMonth(Site site, BigDecimal energyKwh, BigDecimal electricityKwh, BigDecimal heatKwh,
                       BigDecimal gasM3, BigDecimal gasKwh, boolean gasExcluded, BigDecimal area, boolean heatedArea,
                       BigDecimal visitors, BigDecimal shipments, BigDecimal cargoKg, BigDecimal perArea,
                       BigDecimal perVisitor, BigDecimal perShipment, BigDecimal perKg, boolean demo, String reason) {}
    record Month(String month, BigDecimal energyKwh, BigDecimal electricityKwh, BigDecimal heatKwh, BigDecimal gasKwh,
                 BigDecimal gasM3, BigDecimal perArea, BigDecimal perVisitor, BigDecimal perShipment, BigDecimal perKg,
                 int complete, int total, long gasExcluded, boolean demo) {}
    record Report(String month, List<Month> trend, List<BranchMonth> branches) {}
}
