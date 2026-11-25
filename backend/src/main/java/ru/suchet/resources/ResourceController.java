package ru.suchet.resources;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/branches/{branch}")
class ResourceController {
    private final Meters meters;
    private final ReadingLedger ledger;

    ResourceController(Meters meters, ReadingLedger ledger) {
        this.meters = meters;
        this.ledger = ledger;
    }

    @GetMapping("/resources")
    Meters.Inventory inventory(Principal actor, @PathVariable String branch) {
        return meters.inventory(actor.getName(), branch);
    }

    @PostMapping("/meters")
    @ResponseStatus(HttpStatus.CREATED)
    Meters.Meter addMeter(Principal actor, @PathVariable String branch, @RequestBody Meters.MeterInput input) {
        return meters.addMeter(actor.getName(), branch, input);
    }

    @PostMapping("/meters/{meter}/replacement")
    @ResponseStatus(HttpStatus.CREATED)
    Meters.Meter replace(Principal actor, @PathVariable String branch, @PathVariable long meter,
                         @RequestBody Meters.Replacement input) {
        return meters.replace(actor.getName(), branch, meter, input);
    }

    @PostMapping("/tariffs")
    @ResponseStatus(HttpStatus.CREATED)
    Meters.Tariff addTariff(Principal actor, @PathVariable String branch, @RequestBody Meters.TariffInput input) {
        return meters.addTariff(actor.getName(), branch, input);
    }

    @GetMapping("/meters/{meter}/readings")
    List<ReadingLedger.Reading> readings(Principal actor, @PathVariable String branch, @PathVariable long meter) {
        return ledger.list(actor.getName(), branch, meter);
    }

    @GetMapping("/meters/{meter}/readings/preview")
    ReadingLedger.Quote preview(Principal actor, @PathVariable String branch, @PathVariable long meter,
                                @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                @RequestParam BigDecimal value) {
        return ledger.preview(actor.getName(), branch, meter, date, value);
    }

    @PostMapping(path = "/meters/{meter}/readings", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ReadingLedger.Reading addReading(Principal actor, @PathVariable String branch, @PathVariable long meter,
                                     @RequestBody ReadingLedger.ReadingInput input) {
        return ledger.add(actor.getName(), branch, meter, input, null);
    }

    @PostMapping(path = "/meters/{meter}/readings", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ReadingLedger.Reading addReadingWithPhoto(Principal actor, @PathVariable String branch, @PathVariable long meter,
                                               @RequestPart("reading") ReadingLedger.ReadingInput input,
                                               @RequestPart("file") MultipartFile file) {
        return ledger.add(actor.getName(), branch, meter, input, file);
    }

    @PutMapping("/meters/{meter}/readings/{reading}")
    ReadingLedger.Reading correct(Principal actor, @PathVariable String branch, @PathVariable long meter,
                                  @PathVariable long reading, @RequestBody ReadingLedger.CorrectionInput input) {
        return ledger.correct(actor.getName(), branch, meter, reading, input);
    }

    @GetMapping("/meters/{meter}/readings/{reading}/photo")
    ResponseEntity<byte[]> photo(Principal actor, @PathVariable String branch, @PathVariable long meter,
                                  @PathVariable long reading) {
        var photo = ledger.photo(actor.getName(), branch, meter, reading);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(photo.contentType())).body(photo.bytes());
    }
}
