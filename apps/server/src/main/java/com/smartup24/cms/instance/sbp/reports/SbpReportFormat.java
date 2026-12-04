package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.reports.SbpFormatParts.Format;
import com.smartup24.cms.instance.sbp.reports.SbpFormatParts.Paint;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Value;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * How a report looks: the settings of the whole table — the font, the sizes, the lines, how many decimals — and what
 * its parts are painted with. A part is named by what it is in any report, never by a cell: the title, the head,
 * the total, the subtotals, the rows of what is not in a book, the columns of labels and of totals, a kind of
 * values, a value by its key, a group of columns, a row. So one format fits every report the generator counts.
 *
 * <p>The same document serves two layers. The format of the organization is whole: every setting is there. The
 * format of one report holds only what that report changes; it is laid over the format of the organization.
 */
public final class SbpReportFormat {

    public static final String PART_TITLE = "title";
    public static final String PART_SUB = "sub";
    public static final String PART_HEAD = "head";
    public static final String PART_HEAD_VALUES = "head2";
    public static final String PART_GRAND = "grand";
    public static final String PART_GROUP = "group";
    public static final String PART_NESTED = "nested";
    public static final String PART_ROW = "row";
    public static final String PART_MISS = "miss";
    public static final String PART_LABEL = "label";
    public static final String PART_TOTAL_COLUMN = "totalcol";
    public static final String PART_SUB_COLUMN = "subcol";

    public static final String GRID_ROWS = "rows";
    public static final String GRID_FULL = "full";
    public static final String ALIGN_LEFT = "left";
    public static final String ALIGN_CENTER = "center";
    public static final String ALIGN_RIGHT = "right";

    /** The decimals of the numbers: by what the numbers are, or as they are — two at most, no zeros added. */
    public static final String DECIMALS_AUTO = "auto";

    public static final String DECIMALS_AS_IS = "asis";

    /** A fill that says "no fill here", whatever the parts under say. */
    public static final String NO_FILL = "";

    public static final int SIZE_MIN = 11;
    public static final int SIZE_MAX = 20;
    public static final int TITLE_SIZE_MIN = 12;
    public static final int TITLE_SIZE_MAX = 40;
    public static final int ROW_HEIGHT_MIN = 22;
    public static final int ROW_HEIGHT_MAX = 52;
    public static final int WIDTH_MIN = 40;
    public static final int WIDTH_MAX = 600;
    public static final int DECIMALS_MAX = 2;

    /** How many values, groups of columns or rows a format paints on their own, at most. */
    public static final int KEYS_MAX = 300;

    public static final int KEY_CHARS_MAX = 400;

    /** How many columns of labels a report has at most: a shelf holds no more fields. */
    public static final int LABEL_COLUMNS_MAX = 20;

    private static final Set<String> PARTS = Set.of(
            PART_TITLE,
            PART_SUB,
            PART_HEAD,
            PART_HEAD_VALUES,
            PART_GRAND,
            PART_GROUP,
            PART_NESTED,
            PART_ROW,
            PART_MISS,
            PART_LABEL,
            PART_TOTAL_COLUMN,
            PART_SUB_COLUMN);
    private static final Set<String> KINDS = Set.of(
            SbpReportBuilder.KIND_NUMBER,
            SbpReportBuilder.KIND_COUNT,
            SbpReportBuilder.KIND_PERCENT,
            SbpReportBuilder.KIND_RATIO);
    private static final Set<String> FONTS = Set.of("std", "calibri", "arial", "times");
    private static final Set<String> GRIDS = Set.of(GRID_ROWS, GRID_FULL);
    private static final Set<String> NUMBER_ALIGNS = Set.of(ALIGN_RIGHT, ALIGN_CENTER);
    private static final Set<String> HEAD_ALIGNS = Set.of(ALIGN_LEFT, ALIGN_CENTER, ALIGN_RIGHT);
    private static final Set<String> DECIMALS = Set.of(DECIMALS_AUTO, DECIMALS_AS_IS, "0", "1", "2");
    private static final Pattern COLOR = Pattern.compile("#[0-9A-Fa-f]{6}");
    private static final Pattern LABEL_COLUMN = Pattern.compile("\\d{1,2}");

    private static final String KEY_MEASURE = "m:";
    private static final String KEY_COUNT = "l:";
    private static final String KEY_RATIO = "r:";
    private static final String KEY_PERCENT = "|%";
    private static final String KEY_UNKNOWN = "?";

    private SbpReportFormat() {}

    /**
     * A format as the server keeps it: what is out of place is left out — a font that is not offered, a size out of
     * its limits, a colour that is not one, a part that no report has.
     */
    public static Format clean(@Nullable Format format) {
        if (format == null) {
            return Format.EMPTY;
        }
        return new Format(
                oneOf(format.font(), FONTS),
                within(format.size(), SIZE_MIN, SIZE_MAX),
                within(format.titleSize(), TITLE_SIZE_MIN, TITLE_SIZE_MAX),
                within(format.rowH(), ROW_HEIGHT_MIN, ROW_HEIGHT_MAX),
                oneOf(format.grid(), GRIDS),
                color(format.gridColor()),
                color(format.sepColor()),
                oneOf(format.align(), NUMBER_ALIGNS),
                oneOf(format.headAlign(), HEAD_ALIGNS),
                oneOf(format.dec(), DECIMALS),
                format.upper(),
                format.wrap(),
                format.showSub(),
                format.stickyTotal(),
                color(format.zeroColor()),
                color(format.negColor()),
                format.repeat(),
                format.wrapLabels(),
                section(format.parts(), PARTS, false, false),
                section(format.kinds(), KINDS, true, false),
                section(format.measures(), null, true, true),
                section(format.groups(), null, false, false),
                section(format.rows(), null, false, false),
                labelColumns(format.labelW()));
    }

    private static @Nullable String oneOf(@Nullable String value, Set<String> allowed) {
        return value != null && allowed.contains(value) ? value : null;
    }

    private static @Nullable Integer within(@Nullable Integer value, int least, int most) {
        return value == null ? null : Math.max(least, Math.min(most, value));
    }

    private static @Nullable String color(@Nullable String value) {
        return value != null && COLOR.matcher(value).matches() ? value.toUpperCase(Locale.ROOT) : null;
    }

    private static @Nullable Map<String, Paint> section(
            @Nullable Map<String, Paint> section, @Nullable Set<String> keys, boolean decimals, boolean width) {
        if (section == null) {
            return null;
        }
        Map<String, Paint> clean = new LinkedHashMap<>();
        section.forEach((key, paint) -> {
            boolean known = keys == null ? key != null && key.length() <= KEY_CHARS_MAX : keys.contains(key);
            if (!known || paint == null || clean.size() >= KEYS_MAX) {
                return;
            }
            Paint kept = new Paint(
                    NO_FILL.equals(paint.fill()) ? NO_FILL : color(paint.fill()),
                    color(paint.color()),
                    paint.bold(),
                    paint.italic(),
                    decimals ? within(paint.dec(), 0, DECIMALS_MAX) : null,
                    width ? within(paint.width(), WIDTH_MIN, WIDTH_MAX) : null);
            // A part of the report is kept even when nothing is said of it: the document names every part.
            if (keys != null || !kept.empty()) {
                clean.put(key, kept);
            }
        });
        return clean;
    }

    private static @Nullable Map<String, Paint> labelColumns(@Nullable Map<String, Paint> section) {
        if (section == null) {
            return null;
        }
        Map<String, Paint> clean = new LinkedHashMap<>();
        section.forEach((key, paint) -> {
            if (key == null || paint == null || !LABEL_COLUMN.matcher(key).matches()) {
                return;
            }
            Integer width = within(paint.width(), WIDTH_MIN, WIDTH_MAX);
            if (Integer.parseInt(key) < LABEL_COLUMNS_MAX && width != null) {
                clean.put(key, new Paint(null, null, null, null, null, width));
            }
        });
        return clean;
    }

    /**
     * A format laid over another: what the upper one says takes the place of what the lower one says, setting by
     * setting, and inside a part — colour by colour.
     */
    public static Format over(Format under, Format over) {
        return new Format(
                or(over.font(), under.font()),
                or(over.size(), under.size()),
                or(over.titleSize(), under.titleSize()),
                or(over.rowH(), under.rowH()),
                or(over.grid(), under.grid()),
                or(over.gridColor(), under.gridColor()),
                or(over.sepColor(), under.sepColor()),
                or(over.align(), under.align()),
                or(over.headAlign(), under.headAlign()),
                or(over.dec(), under.dec()),
                or(over.upper(), under.upper()),
                or(over.wrap(), under.wrap()),
                or(over.showSub(), under.showSub()),
                or(over.stickyTotal(), under.stickyTotal()),
                or(over.zeroColor(), under.zeroColor()),
                or(over.negColor(), under.negColor()),
                or(over.repeat(), under.repeat()),
                or(over.wrapLabels(), under.wrapLabels()),
                merged(under.parts(), over.parts()),
                merged(under.kinds(), over.kinds()),
                merged(under.measures(), over.measures()),
                merged(under.groups(), over.groups()),
                merged(under.rows(), over.rows()),
                merged(under.labelW(), over.labelW()));
    }

    /**
     * A format with what it lacks taken from another: the settings of the whole table it does not say, the parts
     * and the kinds of values it does not name. Nothing is laid inside a part: what the format says of it stands.
     */
    public static Format filled(Format format, Format from) {
        return new Format(
                or(format.font(), from.font()),
                or(format.size(), from.size()),
                or(format.titleSize(), from.titleSize()),
                or(format.rowH(), from.rowH()),
                or(format.grid(), from.grid()),
                or(format.gridColor(), from.gridColor()),
                or(format.sepColor(), from.sepColor()),
                or(format.align(), from.align()),
                or(format.headAlign(), from.headAlign()),
                or(format.dec(), from.dec()),
                or(format.upper(), from.upper()),
                or(format.wrap(), from.wrap()),
                or(format.showSub(), from.showSub()),
                or(format.stickyTotal(), from.stickyTotal()),
                or(format.zeroColor(), from.zeroColor()),
                or(format.negColor(), from.negColor()),
                or(format.repeat(), from.repeat()),
                or(format.wrapLabels(), from.wrapLabels()),
                named(format.parts(), from.parts()),
                named(format.kinds(), from.kinds()),
                named(format.measures(), null),
                named(format.groups(), null),
                named(format.rows(), null),
                named(format.labelW(), null));
    }

    private static Map<String, Paint> named(@Nullable Map<String, Paint> own, @Nullable Map<String, Paint> from) {
        Map<String, Paint> all = new LinkedHashMap<>();
        if (own != null) {
            all.putAll(own);
        }
        if (from != null) {
            from.forEach(all::putIfAbsent);
        }
        return all;
    }

    private static <T> @Nullable T or(@Nullable T first, @Nullable T second) {
        return first != null ? first : second;
    }

    private static Map<String, Paint> merged(@Nullable Map<String, Paint> under, @Nullable Map<String, Paint> over) {
        Map<String, Paint> all = new LinkedHashMap<>();
        if (under != null) {
            all.putAll(under);
        }
        if (over != null) {
            over.forEach((key, paint) -> all.merge(key, paint, Paint::merged));
        }
        return all;
    }

    /**
     * The keys the values of a report are named with in a format: by what a value is, in no language. A measure is
     * its name in the headers with how it is counted and in what units; a count — its cut; a ratio — its two parts.
     */
    public static List<String> valueKeys(@Nullable List<Value> values) {
        List<String> keys = new ArrayList<>();
        if (values == null) {
            return keys;
        }
        for (Value value : values) {
            keys.add(valueKey(value, values));
        }
        return keys;
    }

    private static String valueKey(Value value, List<Value> values) {
        if (SbpReportSpec.T_RATIO.equals(value.t())) {
            return KEY_RATIO + partKey(value.a(), values) + "/" + partKey(value.b(), values)
                    + (value.percent() ? KEY_PERCENT : "");
        }
        return plainKey(value);
    }

    private static String partKey(@Nullable Integer at, List<Value> values) {
        if (at == null || at < 0 || at >= values.size()) {
            return KEY_UNKNOWN;
        }
        Value part = values.get(at);
        return SbpReportSpec.T_RATIO.equals(part.t()) ? KEY_UNKNOWN : plainKey(part);
    }

    private static String plainKey(Value value) {
        if (SbpReportSpec.T_LEVEL.equals(value.t())) {
            return KEY_COUNT + value.dim() + "|" + value.aggOr(SbpReportSpec.AGG_UNIQ);
        }
        return KEY_MEASURE + value.name() + "|" + value.aggOr(SbpReportSpec.AGG_SUM) + "|" + value.divOr1();
    }
}
