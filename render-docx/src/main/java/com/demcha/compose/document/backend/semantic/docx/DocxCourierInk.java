package com.demcha.compose.document.backend.semantic.docx;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFHeaderFooter;
import org.apache.xmlbeans.XmlCursor;
import org.apache.xmlbeans.XmlObject;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Keeps the underscores and the tails of Courier's letters inside the exact lines they are written on.
 *
 * <p>The page sets the PDF's own Courier, whose underscore ends an eighth of its size below the
 * baseline. No Windows machine has that face: Word draws a run that names it in Courier New, whose
 * underscore lies more than twice as deep, and a line written at the page's height keeps a fifth of
 * it under the baseline. Word cuts a line's ink off at the line's foot — on screen always, and in its
 * PDF too where the cell is shaded — so {@code page_count} read as {@code page count}, and the tails
 * of g, p and y lost their last third of a point.</p>
 *
 * <p>Both are kept by the text's position, and the lines stay where they are and as far apart as
 * the page sets them:</p>
 * <ul>
 *   <li>an underscore whose ink passes the line's foot is a run of its own, raised to where the
 *       page draws it. It names Courier New, the face its raise is reckoned for, so that a machine
 *       that has a Courier of its own does not raise one that lies high already;</li>
 *   <li>a paragraph set all in Courier is raised by the half point its tails need, with every such
 *       paragraph it stands among, so that lines of code keep one distance — and only where the
 *       room above the lines takes it. In a cell that is kept whole the paragraphs are lowered as
 *       much again, out of the space under them, and stand where the page sets them; elsewhere
 *       they stand that half point high, as a line moved down could be the one that no longer fits
 *       its page.</li>
 * </ul>
 *
 * <p>Reckoned from Courier New's outlines, for its upright faces and for its slanted ones, which
 * reach as far. It works on the document's XML alone and goes last, when nothing reads the runs by
 * what they hold any more.</p>
 *
 * @author Artem Demchyshyn
 */
final class DocxCourierInk {

    /** The family the page's Courier is written as. */
    static final String COURIER = "Courier";
    private static final String COURIER_NEW = "Courier New";
    private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String PARAGRAPHS = "declare namespace w='" + W + "' .//w:p";
    private static final double POINT_TO_TWIP = 20;
    private static final double HALF_POINTS_PER_POINT = 2;
    /** How far under the baseline the page's Courier ends its underscore, bold or not, in ems. */
    private static final double PAGE_UNDERSCORE_FOOT = 0.125;
    /** Ink past a line's edge by less than this is not seen to be missing, in points. */
    private static final double UNSEEN = 0.15;

    /**
     * How far Courier New's ink reaches from the baseline, in ems.
     *
     * @param underscoreFoot how far below the underscore ends
     * @param tail           how far below g, j, p, q and y end
     * @param ascender       how far above b, d, l and the brackets end
     */
    private record Reach(double underscoreFoot, double tail, double ascender) {
        static final Reach REGULAR = new Reach(0.2739, 0.188, 0.613);
        static final Reach BOLD = new Reach(0.3003, 0.209, 0.633);
    }

    /** The family and the size of a run that states neither. */
    private final String defaultFamily;
    private final double defaultSize;
    /** How many lines the page set a paragraph on, by the paragraph as written. */
    private final Map<XmlObject, Integer> lineCounts;

    /**
     * @param defaultFamily the family the document's Normal style names, or {@code null}
     * @param defaultSize   its size in points, or 0
     * @param lineCounts    how many lines the page set a paragraph on, for those it is known of
     */
    DocxCourierInk(String defaultFamily, double defaultSize, IdentityHashMap<XmlObject, Integer> lineCounts) {
        this.defaultFamily = defaultFamily;
        this.defaultSize = defaultSize;
        this.lineCounts = lineCounts;
    }

    /** Keeps the ink of a written document's lines of Courier, its headers' and footers' among them. */
    void keepIn(XWPFDocument document) {
        keepIn(document.getDocument());
        for (org.apache.poi.ooxml.POIXMLDocumentPart part : document.getRelations()) {
            if (part instanceof XWPFHeaderFooter headerOrFooter) {
                keepIn(headerOrFooter._getHdrFtr());
            }
        }
    }

    private void keepIn(XmlObject part) {
        List<Written> found = new ArrayList<>();
        try (XmlCursor cursor = part.newCursor()) {
            cursor.selectPath(PARAGRAPHS);
            while (cursor.toNextSelection()) {
                XmlObject paragraph = cursor.getObject();
                Written written = read(paragraph);
                if (written != null) {
                    found.add(written);
                }
            }
        }
        Map<Node, Written> byNode = new IdentityHashMap<>();
        for (Written written : found) {
            byNode.put(written.element, written);
        }
        for (Written written : found) {
            Node before = elementBefore(written.element);
            if (written.allCourier && (before == null || !allCourier(byNode.get(before)))) {
                keepTheTails(blockFrom(written, byNode));
            }
        }
        for (Written written : found) {
            keepTheUnderscores(written);
        }
    }

    /**
     * Raises a block of paragraphs of Courier by the half points their letters' tails need, where
     * the room above every one of their lines takes it.
     */
    private void keepTheTails(List<Written> block) {
        long raise = 0;
        for (Written written : block) {
            double cut = written.size * written.reach.tail() - written.roomBelow();
            if (cut >= UNSEEN) {
                raise = Math.max(raise, (long) Math.ceil((cut - UNSEEN / 2) * HALF_POINTS_PER_POINT));
            }
        }
        if (raise == 0) {
            return;
        }
        double points = raise / HALF_POINTS_PER_POINT;
        for (int index = 0; index < block.size(); index++) {
            Written written = block.get(index);
            // What stands above a block's first line is another block's space or its cell's; a line
            // under another of its own paragraph has its own height alone.
            double room = written.line * DocxTextBands.BASELINE_SHARE + (written.oneLine ? written.before : 0);
            if (!(index == 0 && written.oneLine)
                && room - points < written.size * written.reach.ascender() - UNSEEN) {
                return;
            }
        }
        for (Written written : block) {
            for (Element run : written.runs) {
                raise(run, raise);
            }
            written.raised += points;
        }
        lowerInTheirCell(block, Math.round(points * POINT_TO_TWIP));
    }

    /**
     * Moves a block down its cell by {@code twips}, out of the space above what follows it or, where
     * nothing does, of the cell's bottom margin: only in a row of one cell that Word keeps whole,
     * which stays as tall as it was, so no line of it can come to stand on another page.
     */
    private static void lowerInTheirCell(List<Written> block, long twips) {
        Element first = block.get(0).element;
        Element last = block.get(block.size() - 1).element;
        if (!(first.getParentNode() instanceof Element cell) || !isNamed(cell, "tc")
            || !(cell.getParentNode() instanceof Element row) || children(row, "tc").size() != 1
            || !isOn(child(child(row, "trPr"), "cantSplit"))) {
            return;
        }
        Element under = elementAfter(last);
        Element from;
        String side;
        if (under == null) {
            from = child(child(child(cell, "tcPr"), "tcMar"), "bottom");
            side = "w";
        } else {
            from = isNamed(under, "p") ? child(child(under, "pPr"), "spacing") : null;
            side = "before";
        }
        long held = from == null ? 0 : number(from, side);
        if (held < twips) {
            return;
        }
        set(from, side, held - twips);
        if (under == null) {
            // Word adds the margins to the height a row is held at.
            Element height = child(child(row, "trPr"), "trHeight");
            if (height != null) {
                set(height, "val", number(height, "val") + twips);
            }
        }
        Element spacing = child(child(first, "pPr"), "spacing");
        set(spacing, "before", number(spacing, "before") + twips);
    }

    /** Raises the underscores whose ink passes a paragraph's lines' foot to where the page draws them. */
    private void keepTheUnderscores(Written written) {
        for (Element run : written.runs) {
            Element properties = child(run, "rPr");
            if (!isCourier(properties) || !holdsAnUnderscore(run) || isUnderlined(properties)) {
                continue;
            }
            double size = sizeOf(properties);
            Reach reach = reachOf(properties);
            // Where the run stands already, this pass's own raise in it: one lowered has less room.
            Element position = child(properties, "position");
            double moved = position == null ? 0 : number(position, "val") / HALF_POINTS_PER_POINT;
            double cut = size * reach.underscoreFoot() - written.roomBelow() - moved;
            if (cut < UNSEEN) {
                continue;
            }
            double toThePages = size * (reach.underscoreFoot() - PAGE_UNDERSCORE_FOOT) - written.raised;
            setApart(run, Math.max(Math.round(toThePages * HALF_POINTS_PER_POINT),
                    (long) Math.ceil(cut * HALF_POINTS_PER_POINT)));
        }
    }

    /** Writes a run again as the runs its underscores cut it into, those raised by {@code halfPoints}. */
    private static void setApart(Element run, long halfPoints) {
        Node paragraph = run.getParentNode();
        Element properties = child(run, "rPr");
        Element piece = null;
        boolean pieceRaised = false;
        List<Element> parts = new ArrayList<>();
        for (Element part = firstChild(run); part != null; part = elementAfter(part)) {
            if (part != properties) {
                parts.add(part);
            }
        }
        for (Element part : parts) {
            for (String text : isNamed(part, "t") ? pieces(textOf(part)) : java.util.Collections.singletonList((String) null)) {
                boolean raised = text != null && text.charAt(0) == '_';
                if (piece == null || raised != pieceRaised) {
                    piece = (Element) run.cloneNode(false);
                    if (properties != null) {
                        piece.appendChild(properties.cloneNode(true));
                    }
                    paragraph.insertBefore(piece, run);
                    pieceRaised = raised;
                    if (raised) {
                        nameCourierNew(piece);
                        raise(piece, halfPoints);
                    }
                }
                Element written = (Element) part.cloneNode(text == null);
                if (text != null) {
                    written.setAttributeNS("http://www.w3.org/XML/1998/namespace", "xml:space", "preserve");
                    written.appendChild(written.getOwnerDocument().createTextNode(text));
                }
                piece.appendChild(written);
            }
        }
        paragraph.removeChild(run);
    }

    private static boolean holdsAnUnderscore(Element run) {
        return children(run, "t").stream().anyMatch(text -> textOf(text).contains("_"));
    }

    /** An element's text; the XML's own implementation has no {@code getTextContent}. */
    private static String textOf(Element element) {
        StringBuilder text = new StringBuilder();
        for (Node node = element.getFirstChild(); node != null; node = node.getNextSibling()) {
            text.append(node.getNodeValue() == null ? "" : node.getNodeValue());
        }
        return text.toString();
    }

    /** A text cut before and after each stretch of underscores; the text itself, if empty. */
    private static List<String> pieces(String text) {
        List<String> pieces = new ArrayList<>();
        int start = 0;
        for (int index = 1; index < text.length(); index++) {
            if ((text.charAt(index) == '_') != (text.charAt(index - 1) == '_')) {
                pieces.add(text.substring(start, index));
                start = index;
            }
        }
        if (!text.isEmpty()) {
            pieces.add(text.substring(start));
        }
        return pieces;
    }

    private static void nameCourierNew(Element run) {
        Element properties = properties(run);
        Element fonts = child(properties, "rFonts");
        if (fonts == null) {
            fonts = create(properties, "rFonts");
            properties.insertBefore(fonts, properties.getFirstChild());
        }
        for (String slot : new String[]{"ascii", "hAnsi", "cs", "eastAsia"}) {
            fonts.setAttributeNS(W, "w:" + slot, COURIER_NEW);
        }
    }

    private static void raise(Element run, long halfPoints) {
        Element properties = properties(run);
        Element position = child(properties, "position");
        long held = 0;
        if (position == null) {
            position = create(properties, "position");
            // The schema's order: before the size.
            properties.insertBefore(position, child(properties, "sz"));
        } else {
            held = number(position, "val");
        }
        set(position, "val", held + halfPoints);
    }

    private static Element properties(Element run) {
        Element properties = child(run, "rPr");
        if (properties == null) {
            properties = create(run, "rPr");
            run.insertBefore(properties, run.getFirstChild());
        }
        return properties;
    }

    private static Element create(Element beside, String name) {
        return beside.getOwnerDocument().createElementNS(W, "w:" + name);
    }

    /** The paragraphs of Courier from one on, each right under the one before. */
    private static List<Written> blockFrom(Written first, Map<Node, Written> byNode) {
        List<Written> block = new ArrayList<>();
        for (Written next = first; allCourier(next); next = byNode.get(elementAfter(next.element))) {
            block.add(next);
        }
        return block;
    }

    private static boolean allCourier(Written written) {
        return written != null && written.allCourier;
    }

    /** A paragraph written at an exact height with text in Courier, or {@code null} for any other. */
    private Written read(XmlObject paragraph) {
        XmlObject spacing = DocxXmlChildren.first(paragraph, name("pPr"), name("spacing"));
        if (spacing == null || !"exact".equals(attribute(spacing, "lineRule"))) {
            return null;
        }
        List<XmlObject> runs = new ArrayList<>(DocxXmlChildren.path(paragraph, name("r")));
        runs.addAll(DocxXmlChildren.path(paragraph, name("hyperlink"), name("r")));
        boolean courier = false;
        for (XmlObject run : runs) {
            XmlObject fonts = DocxXmlChildren.first(run, name("rPr"), name("rFonts"));
            courier |= COURIER.equals(fonts == null ? defaultFamily : attribute(fonts, "ascii"));
        }
        if (!courier) {
            return null;
        }
        Written written = new Written((Element) paragraph.getDomNode());
        Element space = (Element) spacing.getDomNode();
        written.line = number(space, "line") / POINT_TO_TWIP;
        if (written.line <= 0) {
            return null;
        }
        written.before = number(space, "before") / POINT_TO_TWIP;
        written.oneLine = Integer.valueOf(1).equals(lineCounts.get(paragraph));
        written.allCourier = true;
        for (XmlObject typed : runs) {
            Element run = (Element) typed.getDomNode();
            Element properties = child(run, "rPr");
            boolean text = false;
            boolean other = false;
            for (Element part = firstChild(run); part != null; part = elementAfter(part)) {
                text |= isNamed(part, "t");
                other |= !isNamed(part, "t") && !isNamed(part, "br") && !isNamed(part, "rPr");
            }
            written.runs.add(run);
            if (!text && !other) {
                continue;
            }
            // A picture, a tab or a run already moved off its baseline is not read here.
            written.allCourier &= !other && isCourier(properties) && child(properties, "position") == null
                                  && child(properties, "vertAlign") == null;
            written.size = Math.max(written.size, sizeOf(properties));
            if (reachOf(properties) == Reach.BOLD) {
                written.reach = Reach.BOLD;
            }
        }
        return written;
    }

    private boolean isCourier(Element properties) {
        Element fonts = child(properties, "rFonts");
        return COURIER.equals(fonts == null ? defaultFamily : fonts.getAttributeNS(W, "ascii"));
    }

    private double sizeOf(Element properties) {
        Element size = child(properties, "sz");
        return size == null ? defaultSize : number(size, "val") / HALF_POINTS_PER_POINT;
    }

    private static Reach reachOf(Element properties) {
        return isOn(child(properties, "b")) ? Reach.BOLD : Reach.REGULAR;
    }

    private static boolean isUnderlined(Element properties) {
        Element underline = child(properties, "u");
        return underline != null && !"none".equals(underline.getAttributeNS(W, "val"));
    }

    private static boolean isOn(Element property) {
        return property != null && !List.of("0", "false", "off").contains(property.getAttributeNS(W, "val"));
    }

    private static javax.xml.namespace.QName name(String local) {
        return new javax.xml.namespace.QName(W, local);
    }

    private static String attribute(XmlObject element, String local) {
        try (XmlCursor cursor = element.newCursor()) {
            return cursor.getAttributeText(name(local));
        }
    }

    private static boolean isNamed(Node node, String local) {
        return local.equals(node.getLocalName()) && W.equals(node.getNamespaceURI());
    }

    private static List<Element> children(Element parent, String local) {
        List<Element> found = new ArrayList<>();
        for (Element next = firstChild(parent); next != null; next = elementAfter(next)) {
            if (isNamed(next, local)) {
                found.add(next);
            }
        }
        return found;
    }

    /** The first child of that name, or {@code null} where there is none, or no parent. */
    private static Element child(Element parent, String local) {
        for (Element next = parent == null ? null : firstChild(parent); next != null; next = elementAfter(next)) {
            if (isNamed(next, local)) {
                return next;
            }
        }
        return null;
    }

    private static Element firstChild(Element parent) {
        Node child = parent.getFirstChild();
        return child == null || child instanceof Element ? (Element) child : elementAfter(child);
    }

    private static Element elementAfter(Node node) {
        Node next = node.getNextSibling();
        while (next != null && !(next instanceof Element)) {
            next = next.getNextSibling();
        }
        return (Element) next;
    }

    private static Node elementBefore(Node node) {
        Node previous = node.getPreviousSibling();
        while (previous != null && !(previous instanceof Element)) {
            previous = previous.getPreviousSibling();
        }
        return previous;
    }

    /** A number an element holds, 0 where it holds none. */
    private static long number(Element element, String local) {
        try {
            return Long.parseLong(element.getAttributeNS(W, local).trim());
        } catch (NumberFormatException notANumber) {
            return 0;
        }
    }

    private static void set(Element element, String local, long value) {
        element.setAttributeNS(W, "w:" + local, Long.toString(value));
    }

    /** A paragraph written at an exact height, as this reads it. */
    private static final class Written {
        private final Element element;
        private final List<Element> runs = new ArrayList<>();
        private double line;
        private double before;
        private double size;
        private double raised;
        private boolean oneLine;
        private boolean allCourier;
        private Reach reach = Reach.REGULAR;

        private Written(Element element) {
            this.element = element;
        }

        /** How far under its baseline a line of it reaches, in points. */
        private double roomBelow() {
            return line * (1 - DocxTextBands.BASELINE_SHARE);
        }
    }
}
