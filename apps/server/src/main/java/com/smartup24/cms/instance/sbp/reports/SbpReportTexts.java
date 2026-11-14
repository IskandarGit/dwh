package com.smartup24.cms.instance.sbp.reports;

import java.util.Map;
import java.util.function.Function;

/** The words of a report in the language of the reader: the catalog strings {@code sbp.reports.*}. */
record SbpReportTexts(Function<String, String> dictionary) {

    static SbpReportTexts of(Map<String, String> dictionary) {
        return new SbpReportTexts(key -> dictionary.getOrDefault(key, key));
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
}
