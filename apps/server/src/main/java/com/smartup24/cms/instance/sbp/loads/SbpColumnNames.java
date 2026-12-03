package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The names a person gave the columns of a load, taken over by the file brought as its new period or in its place.
 * The headers of two months of one form differ by the month ("September 2026 / Sum issued", "October 2026 / Sum
 * issued"), so the memory of columns, kept by the whole header, does not know the new month: without this a column
 * renamed in September would count in October under the name of its header, and the reports would show the sum of
 * one form as two measures.
 */
public final class SbpColumnNames {

    private SbpColumnNames() {}

    /**
     * The columns of a new file with the names the columns of the earlier load were given. A column takes the name of
     * the column with the same letters whose header is the same but for the period, when a person renamed that one
     * and the name names no period itself (a name "September 2026 / Sum" would sign the October column falsely). The
     * measure a person chose for that column comes along. A column a person or the memory already named keeps its
     * name.
     *
     * @param fresh the columns of the new file
     * @param earlier the columns of the load the file is brought for
     */
    public static List<Column> takenOver(List<Column> fresh, List<Column> earlier) {
        Map<String, Column> byLetters = new HashMap<>();
        for (Column column : earlier) {
            byLetters.put(column.letters(), column);
        }
        List<Column> out = new ArrayList<>(fresh.size());
        for (Column column : fresh) {
            Column before = byLetters.get(column.letters());
            out.add(
                    before != null && takes(column, before)
                            ? column.named(
                                    before.name(), before.measure() != null ? before.measure() : column.measure())
                            : column);
        }
        return out;
    }

    private static boolean takes(Column column, Column before) {
        if (!column.name().equals(column.fileName()) || before.name().equals(before.fileName())) {
            return false;
        }
        String shared = SbpMeasures.withoutPeriod(column.fileName());
        String name = SbpText.trim(before.name());
        return !shared.isEmpty()
                && shared.equals(SbpMeasures.withoutPeriod(before.fileName()))
                && !name.isEmpty()
                && name.equals(SbpMeasures.withoutPeriod(name));
    }
}
