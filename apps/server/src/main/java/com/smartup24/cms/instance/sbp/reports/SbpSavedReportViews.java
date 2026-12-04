package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.reports.SbpFormatParts.Format;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Result;
import com.smartup24.cms.instance.sbp.reports.SbpReportRepository.Stored;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Field;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Spec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** What the saved reports answer with: a line of the list, a report, who it is shared with, a file to download. */
public final class SbpSavedReportViews {

    private SbpSavedReportViews() {}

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

    static String fileName(String name) {
        return name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").strip();
    }

    static String token(String key) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of()
                    .formatHex(digest.digest(key.getBytes(StandardCharsets.UTF_8)))
                    .substring(0, SbpReportService.TOKEN_CHARS);
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("SHA-256 is not available", missing);
        }
    }

    static ReportItem item(Stored report, long userId) {
        return new ReportItem(
                report.id(),
                report.name(),
                report.ownerId() == userId,
                report.shared(),
                report.ownerName(),
                report.modifiedAt());
    }

    static ReportView view(Stored report, long userId) {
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

    static @Nullable Long before(@Nullable String cursor) {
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
}
