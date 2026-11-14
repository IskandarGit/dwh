package com.smartup24.cms.instance.sbp.reports;

import java.time.Month;
import java.time.format.TextStyle;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * The words of a report in the language of the reader: the catalog strings {@code sbp.reports.*}, and the names of
 * the months as the language itself names them.
 */
record SbpReportTexts(Function<String, String> dictionary, Locale locale) {

    private static final String RUSSIAN = "ru";

    /**
     * @param lang the language of the reader; empty — Russian, as the catalog falls back to it
     */
    static SbpReportTexts of(Map<String, String> dictionary, @Nullable String lang) {
        String code = lang == null || lang.isBlank() ? RUSSIAN : lang.strip();
        return new SbpReportTexts(key -> dictionary.getOrDefault(key, key), Locale.forLanguageTag(code));
    }

    String of(String key) {
        return dictionary.apply("sbp.reports." + key);
    }

    String fill(String key, Map<String, Object> args) {
        String text = of(key);
        for (Map.Entry<String, Object> arg : args.entrySet()) {
            text = text.replace("{" + arg.getKey() + "}", String.valueOf(arg.getValue()));
        }
        return text;
    }

    /** The name of a month, from 1, as a heading: with a capital letter. */
    String month(int month) {
        String name = Month.of(month).getDisplayName(TextStyle.FULL_STANDALONE, locale);
        if (name.isEmpty()) {
            return name;
        }
        int first = name.offsetByCodePoints(0, 1);
        return name.substring(0, first).toUpperCase(locale) + name.substring(first);
    }

    /** The name of a month inside a phrase: as the language writes it there. */
    String monthInside(int month) {
        return Month.of(month).getDisplayName(TextStyle.FULL_STANDALONE, locale).toLowerCase(locale);
    }
}
