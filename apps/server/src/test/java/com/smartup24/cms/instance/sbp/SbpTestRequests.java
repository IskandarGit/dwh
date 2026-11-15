package com.smartup24.cms.instance.sbp;

import com.smartup24.cms.instance.common.web.Revisions;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * Requests of the tests of module sbp. A change of a load, of a row of a book or of the roles of a book names the
 * revision it is made from; the tests that are not about revisions make a change as a screen that has just read
 * the record does — from the revision the record has now. A request that names no record of these (a load removed,
 * a role added) goes as it is.
 */
public final class SbpTestRequests {

    private static final Pattern LOAD = Pattern.compile("/sbp/loads/(\\d+)/");
    private static final Pattern ROW = Pattern.compile("/sbp/refs/\\d+/rows/(\\d+)");
    private static final Pattern ROLES = Pattern.compile("/sbp/refs/(\\d+)/roles");

    private SbpTestRequests() {}

    /** A PUT from the revision the record has now; a book itself names its revision in the body. */
    public static MockHttpServletRequestBuilder put(JdbcClient jdbc, String url) {
        return fromNow(jdbc, url, MockMvcRequestBuilders.put(url));
    }

    /** A POST from the revision the record has now: the rows of a load are loaded from the revision of the load. */
    public static MockHttpServletRequestBuilder post(JdbcClient jdbc, String url) {
        return fromNow(jdbc, url, MockMvcRequestBuilders.post(url));
    }

    /** A DELETE from the revision the record has now: a key of a load taken away, its columns reset. */
    public static MockHttpServletRequestBuilder delete(JdbcClient jdbc, String url) {
        return fromNow(jdbc, url, MockMvcRequestBuilders.delete(url));
    }

    private static MockHttpServletRequestBuilder fromNow(
            JdbcClient jdbc, String url, MockHttpServletRequestBuilder request) {
        String table = null;
        Matcher id = LOAD.matcher(url);
        if (id.find()) {
            table = "sbp_loads";
        } else if ((id = ROW.matcher(url)).find()) {
            table = "sbp_ref_rows";
        } else if ((id = ROLES.matcher(url)).find()) {
            table = "sbp_refs";
        }
        return table == null ? request : request.header(Revisions.IF_MATCH, Revisions.etag(revision(jdbc, table, id)));
    }

    /** The revision of a record; 0 for a record that does not exist, so that the answer is about the record. */
    private static long revision(JdbcClient jdbc, String table, Matcher id) {
        return jdbc.sql("select lock_version from " + table + " where id = :id")
                .param("id", Long.parseLong(id.group(1)))
                .query(Long.class)
                .optional()
                .orElse(0L);
    }
}
