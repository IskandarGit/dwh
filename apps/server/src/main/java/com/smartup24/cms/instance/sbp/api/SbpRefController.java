package com.smartup24.cms.instance.sbp.api;

import com.smartup24.cms.core.error.FieldErrorItem;
import com.smartup24.cms.core.pagination.KeysetPage;
import com.smartup24.cms.instance.common.annotation.RequiresPermission;
import com.smartup24.cms.instance.common.error.ApiException;
import com.smartup24.cms.instance.common.security.SecurityContext;
import com.smartup24.cms.instance.common.web.Created;
import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.api.SbpRefDtos.RefItem;
import com.smartup24.cms.instance.sbp.api.SbpRefDtos.RefRequest;
import com.smartup24.cms.instance.sbp.api.SbpRefDtos.RefResponse;
import com.smartup24.cms.instance.sbp.refs.SbpRefRoleService;
import com.smartup24.cms.instance.sbp.refs.SbpRefService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;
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

/** Reference book API: the list, one book with its columns, creating, changing, the archive. */
@RestController
@RequestMapping("/api/v1/sbp/refs")
public class SbpRefController {

    private final SbpRefService service;
    private final SbpRefRoleService roles;

    public SbpRefController(SbpRefService service, SbpRefRoleService roles) {
        this.service = service;
        this.roles = roles;
    }

    static long userId() {
        return Objects.requireNonNull(SecurityContext.getCurrentUserId(), "user");
    }

    @Operation(
            summary = "List reference books",
            description = "The reference books in use, or the archived ones with archived=true, a page at a time.")
    @GetMapping
    @RequiresPermission(form = SbpPref.FORM_REFS, action = SbpPref.ACTION_VIEW)
    public ResponseEntity<KeysetPage<RefItem>> list(
            @RequestParam(defaultValue = "false") boolean archived,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String cursor) {
        return ResponseEntity.ok(service.page(archived, limit, cursor).map(RefItem::of));
    }

    @Operation(summary = "Create a reference book", description = "Adds a reference book with its columns.")
    @PostMapping
    @RequiresPermission(form = SbpPref.FORM_REFS, action = SbpPref.ACTION_CREATE)
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<RefResponse> create(@Valid @RequestBody RefRequest request) {
        RefResponse created = RefResponse.of(service.create(request.toDraft(), userId()));
        return Created.at("/api/v1/sbp/refs/{id}", created.id(), created);
    }

    @Operation(summary = "Get a reference book", description = "One reference book with its columns.")
    @GetMapping("/{id}")
    @RequiresPermission(form = SbpPref.FORM_REFS, action = SbpPref.ACTION_VIEW)
    public ResponseEntity<RefResponse> get(@PathVariable long id) {
        return ResponseEntity.ok(RefResponse.of(service.get(id)));
    }

    @Operation(
            summary = "Update a reference book",
            description = "Replaces the name, the lengths and the columns of a reference book; a column left out or "
                    + "marked hidden is hidden, its values stay. With roles in the request the roles are replaced "
                    + "too, all or nothing.")
    @PutMapping("/{id}")
    @RequiresPermission(form = SbpPref.FORM_REFS, action = SbpPref.ACTION_EDIT)
    public ResponseEntity<RefResponse> update(@PathVariable long id, @Valid @RequestBody RefRequest request) {
        if (request.lockVersion() == null) {
            throw ApiException.validation(
                    "error.validation_failed",
                    List.of(FieldErrorItem.keyed("lockVersion", "REQUIRED", "error.field.lock_version_required")));
        }
        if (request.roles() != null) {
            return ResponseEntity.ok(RefResponse.of(roles.saveWithBook(
                    id,
                    request.lockVersion(),
                    request.toDraft(),
                    request.roles().toDraft(),
                    userId())));
        }
        return ResponseEntity.ok(
                RefResponse.of(service.update(id, request.lockVersion(), request.toDraft(), userId())));
    }

    @Operation(
            summary = "Archive a reference book",
            description = "Moves a reference book to the archive; refused while another book points at it.")
    @PostMapping("/{id}/archive")
    @RequiresPermission(form = SbpPref.FORM_REFS, action = SbpPref.ACTION_ARCHIVE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ResponseEntity<Void> archive(@PathVariable long id) {
        service.archive(id, userId());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Restore a reference book", description = "Returns a reference book from the archive.")
    @PostMapping("/{id}/restore")
    @RequiresPermission(form = SbpPref.FORM_REFS, action = SbpPref.ACTION_ARCHIVE)
    public ResponseEntity<RefResponse> restore(@PathVariable long id) {
        return ResponseEntity.ok(RefResponse.of(service.restore(id, userId())));
    }
}
