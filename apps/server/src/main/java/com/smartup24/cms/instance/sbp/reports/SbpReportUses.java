package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.reports.SbpDimParts.Path;
import com.smartup24.cms.instance.sbp.reports.SbpLentaParts.Info;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Source;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Use;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Field;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Filter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;

/** How every load takes part in a report: by which of its columns it reaches each field, what is left out, and what the reader is warned about. */
final class SbpReportUses {

    private final SbpReportBuilder owner;

    SbpReportUses(SbpReportBuilder owner) {
        this.owner = owner;
    }

    List<Use> uses(SbpLenta lenta) {
        Set<String> levelIds = owner.levelIds();
        List<Use> uses = new ArrayList<>();
        for (Source source : owner.data.sources()) {
            Info info = lenta.byLoad.get(source.id());
            if (info == null) {
                continue;
            }
            Use use = new Use(source, info);
            for (String dk : levelIds) {
                Path path = owner.dims.chosenPath(source, dk);
                if (path != null && owner.dims.book(dk) != null) {
                    use.paths.put(dk, path);
                }
            }
            List<String> noPathDims = new ArrayList<>();
            for (Field field : owner.rows) {
                addNoPath(noPathDims, use, field.t(), field.dim());
            }
            for (Field field : owner.cols) {
                addNoPath(noPathDims, use, field.t(), field.dim());
            }
            List<String> noPathFilters = new ArrayList<>();
            for (Filter filter : owner.filters) {
                if (!filter.codesOrNone().isEmpty()) {
                    addNoPath(noPathFilters, use, filter.t(), filter.dim());
                }
            }
            use.noPathDims = noPathDims;
            use.noPathFilters = noPathFilters;
            uses.add(use);
        }
        return uses;
    }

    static void addNoPath(List<String> out, Use use, String type, @Nullable String dim) {
        if (SbpReportSpec.T_LEVEL.equals(type) && dim != null && !use.paths.containsKey(dim)) {
            out.add(dim);
        }
    }

    /**
     * One sheet loaded by several of its cuts is one plan told twice: the cut with the most columns for the cuts of
     * the report goes to the report (at a tie the first cut), the other cuts of the sheet do not, or the total would
     * double.
     */
    void greyOtherCuts(List<Use> uses) {
        Map<String, List<Use>> sheets = new LinkedHashMap<>();
        for (Use use : uses) {
            if (use.source.cut() != 0) {
                sheets.computeIfAbsent(
                                use.source.load().fileName() + SbpReportBuilder.SEP + use.source.sheet(),
                                key -> new ArrayList<>())
                        .add(use);
            }
        }
        for (List<Use> sheet : sheets.values()) {
            Set<Integer> cuts = new TreeSet<>();
            sheet.forEach(use -> cuts.add(use.source.cut()));
            if (cuts.size() < 2) {
                continue;
            }
            int keep = 0;
            int best = -1;
            for (int cut : cuts) {
                int score = cutScore(sheet, cut);
                if (score > best) {
                    best = score;
                    keep = cut;
                }
            }
            for (Use use : sheet) {
                if (use.source.cut() != keep) {
                    use.grey = true;
                    String why = best > colScore(use) ? owner.texts.of("grey.has_columns") : "";
                    use.reasons.add(owner.texts.fill("grey.reason", Map.of("cut", keep, "why", why)));
                }
            }
        }
    }

    static int cutScore(List<Use> sheet, int cut) {
        int best = 0;
        for (Use use : sheet) {
            if (use.source.cut() == cut) {
                best = Math.max(best, colScore(use));
            }
        }
        return best;
    }

    static int colScore(Use use) {
        int score = 0;
        for (Path path : use.paths.values()) {
            score += path.whole() ? 0 : 1;
        }
        return score;
    }

    /**
     * The lines under the name of a report that say by which way a cut is reached: one for every cut some file of
     * the report has more than one way to. By another way the same field counts other rows, and the head of the
     * table does not tell which way is taken. Files that go the same way are said once, with their number when the
     * files of the report go different ways.
     */
    List<String> warnings(List<Use> uses) {
        List<String> out = new ArrayList<>();
        for (Use use : uses) {
            if (!use.lostRows.isEmpty()) {
                out.add(owner.texts.fill(
                        "warn.lost",
                        Map.of(
                                "file",
                                owner.fileName(use.source),
                                "dims",
                                owner.dimNames(use.noPathFilters),
                                "n",
                                use.lostRows.size())));
            } else if (!use.unsetRows.isEmpty()) {
                out.add(owner.texts.fill(
                        "warn.unset",
                        Map.of(
                                "file",
                                owner.fileName(use.source),
                                "dims",
                                owner.dimNames(use.noPathDims),
                                "n",
                                use.unsetRows.size())));
            }
        }
        return out;
    }
}
