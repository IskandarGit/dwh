package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * How texts and values of a sheet are compared when the program guesses what a column holds. The rules are those
 * of the prototype the guesses were tuned on: every difference here would show as a different guess.
 */
final class SbpText {

    /** White space as a browser counts it: the no-break space and the like too. */
    private static final String WS = "[\\s\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff]";

    private static final Map<String, String> WORDS = words();
    private static final Pattern SPACES = Pattern.compile(WS + "+");
    private static final Pattern QUOTES = Pattern.compile("[«»\"'‘’]");
    private static final Pattern LATIN_WORD = Pattern.compile("[a-z]+");
    private static final Pattern LOOSE_GAPS = Pattern.compile(WS + "+|[-–.]+");
    private static final Pattern DAY = Pattern.compile("\\d{2}\\.\\d{2}\\.\\d{4}");

    private static final Map<String, String> SYNONYMS = pairs("synonyms");
    private static final Pattern TYPE_WORDS = pattern("type.words", false);
    private static final Pattern NOT_WORD = Pattern.compile("[^" + word("word.chars") + "]+");

    /** Letters of one alphabet written as their neighbours of another; signs that are left out. */
    private static final Map<String, String> FOLD = pairs("fold");

    private static final Map<String, String> LOOSE_FOLD = pairs("loose.fold");
    private static final Map<String, String> LOOK_ALIKE = pairs("look.alike");
    private static final Map<String, String> LATIN_PAIRS = pairs("latin.pairs");
    private static final Map<String, String> LATIN_LETTERS = pairs("latin.letters");

    private SbpText() {}

    static boolean blank(String text) {
        return trim(text).isEmpty();
    }

    /** Cuts the white space of both ends. Runs on every cell of a sheet, so it walks the ends without a pattern. */
    static String trim(String text) {
        int from = 0;
        int to = text.length();
        while (from < to && space(text.charAt(from))) {
            from++;
        }
        while (to > from && space(text.charAt(to - 1))) {
            to--;
        }
        return from == 0 && to == text.length() ? text : text.substring(from, to);
    }

    /** The characters of {@link #WS}. */
    private static boolean space(char c) {
        return c == 0x20
                || (c >= 0x09 && c <= 0x0d)
                || c == 0xa0
                || c == 0x1680
                || (c >= 0x2000 && c <= 0x200a)
                || c == 0x2028
                || c == 0x2029
                || c == 0x202f
                || c == 0x205f
                || c == 0x3000
                || c == 0xfeff;
    }

    static String[] spaceSplit(String text) {
        return SPACES.split(text, -1);
    }

    /** A number as a browser writes it: the shortest digits that give it back, no exponent, no tail of zeros. */
    static String number(double value) {
        return new BigDecimal(Double.toString(value)).stripTrailingZeros().toPlainString();
    }

    /** A cell that holds a number: a numeric cell that is not a date, or a text that reads as a number. */
    static boolean isNum(@Nullable Cell cell) {
        if (cell == null) {
            return false;
        }
        return cell.number() ? !DAY.matcher(cell.text()).matches() : SbpSheet.numberText(cell.text());
    }

    /** The number of a cell {@link #isNum} takes as one. */
    static double toNum(Cell cell) {
        String text = cell.number()
                ? cell.text()
                : SPACES.matcher(cell.text()).replaceAll("").replaceFirst(",", ".");
        return Double.parseDouble(text);
    }

    static String lower(String text) {
        return text.toLowerCase(Locale.ROOT);
    }

    /** A name without quotes, case and extra spaces. */
    static String normName(String text) {
        return trim(SPACES.matcher(QUOTES.matcher(lower(text)).replaceAll("")).replaceAll(" "));
    }

    /**
     * A name for the loose search, when the exact one finds nothing: without the words of kind ("district",
     * "city"), with look-alike letters brought to one alphabet, without spaces, hyphens and dots.
     */
    static String normLoose(String text) {
        String loose = TYPE_WORDS.matcher(replaced(normName(text), LOOK_ALIKE)).replaceAll(" ");
        return LOOSE_GAPS.matcher(replaced(loose, LOOSE_FOLD)).replaceAll("");
    }

    /** What stands between two floors of a column name. */
    static final String FLOOR_SEPARATOR = " / ";

    /** The floors of a column name: "top / middle / bottom". */
    static List<String> floors(String name) {
        List<String> floors = new ArrayList<>();
        for (String floor : name.split(Pattern.quote(FLOOR_SEPARATOR), -1)) {
            floors.add(floor);
        }
        return floors;
    }

    /** The words of a header or of a book name, with synonyms brought to one word. */
    static List<String> tokens(String text) {
        List<String> words = new ArrayList<>();
        for (String word : NOT_WORD.split(lower(text))) {
            if (!word.isEmpty()) {
                String folded = fold(word);
                words.add(SYNONYMS.getOrDefault(folded, folded));
            }
        }
        return words;
    }

    /** The words of a name for the comparison of names: Latin spelling is read as Cyrillic. */
    static List<String> nameWords(@Nullable String text) {
        List<String> words = new ArrayList<>();
        for (String word : NOT_WORD.split(lower(text == null ? "" : text))) {
            if (!word.isEmpty()) {
                words.add(cyrillic(fold(word)));
            }
        }
        return words;
    }

    /** Words are the same; long ones (6 letters and more) may differ by one letter. */
    static boolean wordEq(String one, String other) {
        return one.length() >= 6 && other.length() >= 6 ? oneLetterApart(one, other) : one.equals(other);
    }

    /** A word of a book name is met in a header: by its first letters, the shorter the word the stricter. */
    static boolean wordMatch(String word, String token) {
        if (Character.isDigit(word.charAt(0)) && word.charAt(0) < 128) {
            return word.equals(token);
        }
        if (word.length() <= 3) {
            return token.startsWith(word) && token.length() <= word.length() + 2;
        }
        if (word.length() == 4) {
            return token.startsWith(word.substring(0, 3)) && token.length() <= 7;
        }
        return token.startsWith(word.substring(0, 5));
    }

    /** A setting of {@code column-words.txt}. */
    static String word(String key) {
        String value = WORDS.get(key);
        if (value == null) {
            throw new IllegalStateException("column-words.txt has no line " + key);
        }
        return value;
    }

    /** A regular expression of {@code column-words.txt}; white space in it is counted as a browser counts it. */
    static Pattern pattern(String key, boolean anyCase) {
        int flags = Pattern.UNICODE_CHARACTER_CLASS;
        if (anyCase) {
            flags |= Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
        }
        return Pattern.compile(word(key), flags);
    }

    /** A list of {@code column-words.txt}, by comma. */
    static Set<String> wordSet(String key) {
        return new HashSet<>(List.of(word(key).split(",")));
    }

    private static String fold(String word) {
        return replaced(word, FOLD);
    }

    private static String replaced(String text, Map<String, String> letters) {
        StringBuilder out = new StringBuilder(text.length());
        for (int at = 0; at < text.length(); at++) {
            String letter = text.substring(at, at + 1);
            out.append(letters.getOrDefault(letter, letter));
        }
        return out.toString();
    }

    private static String cyrillic(String word) {
        if (!LATIN_WORD.matcher(word).matches()) {
            return word;
        }
        StringBuilder out = new StringBuilder();
        int at = 0;
        while (at < word.length()) {
            String two = word.substring(at, Math.min(at + 2, word.length()));
            String pair = LATIN_PAIRS.get(two);
            if (pair != null) {
                out.append(pair);
                at += 2;
            } else {
                String letter = word.substring(at, at + 1);
                out.append(LATIN_LETTERS.getOrDefault(letter, letter));
                at++;
            }
        }
        return out.toString();
    }

    private static boolean oneLetterApart(String one, String other) {
        if (one.equals(other)) {
            return true;
        }
        if (Math.abs(one.length() - other.length()) > 1) {
            return false;
        }
        int i = 0;
        int j = 0;
        int differences = 0;
        while (i < one.length() && j < other.length()) {
            if (one.charAt(i) == other.charAt(j)) {
                i++;
                j++;
                continue;
            }
            if (++differences > 1) {
                return false;
            }
            if (one.length() > other.length()) {
                i++;
            } else if (other.length() > one.length()) {
                j++;
            } else {
                i++;
                j++;
            }
        }
        return differences + (one.length() - i) + (other.length() - j) <= 1;
    }

    private static Map<String, String> words() {
        Map<String, String> words = new HashMap<>();
        for (String line : SbpSheet.resourceLines("/sbp/column-words.txt")) {
            int split = line.indexOf('=');
            if (split < 1) {
                throw new IllegalStateException("A line of column-words.txt is not <key>=<value>: " + line);
            }
            words.put(line.substring(0, split), line.substring(split + 1));
        }
        return Map.copyOf(words);
    }

    /** A line of pairs of {@code column-words.txt}: <from>:<to> by comma; an empty <to> is allowed. */
    private static Map<String, String> pairs(String key) {
        Map<String, String> pairs = new HashMap<>();
        for (String pair : word(key).split(",")) {
            int split = pair.indexOf(':');
            if (split < 1) {
                throw new IllegalStateException(
                        "A pair of " + key + " in column-words.txt is not <from>:<to>: " + pair);
            }
            pairs.put(pair.substring(0, split), pair.substring(split + 1));
        }
        return Map.copyOf(pairs);
    }
}
