package com.smartup24.cms.instance.sbp;

/** Constants of the sbp module. */
public final class SbpPref {

    public static final String FORM_REFS = "sbp.refs";
    public static final String ACTION_VIEW = "view";
    public static final String ACTION_CREATE = "create";
    public static final String ACTION_EDIT = "edit";
    public static final String ACTION_ARCHIVE = "archive";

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
