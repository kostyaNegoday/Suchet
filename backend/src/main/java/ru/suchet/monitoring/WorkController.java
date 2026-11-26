package ru.suchet.monitoring;

import java.security.Principal;
import java.util.List;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import ru.suchet.access.AccessService;

@RestController
@RequestMapping("/api/v1/branches/{branch}/energy-works")
class WorkController {
    private final WorkService works;
    private final AccessService access;

    WorkController(WorkService works, AccessService access) {
        this.works = works;
        this.access = access;
    }

    @GetMapping
    List<WorkService.Summary> list(Principal actor, @PathVariable String branch) {
        return works.list(actor.getName(), branch);
    }

    @GetMapping("/executors")
    List<AccessService.Worker> executors(Principal actor, @PathVariable String branch) {
        return access.workExecutors(actor.getName(), branch);
    }

    @GetMapping("/{id}")
    WorkService.Detail detail(Principal actor, @PathVariable String branch, @PathVariable long id) {
        return works.detail(actor.getName(), branch, id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    WorkService.Summary create(Principal actor, @PathVariable String branch, @RequestBody WorkService.Assignment input) {
        return works.create(actor.getName(), branch, input);
    }

    @PostMapping(path = "/{id}/complete", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    WorkService.Summary complete(Principal actor, @PathVariable String branch, @PathVariable long id,
                                 @RequestPart("completion") WorkService.Completion input,
                                 @RequestPart("file") MultipartFile file) {
        return works.complete(actor.getName(), branch, id, input, file);
    }

    @GetMapping("/{id}/photo")
    ResponseEntity<byte[]> photo(Principal actor, @PathVariable String branch, @PathVariable long id) {
        var image = works.photo(actor.getName(), branch, id);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(image.contentType())).body(image.bytes());
    }
}
