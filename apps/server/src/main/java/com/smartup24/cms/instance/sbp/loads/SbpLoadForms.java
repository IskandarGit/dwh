package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpColumns.Above;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Sheet;
import com.smartup24.cms.instance.sbp.loads.SbpFileKeys.Candidate;
import com.smartup24.cms.instance.sbp.loads.SbpLoadExtrasRepository.Key;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository.Load;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * What ties the loads of one form together. A file with the same header gets the columns a person left the last
 * time (the memory of columns). A file brought for a new period, or to take the place of an older load, is of the
 * form of that load and takes over what the whole file belongs to; the load it takes the place of is removed once
 * the new rows are in. Right after loading the program sets what the whole file belongs to, where exactly one row
 * of a book fits. The caller sets the transaction.
 */
@Component
public class SbpLoadForms {

    private final SbpLoadRepository loads;
    private final SbpLoadExtrasRepository extras;

    public SbpLoadForms(SbpLoadRepository loads, SbpLoadExtrasRepository extras) {
        this.loads = loads;
        this.extras = extras;
    }

    /** What was left in the columns of a file with the same header; null — nothing is remembered. */
    public @Nullable List<Column> memo(Sheet sheet) {
        return extras.memo(sha256(SbpColumns.signature(sheet))).orElse(null);
    }

    /**
     * Keeps the columns for their header: a file with the same header gets them. The memory outlives the load: it
     * keeps what a person set in the columns and none of the values of the file.
     */
    public void remember(List<Column> columns, String actor) {
        List<Column> settings = columns.stream().map(Column::withoutExamples).toList();
        extras.saveMemo(sha256(SbpColumns.signature(columns)), settings, actor);
    }

    /** The loaded load a draft was brought for; null — for none, or it is gone. */
    public @Nullable Load origin(Load draft) {
        Long originId = draft.originId();
        if (originId == null) {
            return null;
        }
        return loads.find(originId).filter(origin -> !origin.draft()).orElse(null);
    }

    /**
     * The rows of a load are in: the columns are remembered for its header, the load takes over the keys of the load
     * it was brought for, that one is removed when the file takes its place, and the keys the program finds itself
     * are set.
     *
     * @param columns all the columns of the load as they are loaded
     * @param above the text cells above the header
     * @param origin the loaded load the file was brought for; null — for none
     */
    public void loaded(
            Load load, List<Column> columns, List<Above> above, @Nullable Load origin, SbpBooks books, String actor) {
        remember(columns, actor);
        if (origin != null) {
            extras.copyKeys(origin.id(), load.id());
            if (SbpLoadRepository.ORIGIN_REPLACE.equals(load.originKind())) {
                // Other files brought for the load that goes away are now brought for the one in its place:
                // loaded later, they replace it instead of standing next to it with the same data.
                loads.moveOrigin(origin.id(), load.id());
                loads.delete(origin.id());
            }
        }
        guessKeys(load, columns, above, books);
    }

    /** The rows of the books that fit a load by its file name, its sheet, its header and the cells above it. */
    public static List<Candidate> candidates(Load load, List<Column> columns, List<Above> above, SbpBooks books) {
        String sheet = load.sheet() == null ? "" : load.sheet();
        return SbpFileKeys.candidates(
                SbpFileKeys.places(load.fileName(), sheet, SbpCheck.loaded(columns), above), books);
    }

    private void guessKeys(Load load, List<Column> columns, List<Above> above, SbpBooks books) {
        Set<Long> known = new HashSet<>();
        for (Key key : extras.keys(load.id())) {
            known.add(key.bookId());
        }
        List<Candidate> all = candidates(load, columns, above, books);
        for (Candidate key : SbpFileKeys.guess(SbpCheck.loaded(columns), all, known, books)) {
            extras.putKey(load.id(), key.bookId(), key.code(), key.where());
        }
    }

    static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("SHA-256 is not available", missing);
        }
    }
}
