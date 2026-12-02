package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.core.pagination.KeysetPage;
import com.smartup24.cms.instance.common.actor.AuditActorContext;
import com.smartup24.cms.instance.mf.api.StoredFile;
import com.smartup24.cms.instance.mf.service.MfFileService;
import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository.Load;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository.NewLoad;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader.Scan;
import com.smartup24.cms.instance.sbp.loads.SbpLoadViews.SheetView;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import com.smartup24.cms.platform.api.actor.AuditActor;
import com.smartup24.cms.spi.storage.FileDownloadStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.InputStreamSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The first steps of loading a data file: a person brings an xlsx file, picks a sheet and says where its header is.
 * The file goes to the platform storage as it came and is never changed; the load keeps the sheet and the place of
 * the header, so the next step goes on from here. The file is read outside a transaction: reading a large sheet
 * does not hold a connection to the database.
 */
@Service
public class SbpLoadService {

    private static final Logger log = LoggerFactory.getLogger(SbpLoadService.class);

    private static final String XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String XLSX_TAIL = ".xlsx";
    private static final Pattern CELL = Pattern.compile("([A-Z]{1,3})\\s*(\\d{1,7})");
    private static final Map<Character, Character> LOOK_ALIKE = lookAlike();

    private final SbpLoadRepository loads;
    private final SbpLoadSheetReader reader;
    private final MfFileService files;
    private final AuditActorContext actors;
    private final TransactionTemplate tx;
    private final TransactionTemplate apart;

    public SbpLoadService(
            SbpLoadRepository loads,
            SbpLoadSheetReader reader,
            MfFileService files,
            AuditActorContext actors,
            TransactionTemplate tx) {
        this.loads = loads;
        this.reader = reader;
        this.files = files;
        this.actors = actors;
        this.tx = tx;
        this.apart = new TransactionTemplate(Objects.requireNonNull(tx.getTransactionManager()));
        this.apart.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
    }

    /**
     * A file as it came from the form.
     *
     * @param replaceOf the loaded load the file takes the place of; null — of none
     * @param periodOf the loaded load the file is a new period of; null — of none
     */
    public record Upload(
            boolean present,
            @Nullable String fileName,
            InputStreamSource content,
            @Nullable Long replaceOf,
            @Nullable Long periodOf) {}

    /**
     * A load as its screen shows it.
     *
     * @param sheetView the chosen sheet; null — no sheet is chosen yet
     */
    public record LoadView(Load load, @Nullable SheetView sheetView) {}

    public KeysetPage<Load> page(@Nullable Integer limit, @Nullable String cursor) {
        int size = limit == null ? SbpPref.ROWS_DEFAULT_LIMIT : limit;
        if (size < 1 || size > SbpPref.ROWS_MAX_LIMIT) {
            throw SbpLoadErrors.limitRange(SbpPref.ROWS_MAX_LIMIT);
        }
        List<Load> found = loads.page(before(cursor), size + 1);
        boolean hasMore = found.size() > size;
        List<Load> items = hasMore ? found.subList(0, size) : found;
        String next = hasMore ? Long.toString(items.getLast().id()) : null;
        return KeysetPage.of(items, next, hasMore, loads.count());
    }

    public LoadView get(long id) {
        Load load = require(id);
        if (load.sheet() == null || !load.draft()) {
            return new LoadView(load, null);
        }
        try (Spooled file = stored(load)) {
            return view(load, file.path());
        }
    }

    /**
     * Takes the file: it must be a readable xlsx workbook. The first sheet is chosen at once when it holds
     * anything, and the header is looked for on it.
     */
    /** The name of a file without the folders a sender may put before it. */
    static String baseName(@Nullable String sent) {
        if (sent == null) {
            return "";
        }
        int slash = Math.max(sent.lastIndexOf('/'), sent.lastIndexOf((char) 0x5c));
        return sent.substring(slash + 1).strip();
    }

    public LoadView create(Upload upload, long userId) {
        String name = baseName(upload.fileName());
        if (!upload.present() || name.isEmpty()) {
            throw SbpLoadErrors.fileRequired();
        }
        if (!name.toLowerCase(Locale.ROOT).endsWith(XLSX_TAIL)) {
            throw SbpLoadErrors.notXlsx();
        }
        if (name.length() > SbpPref.FILE_NAME_MAX) {
            throw SbpLoadErrors.fileNameTooLong(SbpPref.FILE_NAME_MAX);
        }
        // A file is brought either to take the place of a load or as its new period, never both.
        if (upload.replaceOf() != null && upload.periodOf() != null) {
            throw SbpLoadErrors.originMissing();
        }
        Long originId = upload.replaceOf() != null ? upload.replaceOf() : upload.periodOf();
        String originKind = originId == null
                ? null
                : upload.replaceOf() != null ? SbpLoadRepository.ORIGIN_REPLACE : SbpLoadRepository.ORIGIN_PERIOD;
        // A file is brought only for a load whose rows are in: there is nothing to take over from a draft.
        if (originId != null
                && loads.find(originId).filter(origin -> !origin.draft()).isEmpty()) {
            throw SbpLoadErrors.originMissing();
        }
        try (Spooled file = spool(upload.content())) {
            List<String> sheets = sheets(file.path());
            String first = sheets.getFirst();
            // The first sheet is read before anything is kept: a file whose sheet cannot be read leaves no draft.
            Scan scan = scan(file.path(), first, null);
            StoredFile stored = store(name, file.path(), userId);
            long id = inTransaction(
                    userId,
                    actor -> loads.insert(
                            new NewLoad(
                                    stored.id(),
                                    name,
                                    stored.sha256(),
                                    stored.sizeBytes(),
                                    sheets,
                                    originId,
                                    originKind),
                            actor.name()));
            if (scan.lastRow() > 0) {
                Header guess = SbpHeaderGuess.guess(SbpLoadViews.head(scan), scan.merges());
                inTransaction(userId, actor -> loads.place(id, first, guess, null, actor.name()));
            }
            return view(require(id), file.path());
        }
    }

    /**
     * Chooses the sheet and looks for its header; a sheet that holds nothing is refused. The change is made from the
     * revision the load was read at.
     */
    public LoadView chooseSheet(long id, @Nullable String sheetName, long revision, long userId) {
        Load load = requireDraft(id);
        String sheet = sheetName == null ? "" : sheetName;
        if (!load.sheets().contains(sheet)) {
            throw SbpLoadErrors.sheetMissing(sheet);
        }
        try (Spooled file = stored(load)) {
            Scan scan = scan(file.path(), sheet, null);
            if (scan.lastRow() == 0) {
                throw SbpLoadErrors.sheetEmpty(sheet);
            }
            Header guess = SbpHeaderGuess.guess(SbpLoadViews.head(scan), scan.merges());
            SbpLoadErrors.saved(inTransaction(userId, actor -> loads.place(id, sheet, guess, revision, actor.name())));
            return view(require(id), file.path());
        }
    }

    /**
     * Sets the place of the header as a person says it: the first cell ("B3") and the last row. The header must
     * lie on the sheet, within the rows where a header is looked for, and hold a name for at least one column. The
     * change is made from the revision the load was read at.
     */
    public LoadView setHeader(
            long id, @Nullable String firstCell, @Nullable Integer lastRow, long revision, long userId) {
        Load load = requireDraft(id);
        String sheet = load.sheet();
        if (sheet == null) {
            throw SbpLoadErrors.sheetRequired();
        }
        String typed = firstCell == null ? "" : firstCell.strip();
        Header header = header(typed, lastRow);
        try (Spooled file = stored(load)) {
            Scan scan = scan(file.path(), sheet, null);
            if (header.top() >= scan.lastRow() || header.left() >= scan.width()) {
                throw SbpLoadErrors.headerOutside(
                        SbpSheet.columnLetters(Math.max(0, scan.width() - 1)) + scan.lastRow());
            }
            List<String> names = SbpHeaderGuess.names(SbpLoadViews.head(scan), scan.merges(), header);
            if (names.stream().allMatch(String::isEmpty)) {
                throw SbpLoadErrors.headerNoNames(
                        SbpSheet.columnLetters(header.left()) + (header.top() + 1), header.bottom() + 1);
            }
            // The same header said again changes nothing: what was said of the columns stays.
            if (!header.equals(load.header())) {
                SbpLoadErrors.saved(
                        inTransaction(userId, actor -> loads.place(id, sheet, header, revision, actor.name())));
            } else {
                SbpLoadErrors.saved(load.revision() == revision ? 1 : 0);
            }
            return view(require(id), file.path());
        }
    }

    /** Removes a load with its rows; a draft — together with its file in the storage. */
    public void delete(long id, long userId) {
        Load load = require(id);
        inTransaction(userId, actor -> {
            if (!load.draft()) {
                // Held till the end: no file is brought for the load while it is being removed.
                loads.lock(id);
                int replacing = loads.replacing(id);
                if (replacing > 1) {
                    throw SbpLoadErrors.manyReplacing(replacing);
                }
            }
            return loads.delete(id);
        });
        dropFile(load, userId);
    }

    /** Lets the file of a load go from the storage. */
    void dropFile(Load load, long userId) {
        java.util.UUID fileId = load.fileId();
        if (fileId == null) {
            return;
        }
        long id = load.id();
        // The storage keeps one file per content: another load that is not loaded yet may read the same file.
        if (loads.fileInUse(fileId)) {
            return;
        }
        try {
            // On its own savepoint: a file that a record of another module holds is refused by the database, and
            // that refusal must not spoil the transaction the request may be running in.
            apart.executeWithoutResult(status -> files.deleteFile(fileId, userId, true));
        } catch (RuntimeException leftBehind) {
            // The load is gone either way; a file the storage did not let this person remove costs disk, and the
            // log says which one.
            log.warn("sbp_load_file_not_deleted load={} file={}", id, load.fileId(), leftBehind);
        }
    }

    Load require(long id) {
        return loads.find(id).orElseThrow(SbpLoadErrors::notFound);
    }

    /** A load whose rows are not loaded yet: only such a one can be set up. */
    Load requireDraft(long id) {
        Load load = require(id);
        if (!load.draft()) {
            throw SbpLoadErrors.alreadyLoaded();
        }
        return load;
    }

    /** Gives the file of a load to a reader as a file on disk, for as long as the reader works. */
    <T> T withFile(Load load, java.util.function.Function<Path, T> read) {
        try (Spooled file = stored(load)) {
            return read.apply(file.path());
        }
    }

    private LoadView view(Load load, Path file) {
        String sheet = load.sheet();
        if (sheet == null) {
            return new LoadView(load, null);
        }
        return new LoadView(load, SbpLoadViews.sheetView(scan(file, sheet, load.header()), load.header()));
    }

    private List<String> sheets(Path file) {
        List<String> sheets;
        try {
            sheets = reader.sheets(file);
        } catch (SbpLoadSheetReader.Unreadable unreadable) {
            throw withCause(SbpLoadErrors.unreadable(), unreadable);
        }
        if (sheets.isEmpty()) {
            throw SbpLoadErrors.noSheets();
        }
        return sheets;
    }

    private Scan scan(Path file, String sheet, @Nullable Header header) {
        try {
            return reader.scan(file, sheet, header);
        } catch (SbpLoadSheetReader.Unreadable unreadable) {
            throw withCause(SbpLoadErrors.unreadable(), unreadable);
        } catch (SbpLoadSheetReader.SheetMissing missing) {
            throw withCause(SbpLoadErrors.sheetMissing(sheet), missing);
        }
    }

    private static RuntimeException withCause(RuntimeException error, Throwable cause) {
        error.addSuppressed(cause);
        return error;
    }

    /** "B3" and a last row as the place of a header; the letters may be typed in another keyboard layout. */
    private static Header header(String firstCell, @Nullable Integer lastRow) {
        StringBuilder latin = new StringBuilder();
        for (char letter : firstCell.toUpperCase(Locale.ROOT).toCharArray()) {
            latin.append(LOOK_ALIKE.getOrDefault(letter, letter));
        }
        Matcher cell = CELL.matcher(latin.toString().strip());
        if (!cell.matches() || Integer.parseInt(cell.group(2)) < 1) {
            throw SbpLoadErrors.headerCellInvalid(firstCell);
        }
        int top = Integer.parseInt(cell.group(2));
        if (lastRow == null || lastRow < top) {
            throw SbpLoadErrors.headerLastRowInvalid(top);
        }
        if (lastRow - top + 1 > SbpPref.HEADER_MAX_ROWS) {
            throw SbpLoadErrors.headerTooTall(SbpPref.HEADER_MAX_ROWS);
        }
        if (lastRow > SbpPref.HEADER_WINDOW_ROWS) {
            throw SbpLoadErrors.headerTooLow(SbpPref.HEADER_WINDOW_ROWS);
        }
        return new Header(top - 1, lastRow - 1, SbpSheet.columnIndex(cell.group(1)));
    }

    private static @Nullable Long before(@Nullable String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(cursor.strip());
        } catch (NumberFormatException notNumber) {
            throw withCause(SbpLoadErrors.cursorInvalid(), notNumber);
        }
    }

    private interface Write<T> {
        T run(AuditActor actor);
    }

    private <T> T inTransaction(long userId, Write<T> write) {
        return Objects.requireNonNull(tx.execute(status -> {
            AuditActor actor = actors.user(userId);
            actors.apply(actor);
            return write.run(actor);
        }));
    }

    private StoredFile store(String name, Path file, long userId) {
        try (InputStream content = Files.newInputStream(file)) {
            return files.store(name, XLSX_MIME, content, Files.size(file), userId);
        } catch (IOException failure) {
            throw new UncheckedIOException("The uploaded file cannot be passed to the storage", failure);
        }
    }

    private Spooled stored(Load load) {
        java.util.UUID fileId = load.fileId();
        if (fileId == null) {
            throw SbpLoadErrors.alreadyLoaded();
        }
        try (FileDownloadStream file = files.downloadFile(fileId)) {
            return Spooled.of(file.inputStream());
        } catch (IOException failure) {
            throw new UncheckedIOException(
                    "The file of load " + load.id() + " cannot be read from the storage", failure);
        }
    }

    private static Spooled spool(InputStreamSource source) {
        try (InputStream content = source.getInputStream()) {
            return Spooled.of(content);
        } catch (IOException failure) {
            throw new UncheckedIOException("The body of the uploaded file cannot be read", failure);
        }
    }

    /** A copy of the file on disk for the reader, removed on close: the reader needs random access to the zip. */
    private record Spooled(Path path) implements AutoCloseable {

        static Spooled of(InputStream content) throws IOException {
            Path path = Files.createTempFile("sbp-load-", XLSX_TAIL);
            try {
                Files.copy(content, path, StandardCopyOption.REPLACE_EXISTING);
                return new Spooled(path);
            } catch (IOException | RuntimeException failure) {
                Files.deleteIfExists(path);
                throw failure;
            }
        }

        @Override
        public void close() {
            try {
                Files.deleteIfExists(path);
            } catch (IOException leftBehind) {
                // A leftover temporary file costs disk, not correctness.
                log.warn("sbp_load_spool_not_deleted path={}", path, leftBehind);
            }
        }
    }

    private static Map<Character, Character> lookAlike() {
        Map<Character, Character> pairs = new HashMap<>();
        for (String line : SbpSheet.resourceLines("/sbp/cell-letters.txt")) {
            String[] pair = line.split("=");
            if (pair.length != 2 || pair[0].length() != 1 || pair[1].length() != 1) {
                throw new IllegalStateException("A line of cell-letters.txt is not <letter>=<letter>: " + line);
            }
            pairs.put(pair[0].charAt(0), pair[1].charAt(0));
        }
        return Map.copyOf(pairs);
    }
}
