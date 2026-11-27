package ru.suchet.monitoring;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class MonitoringData {
    private final JdbcClient db;

    MonitoringData(JdbcClient db) {
        this.db = db;
    }

    Snapshot load(List<String> codes, LocalDate from, LocalDate to) {
        return load(codes, from, to, LoadMode.LEDGER);
    }

    Snapshot loadMonthlyEnergy(List<String> codes, LocalDate from, LocalDate to) {
        return load(codes, from, to, LoadMode.ENERGY);
    }

    Snapshot loadMonthlySignals(List<String> codes, LocalDate from, LocalDate to) {
        return load(codes, from, to, LoadMode.SIGNALS);
    }

    private enum LoadMode { LEDGER, ENERGY, SIGNALS }

    private Snapshot load(List<String> codes, LocalDate from, LocalDate to, LoadMode mode) {
        boolean energyOnly = mode == LoadMode.ENERGY;
        var snapshot = new Snapshot();
        if (codes.isEmpty()) return snapshot;
        db.sql("""
                SELECT b.code, b.name, b.address, b.region_code, r.name AS region_name, b.type_code, b.area
                FROM branch b JOIN region r ON r.code = b.region_code
                WHERE b.code IN (:codes) ORDER BY b.code
                """).param("codes", codes).query(Site.class).list()
                .forEach(site -> snapshot.sites.put(site.code(), site));
        db.sql("""
                SELECT id, resource, unit, branch_code, serial_number, installed_on, retired_on, replaces_id
                FROM meter WHERE branch_code IN (:codes)
                """ + (energyOnly ? " AND resource <> 'WATER'" : "")).param("codes", codes).query(Meter.class).list().forEach(meter -> {
                    snapshot.meters.put(meter.id(), meter);
                    snapshot.groups.computeIfAbsent(meter.group(), key -> new ArrayList<>()).add(meter);
                });
        db.sql("""
                SELECT r.id, r.meter_id, r.reading_on, r.reading_value, r.demo
                FROM meter_reading r JOIN meter m ON m.id = r.meter_id
                WHERE m.branch_code IN (:codes) AND r.reading_on BETWEEN :first AND :last
                """ + (energyOnly ? " AND m.resource <> 'WATER'" : "") + (mode != LoadMode.LEDGER ? """
                        AND (EXTRACT(DAY FROM r.reading_on) = 1 OR r.reading_on IN (m.installed_on, m.retired_on))
                        """ : "")).param("codes", codes).param("first", from).param("last", to).query(Mark.class).list()
                .forEach(mark -> snapshot.marks.computeIfAbsent(mark.meterId(), key -> new TreeMap<>())
                        .put(mark.readingOn(), mark));
        if (energyOnly) return snapshot;
        String tariffSql = mode == LoadMode.SIGNALS ? """
                SELECT DISTINCT ON (branch_code, resource, unit) branch_code, resource, unit, effective_on, rate, source_kind
                FROM resource_tariff WHERE branch_code IN (:codes) AND effective_on < :last
                ORDER BY branch_code, resource, unit, effective_on DESC
                """ : """
                SELECT branch_code, resource, unit, effective_on, rate, source_kind
                FROM resource_tariff WHERE branch_code IN (:codes) AND effective_on <= :last
                """;
        db.sql(tariffSql).param("codes", codes).param("last", to).query(Rate.class).list()
                .forEach(rate -> snapshot.rates.computeIfAbsent(rate.group(), key -> new TreeMap<>())
                        .put(rate.effectiveOn(), rate));
        return snapshot;
    }

    static class Snapshot {
        final Map<String, Site> sites = new java.util.LinkedHashMap<>();
        final Map<Group, List<Meter>> groups = new HashMap<>();
        final Map<Long, Meter> meters = new HashMap<>();
        final Map<Long, NavigableMap<LocalDate, Mark>> marks = new HashMap<>();
        final Map<Group, NavigableMap<LocalDate, Rate>> rates = new HashMap<>();

        boolean overlaps(Group group, LocalDate start, LocalDate end) {
            return groups.getOrDefault(group, List.of()).stream().anyMatch(meter ->
                    meter.installedOn().isBefore(end) && (meter.retiredOn() == null || meter.retiredOn().isAfter(start)));
        }

        Period observe(Group group, LocalDate start, LocalDate end) {
            var segments = groups.getOrDefault(group, List.of()).stream()
                    .filter(meter -> meter.installedOn().isBefore(end)
                            && (meter.retiredOn() == null || meter.retiredOn().isAfter(start)))
                    .map(meter -> new Segment(meter,
                            meter.installedOn().isAfter(start) ? meter.installedOn() : start,
                            meter.retiredOn() != null && meter.retiredOn().isBefore(end) ? meter.retiredOn() : end))
                    .filter(segment -> segment.start().isBefore(segment.end()))
                    .sorted(Comparator.comparing(Segment::start))
                    .toList();
            BigDecimal total = BigDecimal.ZERO;
            List<Interval> sources = new ArrayList<>();
            Set<Long> footprint = new HashSet<>();
            LocalDate covered = start;
            boolean complete = true;
            for (var segment : segments) {
                if (segment.start().isAfter(covered)) complete = false;
                if (segment.end().isAfter(covered)) covered = segment.end();

                var meter = segment.meter();
                var series = marks.get(meter.id());
                var first = series == null ? null : series.get(segment.start());
                var last = series == null ? null : series.get(segment.end());
                sources.add(new Interval(meter.id(), meter.serialNumber(), segment.start(), segment.end(), first, last));
                if (first == null || last == null) {
                    complete = false;
                } else {
                    total = total.add(last.readingValue().subtract(first.readingValue()));
                }
                footprint.add(root(meter));
            }
            if (covered.isBefore(end)) complete = false;
            return new Period(start, end, complete ? total : null, List.copyOf(sources), Set.copyOf(footprint));
        }

        Rate rate(Group group, LocalDate date) {
            var schedule = rates.get(group);
            var entry = schedule == null ? null : schedule.floorEntry(date);
            return entry == null ? null : entry.getValue();
        }

        Set<LocalDate> readingDates(Group group) {
            Set<LocalDate> dates = new java.util.TreeSet<>();
            for (var meter : groups.getOrDefault(group, List.of())) {
                var series = marks.get(meter.id());
                if (series != null) dates.addAll(series.keySet());
            }
            return dates;
        }

        private long root(Meter meter) {
            var previous = meter.replacesId();
            while (previous != null && meters.containsKey(previous)) {
                meter = meters.get(previous);
                previous = meter.replacesId();
            }
            return meter.id();
        }
    }

    record Site(String code, String name, String address, String regionCode, String regionName,
                String typeCode, BigDecimal area) {}
    record Group(String branchCode, String resource, String unit) {}
    private record Meter(long id, String resource, String unit, String branchCode,
                         String serialNumber, LocalDate installedOn, LocalDate retiredOn, Long replacesId) {
        Group group() { return new Group(branchCode, resource, unit); }
    }
    record Rate(String branchCode, String resource, String unit, LocalDate effectiveOn, BigDecimal rate, String sourceKind) {
        Group group() { return new Group(branchCode, resource, unit); }
    }
    record Mark(long id, long meterId, LocalDate readingOn, BigDecimal readingValue, boolean demo) {}
    record Interval(long meterId, String serialNumber, LocalDate start, LocalDate end, Mark first, Mark last) {}
    record Period(LocalDate start, LocalDate end, BigDecimal consumption, List<Interval> sources, Set<Long> footprint) {
        boolean complete() { return consumption != null; }
        boolean demo() {
            return sources.stream().anyMatch(source -> (source.first() != null && source.first().demo())
                    || (source.last() != null && source.last().demo()));
        }
    }
    private record Segment(Meter meter, LocalDate start, LocalDate end) {}
}
