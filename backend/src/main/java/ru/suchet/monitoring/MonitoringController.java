package ru.suchet.monitoring;

import java.security.Principal;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/monitoring")
class MonitoringController {
    private final SignalService signals;

    MonitoringController(SignalService signals) {
        this.signals = signals;
    }

    @GetMapping
    SignalService.Report report(Principal principal, @RequestParam(required = false) String month,
                                @RequestParam(required = false) String region) {
        return signals.report(principal.getName(), parseMonth(month), region);
    }

    static YearMonth parseMonth(String month) {
        try {
            var value = month == null ? YearMonth.now().minusMonths(1) : YearMonth.parse(month);
            if (value.getYear() < 1901 || value.getYear() > 9998) throw new DateTimeParseException("year", value.toString(), 0);
            return value;
        } catch (DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Укажите месяц в формате ГГГГ-ММ.");
        }
    }
}
