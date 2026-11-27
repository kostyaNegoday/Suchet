package ru.suchet.monitoring;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import ru.suchet.access.AccessService;
import ru.suchet.access.Role.Permission;
import ru.suchet.monitoring.MonitoringData.Group;
import ru.suchet.monitoring.MonitoringData.Site;

@Service
class WorkPriorities {
    private final AccessService access;
    private final SignalService signals;
    private final JdbcClient db;

    WorkPriorities(AccessService access, SignalService signals, JdbcClient db) {
        this.access = access;
        this.signals = signals;
        this.db = db;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Priority> list(String user, YearMonth month, String region, String type, String branch) {
        access.requirePermission(user, Permission.COMPARE_BRANCHES);
        if (branch != null) access.requireBranch(user, branch);
        var codes = access.visibleBranchCodes(user, region, type).stream()
                .filter(code -> branch == null || branch.equals(code)).toList();
        if (codes.isEmpty()) return List.of();
        var jobs = db.sql("""
                SELECT id, branch_code, resource, unit, completed_on,
                       before_consumption - baseline AS expected_reduction, valuation_rate
                FROM energy_work WHERE branch_code IN (:codes) AND period_start = :month
                """).param("codes", codes).param("month", month.atDay(1)).query(Job.class).list().stream()
                .collect(Collectors.toMap(job -> new Group(job.branchCode(), job.resource(), job.unit()), job -> job));

        return signals.excesses(codes, month).stream().map(signal -> {
            var job = jobs.get(new Group(signal.site().code(), signal.resource(), signal.unit()));
            return new Priority(signal.site(), signal.resource(), signal.unit(), signal.excessRubles(),
                    job == null ? signal.excessRubles() :
                            job.valuationRate() == null ? null : SignalService.money(job.expectedReduction().multiply(job.valuationRate())),
                    job == null ? signal.excess() : job.expectedReduction(), signal.demo(),
                    job == null ? null : job.id(), job != null && job.completedOn() != null);
        }).sorted(Comparator.comparing(Priority::deviationRubles, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(row -> row.site().code()).thenComparing(Priority::resource)
                .thenComparing(Priority::unit)).toList();
    }

    record Job(long id, String branchCode, String resource, String unit, LocalDate completedOn,
               BigDecimal expectedReduction, BigDecimal valuationRate) {}
    record Priority(Site site, String resource, String unit, BigDecimal deviationRubles, BigDecimal expectedRubles,
                    BigDecimal expectedReduction, boolean demo, Long workId, boolean completed) {}
}
