package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.reports.SbpReportFormat.Format;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The formats that come with the program. They are data, not code: the file {@code sbp/report-formats.json} lists
 * them, each one whole, and the first of them is the standard one — every report is shown in it until the
 * organization chooses another. How a format is named is in the dictionaries, by its id.
 */
public final class SbpReportFormats {

    private static final String RESOURCE = "/sbp/report-formats.json";
    private static final List<Preset> PRESETS = read();

    private SbpReportFormats() {}

    /** A format of the program. */
    public record Preset(String id, Format format) {}

    public static List<Preset> presets() {
        return PRESETS;
    }

    /** The format every report is shown in until another is chosen. */
    public static Format standard() {
        return PRESETS.getFirst().format();
    }

    /** The id of the standard format. */
    public static String standardId() {
        return PRESETS.getFirst().id();
    }

    /** A format of the program by its id; null — the program has none under it. */
    public static @Nullable Format preset(String id) {
        for (Preset preset : PRESETS) {
            if (preset.id().equals(id)) {
                return preset.format();
            }
        }
        return null;
    }

    /**
     * A format with nothing missing: a setting of the whole table it does not say, and a part or a kind of values
     * it does not name, are taken from the standard one. What it says of a part stands as it is said: a part with
     * no fill has none.
     */
    public static Format whole(Format format) {
        return SbpReportFormat.filled(format, standard());
    }

    private static List<Preset> read() {
        try (InputStream content = SbpReportFormats.class.getResourceAsStream(RESOURCE)) {
            if (content == null) {
                throw new IllegalStateException("The formats of reports are missing: " + RESOURCE);
            }
            List<Preset> listed = JsonMapper.shared().readValue(content, new TypeReference<>() {});
            if (listed.isEmpty()) {
                throw new IllegalStateException("The formats of reports are empty: " + RESOURCE);
            }
            return listed.stream()
                    .map(preset -> new Preset(preset.id(), SbpReportFormat.clean(preset.format())))
                    .toList();
        } catch (IOException failure) {
            throw new UncheckedIOException("The formats of reports cannot be read: " + RESOURCE, failure);
        }
    }
}
