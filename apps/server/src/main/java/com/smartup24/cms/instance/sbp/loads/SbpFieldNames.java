package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Ref;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Role;
import com.smartup24.cms.instance.sbp.refs.SbpRefRepository;
import com.smartup24.cms.instance.sbp.refs.SbpRefRoleRepository;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * The names of the fields of reports. A field is a reference book under a name a person writes where a file is
 * tied to the book: at a column of the file, or at a link that leads to the book from another one. The names are
 * kept at the book, one per spelling whatever the case, so the name written once is offered the next time and the
 * same name in another file is the same field. A field a person gave no name is named as its book.
 */
@Component
public class SbpFieldNames {

    /** How long a name of a field is at most. */
    public static final int NAME_MAX = 60;

    /** The number of the field that is named as its book. */
    public static final long AS_BOOK = 0;

    private final SbpRefRepository refs;
    private final SbpRefRoleRepository names;

    public SbpFieldNames(SbpRefRepository refs, SbpRefRoleRepository names) {
        this.refs = refs;
        this.names = names;
    }

    /**
     * The number of the name of a field of a book: of the name already kept at the book, else of a new one kept
     * now. An empty name and the name of the book itself are the field named as the book.
     *
     * @param letters the column of the file the name is written at, for the message of an error
     * @param actor who writes the name; a new name is kept as made by them
     */
    public long id(long bookId, @Nullable String name, String letters, String actor) {
        Ref book = refs.find(bookId)
                .filter(ref -> !ref.archived())
                .orElseThrow(() -> SbpLoadErrors.columnRoleInvalid(letters));
        String clean = name == null ? "" : SbpSheet.clean(name);
        if (clean.length() > NAME_MAX) {
            throw SbpLoadErrors.fieldNameTooLong(letters, NAME_MAX);
        }
        String own = SbpText.trim(book.mainRole());
        if (clean.isEmpty() || same(clean, own.isEmpty() ? book.name() : own)) {
            return AS_BOOK;
        }
        for (Role kept : names.list(bookId)) {
            if (same(clean, kept.name())) {
                return kept.id();
            }
        }
        long id = names.insertOrFind(bookId, clean, actor);
        names.touch(bookId, actor);
        return id;
    }

    private static boolean same(String one, String other) {
        return one.toLowerCase(Locale.ROOT).equals(other.strip().toLowerCase(Locale.ROOT));
    }
}
