package ru.suchet.monitoring;

import java.math.BigDecimal;
import java.sql.Types;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import ru.suchet.access.AccessService;
import ru.suchet.access.Role;
import ru.suchet.media.Photos;
import ru.suchet.monitoring.MonitoringData.*;

@Service
class WorkService {
    private static final String QUERY = """
            SELECT w.id, w.branch_code, w.resource, w.unit, w.period_start, w.period_end, w.before_consumption,
                   w.baseline, w.valuation_rate, w.rate_source, w.recommendation, w.demo, w.created_by,
                   w.assigned_to, u.display_name AS executor_name, w.due_on, w.completed_on, w.completed_by,
                   w.completion_comment, w.photo_id, w.photo_content_type
            FROM energy_work w JOIN app_user u ON u.username = w.assigned_to
            """;

    private final AccessService access;
    private final SignalService signals;
    private final MonitoringData data;
    private final JdbcClient db;
    private final Photos photos;

    WorkService(AccessService access, SignalService signals, MonitoringData data, JdbcClient db, Photos photos) {
        this.access = access;
        this.signals = signals;
        this.data = data;
        this.db = db;
        this.photos = photos;
    }

    @Transactional(readOnly = true)
    List<Summary> list(String actor, String branch) {
        access.requireBranch(actor, branch);
        return db.sql(QUERY + " WHERE w.branch_code = ? ORDER BY w.completed_on IS NOT NULL, w.due_on, w.id DESC")
                .param(branch).query(Work.class).list().stream().map(Work::summary).toList();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    Detail detail(String actor, String branch, long id) {
        access.requireBranch(actor, branch);
        return detail(find(branch, id, false));
    }

    @Transactional
    Summary create(String actor, String branch, Assignment input) {
        access.requireBranchPermission(actor, branch, Role.Permission.ASSIGN_WORK);
        db.sql("SELECT code FROM branch WHERE code = ? FOR UPDATE").param(branch)
                .query(String.class).optional().orElseThrow(WorkService::missing);
        if (input == null || input.month() == null || input.resource() == null || input.unit() == null) {
            throw invalid("Выберите сигнал с указанием периода и ресурса.");
        }
        YearMonth month = MonitoringController.parseMonth(input.month());
        if (input.dueOn() == null || input.dueOn().isBefore(month.plusMonths(1).atDay(1)) || input.dueOn().getYear() > 9999) {
            throw invalid("Укажите срок не раньше окончания периода сигнала.");
        }
        if (access.workExecutors(actor, branch).stream().noneMatch(person -> person.username().equals(input.assignedTo()))) {
            throw invalid("Выберите сотрудника эксплуатации с доступом к отделению.");
        }
        SignalService.Signal signal = signals.forWork(actor, new Group(branch, input.resource(), input.unit()), month);
        var current = signal.current();
        var rate = signal.rate();
        long id;
        try {
            id = db.sql("""
                    INSERT INTO energy_work (branch_code, resource, unit, period_start, period_end, before_consumption,
                                             baseline, valuation_rate, rate_source, recommendation, demo, created_by,
                                             assigned_to, due_on)
                    VALUES (:branch, :resource, :unit, :start, :end, :before, :baseline, :rate, :source,
                            :action, :demo, :actor, :executor, :due) RETURNING id
                    """).param("branch", branch).param("resource", signal.resource()).param("unit", signal.unit())
                    .param("start", current.start()).param("end", current.end()).param("before", current.consumption())
                    .param("baseline", signal.baseline()).param("rate", rate == null ? null : rate.rate(), Types.NUMERIC)
                    .param("source", rate == null ? null : rate.sourceKind(), Types.VARCHAR)
                    .param("action", signal.proposedCheck()).param("demo", signal.demo())
                    .param("actor", actor).param("executor", input.assignedTo()).param("due", input.dueOn())
                    .query(Long.class).single();
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Для сигнала уже создана задача.");
        }
        for (long meter : current.footprint()) {
            db.sql("INSERT INTO energy_work_meter (work_id, meter_id) VALUES (?, ?)").params(id, meter).update();
        }
        for (var interval : current.sources()) {
            var first = interval.first();
            var last = interval.last();
            db.sql("""
                    INSERT INTO energy_work_evidence (work_id, meter_id, start_on, end_on, first_id, last_id,
                                                      first_value, last_value, first_demo, last_demo)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """).params(id, interval.meterId(), interval.start(), interval.end(), first.id(), last.id(),
                            first.readingValue(), last.readingValue(), first.demo(), last.demo()).update();
        }
        return find(branch, id, false).summary();
    }

    @Transactional
    Summary complete(String actor, String branch, long id, Completion input, MultipartFile file) {
        access.requireBranchPermission(actor, branch, Role.Permission.MANAGE_WORK);
        Work work = find(branch, id, true);
        if (!work.assignedTo().equals(actor) && !access.isAdministrator(actor)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Закрыть задачу может назначенный исполнитель.");
        }
        if (work.completedOn() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Задача уже закрыта.");
        }
        if (input == null || input.completedOn() == null || input.completedOn().isBefore(work.periodEnd())
                || input.completedOn().isAfter(LocalDate.now())) {
            throw invalid("Укажите дату выполнения после исходного периода и не позже сегодняшней.");
        }
        if (input.comment() == null || input.comment().isBlank() || input.comment().strip().length() > 1000) {
            throw invalid("Укажите комментарий до 1000 символов.");
        }
        var image = photos.store(file);
        db.sql("""
                UPDATE energy_work SET completed_on = ?, completed_at = NOW(), completed_by = ?,
                                       completion_comment = ?, photo_id = ?, photo_content_type = ? WHERE id = ?
                """).params(input.completedOn(), actor, input.comment().strip(), image.id(), image.contentType(), id).update();
        return find(branch, id, false).summary();
    }

    @Transactional(readOnly = true)
    PhotoFile photo(String actor, String branch, long id) {
        access.requireBranch(actor, branch);
        Work work = find(branch, id, false);
        if (work.photoId() == null) throw missing();
        return new PhotoFile(work.photoContentType(), photos.read(work.photoId()));
    }

    private Detail detail(Work work) {
        var footprint = Set.copyOf(db.sql("SELECT meter_id FROM energy_work_meter WHERE work_id = ?")
                .param(work.id()).query(Long.class).list());
        var evidence = db.sql("""
                SELECT e.meter_id, m.serial_number, e.start_on, e.end_on,
                       e.first_id, e.last_id, e.first_value, e.last_value, e.first_demo, e.last_demo
                FROM energy_work_evidence e JOIN meter m ON m.id = e.meter_id
                WHERE e.work_id = ? ORDER BY e.start_on, e.meter_id
                """).param(work.id()).query((rs, index) -> {
                    long id = rs.getLong("meter_id");
                    var start = rs.getObject("start_on", LocalDate.class);
                    var end = rs.getObject("end_on", LocalDate.class);
                    return new Interval(id, rs.getString("serial_number"), start, end,
                            new Mark(rs.getLong("first_id"), id, start, rs.getBigDecimal("first_value"), rs.getBoolean("first_demo")),
                            new Mark(rs.getLong("last_id"), id, end, rs.getBigDecimal("last_value"), rs.getBoolean("last_demo")));
                }).list();
        var before = new Period(work.periodStart(), work.periodEnd(), work.beforeConsumption(), evidence, footprint);
        var after = after(work, before);
        var expected = work.beforeConsumption().subtract(work.baseline());
        var observed = after == null ? null : before.consumption().subtract(after.consumption());
        var status = work.completedOn() == null ? "OPEN" : after == null ? "WAITING" : "OBSERVED";
        return new Detail(work.summary(), before, after, work.baseline(), work.valuationRate(),
                work.rateSource(), expected, value(expected, work.valuationRate()), observed,
                value(observed, work.valuationRate()), status);
    }

    private Period after(Work work, Period before) {
        if (work.completedOn() == null) return null;
        var firstDate = work.completedOn().plusDays(1);
        var today = LocalDate.now();
        var days = ChronoUnit.DAYS.between(before.start(), before.end());
        if (firstDate.plusDays(days).isAfter(today)) return null;
        var group = new Group(work.branchCode(), work.resource(), work.unit());
        var snapshot = data.load(List.of(work.branchCode()), firstDate, today);
        for (LocalDate start : snapshot.readingDates(group)) {
            LocalDate end = start.plusDays(days);
            if (end.isAfter(today)) break;
            var candidate = snapshot.observe(group, start, end);
            if (candidate.complete() && candidate.footprint().equals(before.footprint())) return candidate;
        }
        return null;
    }

    private Work find(String branch, long id, boolean lock) {
        return db.sql(QUERY + " WHERE w.branch_code = ? AND w.id = ?" + (lock ? " FOR UPDATE OF w" : ""))
                .params(branch, id).query(Work.class).optional().orElseThrow(WorkService::missing);
    }

    private static BigDecimal value(BigDecimal consumption, BigDecimal rate) {
        return consumption == null || rate == null ? null : SignalService.money(consumption.multiply(rate));
    }

    private static ResponseStatusException invalid(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Задача или фото недоступны.");
    }

    record Assignment(String month, String resource, String unit, String assignedTo, LocalDate dueOn) {}
    record Completion(LocalDate completedOn, String comment) {}
    record PhotoFile(String contentType, byte[] bytes) {}

    record Summary(long id, String resource, String unit, LocalDate periodStart, String recommendation, boolean demo,
                   String createdBy, String assignedTo, String executorName, LocalDate dueOn, LocalDate completedOn,
                   String completedBy, String completionComment, boolean hasPhoto) {}
    record Detail(Summary work, Period before, Period after, BigDecimal baseline, BigDecimal rate, String rateSource,
                  BigDecimal expectedReduction, BigDecimal expectedRubles, BigDecimal observedReduction,
                  BigDecimal observedRubles, String status) {}
    private record Work(long id, String branchCode, String resource, String unit, LocalDate periodStart,
                        LocalDate periodEnd, BigDecimal beforeConsumption, BigDecimal baseline, BigDecimal valuationRate,
                        String rateSource, String recommendation, boolean demo, String createdBy, String assignedTo,
                        String executorName, LocalDate dueOn, LocalDate completedOn, String completedBy,
                        String completionComment, UUID photoId, String photoContentType) {
        Summary summary() {
            return new Summary(id, resource, unit, periodStart, recommendation, demo, createdBy, assignedTo, executorName,
                    dueOn, completedOn, completedBy, completionComment, photoId != null);
        }
    }
}
