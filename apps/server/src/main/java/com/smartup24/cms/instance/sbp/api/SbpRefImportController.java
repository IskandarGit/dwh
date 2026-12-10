package com.smartup24.cms.instance.sbp.api;

import com.smartup24.cms.instance.common.annotation.RequiresPermission;
import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.api.SbpRefDtos.SheetImportResponse;
import com.smartup24.cms.instance.sbp.api.SbpRefDtos.SheetPreviewResponse;
import com.smartup24.cms.instance.sbp.refs.SbpRefErrors;
import com.smartup24.cms.instance.sbp.refs.SbpRefImportService;
import com.smartup24.cms.instance.sbp.refs.SbpRefImportService.Mapping;
import io.swagger.v3.oas.annotations.Operation;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Filling a reference book from a sheet of an xlsx file: first what the sheet holds, then the load itself. The file
 * is sent with both calls; the server keeps nothing between them.
 */
@RestController
@RequestMapping("/api/v1/sbp/refs/{refId}/import")
public class SbpRefImportController {

    private final SbpRefImportService service;

    public SbpRefImportController(SbpRefImportService service) {
        this.service = service;
    }

    @Operation(
            summary = "Look into a sheet for a reference book",
            description = "The sheets of the file, the header of the chosen sheet (the first one when none is named) "
                    + "and how many rows lie under it. Nothing is loaded.")
    @PostMapping(path = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequiresPermission(form = SbpPref.FORM_REFS, action = SbpPref.ACTION_EDIT)
    public ResponseEntity<SheetPreviewResponse> preview(
            @PathVariable long refId,
            @RequestParam(name = "file", required = false) MultipartFile file,
            @RequestParam(required = false) String sheet) {
        try (InputStream content = open(file)) {
            return ResponseEntity.ok(SheetPreviewResponse.of(service.preview(refId, content, sheet)));
        } catch (IOException e) {
            throw new UncheckedIOException("The uploaded sheet cannot be read", e);
        }
    }

    @Operation(
            summary = "Load a sheet into a reference book",
            description = "Adds every row of the sheet that passes the checks of a row; the others come back with "
                    + "their reasons. codeColumn and nameColumn are indexes of sheet columns; without codeColumn "
                    + "the rows are numbered by the program, without nameColumn a row goes by the composite "
                    + "column of the book; columns is pairs 'own column id:sheet column index' through a comma; "
                    + "newColumns is the indexes of the sheet columns that become new text columns.")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequiresPermission(form = SbpPref.FORM_REFS, action = SbpPref.ACTION_EDIT)
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<SheetImportResponse> run(
            @PathVariable long refId,
            @RequestParam(name = "file", required = false) MultipartFile file,
            @RequestParam(required = false) String sheet,
            @RequestParam(required = false) String codeColumn,
            @RequestParam(required = false) String nameColumn,
            @RequestParam(required = false) String columns,
            @RequestParam(required = false) String newColumns) {
        Mapping mapping =
                new Mapping(indexOrNone(codeColumn), indexOrNone(nameColumn), pairs(columns), indexes(newColumns));
        try (InputStream content = open(file)) {
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(SheetImportResponse.of(
                            service.run(refId, content, sheet, mapping, SbpRefController.userId())));
        } catch (IOException e) {
            throw new UncheckedIOException("The uploaded sheet cannot be read", e);
        }
    }

    private static InputStream open(@Nullable MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw SbpRefErrors.importRefused("import_file_required", Map.of());
        }
        return file.getInputStream();
    }

    /** The index of a sheet column; null — the request names none. */
    private static @Nullable Integer indexOrNone(@Nullable String text) {
        return text == null || text.isBlank() ? null : index(text);
    }

    private static int index(@Nullable String text) {
        try {
            return Integer.parseInt(text == null ? "" : text.trim());
        } catch (NumberFormatException e) {
            RuntimeException error = SbpRefErrors.importRefused("import_mapping_invalid", Map.of());
            error.addSuppressed(e);
            throw error;
        }
    }

    private static List<Integer> indexes(@Nullable String text) {
        List<Integer> out = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return out;
        }
        for (String part : text.split(",")) {
            out.add(index(part));
        }
        return out;
    }

    private static Map<Long, Integer> pairs(@Nullable String text) {
        Map<Long, Integer> out = new LinkedHashMap<>();
        if (text == null || text.isBlank()) {
            return out;
        }
        for (String part : text.split(",")) {
            String[] pair = part.split(":");
            if (pair.length != 2 || out.put((long) index(pair[0]), index(pair[1])) != null) {
                throw SbpRefErrors.importRefused("import_mapping_invalid", Map.of());
            }
        }
        return out;
    }
}
