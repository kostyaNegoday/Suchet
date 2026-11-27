package ru.suchet.monitoring;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import ru.suchet.access.AccessService;
import ru.suchet.monitoring.MonitoringData.*;

@Service
class SignalService {
    private static final BigDecimal THRESHOLD = new BigDecimal("1.25");
    private static final LocalDate EARLIEST_READING = LocalDate.of(1900, 1, 1);
    private static final MathContext DAILY_PRECISION = MathContext.DECIMAL128;

    private final AccessService access;
    private final MonitoringData data;

    SignalService(AccessService access, MonitoringData data) {
        this.access = access;
        this.data = data;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    Report report(String user, YearMonth month, String region) {
        var snapshot = monthlySnapshot(access.visibleBranchCodes(user, region), month);
        var signals = new ArrayList<Signal>();
        var measuredSites = new HashSet<String>();
        int normal = 0;
        for (Group group : snapshot.groups.keySet()) {
            if (!snapshot.overlaps(group, month.atDay(1), month.plusMonths(1).atDay(1))) continue;
            Signal signal = evaluate(snapshot, group, month);
            measuredSites.add(group.branchCode());
            if (signal.status().equals("NORMAL")) normal++;
            else signals.add(signal);
        }
        for (var site : snapshot.sites.values()) {
            if (!measuredSites.contains(site.code())) {
                signals.add(new Signal(site, null, null, "INSUFFICIENT", "Приборы не зарегистрированы.",
                        null, List.of(), null, null, null, null, null, null, false));
            }
        }
        signals.sort(Comparator.comparing((Signal s) -> !s.status().equals("EXCESS"))
                .thenComparing(Signal::excessRubles, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(signal -> signal.site().code())
                .thenComparing(Signal::resource, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Signal::unit, Comparator.nullsLast(Comparator.naturalOrder())));
        return new Report(month.toString(), snapshot.sites.size(), normal, signals);
    }

    List<Signal> excesses(List<String> codes, YearMonth month) {
        var snapshot = monthlySnapshot(codes, month);
        return snapshot.groups.keySet().stream()
                .filter(group -> snapshot.overlaps(group, month.atDay(1), month.plusMonths(1).atDay(1)))
                .map(group -> evaluate(snapshot, group, month))
                .filter(signal -> signal.status().equals("EXCESS"))
                .toList();
    }

    private Snapshot monthlySnapshot(List<String> codes, YearMonth month) {
        return data.loadMonthlySignals(codes, EARLIEST_READING, month.plusMonths(1).atDay(1));
    }

    Signal forWork(String actor, Group group, YearMonth month) {
        access.requireBranch(actor, group.branchCode());
        var snapshot = monthlySnapshot(List.of(group.branchCode()), month);
        if (!snapshot.groups.containsKey(group)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Данные ресурса недоступны.");
        }
        Signal signal = evaluate(snapshot, group, month);
        if (!signal.status().equals("EXCESS")) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Для этого периода нет подтверждённого сигнала.");
        }
        return signal;
    }

    private Signal evaluate(Snapshot snapshot, Group group, YearMonth month) {
        var site = snapshot.sites.get(group.branchCode());
        var now = LocalDate.now();
        Period current = snapshot.observe(group, month.atDay(1), month.plusMonths(1).atDay(1));
        boolean heat = group.resource().equals("HEAT");
        List<Period> history = history(snapshot, group, month, current, heat);
        Rate rate = snapshot.rate(group, current.end().minusDays(1));
        boolean demo = current.demo() || history.stream().anyMatch(Period::demo)
                || (rate != null && rate.sourceKind().equals("DEMO"));
        String absent = null;
        if (current.end().isAfter(now)) absent = "Отчётный месяц ещё не завершён.";
        else if (!current.complete()) absent = "Нет показаний на границах периода или полного покрытия приборами.";
        else if (history.size() != (heat ? 1 : 3)
                || history.stream().anyMatch(old -> !old.complete() || !old.footprint().equals(current.footprint()))) {
            absent = heat ? "Нет сопоставимых показаний за тот же месяц прошлого года."
                    : "Нет трёх предыдущих полных сопоставимых месяцев.";
        }
        if (absent != null) {
            return new Signal(site, group.resource(), group.unit(), "INSUFFICIENT", absent, current, history,
                    null, rate, null, null, null, null, demo);
        }
        BigDecimal baseline = heat ? history.getFirst().consumption() : median(history, current);
        BigDecimal excess = current.consumption().subtract(baseline);
        if (current.consumption().compareTo(baseline.multiply(THRESHOLD)) <= 0) {
            return new Signal(site, group.resource(), group.unit(), "NORMAL", null, current, history,
                    baseline, rate, null, null, null, null, demo);
        }
        BigDecimal amount = rate == null ? null : money(excess.multiply(rate.rate()));
        var suggestion = suggestion(group.resource());
        return new Signal(site, group.resource(), group.unit(), "EXCESS", null, current, history, baseline,
                rate, excess, amount, suggestion.getFirst(), suggestion.getLast(), demo);
    }

    private static List<Period> history(Snapshot snapshot, Group group, YearMonth month, Period current, boolean heat) {
        if (heat) {
            var previous = month.minusYears(1);
            return List.of(snapshot.observe(group, previous.atDay(1), previous.plusMonths(1).atDay(1)));
        }
        return snapshot.readingDates(group).stream()
                .filter(day -> day.getDayOfMonth() == 1 && day.isBefore(current.start()))
                .sorted(Comparator.reverseOrder())
                .map(start -> snapshot.observe(group, start, start.plusMonths(1)))
                .filter(period -> period.complete() && period.footprint().equals(current.footprint()))
                .limit(3).toList().reversed();
    }

    private static BigDecimal median(List<Period> previous, Period current) {
        BigDecimal days = BigDecimal.valueOf(ChronoUnit.DAYS.between(current.start(), current.end()));
        return previous.stream().map(period -> period.consumption()
                        .divide(BigDecimal.valueOf(ChronoUnit.DAYS.between(period.start(), period.end())), DAILY_PRECISION))
                .sorted().toList().get(1).multiply(days).setScale(6, RoundingMode.HALF_UP);
    }

    static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static List<String> suggestion(String resource) {
        return switch (resource) {
            case "WATER" -> List.of("Возможна утечка или расход воды вне графика работы.",
                    "Сверить показания с фото, проверить расход в нерабочее время и осмотреть сантехнику.");
            case "GAS" -> List.of("Возможны изменения графика оборудования или ошибка ввода.",
                    "Сверить показания с журналом эксплуатации и передать устойчивое отклонение ответственной службе.");
            case "ELECTRICITY" -> List.of("Возможна нагрузка вне рабочего графика или изменение состава оборудования.",
                    "Сверить показания и проверить график работы освещения и оборудования.");
            case "HEAT" -> List.of("Возможны изменение погоды, режима работы или отклонение настроек отопления.",
                    "Сверить показания, погодные условия и журнал работы системы отопления.");
            default -> throw new IllegalArgumentException("Unknown resource");
        };
    }

    record Report(String month, int sites, int normal, List<Signal> signals) {}
    record Signal(Site site, String resource, String unit, String status, String reason, Period current,
                  List<Period> history, BigDecimal baseline, Rate rate, BigDecimal excess, BigDecimal excessRubles,
                  String possibleCause, String proposedCheck, boolean demo) {}
}
