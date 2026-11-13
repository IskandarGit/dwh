package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpSheet.Merge;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.jspecify.annotations.Nullable;

/**
 * The merged areas of a sheet of an xlsx workbook. The reader of rows does not give them, so they are read from the
 * part of the sheet itself: the workbook is found by the relationships of the package, the sheet by the
 * relationships of the workbook.
 */
final class SbpSheetMerges {

    private static final String ROOT_RELS = "_rels/.rels";
    private static final String OFFICE_DOCUMENT = "/officeDocument";
    private static final Pattern AREA = Pattern.compile("\\$?([A-Z]{1,3})\\$?(\\d{1,7})");

    private SbpSheetMerges() {}

    /** The parts of the package could not be followed to the sheet. */
    static final class SheetPartMissing extends IOException {
        private static final long serialVersionUID = 1L;

        SheetPartMissing(String detail) {
            super(detail);
        }
    }

    /**
     * @param relationId the relationship id of the sheet in the workbook
     * @param rowLimit areas that start at this row (from 0) or below are left out
     */
    static List<Merge> read(Path file, String relationId, int rowLimit) throws IOException {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            String workbook = target(zip, ROOT_RELS, "", relation -> relation.type.endsWith(OFFICE_DOCUMENT))
                    .orElseThrow(() -> new SheetPartMissing("no workbook in " + ROOT_RELS));
            int slash = workbook.lastIndexOf('/');
            String folder = slash < 0 ? "" : workbook.substring(0, slash + 1);
            String rels = folder + "_rels/" + workbook.substring(slash + 1) + ".rels";
            String sheet = target(zip, rels, folder, relation -> relation.id.equals(relationId))
                    .orElseThrow(() -> new SheetPartMissing("no sheet " + relationId + " in " + rels));
            ZipEntry part = zip.getEntry(sheet);
            if (part == null) {
                throw new SheetPartMissing("no part " + sheet);
            }
            try (InputStream content = zip.getInputStream(part)) {
                return merges(content, rowLimit);
            }
        } catch (XMLStreamException malformed) {
            throw new IOException("A part of the workbook is not well-formed XML", malformed);
        }
    }

    private record Relation(String id, String type, String target) {}

    /** The part the first matching relationship of {@code rels} points at, as a path inside the package. */
    private static Optional<String> target(ZipFile zip, String rels, String folder, Predicate<Relation> wanted)
            throws IOException, XMLStreamException {
        ZipEntry entry = zip.getEntry(rels);
        if (entry == null) {
            return Optional.empty();
        }
        try (InputStream content = zip.getInputStream(entry)) {
            XMLStreamReader xml = factory().createXMLStreamReader(content);
            try {
                while (xml.hasNext()) {
                    if (xml.next() != XMLStreamConstants.START_ELEMENT
                            || !"Relationship".equals(xml.getLocalName())) {
                        continue;
                    }
                    Relation relation = new Relation(
                            text(xml.getAttributeValue(null, "Id")),
                            text(xml.getAttributeValue(null, "Type")),
                            text(xml.getAttributeValue(null, "Target")));
                    if (wanted.test(relation)) {
                        return Optional.of(resolve(folder, relation.target()));
                    }
                }
                return Optional.empty();
            } finally {
                xml.close();
            }
        }
    }

    private static String text(@Nullable String value) {
        return value == null ? "" : value;
    }

    /** A target that starts with a slash counts from the root of the package, any other from the folder. */
    private static String resolve(String folder, String target) {
        if (target.startsWith("/")) {
            return target.substring(1);
        }
        List<String> parts = new ArrayList<>(List.of((folder + target).split("/")));
        for (int at = 0; at < parts.size(); ) {
            if (parts.get(at).equals("..") && at > 0) {
                parts.remove(at);
                parts.remove(at - 1);
                at--;
            } else if (parts.get(at).equals(".") || parts.get(at).isEmpty()) {
                parts.remove(at);
            } else {
                at++;
            }
        }
        return String.join("/", parts);
    }

    private static List<Merge> merges(InputStream sheet, int rowLimit) throws XMLStreamException {
        List<Merge> merges = new ArrayList<>();
        XMLStreamReader xml = factory().createXMLStreamReader(sheet);
        try {
            while (xml.hasNext()) {
                if (xml.next() != XMLStreamConstants.START_ELEMENT || !"mergeCell".equals(xml.getLocalName())) {
                    continue;
                }
                Merge merge = area(text(xml.getAttributeValue(null, "ref")));
                if (merge != null && merge.firstRow() < rowLimit) {
                    merges.add(merge);
                }
            }
            return merges;
        } finally {
            xml.close();
        }
    }

    /** "B2:D4" as an area from 0; a text that is not an area gives null. */
    private static @Nullable Merge area(String ref) {
        String[] corners = ref.toUpperCase(Locale.ROOT).split(":");
        if (corners.length != 2) {
            return null;
        }
        Matcher first = AREA.matcher(corners[0]);
        Matcher last = AREA.matcher(corners[1]);
        if (!first.matches() || !last.matches()) {
            return null;
        }
        return new Merge(
                Integer.parseInt(first.group(2)) - 1,
                SbpSheet.columnIndex(first.group(1)),
                Integer.parseInt(last.group(2)) - 1,
                SbpSheet.columnIndex(last.group(1)));
    }

    /** No DTD and no outside entities: the workbook is a file a person brought. */
    private static XMLInputFactory factory() {
        XMLInputFactory factory = XMLInputFactory.newInstance();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        return factory;
    }
}
