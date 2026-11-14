package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.core.pagination.KeysetPage;
import com.smartup24.cms.instance.common.annotation.NoIdempotency;
import com.smartup24.cms.instance.common.annotation.RequiresPermission;
import com.smartup24.cms.instance.common.security.SecurityContext;
import com.smartup24.cms.instance.common.web.AnswersRevision;
import com.smartup24.cms.instance.common.web.Created;
import com.smartup24.cms.instance.common.web.Revisions;
import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.reports.SbpReportService.Download;
import com.smartup24.cms.instance.sbp.reports.SbpReportService.ReportItem;
import com.smartup24.cms.instance.sbp.reports.SbpReportService.ReportView;
import com.smartup24.cms.instance.sbp.reports.SbpReportService.Saved;
import com.smartup24.cms.instance.sbp.reports.SbpReportService.Sharing;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Spec;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.ExplainView;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.ScreenView;
import io.swagger.v3.oas.annotations.Operation;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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

/**
 * Reports API: a report is laid out on the screen and counted on the server from the loaded files and the reference
 * books; a person saves a report, opens the saved ones and shares them with roles.
 */
@RestController
@RequestMapping("/api/v1/sbp/reports")
public class SbpReportController {

    /** The rights of reports: "view" and "edit" of this form. */
    public static final String FORM = "sbp.reports";

    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private final SbpReportService service;

    public SbpReportController(SbpReportService service) {
        this.service = service;
    }

    /** A report as it is laid out now. */
    public record ScreenRequest(@Nullable Spec spec) {}

    /** A cell of the table of a report: the keys of its row and column, the place of the value. */
    public record ExplainRequest(@Nullable Spec spec, String rowKey, String colKey, int value) {}

    public record SaveRequest(@Nullable String name, @Nullable Spec spec) {}

    public record SharingRequest(@Nullable List<Long> roleIds) {}

    @Operation(
            summary = "Count a report",
            description = "Takes a report as it is laid out — the fields of its rows, columns, values and filters — "
                    + "and answers with everything the screen shows: the fields a report may take, the chips of "
                    + "the shelves with what their setting needs, the table counted from the loaded files, and "
                    + "how every load reached the cuts of the report.")
    @PostMapping("/screen")
    @NoIdempotency
    @RequiresPermission(form = FORM, action = SbpPref.ACTION_VIEW)
    public ResponseEntity<ScreenView> screen(
            @RequestBody ScreenRequest request, @RequestParam(required = false) @Nullable String lang) {
        return ResponseEntity.ok(service.screen(request.spec(), lang));
    }

    @Operation(
            summary = "Tell what a cell of a report is made of",
            description = "The entries a value of a cell is counted from: the file, the sheet, the row, the column "
                    + "and the number; the first ones when there are many. A ratio lists both its parts.")
    @PostMapping("/explain")
    @NoIdempotency
    @RequiresPermission(form = FORM, action = SbpPref.ACTION_VIEW)
    public ResponseEntity<ExplainView> explain(
            @RequestBody ExplainRequest request, @RequestParam(required = false) @Nullable String lang) {
        return ResponseEntity.ok(
                service.explain(request.spec(), request.rowKey(), request.colKey(), request.value(), lang));
    }

    @Operation(
            summary = "Download the table of a report",
            description = "The table of a report the screen has just counted, as an Excel file named after the "
                    + "report. The report is named by the token its count answered with; a token the server no "
                    + "longer keeps answers 404, and the screen counts the report again.")
    @GetMapping(value = "/excel", produces = XLSX)
    @RequiresPermission(form = FORM, action = SbpPref.ACTION_VIEW)
    public ResponseEntity<byte[]> excel(
            @RequestParam(required = false) @Nullable String token,
            @RequestParam(required = false) @Nullable String name) {
        Download file = service.excel(token, name);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(XLSX))
                .cacheControl(CacheControl.noStore())
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename(file.fileName(), StandardCharsets.UTF_8)
                                .build()
                                .toString())
                .contentLength(file.content().length)
                .body(file.content());
    }

    @Operation(
            summary = "List saved reports",
            description = "The reports the reader may open, the newest first, a page at a time: own ones and the "
                    + "ones shared with a role the reader holds; owner=mine or owner=shared narrows the list.")
    @GetMapping
    @RequiresPermission(form = FORM, action = SbpPref.ACTION_VIEW)
    public ResponseEntity<KeysetPage<ReportItem>> list(
            @RequestParam(required = false) @Nullable String owner,
            @RequestParam(required = false) @Nullable Integer limit,
            @RequestParam(required = false) @Nullable String cursor) {
        return ResponseEntity.ok(service.page(userId(), owner, limit, cursor));
    }

    @Operation(
            summary = "Get a saved report",
            description = "A report the reader owns or that is shared with a role the reader holds, with its layout.")
    @GetMapping("/{id}")
    @RequiresPermission(form = FORM, action = SbpPref.ACTION_VIEW)
    public ResponseEntity<ReportView> get(@PathVariable long id) {
        return ResponseEntity.ok(service.get(id, userId()));
    }

    @Operation(
            summary = "Save a report",
            description = "Keeps a report of the person under a name. A name the person already has a report under "
                    + "writes over that report (200); a new name makes a new report (201).")
    @PostMapping
    @RequiresPermission(form = FORM, action = SbpPref.ACTION_EDIT)
    public ResponseEntity<ReportView> save(@RequestBody SaveRequest request) {
        Saved saved = service.save(request.name(), request.spec(), userId());
        if (saved.created()) {
            return Created.at("/api/v1/sbp/reports/{id}", saved.report().id(), saved.report());
        }
        return ResponseEntity.ok(saved.report());
    }

    @Operation(summary = "Remove a saved report", description = "Removes a report; only its owner may.")
    @DeleteMapping("/{id}")
    @RequiresPermission(form = FORM, action = SbpPref.ACTION_EDIT)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ResponseEntity<Void> delete(@PathVariable long id) {
        service.delete(id, userId());
        return ResponseEntity.noContent().build();
    }

    @Operation(
            summary = "Read the roles a report is shared with",
            description = "Only the owner with the right to change settings reads the roles. ETag is the revision "
                    + "of the report.")
    @GetMapping("/{id}/sharing")
    @RequiresPermission(form = FORM, action = SbpPref.ACTION_VIEW)
    @AnswersRevision
    public ResponseEntity<Sharing> sharing(@PathVariable long id) {
        Sharing sharing = service.sharing(id, userId());
        return ResponseEntity.ok().eTag(Revisions.etag(sharing.revision())).body(sharing);
    }

    @Operation(
            summary = "Share a report with roles",
            description = "The owner with the right to change settings names up to 20 roles in use, with If-Match; "
                    + "they take the place of the roles the report was shared with, and no roles makes the report "
                    + "its owner's alone again. A missing revision answers 428, a stale one 409. Opening a shared "
                    + "report gives no right to data.")
    @PutMapping("/{id}/sharing")
    @NoIdempotency
    @RequiresPermission(form = FORM, action = SbpPref.ACTION_VIEW)
    @AnswersRevision
    public ResponseEntity<Sharing> share(
            @PathVariable long id,
            @RequestHeader(value = Revisions.IF_MATCH, required = false) @Nullable String ifMatch,
            @RequestBody SharingRequest request) {
        Sharing sharing = service.share(id, userId(), Revisions.required(ifMatch), request.roleIds());
        return ResponseEntity.ok().eTag(Revisions.etag(sharing.revision())).body(sharing);
    }

    private static long userId() {
        return Objects.requireNonNull(SecurityContext.getCurrentUserId(), "user");
    }
}
