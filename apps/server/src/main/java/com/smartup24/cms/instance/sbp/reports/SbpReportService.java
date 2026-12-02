package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.core.error.ErrorCode;
import com.smartup24.cms.core.pagination.KeysetPage;
import com.smartup24.cms.instance.common.actor.AuditActorContext;
import com.smartup24.cms.instance.common.error.ApiException;
import com.smartup24.cms.instance.common.security.SecurityContext;
import com.smartup24.cms.instance.common.web.Revisions;
import com.smartup24.cms.instance.md.service.MdI18nService;
import com.smartup24.cms.instance.md.service.MdRoleService;
import com.smartup24.cms.instance.md.service.MdUserService;
import com.smartup24.cms.instance.sbp.reports.SbpReportBuilder.ExplainPart;
import com.smartup24.cms.instance.sbp.reports.SbpReportBuilder.Result;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Snapshot;
import com.smartup24.cms.instance.sbp.reports.SbpReportFormat.Format;
import com.smartup24.cms.instance.sbp.reports.SbpReportRepository.Stored;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Field;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Spec;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.ExplainView;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.ScreenView;
import com.smartup24.cms.platform.api.actor.AuditActor;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Reports: counting one as it is laid out, telling what a cell is made of, writing the table to Excel, and keeping
 * the reports a person saves. A saved report is its owner's; shared with roles it opens for whoever holds one of
 * them, read only. Saving under a name the owner already has writes over that report. A report is shown and
 * written to Excel in the format of the organization, with what the report itself changes laid over it.
 */
@Service
public class SbpReportService {

    /** How many roles a report is shared with at most: the rule of the platform. */
    public static final int MAX_ROLES = 20;

    public static final int NAME_MAX = 200;
    public static final int PAGE_DEFAULT = 50;
    public static final int PAGE_MAX = 100;

    private static final int KEPT_RESULTS = 32;
    private static final int KEPT_FORMATS = 64;
    private static final int TOKEN_CHARS = 32;
    private static final String XLSX_TAIL = ".xlsx";

    private final SbpReportDataService data;
    private final SbpReportRepository reports;
    private final SbpReportFormatService formats;
    private final MdI18nService i18n;
    private final MdUserService users;
    private final MdRoleService roles;
    private final AuditActorContext actors;
    private final TransactionTemplate tx;
    private final ObjectMapper mapper;

    /** The last reports counted, so "what the cell is made of" and Excel do not count the same report again. */
    private final Map<String, Counted> counted = new LinkedHashMap<>(KEPT_RESULTS, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Counted> eldest) {
            return size() > KEPT_RESULTS;
        }
    };

    /** The formats handed over to download a table in, by their tokens. */
    private final Map<String, Format> handed = new LinkedHashMap<>(KEPT_FORMATS, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Format> eldest) {
            return size() > KEPT_FORMATS;
        }
    };

    public SbpReportService(
            SbpReportDataService data,
            SbpReportRepository reports,
            SbpReportFormatService formats,
            MdI18nService i18n,
            MdUserService users,
            MdRoleService roles,
            AuditActorContext actors,
            TransactionTemplate tx,
            ObjectMapper mapper) {
        this.data = data;
        this.reports = reports;
        this.formats = formats;
        this.i18n = i18n;
        this.users = users;
        this.roles = roles;
        this.actors = actors;
        this.tx = tx;
        this.mapper = mapper;
    }

    /**
     * A report counted for one state of the data, one layout and one language; {@code token} names it. It is kept
     * for the requests that come after the count — the screen, "what a value is made of", the Excel file — and
     * its builder remembers the labels it has signed, so one request at a time works with it (the lock is the
     * builder).
     */
    private record Counted(
            String token,
            Snapshot snapshot,
            Spec spec,
            SbpReportTexts texts,
            SbpReportBuilder builder,
            Result result) {}

    /**
     * A saved report in a list.
     *
     * @param mine the reader owns it
     * @param shared it is shared with at least one role
     */
    public record ReportItem(
            long id, String name, boolean mine, boolean shared, String ownerName, Instant modifiedAt) {}

    /**
     * A saved report with its layout.
     *
     * @param format what the report changes over the format of the organization; empty — nothing
     */
    public record ReportView(
            long id,
            String name,
            Spec spec,
            Format format,
            boolean mine,
            boolean shared,
            String ownerName,
            long revision) {}

    /** The roles a report is shared with, at a revision of the report. */
    public record Sharing(long revision, List<Long> roleIds) {}

    /** A file to hand to the browser. */
    public record Download(String fileName, byte[] content) {}

    /** Everything the screen shows for a report as it is laid out. */
    public ScreenView screen(@Nullable Spec spec, @Nullable String lang) {
        Counted report = count(spec, lang);
        synchronized (report.builder()) {
            return new SbpReportScreen(report.snapshot(), report.spec(), report.texts(), report.builder())
                    .view(report.result(), report.token());
        }
    }

    /** What a value of a cell of the table is made of. */
    public ExplainView explain(@Nullable Spec spec, String rowKey, String colKey, int value, @Nullable String lang) {
        Counted report = count(spec, lang);
        List<ExplainPart> parts;
        synchronized (report.builder()) {
            parts = report.builder().explain(report.result(), rowKey, colKey, value);
        }
        if (parts == null) {
            throw SbpReportErrors.cellNotFound();
        }
        return new ExplainView(report.result().values().get(value), parts);
    }

    /**
     * The table of a counted report as an Excel file named after the report, in the format the screen shows it in.
     *
     * @param token the name the screen got with the counted report
     * @param formatToken names the format handed over with {@link #keepFormat}; null — the format of the
     *     organization as it is kept
     */
    public Download excel(@Nullable String token, @Nullable String name, @Nullable String formatToken) {
        Counted report;
        synchronized (counted) {
            report = token == null ? null : counted.get(token);
        }
        Format inForce;
        synchronized (handed) {
            inForce = formatToken == null || formatToken.isBlank() ? null : handed.get(formatToken);
        }
        // A token the server no longer keeps: the screen hands the format over and counts the report again.
        if (report == null || (inForce == null && formatToken != null && !formatToken.isBlank())) {
            throw SbpReportErrors.countGone();
        }
        if (inForce == null) {
            inForce = formats.inForce();
        }
        if (!report.result().ok()) {
            throw SbpReportErrors.nothingToExport();
        }
        SbpReportTexts texts = report.texts();
        String named = name == null ? "" : name.strip();
        byte[] content = SbpReportExcel.write(
                report.result(),
                look(report.result(), report.spec(), texts, inForce),
                named.isEmpty() ? texts.of("ui.untitled") : named,
                texts.of("excel.sheet"));
        String title = fileName(named);
        return new Download((title.isEmpty() ? texts.of("excel.file") : title) + XLSX_TAIL, content);
    }

    /**
     * Keeps the format the screen shows a report in for a while and names it: the table is then downloaded in it.
     * What the document does not say is taken from the standard format.
     */
    public String keepFormat(@Nullable Format format) {
        Format whole = SbpReportFormats.whole(SbpReportFormat.clean(format));
        String token = token(mapper.writeValueAsString(whole));
        synchronized (handed) {
            handed.put(token, whole);
        }
        return token;
    }

    /** A counted report laid out in the standard format. */
    static SbpReportLook look(Result result, Spec spec, SbpReportTexts texts) {
        return look(result, spec, texts, SbpReportFormats.standard());
    }

    /**
     * A counted report laid out in a format.
     *
     * @param format the format in force, whole
     */
    static SbpReportLook look(Result result, Spec spec, SbpReportTexts texts, Format format) {
        List<Field> rows = spec.rows();
        List<Field> cols = spec.cols();
        return SbpReportLook.of(
                result,
                rows == null ? 0 : rows.size(),
                cols == null ? 0 : cols.size(),
                !Boolean.FALSE.equals(spec.subRows()),
                texts.of("total"),
                format,
                SbpReportFormat.valueKeys(spec.values()));
    }

    private static String fileName(String name) {
        return name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").strip();
    }

    private Counted count(@Nullable Spec asked, @Nullable String lang) {
        Spec spec = SbpReportSpec.clean(asked);
        Snapshot snapshot = data.snapshot();
        String language = lang == null ? "" : lang;
        String token = token(snapshot.stamp() + "|" + language + "|" + mapper.writeValueAsString(spec));
        synchronized (counted) {
            Counted known = counted.get(token);
            if (known != null) {
                return known;
            }
        }
        SbpReportTexts texts = SbpReportTexts.of(i18n.effectiveDictionary(language), language);
        SbpReportBuilder builder = new SbpReportBuilder(snapshot, spec, texts);
        Counted fresh = new Counted(token, snapshot, spec, texts, builder, builder.build());
        synchronized (counted) {
            counted.put(token, fresh);
        }
        return fresh;
    }

    private static String token(String key) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of()
                    .formatHex(digest.digest(key.getBytes(StandardCharsets.UTF_8)))
                    .substring(0, TOKEN_CHARS);
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("SHA-256 is not available", missing);
        }
    }

    /** The reports a person may open, the newest first: own and shared, or only one of the two. */
    public KeysetPage<ReportItem> page(
            long userId, @Nullable String owner, @Nullable Integer limit, @Nullable String cursor) {
        int size = limit == null ? PAGE_DEFAULT : limit;
        if (size < 1 || size > PAGE_MAX) {
            throw SbpReportErrors.limitRange(PAGE_MAX);
        }
        if (owner != null
                && !owner.equals(SbpReportRepository.OWNER_MINE)
                && !owner.equals(SbpReportRepository.OWNER_SHARED)) {
            throw SbpReportErrors.ownerInvalid();
        }
        List<Long> held = rolesOf(userId);
        List<Stored> found = reports.page(userId, held, owner, before(cursor), size + 1);
        boolean hasMore = found.size() > size;
        List<Stored> items = hasMore ? found.subList(0, size) : found;
        String next = hasMore ? Long.toString(items.getLast().id()) : null;
        return KeysetPage.of(items, next, hasMore, reports.count(userId, held, owner))
                .map(report -> item(report, userId));
    }

    public ReportView get(long id, long userId) {
        return view(reports.find(id, userId, rolesOf(userId)).orElseThrow(SbpReportErrors::notFound), userId);
    }

    /**
     * Saves a report of the person under a name: a new one, or over the one the person has under that name.
     *
     * @param format what the report changes over the format of the organization; null or empty — nothing
     */
    public ReportView save(@Nullable String name, @Nullable Spec spec, @Nullable Format format, long userId) {
        String title = name == null ? "" : name.strip();
        if (title.isEmpty()) {
            throw SbpReportErrors.nameRequired();
        }
        if (title.length() > NAME_MAX) {
            throw SbpReportErrors.nameTooLong(NAME_MAX);
        }
        Spec clean = SbpReportSpec.clean(spec);
        Format own = SbpReportFormat.clean(format);
        String nameKey = title.toLowerCase(Locale.ROOT);
        return inTransaction(
                userId, actor -> get(reports.save(userId, title, nameKey, clean, own.empty() ? null : own), userId));
    }

    /** Removes a report; only its owner may. */
    public void delete(long id, long userId) {
        inTransaction(userId, actor -> {
            requireOwned(id, userId);
            return reports.delete(id);
        });
    }

    /** The roles a report is shared with: for its owner with the right to change settings. */
    public Sharing sharing(long id, long userId) {
        requireSharingRight();
        Stored report = requireOwned(id, userId);
        return new Sharing(report.revision(), reports.roles(id));
    }

    /**
     * Shares a report with roles, in place of the roles it was shared with; no roles — the report is its owner's
     * alone again. The revision the owner saw must still be the one of the report.
     */
    public Sharing share(long id, long userId, long revision, @Nullable List<Long> roleIds) {
        requireSharingRight();
        List<Long> shared = roleIds == null ? List.of() : List.copyOf(new LinkedHashSet<>(roleIds));
        if (shared.size() > MAX_ROLES) {
            throw SbpReportErrors.rolesLimit(MAX_ROLES);
        }
        return inTransaction(userId, actor -> {
            Stored report = requireOwned(id, userId);
            if (report.revision() != revision) {
                throw Revisions.conflict();
            }
            if (!inUse(shared)) {
                throw SbpReportErrors.roleInvalid();
            }
            if (reports.touch(id, revision) == 0) {
                throw Revisions.conflict();
            }
            reports.replaceRoles(id, shared);
            return new Sharing(revision + 1, reports.roles(id));
        });
    }

    private static void requireSharingRight() {
        if (!SecurityContext.hasPermission("md.settings", "update")) {
            throw new ApiException(ErrorCode.FORBIDDEN);
        }
    }

    /** The roles in use a person holds: a report shared with one of them opens for the person. */
    private List<Long> rolesOf(long userId) {
        List<Long> held = new ArrayList<>();
        for (Long roleId : users.getUserRoleIds(userId)) {
            if (roleId != null && roles.active(roleId)) {
                held.add(roleId);
            }
        }
        return held;
    }

    /** Every one of the roles is there and in use. */
    private boolean inUse(List<Long> roleIds) {
        for (long roleId : roleIds) {
            if (!roles.active(roleId)) {
                return false;
            }
        }
        return true;
    }

    private Stored requireOwned(long id, long userId) {
        Stored report = reports.find(id, userId, rolesOf(userId)).orElseThrow(SbpReportErrors::notFound);
        if (report.ownerId() != userId) {
            throw SbpReportErrors.notOwner();
        }
        return report;
    }

    private static ReportItem item(Stored report, long userId) {
        return new ReportItem(
                report.id(),
                report.name(),
                report.ownerId() == userId,
                report.shared(),
                report.ownerName(),
                report.modifiedAt());
    }

    private static ReportView view(Stored report, long userId) {
        return new ReportView(
                report.id(),
                report.name(),
                report.spec(),
                report.format(),
                report.ownerId() == userId,
                report.shared(),
                report.ownerName(),
                report.revision());
    }

    private static @Nullable Long before(@Nullable String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(cursor.strip());
        } catch (NumberFormatException notNumber) {
            RuntimeException error = SbpReportErrors.cursorInvalid();
            error.addSuppressed(notNumber);
            throw error;
        }
    }

    private interface Write<T> {
        T run(AuditActor actor);
    }

    private <T> T inTransaction(long userId, Write<T> write) {
        return Objects.requireNonNull(tx.execute(status -> {
            AuditActor actor = actors.user(userId);
            actors.apply(actor);
            return write.run(actor);
        }));
    }
}
