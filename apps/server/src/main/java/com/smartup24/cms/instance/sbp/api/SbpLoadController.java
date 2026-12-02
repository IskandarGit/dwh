package com.smartup24.cms.instance.sbp.api;

import com.smartup24.cms.core.pagination.KeysetPage;
import com.smartup24.cms.instance.common.annotation.RequiresPermission;
import com.smartup24.cms.instance.common.web.Created;
import com.smartup24.cms.instance.common.web.Revisions;
import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.api.SbpLoadDtos.ColumnsRequest;
import com.smartup24.cms.instance.sbp.api.SbpLoadDtos.HeaderRequest;
import com.smartup24.cms.instance.sbp.api.SbpLoadDtos.KeyRequest;
import com.smartup24.cms.instance.sbp.api.SbpLoadDtos.LinksRequest;
import com.smartup24.cms.instance.sbp.api.SbpLoadDtos.LoadItem;
import com.smartup24.cms.instance.sbp.api.SbpLoadDtos.LoadResponse;
import com.smartup24.cms.instance.sbp.api.SbpLoadDtos.MeasureRequest;
import com.smartup24.cms.instance.sbp.api.SbpLoadDtos.PeriodRequest;
import com.smartup24.cms.instance.sbp.api.SbpLoadDtos.SheetRequest;
import com.smartup24.cms.instance.sbp.loads.SbpLoadCardService;
import com.smartup24.cms.instance.sbp.loads.SbpLoadCardService.CardView;
import com.smartup24.cms.instance.sbp.loads.SbpLoadCardService.KeyOptions;
import com.smartup24.cms.instance.sbp.loads.SbpLoadCheckService;
import com.smartup24.cms.instance.sbp.loads.SbpLoadCheckService.CheckView;
import com.smartup24.cms.instance.sbp.loads.SbpLoadCheckService.Download;
import com.smartup24.cms.instance.sbp.loads.SbpLoadColumnsService;
import com.smartup24.cms.instance.sbp.loads.SbpLoadColumnsService.ColumnsView;
import com.smartup24.cms.instance.sbp.loads.SbpLoadLinksService;
import com.smartup24.cms.instance.sbp.loads.SbpLoadLinksService.LinksView;
import com.smartup24.cms.instance.sbp.loads.SbpLoadService;
import com.smartup24.cms.instance.sbp.loads.SbpLoadService.LoadView;
import com.smartup24.cms.instance.sbp.loads.SbpLoadService.Upload;
import io.swagger.v3.oas.annotations.Operation;
import java.nio.charset.StandardCharsets;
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
import org.springframework.web.multipart.MultipartFile;

/**
 * Data load API, the first steps: bringing a file, choosing its sheet, saying where the header is. The server keeps
 * the file as it came and the choices made, so the next step goes on from them.
 */
@RestController
@RequestMapping("/api/v1/sbp/loads")
public class SbpLoadController {

    private final SbpLoadService service;
    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private final SbpLoadColumnsService columns;
    private final SbpLoadCheckService checks;
    private final SbpLoadCardService cards;
    private final SbpLoadLinksService links;

    public SbpLoadController(
            SbpLoadService service,
            SbpLoadColumnsService columns,
            SbpLoadCheckService checks,
            SbpLoadCardService cards,
            SbpLoadLinksService links) {
        this.service = service;
        this.columns = columns;
        this.checks = checks;
        this.cards = cards;
        this.links = links;
    }

    private LoadResponse response(LoadView view) {
        return LoadResponse.of(view, cards.origin(view));
    }

    @Operation(
            summary = "List data loads",
            description = "The loads of data files, the newest first, a page at a time. A loaded one comes with the "
                    + "counts of its rows — read, loaded, not loaded — as they stand against the reference books "
                    + "now, with what the whole file belongs to and with where its period comes from.")
    @GetMapping
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_VIEW)
    public ResponseEntity<KeysetPage<LoadItem>> list(
            @RequestParam(required = false) Integer limit, @RequestParam(required = false) String cursor) {
        return ResponseEntity.ok(cards.page(limit, cursor).map(LoadItem::of));
    }

    @Operation(
            summary = "Bring a data file",
            description = "Takes an xlsx file and starts a load with it. The file is kept as it came. The first "
                    + "sheet is chosen at once when it holds anything, and its header is looked for. The file may be "
                    + "brought for a loaded load: to take its place (that load is removed once the new rows are in) "
                    + "or as its new period (that load stays); either way the new load is of the same form and takes "
                    + "over what the whole file belongs to and the source of the period.")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_EDIT)
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<LoadResponse> create(
            @RequestParam(name = "file", required = false) MultipartFile file,
            @RequestParam(required = false) @Nullable Long replaceOf,
            @RequestParam(required = false) @Nullable Long periodOf) {
        Upload upload = file == null || file.isEmpty()
                ? new Upload(false, null, () -> java.io.InputStream.nullInputStream(), replaceOf, periodOf)
                : new Upload(true, file.getOriginalFilename(), file, replaceOf, periodOf);
        LoadResponse created = response(service.create(upload, SbpRefController.userId()));
        return Created.at("/api/v1/sbp/loads/{id}", created.id(), created);
    }

    @Operation(
            summary = "Get a data load",
            description = "The load with the sheets of its file and, when a sheet is chosen, the top of the sheet, "
                    + "the place of the header and the columns by it.")
    @GetMapping("/{id}")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_VIEW)
    public ResponseEntity<LoadResponse> get(@PathVariable long id) {
        return ResponseEntity.ok(response(service.get(id)));
    }

    @Operation(
            summary = "Choose the sheet of a data load",
            description =
                    "Chooses a sheet of the file and looks for its header. A sheet that holds nothing is " + "refused.")
    @PutMapping("/{id}/sheet")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_EDIT)
    public ResponseEntity<LoadResponse> chooseSheet(
            @PathVariable long id,
            @RequestBody SheetRequest request,
            @RequestHeader(name = Revisions.IF_MATCH, required = false) @Nullable String ifMatch) {
        return ResponseEntity.ok(response(
                service.chooseSheet(id, request.sheet(), Revisions.required(ifMatch), SbpRefController.userId())));
    }

    @Operation(
            summary = "Set the header of a data load",
            description = "Sets where the header of the chosen sheet is: its first cell and its last row. The rows "
                    + "above and the columns to the left do not go into the load.")
    @PutMapping("/{id}/header")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_EDIT)
    public ResponseEntity<LoadResponse> setHeader(
            @PathVariable long id,
            @RequestBody HeaderRequest request,
            @RequestHeader(name = Revisions.IF_MATCH, required = false) @Nullable String ifMatch) {
        return ResponseEntity.ok(response(service.setHeader(
                id, request.firstCell(), request.lastRow(), Revisions.required(ifMatch), SbpRefController.userId())));
    }

    @Operation(
            summary = "Get the columns of a data load",
            description = "What every column of the chosen sheet holds: as a person left it, or as the program "
                    + "guesses by the header, the values and the reference books. With it come the rows of totals "
                    + "and the cuts of the sheet, which are not loaded, and the books a column may point at.")
    @GetMapping("/{id}/columns")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_VIEW)
    public ResponseEntity<ColumnsView> columns(@PathVariable long id) {
        return ResponseEntity.ok(columns.get(id));
    }

    @Operation(
            summary = "Change the columns of a data load",
            description = "Applies what a person changed in the columns and the chosen cut, and keeps the result. "
                    + "A link that turns to another book gets its settings anew by the values of the file.")
    @PutMapping("/{id}/columns")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_EDIT)
    public ResponseEntity<ColumnsView> changeColumns(
            @PathVariable long id,
            @RequestBody ColumnsRequest request,
            @RequestHeader(name = Revisions.IF_MATCH, required = false) @Nullable String ifMatch) {
        return ResponseEntity.ok(
                columns.change(id, request.edit(), Revisions.required(ifMatch), SbpRefController.userId()));
    }

    @Operation(
            summary = "Reset the columns of a data load",
            description = "Forgets what a person changed in the columns: back to the guess of the program.")
    @DeleteMapping("/{id}/columns")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_EDIT)
    public ResponseEntity<ColumnsView> resetColumns(
            @PathVariable long id,
            @RequestHeader(name = Revisions.IF_MATCH, required = false) @Nullable String ifMatch) {
        return ResponseEntity.ok(columns.reset(id, Revisions.required(ifMatch), SbpRefController.userId()));
    }

    @Operation(
            summary = "Check the rows of a data load",
            description = "How many rows are read, how many are loaded and which are not, each with its reason: a "
                    + "code that is not in its reference book, an empty code, a text in place of a number or a date, "
                    + "no date of the period. With it come the values to add to the books, the sums against the "
                    + "total of the file and the ways to tell the period. The answer is worked out anew every time.")
    @GetMapping("/{id}/check")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_VIEW)
    public ResponseEntity<CheckView> check(
            @PathVariable long id,
            @RequestParam(required = false) @Nullable String lang,
            @RequestParam(defaultValue = "false") boolean all) {
        return ResponseEntity.ok(checks.check(id, lang, all));
    }

    @Operation(
            summary = "Set the period source of a data load",
            description = "Sets where the period of the rows comes from: the months of the header, a date column or "
                    + "the day of loading.")
    @PutMapping("/{id}/period")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_EDIT)
    public ResponseEntity<CheckView> setPeriod(
            @PathVariable long id,
            @RequestBody PeriodRequest request,
            @RequestParam(required = false) @Nullable String lang,
            @RequestHeader(name = Revisions.IF_MATCH, required = false) @Nullable String ifMatch) {
        return ResponseEntity.ok(
                checks.setPeriod(id, request.source(), Revisions.required(ifMatch), lang, SbpRefController.userId()));
    }

    @Operation(
            summary = "Load the rows of a data load",
            description = "Keeps the rows of the chosen sheet by the columns that are loaded and lets the file go. "
                    + "After that the load cannot be set up anew; its check stays true to the reference books.")
    @PostMapping("/{id}/load")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_EDIT)
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<CheckView> load(
            @PathVariable long id,
            @RequestParam(required = false) @Nullable String lang,
            @RequestHeader(name = Revisions.IF_MATCH, required = false) @Nullable String ifMatch) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(checks.load(id, Revisions.required(ifMatch), lang, SbpRefController.userId()));
    }

    @Operation(
            summary = "Download the rows of a data load that are not loaded",
            description = "An Excel file: the number of each row that is not loaded, the reason and its cells.")
    @GetMapping(value = "/{id}/rejected", produces = XLSX)
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_VIEW)
    public ResponseEntity<byte[]> rejected(
            @PathVariable long id, @RequestParam(required = false) @Nullable String lang) {
        Download file = checks.rejected(id, lang);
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
            summary = "Get the card of a loaded data load",
            description = "What a loaded load holds: its header, its columns, what the whole file belongs to, and "
                    + "the rows of the reference books that fit it by the name of the file, of the sheet, by the "
                    + "header and the cells above it.")
    @GetMapping("/{id}/card")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_VIEW)
    public ResponseEntity<CardView> card(@PathVariable long id) {
        return ResponseEntity.ok(cards.card(id));
    }

    @Operation(
            summary = "List the rows of a reference book to choose a key of a data load from",
            description = "The first rows of the book, each with its code and full name, and whether the book "
                    + "has more rows than are offered.")
    @GetMapping("/{id}/keys/{bookId}/options")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_VIEW)
    public ResponseEntity<KeyOptions> keyOptions(@PathVariable long id, @PathVariable long bookId) {
        return ResponseEntity.ok(cards.keyOptions(id, bookId));
    }

    @Operation(
            summary = "Set what the whole file of a data load belongs to",
            description = "Says that every row of the load is of one row of a reference book the file has no column "
                    + "for: the row with this code.")
    @PutMapping("/{id}/keys/{bookId}")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_EDIT)
    public ResponseEntity<CardView> setKey(
            @PathVariable long id,
            @PathVariable long bookId,
            @RequestBody KeyRequest request,
            @RequestHeader(name = Revisions.IF_MATCH, required = false) @Nullable String ifMatch) {
        return ResponseEntity.ok(
                cards.setKey(id, bookId, request.code(), Revisions.required(ifMatch), SbpRefController.userId()));
    }

    @Operation(
            summary = "Take away what the whole file of a data load belongs to",
            description = "Takes the key of a reference book away. The program does not set it by itself again.")
    @DeleteMapping("/{id}/keys/{bookId}")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_EDIT)
    public ResponseEntity<CardView> clearKey(
            @PathVariable long id,
            @PathVariable long bookId,
            @RequestHeader(name = Revisions.IF_MATCH, required = false) @Nullable String ifMatch) {
        return ResponseEntity.ok(cards.clearKey(id, bookId, Revisions.required(ifMatch), SbpRefController.userId()));
    }

    @Operation(
            summary = "Set the measure of a column of a loaded data load",
            description = "Says in which measure a column of numbers, or of numbers of documents, counts in "
                    + "reports: one of the measures the loaded files have, or the one its header names. The columns "
                    + "of the load that count in the same measure go with it. The rows of the load are not touched.")
    @PutMapping("/{id}/measure")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_EDIT)
    public ResponseEntity<CardView> setMeasure(
            @PathVariable long id,
            @RequestBody MeasureRequest request,
            @RequestHeader(name = Revisions.IF_MATCH, required = false) @Nullable String ifMatch) {
        return ResponseEntity.ok(cards.setMeasure(
                id, request.letters(), request.measure(), Revisions.required(ifMatch), SbpRefController.userId()));
    }

    @Operation(
            summary = "Get the links of a loaded data load to the reference books",
            description = "The columns of the file that point at a reference book, each with the name of the field "
                    + "of reports it is and with the links that lead further on from its book; the books with "
                    + "their link columns and the names already given; and the fields of reports the file has.")
    @GetMapping("/{id}/links")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_VIEW)
    public ResponseEntity<LinksView> links(@PathVariable long id) {
        return ResponseEntity.ok(links.get(id));
    }

    @Operation(
            summary = "Set the links of a loaded data load to the reference books",
            description = "Keeps the names of the fields the columns of the file are and the links that lead from "
                    + "their books further on, each with the name of the field it ends with. Every loaded file of "
                    + "the same form takes them, and a file with the same header brought later does. The rows of "
                    + "the load are not touched.")
    @PutMapping("/{id}/links")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_EDIT)
    public ResponseEntity<LinksView> setLinks(
            @PathVariable long id,
            @RequestBody LinksRequest request,
            @RequestHeader(name = Revisions.IF_MATCH, required = false) @Nullable String ifMatch) {
        return ResponseEntity.ok(
                links.change(id, request.columns(), Revisions.required(ifMatch), SbpRefController.userId()));
    }

    @Operation(
            summary = "Remove a data load",
            description = "Removes a load with its rows and, while it is a draft, its file.")
    @DeleteMapping("/{id}")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_EDIT)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ResponseEntity<Void> delete(@PathVariable long id) {
        service.delete(id, SbpRefController.userId());
        return ResponseEntity.noContent().build();
    }
}
