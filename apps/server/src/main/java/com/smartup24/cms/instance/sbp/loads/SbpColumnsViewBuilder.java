package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRole;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Sheet;
import com.smartup24.cms.instance.sbp.loads.SbpColumnsViews.BookOption;
import com.smartup24.cms.instance.sbp.loads.SbpColumnsViews.ColumnsView;
import com.smartup24.cms.instance.sbp.loads.SbpColumnsViews.Conflict;
import com.smartup24.cms.instance.sbp.loads.SbpColumnsViews.KindOption;
import com.smartup24.cms.instance.sbp.loads.SbpColumnsViews.MeasuresView;
import com.smartup24.cms.instance.sbp.loads.SbpColumnsViews.RoleOption;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Prepared;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Puts the answer of the step of columns together: the columns, the conflicts and the options to choose from. */
public final class SbpColumnsViewBuilder {

    private SbpColumnsViewBuilder() {}

    static ColumnsView view(
            long loadId,
            long revision,
            boolean changed,
            List<Column> columns,
            @Nullable Integer chosen,
            Sheet sheet,
            SbpBooks books,
            MeasuresView measures) {
        Prepared prepared = SbpTotals.prepare(columns, sheet);
        int cuts = prepared.cuts().size();
        int cut = cuts == 0 ? 0 : Math.min(Math.max(1, chosen == null ? 1 : chosen), cuts);
        Map<String, Integer> empty = new LinkedHashMap<>();
        for (Column column : columns) {
            if (column.hidden() || !column.link()) {
                continue;
            }
            int count = 0;
            for (SbpTotals.Row row : prepared.data()) {
                if (!row.total()
                        && (cut == 0 || row.cut() == cut)
                        && sheet.at(row.rowNo() - 1, column.index()) == null) {
                    count++;
                }
            }
            empty.put(column.letters(), count);
        }
        return new ColumnsView(
                loadId,
                revision,
                changed,
                columns,
                prepared.rows(),
                prepared.totals(),
                prepared.cuts(),
                cut,
                empty,
                conflicts(columns, books),
                options(books),
                measures.lines(),
                measures.options());
    }

    /** None: columns that point at one book under one name are one field of reports. */
    static List<Conflict> conflicts(List<Column> columns, SbpBooks books) {
        return List.of();
    }

    static List<BookOption> options(SbpBooks books) {
        List<BookOption> options = new ArrayList<>();
        for (Book book : books.all()) {
            List<Book> family = books.family(book);
            List<RoleOption> roles = new ArrayList<>();
            for (Book member : family) {
                for (BookRole role : member.roles()) {
                    roles.add(new RoleOption(role.id(), role.name()));
                }
            }
            options.add(new BookOption(
                    book.id(),
                    book.name(),
                    SbpBooks.fieldName(book),
                    true,
                    roles,
                    family.stream().map(Book::id).toList(),
                    SbpBookNames.kinds(book).stream()
                            .map(col -> new KindOption(col.key(), col.name()))
                            .toList()));
        }
        return options;
    }
}
