package com.smartup24.cms.instance.sbp.api;

import com.smartup24.cms.instance.common.annotation.RequiresPermission;
import com.smartup24.cms.instance.common.web.Revisions;
import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.api.SbpRefDtos.RefResponse;
import com.smartup24.cms.instance.sbp.api.SbpRefDtos.RoleRequest;
import com.smartup24.cms.instance.sbp.api.SbpRefDtos.RolesOnRequest;
import com.smartup24.cms.instance.sbp.refs.SbpRefRoleService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Reference book role API: adding, renaming and removing a role, switching the roles of a book on and off. Every
 * call answers with the book as it is after the change.
 */
@RestController
@RequestMapping("/api/v1/sbp/refs/{refId}/roles")
public class SbpRefRoleController {

    private final SbpRefRoleService service;

    public SbpRefRoleController(SbpRefRoleService service) {
        this.service = service;
    }

    @Operation(
            summary = "Add a role to a reference book",
            description = "Adds a role with a name unique in the book and switches the roles of the book on.")
    @PostMapping
    @RequiresPermission(form = SbpPref.FORM_REFS, action = SbpPref.ACTION_EDIT)
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<RefResponse> add(@PathVariable long refId, @Valid @RequestBody RoleRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(RefResponse.of(service.add(refId, request.name(), SbpRefController.userId())));
    }

    @Operation(
            summary = "Switch the roles of a reference book",
            description = "Switches the roles of a book on or off; the roles themselves stay.")
    @PutMapping
    @RequiresPermission(form = SbpPref.FORM_REFS, action = SbpPref.ACTION_EDIT)
    public ResponseEntity<RefResponse> setRolesOn(
            @PathVariable long refId,
            @Valid @RequestBody RolesOnRequest request,
            @RequestHeader(name = Revisions.IF_MATCH, required = false) @Nullable String ifMatch) {
        boolean on = Boolean.TRUE.equals(request.enabled());
        return ResponseEntity.ok(
                RefResponse.of(service.setRolesOn(refId, on, Revisions.required(ifMatch), SbpRefController.userId())));
    }

    @Operation(
            summary = "Rename a role of a reference book",
            description = "Renames a role; role 0 is the main one, its name may be empty.")
    @PutMapping("/{roleId}")
    @RequiresPermission(form = SbpPref.FORM_REFS, action = SbpPref.ACTION_EDIT)
    public ResponseEntity<RefResponse> rename(
            @PathVariable long refId,
            @PathVariable long roleId,
            @Valid @RequestBody RoleRequest request,
            @RequestHeader(name = Revisions.IF_MATCH, required = false) @Nullable String ifMatch) {
        return ResponseEntity.ok(RefResponse.of(
                service.rename(refId, roleId, request.name(), Revisions.required(ifMatch), SbpRefController.userId())));
    }

    @Operation(
            summary = "Remove a role of a reference book",
            description = "Removes an added role; the main role is never removed.")
    @DeleteMapping("/{roleId}")
    @RequiresPermission(form = SbpPref.FORM_REFS, action = SbpPref.ACTION_EDIT)
    public ResponseEntity<RefResponse> delete(@PathVariable long refId, @PathVariable long roleId) {
        return ResponseEntity.ok(RefResponse.of(service.delete(refId, roleId, SbpRefController.userId())));
    }
}
