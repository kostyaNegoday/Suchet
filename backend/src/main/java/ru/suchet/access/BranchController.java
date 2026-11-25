package ru.suchet.access;

import java.security.Principal;
import java.util.List;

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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/branches")
class BranchController {
    private final AccessService access;
    private final BranchRegistry registry;

    BranchController(AccessService access, BranchRegistry registry) {
        this.access = access;
        this.registry = registry;
    }

    @GetMapping
    List<AccessService.BranchView> branches(Principal actor, @RequestParam(required = false) String query,
                                           @RequestParam(required = false) String region,
                                           @RequestParam(required = false) String type) {
        return access.branches(actor.getName(), query, region, type);
    }

    @GetMapping("/catalog")
    BranchRegistry.Catalog catalog() {
        return registry.catalog();
    }

    @GetMapping("/{code}")
    AccessService.BranchView branch(Principal actor, @PathVariable String code) {
        return access.branch(actor.getName(), code);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    AccessService.BranchView create(Principal actor, @RequestBody BranchRegistry.BranchInput input) {
        return registry.save(actor.getName(), null, input);
    }

    @PutMapping("/{code}")
    AccessService.BranchView update(Principal actor, @PathVariable String code,
                                    @RequestBody BranchRegistry.BranchInput input) {
        return registry.save(actor.getName(), code, input);
    }

    @PostMapping(path = "/{code}/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void replacePhoto(Principal actor, @PathVariable String code, @RequestParam("file") MultipartFile photo) {
        registry.replacePhoto(actor.getName(), code, photo);
    }

    @GetMapping("/{code}/photo")
    ResponseEntity<byte[]> photo(Principal actor, @PathVariable String code) {
        var photo = registry.photo(actor.getName(), code);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(photo.contentType())).body(photo.bytes());
    }
}
