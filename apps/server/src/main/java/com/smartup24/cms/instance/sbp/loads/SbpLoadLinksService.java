package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.common.actor.AuditActorContext;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRole;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Kind;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Link;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Target;
import com.smartup24.cms.instance.sbp.loads.SbpLinksViews.BookLink;
import com.smartup24.cms.instance.sbp.loads.SbpLinksViews.BookNode;
import com.smartup24.cms.instance.sbp.loads.SbpLinksViews.ColumnEdit;
import com.smartup24.cms.instance.sbp.loads.SbpLinksViews.ColumnLine;
import com.smartup24.cms.instance.sbp.loads.SbpLinksViews.FieldLine;
import com.smartup24.cms.instance.sbp.loads.SbpLinksViews.LinkEdit;
import com.smartup24.cms.instance.sbp.loads.SbpLinksViews.LinkLine;
import com.smartup24.cms.instance.sbp.loads.SbpLinksViews.LinksView;
import com.smartup24.cms.instance.sbp.loads.SbpLinksViews.TextLine;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository.Load;
import com.smartup24.cms.platform.api.actor.AuditActor;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The links of a loaded file to the reference books: a page of its own at the file. A column of the file that
 * points at a book is a field of reports under the name a person gives it; from the book of the column a person
 * marks the links that lead further on — to the book a link column of that book points at, and from there on, step
 * by step — and names the book each marked way ends at: that is a field too. A step that only leads on needs no
 * name; the last marked step of a way does. Reports show the fields of the file and what is tied here, nothing
 * else: the program ties nothing by itself. What is tied is kept for the form of the file — every loaded file of
 * the same form takes it, and so does a file with the same header that is brought later.
 */
@Service
public class SbpLoadLinksService {

    /** How many links further on a column keeps at most, and how many steps a link has at most. */
    static final int LINKS_MAX = 50;

    static final int HOPS_MAX = 8;

    private static final int PAGE = 500;

    private final SbpLoadRepository loads;
    private final SbpLoadService files;
    private final SbpLoadColumnsService columns;
    private final SbpLoadForms forms;
    private final SbpFieldNames names;
    private final AuditActorContext actors;
    private final TransactionTemplate tx;

    public SbpLoadLinksService(
            SbpLoadRepository loads,
            SbpLoadService files,
            SbpLoadColumnsService columns,
            SbpLoadForms forms,
            SbpFieldNames names,
            AuditActorContext actors,
            TransactionTemplate tx) {
        this.loads = loads;
        this.files = files;
        this.columns = columns;
        this.forms = forms;
        this.names = names;
        this.actors = actors;
        this.tx = tx;
    }

    public LinksView get(long id) {
        Load load = loaded(id);
        return view(load, stored(load), columns.books());
    }

    /**
     * Keeps the names of the fields and the links further on, from the revision the load was read at, for every
     * loaded file of its form and for the memory of its header.
     */
    public LinksView change(long id, @Nullable List<ColumnEdit> edits, long revision, long userId) {
        Load load = loaded(id);
        List<ColumnEdit> wanted = edits == null ? List.of() : edits;
        tx.executeWithoutResult(status -> {
            AuditActor actor = actors.user(userId);
            actors.apply(actor);
            SbpBooks books = columns.books();
            Map<String, Column> changed = new HashMap<>();
            List<Column> after = new ArrayList<>();
            Map<String, ColumnEdit> byLetters = byLetters(wanted);
            for (Column column : stored(load)) {
                ColumnEdit edit = byLetters.remove(column.letters());
                if (edit == null) {
                    after.add(column);
                    continue;
                }
                Column tied = edit.inReports() != null ? marked(column, edit) : tied(column, edit, books, actor.name());
                changed.put(column.letters(), tied);
                after.add(tied);
            }
            if (!byLetters.isEmpty()) {
                throw SbpLoadErrors.columnUnknown(byLetters.keySet().iterator().next());
            }
            // The loads of the form are held in one order — by their numbers — before any of them is written: two
            // people who keep the links of two files of one form at once wait for each other, neither is refused.
            List<Long> held =
                    new ArrayList<>(sameForm(load).stream().map(Load::id).toList());
            held.add(id);
            held.stream().sorted().forEach(loads::lock);
            SbpLoadErrors.saved(loads.remark(id, after, revision, actor.name()));
            forms.remember(after, actor.name());
            spread(load, changed, actor.name());
        });
        return get(id);
    }

    /** The edits by the letters of their columns; two edits of one column are refused. */
    private static Map<String, ColumnEdit> byLetters(List<ColumnEdit> wanted) {
        Set<String> seen = new HashSet<>();
        Map<String, ColumnEdit> byLetters = new HashMap<>();
        for (ColumnEdit edit : wanted) {
            String letters = edit.letters() == null ? "" : edit.letters().strip();
            if (!seen.add(letters)) {
                throw SbpLoadErrors.columnSettingInvalid(letters);
            }
            byLetters.put(letters, edit);
        }
        return byLetters;
    }

    /** The other loaded files of the form take the links and the marks of the columns that were changed. */
    private void spread(Load load, Map<String, Column> changed, String actor) {
        for (Load other : sameForm(load)) {
            List<Column> theirs = stored(other);
            List<Column> turned = new ArrayList<>();
            boolean any = false;
            for (Column column : theirs) {
                Column tied = changed.get(column.letters());
                Target mine = Target.of(column.role());
                Target same = tied == null ? null : Target.of(tied.role());
                boolean fits = tied != null
                        && !column.hidden()
                        && mine != null
                        && same != null
                        && mine.bookId() == same.bookId();
                boolean text = tied != null && !column.hidden() && text(column) && text(tied);
                turned.add(
                        fits
                                ? column.linked(tied.role(), tied.linksOrNone())
                                : text ? column.reporting(tied.reported()) : column);
                any |= fits || text;
            }
            if (any) {
                SbpLoadErrors.saved(loads.remark(other.id(), turned, other.revision(), actor));
            }
        }
    }

    private Load loaded(long id) {
        Load load = files.require(id);
        if (load.draft()) {
            throw SbpLoadErrors.notLoaded();
        }
        return load;
    }

    private static List<Column> stored(Load load) {
        List<Column> stored = load.columns();
        return stored == null ? List.of() : stored;
    }

    /** The other loaded files of the form of a load. */
    private List<Load> sameForm(Load load) {
        Long formNo = load.formNo();
        List<Load> out = new ArrayList<>();
        if (formNo == null) {
            return out;
        }
        Long before = null;
        while (true) {
            List<Load> page = loads.page(before, PAGE);
            for (Load other : page) {
                if (!other.draft() && other.id() != load.id() && formNo.equals(other.formNo())) {
                    out.add(other);
                }
            }
            if (page.size() < PAGE) {
                return out;
            }
            before = page.getLast().id();
        }
    }

    private static boolean text(Column column) {
        return column.role().equals(SbpColumns.ROLE_TEXT);
    }

    /** A text column marked, or not, as a field of reports; any other column cannot be marked so. */
    private static Column marked(Column column, ColumnEdit edit) {
        if (column.hidden() || !text(column) || edit.field() != null || edit.links() != null) {
            throw SbpLoadErrors.columnSettingInvalid(column.letters());
        }
        return column.reporting(Boolean.TRUE.equals(edit.inReports()));
    }

    /** A column with the name of its field and its links as a person left them, checked against the books. */
    private Column tied(Column column, ColumnEdit edit, SbpBooks books, String actor) {
        Target target = column.hidden() ? null : Target.of(column.role());
        Book first = target == null ? null : books.book(target.bookId());
        if (target == null || first == null) {
            throw SbpLoadErrors.columnNotLink(column.letters());
        }
        long roleId =
                edit.field() == null ? target.roleId() : names.id(first.id(), edit.field(), column.letters(), actor);
        String role = SbpColumns.ROLE_REF + first.id() + (roleId == 0 ? "" : ":" + roleId);
        List<LinkEdit> wanted = edit.links();
        if (wanted == null) {
            return column.linked(role, column.linksOrNone());
        }
        if (wanted.size() > LINKS_MAX) {
            throw SbpLoadErrors.columnSettingInvalid(column.letters());
        }
        List<Link> links = new ArrayList<>();
        Set<List<String>> ways = new HashSet<>();
        for (LinkEdit link : wanted) {
            List<String> hops = new ArrayList<>();
            for (String hop : link.hops() == null ? List.<String>of() : link.hops()) {
                if (hop == null || hops.size() > HOPS_MAX) {
                    throw SbpLoadErrors.columnSettingInvalid(column.letters());
                }
                hops.add(hop);
            }
            Book end = SbpLinkSteps.end(first, hops, books);
            if (end == null || hops.size() > HOPS_MAX || !ways.add(hops)) {
                throw SbpLoadErrors.columnSettingInvalid(column.letters());
            }
            if (SbpLinkSteps.repeatsOwnStep(first, hops, books)) {
                throw SbpLoadErrors.linkStepRepeated(column.letters(), SbpLinkSteps.wayWords(first, hops, books));
            }
            String name = link.name() == null ? "" : SbpSheet.clean(link.name());
            if (name.isEmpty()) {
                throw SbpLoadErrors.linkNameRequired(column.letters(), SbpLinkSteps.wayWords(first, hops, books));
            }
            links.add(new Link(List.copyOf(hops), end.id(), names.id(end.id(), name, column.letters(), actor)));
        }
        // The links stand as the page draws them — by the order of the link columns of the books, a way before the
        // ways that go on from it: of two ways under one name a row takes the upper one first.
        links.sort((one, other) -> SbpLinkSteps.compare(
                SbpLinkSteps.places(first, one.hops(), books), SbpLinkSteps.places(first, other.hops(), books)));
        return column.linked(role, links);
    }

    private LinksView view(Load load, List<Column> stored, SbpBooks books) {
        Map<Long, String> roleNames = roleNames(books);
        List<ColumnLine> lines = new ArrayList<>();
        List<TextLine> texts = new ArrayList<>();
        Map<String, FieldLine> fields = new java.util.LinkedHashMap<>();
        for (Column column : SbpCheck.loaded(stored)) {
            Target target = Target.of(column.role());
            Book first = target == null ? null : books.book(target.bookId());
            String head = column.letters() + " «" + column.name() + "»";
            if (target == null || first == null) {
                if (text(column) && !column.name().isBlank()) {
                    texts.add(new TextLine(column.letters(), column.name(), column.reported()));
                    if (column.reported()) {
                        SbpLinkSteps.way(fields, "t:" + SbpText.normName(column.name()), column.name(), "", head);
                    }
                }
                continue;
            }
            String field = SbpLinkSteps.name(first, target.roleId(), roleNames);
            SbpLinkSteps.way(fields, first.id() + ":" + target.roleId(), field, first.name(), head);
            List<LinkLine> links = new ArrayList<>();
            for (Link link : column.linksOrNone()) {
                Book end = SbpLinkSteps.end(first, link.hops(), books);
                if (end == null || end.id() != link.bookId()) {
                    continue;
                }
                String name = SbpLinkSteps.name(end, link.roleId(), roleNames);
                links.add(new LinkLine(link.hops(), name));
                SbpLinkSteps.way(
                        fields,
                        end.id() + ":" + link.roleId(),
                        name,
                        end.name(),
                        head + " → " + SbpLinkSteps.wayWords(first, link.hops(), books));
            }
            lines.add(new ColumnLine(column.letters(), column.name(), first.id(), field, links));
        }
        return new LinksView(
                load.id(),
                load.revision(),
                load.fileName(),
                Objects.requireNonNullElse(load.sheet(), ""),
                sameForm(load).size() + 1,
                lines,
                texts,
                nodes(books),
                List.copyOf(fields.values()));
    }

    /** The names of the roles of every book by their ids. */
    private static Map<Long, String> roleNames(SbpBooks books) {
        Map<Long, String> roleNames = new HashMap<>();
        for (Book book : books.all()) {
            for (BookRole role : book.roles()) {
                roleNames.put(role.id(), role.name());
            }
        }
        return roleNames;
    }

    /** Every book with the names it is given and the links that lead from it to other books. */
    private static List<BookNode> nodes(SbpBooks books) {
        List<BookNode> nodes = new ArrayList<>();
        for (Book book : books.all()) {
            List<String> given = new ArrayList<>();
            given.add(SbpBooks.fieldName(book));
            book.roles().forEach(role -> given.add(role.name()));
            List<BookLink> links = new ArrayList<>();
            for (BookCol col : book.cols()) {
                Long target = col.target();
                if (col.kind() == Kind.REF && target != null && books.book(target) != null) {
                    links.add(new BookLink(col.key(), col.name(), target));
                }
            }
            nodes.add(new BookNode(book.id(), book.name(), given.getFirst(), given, links));
        }
        return nodes;
    }
}
