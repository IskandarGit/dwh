package com.smartup24.cms.instance.sbp;

/** Constants of the sbp module. */
public final class SbpPref {

    public static final String FORM_REFS = "sbp.refs";
    public static final String ACTION_VIEW = "view";
    public static final String ACTION_CREATE = "create";
    public static final String ACTION_EDIT = "edit";
    public static final String ACTION_ARCHIVE = "archive";

    /** The rights of data loads: "view" and "edit" of {@link #FORM_LOADS}. */
    public static final String FORM_LOADS = "sbp.loads";

    /** The header of a sheet is looked for, and may be set, within this many first rows. */
    public static final int HEADER_WINDOW_ROWS = 500;

    /** A header is at most this many rows tall. */
    public static final int HEADER_MAX_ROWS = 20;

    /** How many rows under the header the screen of the header shows. */
    public static final int GRID_DATA_ROWS = 5;

    /** How many rows the screen shows while no header is set. */
    public static final int GRID_ROWS_NO_HEADER = 30;

    /** How many columns of a sheet the screen of the header shows at most. */
    public static final int GRID_MAX_COLUMNS = 200;

    /** A cell text longer than this is cut on the screen of the header. */
    public static final int GRID_CELL_CHARS = 40;

    /** How many different values of a column are shown as its examples. */
    public static final int COLUMN_EXAMPLES = 3;

    public static final int FILE_NAME_MAX = 500;

    /**
     * The name a person gives a column of a load: no longer than the name of a measure a report is asked by
     * ({@code SbpReportSpec}), or a measure so named could never be found.
     */
    public static final int COLUMN_NAME_LEN_MAX = 500;

    /** Limits of a reference book, the same as on its screen. */
    public static final int CODE_LEN_MAX = 50;

    public static final int NAME_LEN_MAX = 1000;
    public static final int TEXT_LEN_MAX = 1000;
    public static final int REF_NAME_MAX = 200;

    /** Rows of a book come a page at a time. */
    public static final int ROWS_DEFAULT_LIMIT = 200;

    public static final int ROWS_MAX_LIMIT = 1000;

    private SbpPref() {}
}
