package ru.suchet.monitoring;

import java.security.Principal;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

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
    java.util.List<WorkPriorities.Priority> priorities(Principal principal,
            @RequestParam(required = false) String month, @RequestParam(required = false) String region,
            @RequestParam(required = false) String type, @RequestParam(required = false) String branch) {
        return priorities.list(principal.getName(), MonitoringController.parseMonth(month), region, type, branch);
    }

    @PostMapping("/activity")
    Imported upload(Principal principal, @RequestBody Csv input) {
        return new Imported(activity.upload(principal.getName(), input.csv()));
    }

    record Csv(String csv) {}
    record Imported(int imported) {}
}
