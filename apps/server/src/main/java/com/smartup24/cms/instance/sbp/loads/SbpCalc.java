package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpColumns.Col;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Formula;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Sheet;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * Columns the file works out from its other columns, told by the numbers of the sheet and not by the words of the
 * header. A sum: the numbers of the column equal the sum of a group of number columns in 95 rows of 100 where it
 * holds a number (within 1; a group is two columns or more). A ratio: they equal one number column divided by
 * another, as a share or in percent. A column of zeros is neither: three rows with a number other than zero must
 * agree. Such a column is not loaded — a report works it out again from what is loaded.
 *
 * <p>The groups come from the floors of the header and from the places of the columns, and are tried in a fixed
 * order: the first that fits is the answer. The order is that of the prototype the rule was tuned on.
 */
final class SbpCalc {

    private static final double SHARE = 0.95;
    private static final int MIN_ROWS = 3;
    private static final double SUM_TOLERANCE = 1;
    private static final double RATIO_TOLERANCE = 0.0051;
    private static final double PERCENT_TOLERANCE = 0.051;
    private static final String FLOOR_GLUE = " / ";

    private final List<Col> members;
    private final Map<Col, double[]> numbers = new IdentityHashMap<>();
    private final Map<Col, Integer> counts = new IdentityHashMap<>();
    private final Map<Col, List<String>> floors = new IdentityHashMap<>();
    private final Map<Col, String> parents = new IdentityHashMap<>();

    private SbpCalc(List<Col> visible, Sheet sheet) {
        int rows = sheet.rows() - sheet.first();
        for (Col col : visible) {
            double[] values = new double[rows];
            int count = 0;
            for (int row = 0; row < rows; row++) {
                Cell cell = sheet.at(sheet.first() + row, col.j);
                if (SbpText.isNum(cell)) {
                    values[row] = SbpText.toNum(Objects.requireNonNull(cell));
                    count++;
                } else {
                    values[row] = Double.NaN;
                }
            }
            numbers.put(col, values);
            counts.put(col, count);
            List<String> named = new ArrayList<>();
            for (String floor : SbpText.floors(col.fileName)) {
                String norm = SbpText.normName(floor);
                if (!norm.isEmpty()) {
                    named.add(norm);
                }
            }
            floors.put(col, named);
            parents.put(col, String.join(FLOOR_GLUE, named.subList(0, Math.max(0, named.size() - 1))));
        }
        members = visible.stream()
                .filter(col -> col.role.equals(SbpColumns.ROLE_NUM) && count(col) > 0)
                .toList();
    }

    /** Marks the columns the file works out; returns how many were found. */
    static int detect(List<Col> cols, Sheet sheet) {
        List<Col> visible = cols.stream().filter(col -> !col.hidden).toList();
        SbpCalc calc = new SbpCalc(visible, sheet);
        // The roles change after every column is looked at: the order of the columns does not change the answer.
        Map<Col, Formula> found = new LinkedHashMap<>();
        for (Col target : visible) {
            if (target.link() || target.role.equals(SbpColumns.ROLE_DATE) || calc.count(target) < MIN_ROWS) {
                continue;
            }
            Formula formula = calc.sum(target);
            if (formula == null) {
                formula = calc.ratio(target);
            }
            if (formula != null) {
                found.put(target, formula);
            }
        }
        found.forEach((col, formula) -> {
            col.role = SbpColumns.ROLE_CALC;
            col.formula = formula;
        });
        return found.size();
    }

    private int count(Col col) {
        return Objects.requireNonNull(counts.get(col));
    }

    private double[] values(Col col) {
        return Objects.requireNonNull(numbers.get(col));
    }

    private List<String> floors(Col col) {
        return Objects.requireNonNull(floors.get(col));
    }

    private String parent(Col col) {
        return Objects.requireNonNull(parents.get(col));
    }

    private @Nullable String top(Col col) {
        List<String> named = floors(col);
        return named.size() >= 2 ? named.getFirst() : null;
    }

    private @Nullable String last(Col col) {
        List<String> named = floors(col);
        return named.isEmpty() ? null : named.getLast();
    }

    /** The lowest floor of a header of two floors and more. */
    private @Nullable String bottom(Col col) {
        return floors(col).size() >= 2 ? last(col) : null;
    }

    private record Fit(int rows, int ok, int nonZero) {}

    private record Base(List<Col> group, int minPrefix, boolean strict) {}

    /** The groups a column may be the sum of, in the order they are tried. */
    private final class Groups {
        final List<List<Col>> list = new ArrayList<>();
        final Set<String> seen = new HashSet<>();
        final Set<String> strict = new HashSet<>();
        final List<Base> bases = new ArrayList<>();

        static String key(List<Col> group) {
            StringBuilder key = new StringBuilder();
            for (Col col : group) {
                key.append(col.letters).append(',');
            }
            return key.toString();
        }

        void push(List<Col> group, boolean isStrict) {
            if (group.size() < 2 || !seen.add(key(group))) {
                return;
            }
            list.add(group);
            if (isStrict) {
                strict.add(key(group));
            }
        }

        /** A group whose beginnings are tried too: a running total is the first months of the twelve. */
        void pushBase(List<Col> group, int minPrefix, boolean isStrict) {
            push(group, isStrict);
            if (group.size() > minPrefix) {
                bases.add(new Base(group, minPrefix, isStrict));
            }
        }

        /**
         * The second group and the ones after it are held to the stricter rule (half of the compared rows must hold
         * numbers other than zero): so the prototype did, and the guesses were accepted with it.
         */
        void pushEach(List<List<Col>> groups) {
            for (int at = 0; at < groups.size(); at++) {
                push(groups.get(at), at > 0);
            }
        }
    }

    private @Nullable Formula sum(Col target) {
        List<Col> others = members.stream().filter(col -> col != target).toList();
        String targetTop = top(target);
        String targetBottom = last(target);
        String targetParent = parent(target);
        String targetName = String.join(FLOOR_GLUE, floors(target));
        Groups groups = new Groups();

        // The same lowest floor under another top floor: "Total / Plan" = ".. / January / Plan" + ...
        groupBy(others, col -> {
                    String colTop = top(col);
                    boolean fits =
                            colTop != null && !colTop.equals(targetTop) && Objects.equals(last(col), targetBottom);
                    return fits ? colTop : null;
                })
                .forEach(group -> groups.pushBase(group, 2, false));
        // The whole block under another top floor.
        groupBy(others, col -> {
                    String colTop = top(col);
                    return colTop != null && !colTop.equals(targetTop) ? colTop : null;
                })
                .forEach(group -> groups.pushBase(group, 2, false));
        // An unbroken run of columns with one parent path.
        for (List<Col> group : groupBy(
                others, col -> floors(col).size() >= 2 && !parent(col).equals(targetParent) ? parent(col) : null)) {
            groups.pushEach(runs(group));
        }
        // Every column with the same lowest floor.
        groups.pushEach(groupBy(others, col -> {
            boolean same = Objects.equals(last(col), targetBottom)
                    && !String.join(FLOOR_GLUE, floors(col)).equals(targetName);
            return same ? "" : null;
        }));
        // Unbroken runs of number columns: a header of one row.
        List<List<Col>> runs = runs(others);
        groups.pushEach(runs);
        // A run next to the column: on the right its beginnings (a quarter is three months), on the left its ends.
        for (List<Col> run : runs) {
            if (run.getFirst().j == target.j + 1) {
                for (int size = run.size() - 1; size >= 2; size--) {
                    groups.push(run.subList(0, size), false);
                }
            }
            if (run.getLast().j == target.j - 1) {
                for (int size = run.size() - 1; size >= 2; size--) {
                    groups.push(run.subList(run.size() - size, run.size()), false);
                }
            }
        }
        // Columns at an even step: the plan of every quarter is every fourth column.
        Map<Integer, Col> byIndex = new HashMap<>();
        for (Col col : others) {
            byIndex.put(col.j, col);
        }
        for (int step = 2; step <= 6; step++) {
            for (Col start : others) {
                if (byIndex.containsKey(start.j - step)) {
                    continue;
                }
                List<Col> chain = new ArrayList<>();
                for (int j = start.j; byIndex.containsKey(j); j += step) {
                    chain.add(byIndex.get(j));
                }
                if (chain.size() >= 3) {
                    groups.pushBase(chain, 3, true);
                }
                boolean pair = chain.size() >= 2
                        && bottom(chain.get(0)) != null
                        && Objects.equals(bottom(chain.get(0)), bottom(chain.get(1)));
                if (pair) {
                    groups.push(chain.subList(0, 2), true);
                }
            }
        }
        for (Base base : List.copyOf(groups.bases)) {
            for (int size = base.group().size() - 1; size >= base.minPrefix(); size--) {
                groups.push(base.group().subList(0, size), base.strict());
            }
        }
        for (List<Col> group : groups.list) {
            Fit fit = sumFit(target, group);
            if (fit != null && (!groups.strict.contains(Groups.key(group)) || fit.nonZero() * 2 >= fit.rows())) {
                return new Formula(
                        "sum",
                        group.stream().map(col -> col.letters).toList(),
                        null,
                        null,
                        false,
                        fit.ok(),
                        fit.rows());
            }
        }
        return null;
    }

    private @Nullable Fit sumFit(Col target, List<Col> group) {
        double[] total = values(target);
        List<double[]> parts = group.stream().map(this::values).toList();
        double maxMiss = (1 - SHARE) * count(target);
        int rows = 0;
        int ok = 0;
        int nonZero = 0;
        for (int row = 0; row < total.length; row++) {
            double value = total[row];
            if (Double.isNaN(value)) {
                continue;
            }
            rows++;
            double sum = 0;
            boolean any = false;
            for (double[] part : parts) {
                if (!Double.isNaN(part[row])) {
                    sum += part[row];
                    any = true;
                }
            }
            // An empty group beside a number is a miss: a share of 0.8 is not "0 within 1".
            if (Math.abs(value - sum) <= SUM_TOLERANCE && (any || value == 0)) {
                ok++;
                if (value != 0 && sum != 0) {
                    nonZero++;
                }
            } else if (rows - ok > maxMiss) {
                return null;
            }
        }
        boolean fits = rows >= MIN_ROWS && nonZero >= MIN_ROWS && (double) ok / rows >= SHARE;
        return fits ? new Fit(rows, ok, nonZero) : null;
    }

    private record Pair(Col a, Col b, double order) {}

    private @Nullable Formula ratio(Col target) {
        List<Col> operands = members.stream().filter(col -> col != target).toList();
        String targetParent = parent(target);
        List<Pair> pairs = new ArrayList<>();
        for (Col a : operands) {
            int sameA = parent(a).equals(targetParent) ? 1 : 0;
            int farA = Math.abs(a.j - target.j);
            for (Col b : operands) {
                if (a != b) {
                    int sameB = parent(b).equals(targetParent) ? 1 : 0;
                    pairs.add(new Pair(a, b, (2 - sameA - sameB) * 1e6 + farA + Math.abs(b.j - target.j)));
                }
            }
        }
        // The pairs under the same floor of the header first, then the ones nearest to the column.
        pairs.sort(Comparator.comparingDouble(Pair::order));
        for (Pair pair : pairs) {
            Formula formula = ratioFit(target, pair.a(), pair.b());
            if (formula != null) {
                return formula;
            }
        }
        return null;
    }

    private @Nullable Formula ratioFit(Col target, Col a, Col b) {
        double[] result = values(target);
        double[] over = values(a);
        double[] under = values(b);
        double maxMiss = (1 - SHARE) * count(target);
        int rows = 0;
        int okShare = 0;
        int okPercent = 0;
        int nonZeroShare = 0;
        int nonZeroPercent = 0;
        for (int row = 0; row < result.length; row++) {
            double value = result[row];
            double x = over[row];
            double y = under[row];
            if (Double.isNaN(value) || Double.isNaN(x) || Double.isNaN(y) || y == 0) {
                continue;
            }
            rows++;
            double quotient = x / y;
            if (Math.abs(value - quotient) <= RATIO_TOLERANCE) {
                okShare++;
                if (value != 0) {
                    nonZeroShare++;
                }
            }
            if (Math.abs(value - 100 * quotient) <= PERCENT_TOLERANCE) {
                okPercent++;
                if (value != 0) {
                    nonZeroPercent++;
                }
            }
            if (rows - Math.max(okShare, okPercent) > maxMiss) {
                return null;
            }
        }
        if (rows < MIN_ROWS) {
            return null;
        }
        if ((double) okShare / rows >= SHARE && nonZeroShare >= MIN_ROWS) {
            return new Formula("ratio", List.of(), a.letters, b.letters, false, okShare, rows);
        }
        if ((double) okPercent / rows >= SHARE && nonZeroPercent >= MIN_ROWS) {
            return new Formula("ratio", List.of(), a.letters, b.letters, true, okPercent, rows);
        }
        return null;
    }

    /** Groups in the order their first column is met; a column whose key is null goes nowhere. */
    private static List<List<Col>> groupBy(List<Col> cols, Function<Col, @Nullable String> key) {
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
    private static List<List<Col>> runs(List<Col> cols) {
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
