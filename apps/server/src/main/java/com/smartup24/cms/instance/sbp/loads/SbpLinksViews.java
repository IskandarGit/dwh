package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.common.web.Revisioned;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** What the page of the links of a load answers with and takes. */
public final class SbpLinksViews {

    private SbpLinksViews() {}

    /**
     * A link further on, as the page shows it.
     *
     * @param hops the keys of the link columns walked, from the book of the column of the file on
     * @param name the name of the field the way ends with
     */
    public record LinkLine(List<String> hops, String name) {}

    /**
     * A column of the file that points at a book.
     *
     * @param name the name of the column in the file
     * @param field the name of the field of reports the column is
     */
    public record ColumnLine(String letters, String name, long bookId, String field, List<LinkLine> links) {}

    /** A link column of a book: the book it points at. */
    public record BookLink(String key, String name, long target) {}

    /**
     * A book the file is tied to, or may be tied to.
     *
     * @param fieldName the name of the field the book is when a person gives it no other
     * @param names the names already given to fields of the book, the one above first
     * @param links the link columns of the book
     */
    public record BookNode(long id, String name, String fieldName, List<String> names, List<BookLink> links) {}

    /**
     * A text column of the file: a person marks the ones that are fields of reports.
     *
     * @param name the name of the column in reports
     */
    public record TextLine(String letters, String name, boolean inReports) {}

    /**
     * A field of reports the file has.
     *
     * @param book the name of its book; empty — a text column of the file, a field as it is
     * @param ways how the file reaches it, in words, in the order a row tries them
     */
    public record FieldLine(String name, String book, List<String> ways) {}

    /**
     * @param revision the revision of the load: a change of the links names it
     * @param forms how many loaded files of the same form take the links with this one
     */
    public record LinksView(
            long loadId,
            long revision,
            String fileName,
            String sheet,
            int forms,
            List<ColumnLine> columns,
            List<TextLine> texts,
            List<BookNode> books,
            List<FieldLine> fields)
            implements Revisioned {}

    /** A link further on as a person left it. */
    public record LinkEdit(
            @Nullable List<String> hops, @Nullable String name) {}

    /**
     * A column of the file as a person left it on the page.
     *
     * @param field the name of the field the column is; null — as it was, empty — as the book is named
     * @param links the links further on, all of them; null — as they were
     * @param inReports a text column: whether it is a field of reports; null — as it was
     */
    public record ColumnEdit(
            @Nullable String letters,
            @Nullable String field,
            @Nullable List<LinkEdit> links,
            @Nullable Boolean inReports) {}
}
