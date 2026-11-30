package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.core.error.ErrorCode;
import com.smartup24.cms.instance.common.error.ApiException;
import com.smartup24.cms.instance.common.web.Revisions;
import java.util.List;
import java.util.Map;

/** The errors of data loads: one catalog key {@code error.sbp.<name>} per reason, shown on the screen as it is. */
public final class SbpLoadErrors {

    private SbpLoadErrors() {}

    public static ApiException notFound() {
        return ApiException.notFound(ErrorCode.NOT_FOUND, "error.sbp.load_not_found");
    }

    public static ApiException fileRequired() {
        return ApiException.validation("error.sbp.load_file_required", Map.of(), List.of());
    }

    public static ApiException notXlsx() {
        return ApiException.validation("error.sbp.load_not_xlsx", Map.of(), List.of());
    }

    public static ApiException fileNameTooLong(int max) {
        return ApiException.validation("error.sbp.load_file_name_too_long", Map.of("len", max), List.of());
    }

    public static ApiException unreadable() {
        return ApiException.validation("error.sbp.load_unreadable", Map.of(), List.of());
    }

    public static ApiException noSheets() {
        return ApiException.validation("error.sbp.load_no_sheets", Map.of(), List.of());
    }

    public static ApiException sheetMissing(String sheet) {
        return ApiException.validation("error.sbp.load_sheet_missing", Map.of("sheet", sheet), List.of());
    }

    public static ApiException sheetEmpty(String sheet) {
        return ApiException.validation("error.sbp.load_sheet_empty", Map.of("sheet", sheet), List.of());
    }

    public static ApiException sheetRequired() {
        return ApiException.validation("error.sbp.load_sheet_required", Map.of(), List.of());
    }

    public static ApiException headerCellInvalid(String cell) {
        return ApiException.validation("error.sbp.load_header_cell_invalid", Map.of("cell", cell), List.of());
    }

    public static ApiException headerLastRowInvalid(int first) {
        return ApiException.validation("error.sbp.load_header_last_row_invalid", Map.of("first", first), List.of());
    }

    public static ApiException headerTooTall(int max) {
        return ApiException.validation("error.sbp.load_header_too_tall", Map.of("max", max), List.of());
    }

    public static ApiException headerTooLow(int max) {
        return ApiException.validation("error.sbp.load_header_too_low", Map.of("max", max), List.of());
    }

    public static ApiException headerOutside(String lastCell) {
        return ApiException.validation("error.sbp.load_header_outside", Map.of("last", lastCell), List.of());
    }

    public static ApiException headerNoNames(String cell, int last) {
        return ApiException.validation(
                "error.sbp.load_header_no_names", Map.of("cell", cell, "last", last), List.of());
    }

    public static ApiException headerRequired() {
        return ApiException.validation("error.sbp.load_header_required", Map.of(), List.of());
    }

    public static ApiException columnUnknown(String letters) {
        return ApiException.validation("error.sbp.load_column_unknown", Map.of("col", letters), List.of());
    }

    public static ApiException columnRoleInvalid(String letters) {
        return ApiException.validation("error.sbp.load_column_role_invalid", Map.of("col", letters), List.of());
    }

    public static ApiException columnNotLink(String letters) {
        return ApiException.validation("error.sbp.load_column_not_link", Map.of("col", letters), List.of());
    }

    public static ApiException columnSettingInvalid(String letters) {
        return ApiException.validation("error.sbp.load_column_setting_invalid", Map.of("col", letters), List.of());
    }

    public static ApiException columnNameTooLong(String letters, int max) {
        return ApiException.validation(
                "error.sbp.load_column_name_too_long", Map.of("col", letters, "len", max), List.of());
    }

    public static ApiException fieldNameTooLong(String letters, int max) {
        return ApiException.validation(
                "error.sbp.load_field_name_too_long", Map.of("col", letters, "len", max), List.of());
    }

    public static ApiException linkNameRequired(String letters, String way) {
        return ApiException.validation(
                "error.sbp.load_link_name_required", Map.of("col", letters, "way", way), List.of());
    }

    public static ApiException linkStepRepeated(String letters, String way) {
        return ApiException.validation(
                "error.sbp.load_link_step_repeated", Map.of("col", letters, "way", way), List.of());
    }

    public static ApiException cutInvalid(int max) {
        return ApiException.validation("error.sbp.load_cut_invalid", Map.of("max", max), List.of());
    }

    public static ApiException alreadyLoaded() {
        return ApiException.validation("error.sbp.load_already_loaded", Map.of(), List.of());
    }

    public static ApiException nothingToLoad() {
        return ApiException.validation("error.sbp.load_nothing_to_load", Map.of(), List.of());
    }

    public static ApiException rolesConflict(String letters) {
        return ApiException.validation("error.sbp.load_roles_conflict", Map.of("cols", letters), List.of());
    }

    public static ApiException periodInvalid() {
        return ApiException.validation("error.sbp.load_period_invalid", Map.of(), List.of());
    }

    public static ApiException originMissing() {
        return ApiException.validation("error.sbp.load_origin_missing", Map.of(), List.of());
    }

    public static ApiException manyReplacing(int count) {
        return ApiException.validation("error.sbp.load_many_replacing", Map.of("n", count), List.of());
    }

    public static ApiException notLoaded() {
        return ApiException.validation("error.sbp.load_not_loaded", Map.of(), List.of());
    }

    public static ApiException keyBookMissing() {
        return ApiException.validation("error.sbp.load_key_book_missing", Map.of(), List.of());
    }

    public static ApiException keyRowMissing(String code) {
        return ApiException.validation("error.sbp.load_key_row_missing", Map.of("code", code), List.of());
    }

    public static ApiException noRejected() {
        return ApiException.validation("error.sbp.load_no_rejected", Map.of(), List.of());
    }

    public static ApiException cursorInvalid() {
        return ApiException.validation("error.sbp.cursor_invalid", Map.of(), List.of());
    }

    /** A change that matched no row was made from a revision that is no longer the load's (409). */
    public static void saved(int rows) {
        if (rows == 0) {
            throw Revisions.conflict();
        }
    }

    public static ApiException limitRange(int max) {
        return ApiException.validation("error.sbp.limit_range", Map.of("max", max), List.of());
    }
}
