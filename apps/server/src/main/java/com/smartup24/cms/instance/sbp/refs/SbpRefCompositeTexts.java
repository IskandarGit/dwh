package com.smartup24.cms.instance.sbp.refs;

import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColType;
import java.math.BigDecimal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/** The texts the values of a row give to a composite column, as a person reads them. */
final class SbpRefCompositeTexts {

    private static final Pattern ISO_DATE = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})");

    private SbpRefCompositeTexts() {}

    static String text(@Nullable Object value) {
        return value == null ? "" : String.valueOf(value).strip();
    }

    /** The text of a value that is no link; a tick and a composite column give none. */
    static String plain(ColType type, String value) {
        return switch (type) {
            case DATE -> dayText(value);
            case NUMBER -> numberText(value);
            case BOOL, COMPOSITE, REF -> "";
            case TEXT, CHOICE, CODE -> value;
        };
    }

    private static String dayText(String value) {
        Matcher day = ISO_DATE.matcher(value);
        return day.matches() ? day.group(3) + "." + day.group(2) + "." + day.group(1) : value;
    }

    /**
     * A number as a person reads it: no exponent and no zeros after the last digit. A fraction is taken as the
     * database gives it back — with the precision of a double — so the text is the same when the row is saved and
     * when it is read and filled anew; a whole number keeps every digit.
     */
    private static String numberText(String value) {
        try {
            BigDecimal number = new BigDecimal(value).stripTrailingZeros();
            if (number.scale() > 0) {
                number = BigDecimal.valueOf(number.doubleValue()).stripTrailingZeros();
            }
            return number.toPlainString();
        } catch (NumberFormatException notANumber) {
            // A value that is not a number is shown as it is stored.
            return value;
        }
    }
}
