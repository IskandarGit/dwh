package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.core.error.ErrorCode;
import com.smartup24.cms.instance.common.error.ApiException;
import java.util.List;
import java.util.Map;

/** The errors of reports: one catalog key {@code error.sbp.<name>} per reason, shown on the screen as it is. */
public final class SbpReportErrors {

    private SbpReportErrors() {}

    public static ApiException notFound() {
        return ApiException.notFound(ErrorCode.NOT_FOUND, "error.sbp.report_not_found");
    }

    public static ApiException nameRequired() {
        return ApiException.validation("error.sbp.report_name_required", Map.of(), List.of());
    }

    public static ApiException nameTooLong(int max) {
        return ApiException.validation("error.sbp.report_name_too_long", Map.of("len", max), List.of());
    }

    public static ApiException notOwner() {
        return ApiException.forbidden("error.sbp.report_not_owner");
    }

    public static ApiException rolesLimit(int max) {
        return ApiException.validation("error.sbp.report_roles_limit", Map.of("max", max), List.of());
    }

    public static ApiException roleInvalid() {
        return ApiException.validation("error.sbp.report_role_invalid", Map.of(), List.of());
    }

    public static ApiException limitRange(int max) {
        return ApiException.validation("error.sbp.report_limit_range", Map.of("max", max), List.of());
    }

    public static ApiException cursorInvalid() {
        return ApiException.validation("error.sbp.report_cursor_invalid", Map.of(), List.of());
    }

    public static ApiException ownerInvalid() {
        return ApiException.validation("error.sbp.report_owner_invalid", Map.of(), List.of());
    }

    public static ApiException cellNotFound() {
        return ApiException.notFound(ErrorCode.NOT_FOUND, "error.sbp.report_cell_not_found");
    }

    public static ApiException countGone() {
        return ApiException.notFound(ErrorCode.NOT_FOUND, "error.sbp.report_count_gone");
    }

    public static ApiException nothingToExport() {
        return ApiException.validation("error.sbp.report_nothing_to_export", Map.of(), List.of());
    }

    public static ApiException formatNameRequired() {
        return ApiException.validation("error.sbp.report_format_name_required", Map.of(), List.of());
    }

    public static ApiException formatNameTooLong(int max) {
        return ApiException.validation("error.sbp.report_format_name_too_long", Map.of("len", max), List.of());
    }

    public static ApiException formatNotFound() {
        return ApiException.notFound(ErrorCode.NOT_FOUND, "error.sbp.report_format_not_found");
    }

    public static ApiException formatsLimit(int max) {
        return ApiException.validation("error.sbp.report_formats_limit", Map.of("max", max), List.of());
    }
}
