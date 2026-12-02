package com.smartup24.cms.instance.sbp.reports;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.xml.parsers.DocumentBuilderFactory;
import org.jspecify.annotations.Nullable;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * The first sheet of an Excel file as a test reads it: every cell with its value and with the style its number
 * points at — the font, the fill, the lines, the format of a number, the place of the text — and the widths of
 * the columns, the heights of the rows, the joined cells and what is kept in place.
 */
final class SbpXlsxSheet {

    /** A line of a cell: its kind ("thin", "medium") and its colour, six signs; null — no line. */
    record Edge(@Nullable String style, @Nullable String color) {

        static final Edge NONE = new Edge(null, null);
    }

    /**
     * The style of a cell.
     *
     * @param color the colour of the text, six signs; "000000" when none is set
     * @param fill the colour of the cell, six signs; null — no fill
     * @param format the format of a number; "General" when none is set
     */
    record Style(
            String font,
            double size,
            boolean bold,
            boolean italic,
            String color,
            @Nullable String fill,
            String format,
            @Nullable String align,
            boolean wrap,
            int indent,
            Edge left,
            Edge right,
            Edge top,
            Edge bottom) {}

    /**
     * A cell.
     *
     * @param text the text of a cell of text; null — the cell holds a number or nothing
     * @param number the number of a cell; null — the cell holds a text or nothing
     */
    record Cell(@Nullable String text, @Nullable Double number, Style style) {}

    private static final String MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String GENERAL = "General";
    private static final String BLACK = "000000";
    private static final int RGB = 6;

    private final Map<String, Cell> cells = new HashMap<>();
    private final Map<Integer, Double> heights = new HashMap<>();
    private final List<Double> widths = new ArrayList<>();
    private final List<String> merges = new ArrayList<>();
    private int frozenCols;
    private int frozenRows;

    private SbpXlsxSheet() {}

    static SbpXlsxSheet read(Path file) throws Exception {
        SbpXlsxSheet sheet = new SbpXlsxSheet();
        try (ZipFile zip = new ZipFile(file.toFile())) {
            List<Style> styles = styles(document(zip, "xl/styles.xml"));
            List<String> shared = shared(zip);
            sheet.fill(document(zip, "xl/worksheets/sheet1.xml"), styles, shared);
        }
        return sheet;
    }

    Cell cell(String ref) {
        Cell cell = cells.get(ref);
        if (cell == null) {
            throw new AssertionError("The sheet has no cell " + ref);
        }
        return cell;
    }

    boolean has(String ref) {
        return cells.containsKey(ref);
    }

    Map<String, Cell> cells() {
        return cells;
    }

    /** The height of a row, from 1, in points. */
    double height(int row) {
        Double height = heights.get(row);
        if (height == null) {
            throw new AssertionError("The row " + row + " has no height of its own");
        }
        return height;
    }

    /** The widths of the columns, in characters. */
    List<Double> widths() {
        return widths;
    }

    List<String> merges() {
        return merges;
    }

    int frozenCols() {
        return frozenCols;
    }

    int frozenRows() {
        return frozenRows;
    }

    private void fill(Document doc, List<Style> styles, List<String> shared) {
        for (Element col : all(doc, "col")) {
            for (int at = Integer.parseInt(col.getAttribute("min"));
                    at <= Integer.parseInt(col.getAttribute("max"));
                    at++) {
                widths.add(Double.parseDouble(col.getAttribute("width")));
            }
        }
        for (Element row : all(doc, "row")) {
            if (row.hasAttribute("ht")) {
                heights.put(Integer.parseInt(row.getAttribute("r")), Double.parseDouble(row.getAttribute("ht")));
            }
        }
        for (Element c : all(doc, "c")) {
            Style style = styles.get(c.hasAttribute("s") ? Integer.parseInt(c.getAttribute("s")) : 0);
            Element value = child(c, "v");
            String raw = value == null ? null : value.getTextContent();
            String type = c.getAttribute("t");
            String text = null;
            Double number = null;
            if (raw != null && type.equals("s")) {
                text = shared.get(Integer.parseInt(raw));
            } else if (type.equals("inlineStr")) {
                text = c.getTextContent();
            } else if (raw != null) {
                number = Double.parseDouble(raw);
            }
            cells.put(c.getAttribute("r"), new Cell(text, number, style));
        }
        for (Element merge : all(doc, "mergeCell")) {
            merges.add(merge.getAttribute("ref"));
        }
        for (Element pane : all(doc, "pane")) {
            frozenCols = pane.hasAttribute("xSplit") ? Integer.parseInt(pane.getAttribute("xSplit")) : 0;
            frozenRows = pane.hasAttribute("ySplit") ? Integer.parseInt(pane.getAttribute("ySplit")) : 0;
        }
    }

    private static List<String> shared(ZipFile zip) throws Exception {
        List<String> texts = new ArrayList<>();
        if (zip.getEntry("xl/sharedStrings.xml") == null) {
            return texts;
        }
        for (Element item : all(document(zip, "xl/sharedStrings.xml"), "si")) {
            texts.add(item.getTextContent());
        }
        return texts;
    }

    private static List<Style> styles(Document doc) {
        Map<String, String> formats = new HashMap<>();
        for (Element format : all(doc, "numFmt")) {
            formats.put(format.getAttribute("numFmtId"), format.getAttribute("formatCode"));
        }
        List<Element> fonts = under(doc, "fonts", "font");
        List<Element> fills = under(doc, "fills", "fill");
        List<Element> borders = under(doc, "borders", "border");
        List<Style> styles = new ArrayList<>();
        for (Element xf : under(doc, "cellXfs", "xf")) {
            Element font = fonts.get(number(xf, "fontId"));
            Element fill = child(fills.get(number(xf, "fillId")), "patternFill");
            Element border = borders.get(number(xf, "borderId"));
            Element alignment = child(xf, "alignment");
            Element fillColor = fill == null ? null : child(fill, "fgColor");
            boolean solid = fill != null && fill.getAttribute("patternType").equals("solid");
            styles.add(new Style(
                    attribute(child(font, "name"), "val", ""),
                    Double.parseDouble(attribute(child(font, "sz"), "val", "0")),
                    child(font, "b") != null,
                    child(font, "i") != null,
                    rgb(attribute(child(font, "color"), "rgb", BLACK)),
                    solid && fillColor != null ? rgb(fillColor.getAttribute("rgb")) : null,
                    formats.getOrDefault(xf.getAttribute("numFmtId"), GENERAL),
                    alignment == null || !alignment.hasAttribute("horizontal")
                            ? null
                            : alignment.getAttribute("horizontal"),
                    alignment != null && alignment.getAttribute("wrapText").equals("true"),
                    alignment == null || !alignment.hasAttribute("indent") ? 0 : number(alignment, "indent"),
                    edge(border, "left"),
                    edge(border, "right"),
                    edge(border, "top"),
                    edge(border, "bottom")));
        }
        return styles;
    }

    private static Edge edge(Element border, String side) {
        Element line = child(border, side);
        if (line == null || !line.hasAttribute("style")) {
            return Edge.NONE;
        }
        return new Edge(line.getAttribute("style"), rgb(attribute(child(line, "color"), "rgb", BLACK)));
    }

    /** A colour without its transparency: the last six signs. */
    private static String rgb(String color) {
        return color.length() > RGB ? color.substring(color.length() - RGB) : color;
    }

    private static int number(Element element, String attribute) {
        return element.hasAttribute(attribute) ? Integer.parseInt(element.getAttribute(attribute)) : 0;
    }

    private static String attribute(@Nullable Element element, String name, String byDefault) {
        return element == null || !element.hasAttribute(name) ? byDefault : element.getAttribute(name);
    }

    private static Document document(ZipFile zip, String name) throws Exception {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null) {
            throw new AssertionError("The file has no part " + name);
        }
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        try (InputStream content = zip.getInputStream(entry)) {
            return factory.newDocumentBuilder().parse(content);
        }
    }

    private static List<Element> all(Document doc, String tag) {
        return list(doc.getElementsByTagNameNS(MAIN, tag));
    }

    /** The children of the first element with the tag of the parent. */
    private static List<Element> under(Document doc, String parent, String tag) {
        NodeList parents = doc.getElementsByTagNameNS(MAIN, parent);
        List<Element> found = new ArrayList<>();
        if (parents.getLength() == 0) {
            return found;
        }
        for (Node node = parents.item(0).getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && element.getLocalName().equals(tag)) {
                found.add(element);
            }
        }
        return found;
    }

    private static @Nullable Element child(@Nullable Element parent, String tag) {
        if (parent == null) {
            return null;
        }
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && element.getLocalName().equals(tag)) {
                return element;
            }
        }
        return null;
    }

    private static List<Element> list(NodeList nodes) {
        List<Element> elements = new ArrayList<>();
        for (int at = 0; at < nodes.getLength(); at++) {
            elements.add((Element) nodes.item(at));
        }
        return elements;
    }
}
