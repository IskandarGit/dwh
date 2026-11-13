package com.smartup24.cms.instance.sbp.api;

import com.smartup24.cms.core.pagination.KeysetPage;
import com.smartup24.cms.instance.common.annotation.RequiresPermission;
import com.smartup24.cms.instance.common.web.Created;
import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.api.SbpLoadDtos.ColumnsRequest;
import com.smartup24.cms.instance.sbp.api.SbpLoadDtos.HeaderRequest;
import com.smartup24.cms.instance.sbp.api.SbpLoadDtos.LoadItem;
import com.smartup24.cms.instance.sbp.api.SbpLoadDtos.LoadResponse;
import com.smartup24.cms.instance.sbp.api.SbpLoadDtos.SheetRequest;
import com.smartup24.cms.instance.sbp.loads.SbpLoadColumnsService;
import com.smartup24.cms.instance.sbp.loads.SbpLoadColumnsService.ColumnsView;
import com.smartup24.cms.instance.sbp.loads.SbpLoadService;
import com.smartup24.cms.instance.sbp.loads.SbpLoadService.Upload;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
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

/**
 * Data load API, the first steps: bringing a file, choosing its sheet, saying where the header is. The server keeps
 * the file as it came and the choices made, so the next step goes on from them.
 */
@RestController
@RequestMapping("/api/v1/sbp/loads")
public class SbpLoadController {

    private final SbpLoadService service;
    private final SbpLoadColumnsService columns;

    public SbpLoadController(SbpLoadService service, SbpLoadColumnsService columns) {
        this.service = service;
        this.columns = columns;
    }

    @Operation(summary = "List data loads", description = "The loads of data files, the newest first, a page at a time.")
    @GetMapping
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_VIEW)
    public ResponseEntity<KeysetPage<LoadItem>> list(
            @RequestParam(required = false) Integer limit, @RequestParam(required = false) String cursor) {
        return ResponseEntity.ok(service.page(limit, cursor).map(LoadItem::of));
    }

    @Operation(
            summary = "Bring a data file",
            description = "Takes an xlsx file and starts a load with it. The file is kept as it came. The first "
                    + "sheet is chosen at once when it holds anything, and its header is looked for.")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_EDIT)
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<LoadResponse> create(@RequestParam(name = "file", required = false) MultipartFile file) {
        Upload upload = file == null || file.isEmpty()
                ? new Upload(false, null, () -> java.io.InputStream.nullInputStream())
                : new Upload(true, file.getOriginalFilename(), file);
        LoadResponse created = LoadResponse.of(service.create(upload, SbpRefController.userId()));
        return Created.at("/api/v1/sbp/loads/{id}", created.id(), created);
    }

    @Operation(
            summary = "Get a data load",
            description = "The load with the sheets of its file and, when a sheet is chosen, the top of the sheet, "
                    + "the place of the header and the columns by it.")
    @GetMapping("/{id}")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_VIEW)
    public ResponseEntity<LoadResponse> get(@PathVariable long id) {
        return ResponseEntity.ok(LoadResponse.of(service.get(id)));
    }

    @Operation(
            summary = "Choose the sheet of a data load",
            description = "Chooses a sheet of the file and looks for its header. A sheet that holds nothing is "
                    + "refused.")
    @PutMapping("/{id}/sheet")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_EDIT)
    public ResponseEntity<LoadResponse> chooseSheet(@PathVariable long id, @RequestBody SheetRequest request) {
        return ResponseEntity.ok(
                LoadResponse.of(service.chooseSheet(id, request.sheet(), SbpRefController.userId())));
    }

    @Operation(
            summary = "Set the header of a data load",
            description = "Sets where the header of the chosen sheet is: its first cell and its last row. The rows "
                    + "above and the columns to the left do not go into the load.")
    @PutMapping("/{id}/header")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_EDIT)
    public ResponseEntity<LoadResponse> setHeader(@PathVariable long id, @RequestBody HeaderRequest request) {
        return ResponseEntity.ok(LoadResponse.of(
                service.setHeader(id, request.firstCell(), request.lastRow(), SbpRefController.userId())));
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
    public ResponseEntity<ColumnsView> changeColumns(@PathVariable long id, @RequestBody ColumnsRequest request) {
        return ResponseEntity.ok(columns.change(id, request.edit(), SbpRefController.userId()));
    }

    @Operation(
            summary = "Reset the columns of a data load",
            description = "Forgets what a person changed in the columns: back to the guess of the program.")
    @DeleteMapping("/{id}/columns")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_EDIT)
    public ResponseEntity<ColumnsView> resetColumns(@PathVariable long id) {
        return ResponseEntity.ok(columns.reset(id, SbpRefController.userId()));
    }

    @Operation(summary = "Remove a data load", description = "Removes a load that is not finished, with its file.")
    @DeleteMapping("/{id}")
    @RequiresPermission(form = SbpPref.FORM_LOADS, action = SbpPref.ACTION_EDIT)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ResponseEntity<Void> delete(@PathVariable long id) {
        service.delete(id, SbpRefController.userId());
        return ResponseEntity.noContent().build();
    }
}
