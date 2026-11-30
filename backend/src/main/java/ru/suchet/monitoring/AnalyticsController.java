package ru.suchet.monitoring;

import java.io.IOException;
import java.security.Principal;
import java.util.List;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import jakarta.servlet.http.HttpServletResponse;

@RestController
@RequestMapping("/api/v1/analytics")
class AnalyticsController {
    private final EnergyAnalytics energy;
    private final ActivityImport activity;
    private final WorkPriorities priorities;

    AnalyticsController(EnergyAnalytics energy, ActivityImport activity, WorkPriorities priorities) {
        this.energy = energy;
        this.activity = activity;
        this.priorities = priorities;
    }

    @GetMapping
    EnergyAnalytics.Report report(Principal principal, @RequestParam(required = false) String month,
                                  @RequestParam(required = false) String region,
                                  @RequestParam(required = false) String type,
                                  @RequestParam(required = false) String branch) {
        return energy.report(principal.getName(), MonitoringController.parseMonth(month), region, type, branch);
    }

    @GetMapping("/priorities")
    List<WorkPriorities.Priority> priorities(Principal principal,
            @RequestParam(required = false) String month, @RequestParam(required = false) String region,
            @RequestParam(required = false) String type, @RequestParam(required = false) String branch) {
        return priorities.list(principal.getName(), MonitoringController.parseMonth(month), region, type, branch);
    }

    @GetMapping("/export")
    void export(Principal principal, HttpServletResponse response, @RequestParam String format,
            @RequestParam(required = false) String month, @RequestParam(required = false) String region,
            @RequestParam(required = false) String type, @RequestParam(required = false) String branch) throws IOException {
        var contentType = switch (format) {
            case "csv" -> MediaType.parseMediaType("text/csv; charset=UTF-8");
            case "xlsx" -> MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Выберите формат csv или xlsx.");
        };
        var period = MonitoringController.parseMonth(month);
        var report = energy.report(principal.getName(), period, region, type, branch);
        response.setContentType(contentType.toString());
        response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                .filename("energy-" + period + "." + format).build().toString());
        var output = response.getOutputStream();
        if (format.equals("csv")) AnalyticsExport.csv(report, output);
        else AnalyticsExport.xlsx(report, output);
    }

    @PostMapping("/activity")
    Imported upload(Principal principal, @RequestBody Csv input) {
        return new Imported(activity.upload(principal.getName(), input.csv()));
    }

    record Csv(String csv) {}
    record Imported(int imported) {}
}
