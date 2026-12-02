package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.common.annotation.RequiresPermission;
import com.smartup24.cms.instance.common.security.SecurityContext;
import com.smartup24.cms.instance.common.web.AnswersRevision;
import com.smartup24.cms.instance.common.web.Revisions;
import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.reports.SbpReportFormat.Format;
import com.smartup24.cms.instance.sbp.reports.SbpReportFormatService.FormatsView;
import io.swagger.v3.oas.annotations.Operation;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The formats of reports API: one format is in force for all the reports of the organization. Everyone who opens
 * reports reads the formats; a person with the right "format" of the form of reports chooses the one in force and
 * saves formats under names.
 */
@RestController
@RequestMapping("/api/v1/sbp/reports/formats")
public class SbpReportFormatController {

    private final SbpReportFormatService service;

    public SbpReportFormatController(SbpReportFormatService service) {
        this.service = service;
    }

    /** A format to save under a name. */
    public record SaveRequest(
            @Nullable String name, @Nullable Format format) {}

    /** The format to put in force: the id of a format of the program or of a saved one. */
    public record ChooseRequest(@Nullable String id) {}

    @Operation(
            summary = "Read the formats of reports",
            description = "The formats that come with the program, the formats the organization saved (50 at most), "
                    + "the id of the format in force and whether the reader may change it. A format names the "
                    + "parts of a report — the title, the head, the total, the subtotals, a kind of values — "
                    + "never its cells, so it fits every report. ETag is the revision of the choice.")
    @GetMapping
    @RequiresPermission(form = SbpReportController.FORM, action = SbpPref.ACTION_VIEW)
    @AnswersRevision
    public ResponseEntity<FormatsView> formats() {
        FormatsView view = service.view();
        return ResponseEntity.ok().eTag(Revisions.etag(view.revision())).body(view);
    }

    @Operation(
            summary = "Save a format of reports",
            description = "Keeps a format of the organization under a name and puts it in force for all its "
                    + "reports: a new name makes a new format, a name already taken writes over that format. "
                    + "What the document does not say is taken from the standard format; what is out of place "
                    + "is left out.")
    @PostMapping
    @RequiresPermission(form = SbpReportController.FORM, action = SbpReportFormatService.ACTION_FORMAT)
    @ResponseStatus(HttpStatus.CREATED)
    @AnswersRevision
    public ResponseEntity<FormatsView> save(@RequestBody SaveRequest request) {
        FormatsView view = service.save(request.name(), request.format(), userId());
        return ResponseEntity.status(HttpStatus.CREATED)
                .eTag(Revisions.etag(view.revision()))
                .body(view);
    }

    @Operation(
            summary = "Choose the format in force",
            description = "Puts a format of the program or a saved one in force for all the reports of the "
                    + "organization, with If-Match: the revision of the choice the person saw. A missing "
                    + "revision answers 428, a stale one 409.")
    @PutMapping("/active")
    @RequiresPermission(form = SbpReportController.FORM, action = SbpReportFormatService.ACTION_FORMAT)
    @AnswersRevision
    public ResponseEntity<FormatsView> choose(
            @RequestHeader(value = Revisions.IF_MATCH, required = false) @Nullable String ifMatch,
            @RequestBody ChooseRequest request) {
        FormatsView view = service.choose(request.id(), Revisions.required(ifMatch), userId());
        return ResponseEntity.ok().eTag(Revisions.etag(view.revision())).body(view);
    }

    private static long userId() {
        return Objects.requireNonNull(SecurityContext.getCurrentUserId(), "user");
    }
}
