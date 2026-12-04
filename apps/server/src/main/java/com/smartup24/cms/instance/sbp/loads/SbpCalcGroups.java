package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Col;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/** Columns grouped for the guess of a sum: by a floor of the header and by unbroken runs. */
final class SbpCalcGroups {

    private SbpCalcGroups() {}

    /** Groups in the order their first column is met; a column whose key is null goes nowhere. */
    static List<List<Col>> groupBy(List<Col> cols, Function<Col, @Nullable String> key) {
        Map<String, List<Col>> groups = new LinkedHashMap<>();
        for (Col col : cols) {
            String group = key.apply(col);
            if (group != null) {
                groups.computeIfAbsent(group, name -> new ArrayList<>()).add(col);
            }
        }
        return new ArrayList<>(groups.values());
    }

    /** The columns split into unbroken runs, left to right. */
    static List<List<Col>> runs(List<Col> cols) {
        List<Col> sorted = new ArrayList<>(cols);
        sorted.sort(Comparator.comparingInt(col -> col.j));
        List<List<Col>> runs = new ArrayList<>();
        for (Col col : sorted) {
            if (!runs.isEmpty() && runs.getLast().getLast().j == col.j - 1) {
                runs.getLast().add(col);
            } else {
                List<Col> run = new ArrayList<>();
                run.add(col);
                runs.add(run);
            }
        }
        return runs;
    }
}
