package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.common.actor.AuditActorContext;
import com.smartup24.cms.instance.common.security.SecurityContext;
import com.smartup24.cms.instance.common.web.Revisions;
import com.smartup24.cms.instance.sbp.reports.SbpReportFormat.Format;
import com.smartup24.cms.instance.sbp.reports.SbpReportFormatRepository.Active;
import com.smartup24.cms.instance.sbp.reports.SbpReportFormatRepository.Stored;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * How the reports of the organization look. One format is in force for all its reports: a format of the program
 * — the standard one until another is chosen — or one the organization saved under a name. A person with the right
 * {@code sbp.reports / format} chooses the format in force and saves formats; everyone else sees the reports in
 * the format chosen. What one saved report changes over it is kept with that report.
 */
@Service
public class SbpReportFormatService {

    /** The right to choose the format in force and to save formats: an action of the form of reports. */
    public static final String ACTION_FORMAT = "format";

    public static final int NAME_MAX = 40;

    /** How many formats the organization saves at most: the list of them is read whole. */
    public static final int SAVED_MAX = 50;

    /** What the id of a saved format starts with; the formats of the program have ids without it. */
    public static final String SAVED_PREFIX = "u:";

    private final SbpReportFormatRepository formats;
    private final AuditActorContext actors;
    private final TransactionTemplate tx;

    public SbpReportFormatService(SbpReportFormatRepository formats, AuditActorContext actors, TransactionTemplate tx) {
        this.formats = formats;
        this.actors = actors;
        this.tx = tx;
    }

    /** A format of the program: its name is in the dictionaries, by the id. */
    public record PresetView(String id, Format format) {}

    /** A format the organization saved under a name. */
    public record SavedView(String id, String name, Format format) {}

    /**
     * The formats to choose from and the one in force.
     *
     * @param active the id of the format in force: of a format of the program, or of a saved one
     * @param revision the revision of that choice: a new choice names it
     * @param canEdit the reader may choose the format in force and save formats
     */
    public record FormatsView(
            String active, long revision, boolean canEdit, List<PresetView> presets, List<SavedView> saved) {}

    public FormatsView view() {
        List<PresetView> presets = SbpReportFormats.presets().stream()
                .map(preset -> new PresetView(preset.id(), preset.format()))
                .toList();
        List<Stored> stored = formats.saved(SAVED_MAX);
        List<SavedView> saved = stored.stream()
                .map(format -> new SavedView(SAVED_PREFIX + format.id(), format.name(), whole(format)))
                .toList();
        Optional<Active> active = formats.active();
        return new FormatsView(
                activeId(active.orElse(null), stored),
                active.map(Active::revision).orElse(0L),
                SecurityContext.hasPermission(SbpReportController.FORM, ACTION_FORMAT),
                presets,
                saved);
    }

    /** The format in force, whole: every report is shown and written to Excel in it. */
    public Format inForce() {
        Active active = formats.active().orElse(null);
        if (active == null) {
            return SbpReportFormats.standard();
        }
        if (active.formatId() != null) {
            return formats.find(active.formatId())
                    .map(SbpReportFormatService::whole)
                    .orElseGet(SbpReportFormats::standard);
        }
        Format preset = active.preset() == null ? null : SbpReportFormats.preset(active.preset());
        return preset == null ? SbpReportFormats.standard() : preset;
    }

    /**
     * Saves a format of the organization under a name — a new one, or over the one saved under that name — and
     * puts it in force.
     */
    public FormatsView save(@Nullable String name, @Nullable Format format, long userId) {
        String title = name == null ? "" : name.strip();
        if (title.isEmpty()) {
            throw SbpReportErrors.formatNameRequired();
        }
        if (title.length() > NAME_MAX) {
            throw SbpReportErrors.formatNameTooLong(NAME_MAX);
        }
        Format whole = SbpReportFormats.whole(SbpReportFormat.clean(format));
        String nameKey = title.toLowerCase(Locale.ROOT);
        return inTransaction(userId, () -> {
            if (!formats.has(nameKey) && formats.count() >= SAVED_MAX) {
                throw SbpReportErrors.formatsLimit(SAVED_MAX);
            }
            long id = formats.save(title, nameKey, whole);
            Active active = formats.active().orElse(null);
            put(null, id, active == null ? 0 : active.revision(), active == null);
            return view();
        });
    }

    /**
     * Puts another format in force: a format of the program or a saved one, by its id. The revision the person saw
     * must still be the one of the choice.
     */
    public FormatsView choose(@Nullable String id, long revision, long userId) {
        String asked = id == null ? "" : id.strip();
        return inTransaction(userId, () -> {
            Active active = formats.active().orElse(null);
            if ((active == null ? 0 : active.revision()) != revision) {
                throw Revisions.conflict();
            }
            if (asked.startsWith(SAVED_PREFIX)) {
                put(null, savedId(asked), revision, active == null);
            } else if (SbpReportFormats.preset(asked) != null) {
                put(asked, null, revision, active == null);
            } else {
                throw SbpReportErrors.formatNotFound();
            }
            return view();
        });
    }

    private long savedId(String id) {
        long number;
        try {
            number = Long.parseLong(id.substring(SAVED_PREFIX.length()));
        } catch (NumberFormatException notNumber) {
            RuntimeException error = SbpReportErrors.formatNotFound();
            error.addSuppressed(notNumber);
            throw error;
        }
        if (formats.find(number).isEmpty()) {
            throw SbpReportErrors.formatNotFound();
        }
        return number;
    }

    private void put(@Nullable String preset, @Nullable Long formatId, long revision, boolean first) {
        int written = first ? formats.chooseFirst(preset, formatId) : formats.choose(preset, formatId, revision);
        if (written == 0) {
            throw Revisions.conflict();
        }
    }

    private static Format whole(Stored format) {
        return SbpReportFormats.whole(format.format());
    }

    /** The id of the format in force; the standard one when the chosen one is no longer there. */
    private static String activeId(@Nullable Active active, List<Stored> stored) {
        if (active == null) {
            return SbpReportFormats.standardId();
        }
        Long formatId = active.formatId();
        if (formatId != null) {
            boolean there = stored.stream().anyMatch(format -> format.id() == formatId);
            return there ? SAVED_PREFIX + formatId : SbpReportFormats.standardId();
        }
        String preset = active.preset();
        return preset != null && SbpReportFormats.preset(preset) != null ? preset : SbpReportFormats.standardId();
    }

    private <T> T inTransaction(long userId, Supplier<T> write) {
        return Objects.requireNonNull(tx.execute(status -> {
            actors.apply(actors.user(userId));
            return write.get();
        }));
    }
}
