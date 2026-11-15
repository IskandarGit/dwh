package com.smartup24.cms.instance.sbp.api;

import com.smartup24.cms.core.pagination.KeysetPage;
import com.smartup24.cms.instance.common.annotation.RequiresPermission;
import com.smartup24.cms.instance.common.web.Created;
import com.smartup24.cms.instance.common.web.Revisions;
import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.api.SbpRefDtos.RowRequest;
import com.smartup24.cms.instance.sbp.api.SbpRefDtos.RowResponse;
import com.smartup24.cms.instance.sbp.refs.SbpRefRowService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Reference book row API: a page of rows with search, adding, changing and removing a row. */
@RestController
@RequestMapping("/api/v1/sbp/refs/{refId}/rows")
public class SbpRefRowController {

    private final SbpRefRowService service;

    public SbpRefRowController(SbpRefRowService service) {
        this.service = service;
    }

    @Operation(
            summary = "List rows of a reference book",
            description = "The rows of a reference book, newest first, a page at a time; q searches the code, the "
                    + "name and the values.")
    @GetMapping
    @RequiresPermission(form = SbpPref.FORM_REFS, action = SbpPref.ACTION_VIEW)
    public ResponseEntity<KeysetPage<RowResponse>> list(
            @PathVariable long refId,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) String q) {
        return ResponseEntity.ok(service.page(refId, q, limit, cursor).map(RowResponse::of));
    }

    @Operation(summary = "Add a row", description = "Adds a row to a reference book.")
    @PostMapping
    @RequiresPermission(form = SbpPref.FORM_REFS, action = SbpPref.ACTION_EDIT)
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<RowResponse> create(@PathVariable long refId, @Valid @RequestBody RowRequest request) {
        RowResponse created = RowResponse.of(service.create(refId, request.toDraft(), SbpRefController.userId()));
        return Created.at("/api/v1/sbp/refs/{refId}/rows/{id}", new Object[] {refId, created.id()}, created);
    }

    @Operation(summary = "Update a row", description = "Replaces a row of a reference book.")
    @PutMapping("/{rowId}")
    @RequiresPermission(form = SbpPref.FORM_REFS, action = SbpPref.ACTION_EDIT)
    public ResponseEntity<RowResponse> update(
            @PathVariable long refId,
            @PathVariable long rowId,
            @Valid @RequestBody RowRequest request,
            @RequestHeader(name = Revisions.IF_MATCH, required = false) @Nullable String ifMatch) {
        return ResponseEntity.ok(RowResponse.of(service.update(
                refId, rowId, request.toDraft(), Revisions.required(ifMatch), SbpRefController.userId())));
    }

    @Operation(
            summary = "Delete a row",
            description = "Removes a row of a reference book; refused while rows of other books point at its code.")
    @DeleteMapping("/{rowId}")
    @RequiresPermission(form = SbpPref.FORM_REFS, action = SbpPref.ACTION_EDIT)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ResponseEntity<Void> delete(@PathVariable long refId, @PathVariable long rowId) {
        service.delete(refId, rowId, SbpRefController.userId());
        return ResponseEntity.noContent().build();
    }
}
