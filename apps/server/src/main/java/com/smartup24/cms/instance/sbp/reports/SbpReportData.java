package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.loads.SbpBooks;
import com.smartup24.cms.instance.sbp.loads.SbpCheck;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Above;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Column;
import com.smartup24.cms.instance.sbp.loads.SbpFileKeys;
import com.smartup24.cms.instance.sbp.loads.SbpFileKeys.Candidate;
import com.smartup24.cms.instance.sbp.loads.SbpLoadExtrasRepository.Key;
import com.smartup24.cms.instance.sbp.loads.SbpLoadForms;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository.Load;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Row;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What reports are counted from: the loaded loads with their rows and with what the whole file of each belongs to,
 * the reference books as they are now, and the ribbon of values built of both.
 */
final class SbpReportData {

    /**
     * A loaded load as reports read it.
     *
     * @param columns the columns that are loaded, in the order of the cells of a row
     * @param constKeys what the whole file belongs to: the key of a cut — the code of the row of its book
     * @param auto where the program found such a key (see {@code SbpFileKeys}); none — a person set it
     * @param declined the cuts whose key a person took away: the program sets none again
     * @param candidates the rows of the books that fit the load by the name of its file, its sheet, its header and
     *     the cells above it, by the book
     */
    record Source(
            Load load,
            List<Column> columns,
            Map<String, String> constKeys,
            Map<String, List<String>> auto,
            Set<String> declined,
            Map<Long, List<Candidate>> candidates) {

        /**
         * A load with the keys kept for it and with the keys the program finds by itself: for a book that has no key
         * and no way to it by the columns of the load — the row that fits, when exactly one does.
         */
        static Source of(Load load, List<Key> keys, SbpBooks books) {
            List<Column> all = load.columns() == null ? List.of() : load.columns();
            List<Column> loaded = SbpCheck.loaded(all);
            List<Above> above = load.above() == null ? List.of() : load.above();
            Map<String, String> constKeys = new HashMap<>();
            Map<String, List<String>> auto = new HashMap<>();
            Set<String> declined = new HashSet<>();
            Set<Long> known = new HashSet<>();
            for (Key key : keys) {
                String dk = SbpDims.key(key.bookId(), 0);
                known.add(key.bookId());
                String code = key.code();
                if (code == null) {
                    declined.add(dk);
                    continue;
                }
                constKeys.put(dk, code);
                List<String> where = key.auto();
                if (where != null) {
                    auto.put(dk, where);
                }
            }
            List<Candidate> fit = SbpLoadForms.candidates(load, all, above, books);
            Map<Long, List<Candidate>> candidates = new HashMap<>();
            for (Candidate candidate : fit) {
                candidates
                        .computeIfAbsent(candidate.bookId(), id -> new java.util.ArrayList<>())
                        .add(candidate);
            }
            for (Candidate guessed : SbpFileKeys.guess(loaded, fit, known, books)) {
                String dk = SbpDims.key(guessed.bookId(), 0);
                constKeys.put(dk, guessed.code());
                auto.put(dk, guessed.where());
            }
            return new Source(load, loaded, constKeys, auto, declined, candidates);
        }

        long id() {
            return load.id();
        }

        String sheet() {
            String sheet = load.sheet();
            return sheet == null ? "" : sheet;
        }

        int cut() {
            Integer cut = load.cut();
            return cut == null ? 0 : cut;
        }
    }

    /**
     * Everything a report is counted from, as it stood at one moment.
     *
     * @param stamp tells that moment apart from any other state of the loads and the books
     * @param dataStamp tells apart the states the numbers differ in: the loads, the columns and the rows of the books
     * @param sources the loaded loads, the newest first; their rows are not kept once the ribbon is built
     */
    record Snapshot(
            String stamp, String dataStamp, SbpBooks books, List<Source> sources, SbpLenta lenta, SbpDims dims) {

        static Snapshot of(
                String stamp,
                String dataStamp,
                SbpBooks books,
                List<Source> sources,
                Map<Long, List<Row>> rowsOf,
                ZoneId zone) {
            SbpLenta lenta = SbpLenta.build(sources, rowsOf, books, zone);
            return new Snapshot(stamp, dataStamp, books, sources, lenta, new SbpDims(books, sources));
        }

        /**
         * The same loads and the same ribbon with the books as they are named now: a book or a role was renamed,
         * a role came or went, the roles of a book were switched. The ribbon holds the rows of the books by their
         * codes, never a name, so it stays; the cuts are worked out anew, for they offer the roles.
         */
        Snapshot renamed(String stamp, SbpBooks books) {
            return new Snapshot(stamp, dataStamp, books, sources, lenta, new SbpDims(books, sources));
        }
    }

    private SbpReportData() {}
}
