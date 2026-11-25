package ru.suchet.resources;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.NavigableMap;

final class ChargeCalculator {
    private ChargeCalculator() {}

    static Charge calculate(LocalDate start, LocalDate end, BigDecimal consumption,
                            NavigableMap<LocalDate, BigDecimal> rates) {
        var first = rates.floorEntry(start);
        if (first == null) return new Charge(Status.UNAVAILABLE, null);
        var rate = first.getValue();
        var weightedRates = BigDecimal.ZERO;
        var cursor = start;
        boolean changed = false;
        for (var boundary : rates.subMap(start, false, end, false).entrySet()) {
            if (rate.compareTo(boundary.getValue()) == 0) continue;
            weightedRates = weightedRates.add(rate.multiply(days(cursor, boundary.getKey())));
            rate = boundary.getValue();
            cursor = boundary.getKey();
            changed = true;
        }
        weightedRates = weightedRates.add(rate.multiply(days(cursor, end)));
        var cost = consumption.multiply(weightedRates).divide(days(start, end), 2, RoundingMode.HALF_UP);
        return new Charge(changed ? Status.ESTIMATED : Status.EXACT, cost);
    }

    private static BigDecimal days(LocalDate start, LocalDate end) {
        return BigDecimal.valueOf(ChronoUnit.DAYS.between(start, end));
    }

    enum Status { NO_PREVIOUS, EXACT, ESTIMATED, UNAVAILABLE }
    record Charge(Status status, BigDecimal cost) {}
}
