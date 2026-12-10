package com.smartup24.cms.instance.sbp.refs;

import com.smartup24.cms.core.error.ErrorCode;
import com.smartup24.cms.core.error.FieldErrorItem;
import com.smartup24.cms.instance.common.error.ApiException;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The errors of reference books: one catalog key {@code error.sbp.<name>} per reason. */
public final class SbpRefErrors {

    private static final String PREFIX = "error.sbp.";

    private SbpRefErrors() {}

    /** A reason on one field; {@code name} is the tail of the catalog key and, in capitals, the code. */
    public static FieldErrorItem field(String field, String name, Map<String, ?> params) {
        return FieldErrorItem.keyed(field, name.toUpperCase(Locale.ROOT), PREFIX + name, params);
    }

    public static FieldErrorItem field(String field, String name) {
        return field(field, name, Map.of());
    }

    public static ApiException refInvalid(List<FieldErrorItem> errors) {
        return ApiException.validation("error.sbp.ref_invalid", errors);
    }

    public static ApiException rowInvalid(List<FieldErrorItem> errors) {
        return ApiException.validation("error.sbp.row_invalid", errors);
    }

    public static ApiException refNotFound() {
        return ApiException.notFound(ErrorCode.NOT_FOUND, "error.sbp.ref_not_found");
    }

    public static ApiException rowNotFound() {
        return ApiException.notFound(ErrorCode.NOT_FOUND, "error.sbp.row_not_found");
    }

    public static ApiException stale() {
        return ApiException.conflict(ErrorCode.CONFLICT, "error.sbp.stale_version");
    }

    public static ApiException archived() {
        return ApiException.conflict(ErrorCode.CONFLICT, "error.sbp.ref_archived");
    }

    /** Another piece of work is changing reference books for too long to wait for it: the person comes again. */
    public static ApiException busy() {
        return ApiException.conflict(ErrorCode.CONFLICT, "error.sbp.refs_busy");
    }

    /** A book that other books point at may not be archived. */
    public static ApiException refInUse(Map<String, ?> params) {
        return ApiException.conflict(ErrorCode.CONFLICT, "error.sbp.ref_in_use", params);
    }

    /** A row that rows of other books point at may not be removed. */
    public static ApiException rowInUse(Map<String, ?> params) {
        return ApiException.conflict(ErrorCode.CONFLICT, "error.sbp.row_in_use", params);
    }

    public static ApiException roleInvalid(List<FieldErrorItem> errors) {
        return ApiException.validation("error.sbp.role_invalid", errors);
    }

    public static ApiException roleNotFound() {
        return ApiException.notFound(ErrorCode.NOT_FOUND, "error.sbp.role_not_found");
    }

    /** The main role of a book is renamed, never removed. */
    public static ApiException roleMainKept() {
        return ApiException.conflict(ErrorCode.CONFLICT, "error.sbp.role_main_kept");
    }

    /** A sheet that cannot be loaded at all; {@code name} is the tail of the catalog key. */
    public static ApiException importRefused(String name, Map<String, ?> params) {
        return ApiException.validation(PREFIX + name, params, List.of());
    }
}
