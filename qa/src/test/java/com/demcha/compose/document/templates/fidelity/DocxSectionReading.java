package com.demcha.compose.document.templates.fidelity;

import com.demcha.compose.document.templates.fidelity.DocxPackageComparison.Entry;
import org.w3c.dom.Attr;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * The second section of a DOCX of two, read so that it reads the same in every document it is the
 * same in: one line for each element, for each text and for each thing a reference leads to.
 *
 * <p>What another section before it changes lawfully is read as what it means:</p>
 * <ul>
 *   <li>A reference is read as what it points to: a list's number as the definition's level in use,
 *       with its start and whether a list before the section counts on into it; a picture's as the
 *       picture's bytes; a link's as its target; a header's or footer's as that part's content, whose
 *       own references are read the same way.</li>
 *   <li>A number that only counts — a bookmark's, a drawing's, the one in a drawing's name — is read
 *       as its place in the order the section first uses them, so one used twice is still seen to be
 *       the same one. A drawing's or a bookmark's that the section before uses too is read as that.
 *       A drawing's height in the stack is read as its place among the section's.</li>
 *   <li>With {@link Runs#RESOLVED}, a run's font, size, colour and text fill are read as what an
 *       editor sets it in: from the document's defaults, the default paragraph style, the
 *       paragraph's own style and those it is based on, and the run, each over the one before; for a
 *       list's marker, from its level last. What none of them states is read as "unstated".</li>
 * </ul>
 *
 * <p>A reference, an id or a style this class has no reading for is refused with its place, and so is
 * a document that does not hold exactly two sections. The attributes of an element are read in the
 * order of their names, whatever order the file has them in. Passed over are the attributes of the
 * elements that only hold what is read here: a style, a list's definition, the root of a header or a
 * footer. So is the text between the elements of a text fill, which has none.</p>
 *
 * <p>What holds no character ({@link #holdsACharacter}) is read as written even then: no text shows
 * what it is set in. What the document has it set in is handed over beside the reading,
 * {@link #withoutACharacter()}, and held by {@link DocxDefaultTextRecord}.</p>
 */
final class DocxSectionReading {

    /** How the font, size, colour and text fill of runs are read. */
    enum Runs {
        /** As the run itself states them, which leaves out what it takes from a style. */
        AS_WRITTEN,
        /** As they come out once the document's styles are followed. */
        RESOLVED
    }

    /** The namespace of a Word document's own elements. */
    static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    /** What a property reads as that nothing in the document states. */
    static final String UNSTATED = "unstated";

    private static final String R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String WP = "http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing";
    private static final String A = "http://schemas.openxmlformats.org/drawingml/2006/main";
    private static final String PIC = "http://schemas.openxmlformats.org/drawingml/2006/picture";
    private static final String W14 = "http://schemas.microsoft.com/office/word/2010/wordml";
    /** What the namespaces of the older drawings start with, whose references have names of their own. */
    private static final String VML = "urn:schemas-microsoft-com:";

    /** The names of ids, an attribute's or that of an element whose value is one. */
    private static final Pattern AN_ID = Pattern.compile("[iI][dD]|.*[a-z0-9]I[dD]|.*spid|nsid|rsid.*");

    /** A name a drawing is given with a number that counts the drawings. */
    private static final Pattern COUNTED_NAME = Pattern.compile("(.*\\D)(\\d+)", Pattern.DOTALL);

    /** The fields that name nothing but the page they stand on. */
    private static final Set<String> PAGE_FIELDS = Set.of("PAGE", "NUMPAGES", "SECTIONPAGES");

    private static final List<String> FONT_SLOTS = List.of("ascii", "hAnsi", "cs", "eastAsia");
    private static final String SIZE = "size";
    private static final String COMPLEX_SIZE = "size of complex scripts";
    private static final String COLOUR = "colour";
    private static final String TEXT_FILL = "text fill";
    private static final String HALF_POINTS = " half-points";
    private static final String DRAWING = "drawing";
    private static final String BOOKMARK = "bookmark";

    /** What a run may hold and still hold no character: its properties, a drawing, a break. */
    private static final Set<String> NO_CHARACTERS = Set.of("rPr", "drawing", "br", "cr", "lastRenderedPageBreak");

    /**
     * One line of the reading.
     *
     * @param place where it was read, an element's place counted among its neighbours of that name
     * @param text  what it says, indented by how deep it stands
     */
    record Line(String place, String text) {
    }

    /**
     * A run or a paragraph's mark that holds no character, which is read as written.
     *
     * @param place      where the run or the mark stands
     * @param mark       whether it is a paragraph's mark, not a run
     * @param exact      whether its paragraph gives its lines an exact height, so that no size moves them
     * @param leaves     the properties it does not state itself, and so takes from the document
     * @param formatting what an editor sets it in, each property by its name
     */
    record WithoutACharacter(String place, boolean mark, boolean exact, Set<String> leaves,
                             Map<String, String> formatting) {

        /** Whether it takes its size from the document. */
        boolean leavesItsSize() {
            return leaves.contains(SIZE);
        }
    }

    /** A part of the package, with what its references lead to. */
    private record Part(String name, Element root, Map<String, Relationship> relationships) {
    }

    private record Relationship(String target, boolean external) {
    }

    /**
     * Where the reading is.
     *
     * @param part      the part being read, whose references are followed
     * @param paragraph the paragraph whose style and mark the text here follows, or null
     */
    private record At(Part part, Element paragraph, String place, int depth) {

        At within(String step) {
            return new At(part, paragraph, place + "/" + step, depth + 1);
        }

        At in(Element otherParagraph) {
            return new At(part, otherParagraph, place, depth);
        }

        At in(Part otherPart) {
            return new At(otherPart, null, place, depth);
        }
    }

    private final String document;
    private final Runs runs;
    private final Map<String, byte[]> bytes;
    private final Map<String, Part> parts = new HashMap<>();
    private final Element defaults;
    private final Map<String, Element> styles = new LinkedHashMap<>();
    private final Element defaultStyle;

    /** The list definitions the first section's lists use. */
    private final Set<String> definitionsBefore = new HashSet<>();
    private final Set<String> bookmarksBefore = new HashSet<>();
    /** The ids of the first section's drawings and bookmarks, which no other may have. */
    private final Map<String, Set<String>> idsBefore = Map.of(DRAWING, new HashSet<>(), BOOKMARK, new HashSet<>());
    /** The section's bookmarks: each name's id. */
    private final Map<String, String> bookmarks = new HashMap<>();
    /** The heights the section's drawings stand at in the stack, its headers' and footers' too. */
    private final List<Long> heights;

    /** For each thing that is counted, the numbers it was given, in the order first met. */
    private final Map<String, List<String>> counted = new HashMap<>();
    private final List<Line> lines = new ArrayList<>();
    private final List<WithoutACharacter> withoutACharacter = new ArrayList<>();
    private final Map<String, String> defaultText;

    private DocxSectionReading(String document, byte[] docx, Runs runs) throws IOException {
        this.document = document;
        this.runs = runs;
        this.bytes = parts(document, docx);
        Part body = part("word/document.xml");
        List<List<Element>> sections = sections(first(body.root(), "body"));
        List<Element> section = sections.get(1);

        Element styleSheet = part("word/styles.xml").root();
        this.defaults = first(styleSheet, "docDefaults");
        Element byDefault = null;
        for (Element style : elements(styleSheet, "style")) {
            styles.put(style.getAttributeNS(W, "styleId"), style);
            if (style.getAttributeNS(W, "type").equals("paragraph") && isOn(style.getAttributeNS(W, "default"))) {
                byDefault = style;
            }
        }
        this.defaultStyle = byDefault;

        for (Element root : withItsBands(body, sections.get(0))) {
            for (Element number : under(root, W, "numId")) {
                definitionOf(number.getAttributeNS(W, "val")).ifPresent(definitionsBefore::add);
            }
            under(root, W, "bookmarkStart").forEach(start -> {
                bookmarksBefore.add(start.getAttributeNS(W, "name"));
                idsBefore.get(BOOKMARK).add(start.getAttributeNS(W, "id"));
            });
            under(root, WP, "docPr").forEach(drawing -> idsBefore.get(DRAWING).add(drawing.getAttribute("id")));
        }
        for (Element root : section) {
            under(root, W, "bookmarkStart").forEach(start ->
                    bookmarks.put(start.getAttributeNS(W, "name"), start.getAttributeNS(W, "id")));
        }
        this.heights = heights(body, section);

        At inTheStyles = new At(body, null, "styles", 0);
        List<Element> ofEveryText = new ArrayList<>();
        ofEveryText.add(first(defaults, "rPrDefault", "rPr"));
        ofEveryText.add(first(defaultStyle, "rPr"));
        this.defaultText = Collections.unmodifiableMap(formatting(ofEveryText, inTheStyles));
        readTheDefaults(inTheStyles);
        readAll(section, new At(body, null, "section", 0));
    }

    /**
     * Reads the second section of a document.
     *
     * @param document what to call the document where it is refused
     * @param docx     its package, of exactly two sections
     * @param runs     how its runs are read
     */
    static DocxSectionReading ofTheSecond(String document, byte[] docx, Runs runs) throws IOException {
        return new DocxSectionReading(document, docx, runs);
    }

    List<Line> lines() {
        return Collections.unmodifiableList(lines);
    }

    /** The section's runs and marks that hold no character, as read with {@link Runs#RESOLVED}, in their order. */
    List<WithoutACharacter> withoutACharacter() {
        return Collections.unmodifiableList(withoutACharacter);
    }

    /** What the document sets a text in that states nothing itself and follows no style of its own. */
    Map<String, String> defaultText() {
        return defaultText;
    }

    /**
     * What a text is set in, as {@link #defaultText()} and {@link WithoutACharacter#formatting()} say it.
     *
     * @param font       the font of every script, or {@link #UNSTATED}
     * @param halfPoints twice the size, for both kinds of script
     * @param colour     the colour, six hexadecimal digits
     */
    static Map<String, String> textOf(String font, int halfPoints, String colour) {
        Map<String, String> text = unstated();
        FONT_SLOTS.forEach(slot -> text.put(font(slot), font));
        text.put(SIZE, halfPoints + HALF_POINTS);
        text.put(COMPLEX_SIZE, halfPoints + HALF_POINTS);
        text.put(COLOUR, "<w:color w:val=\"" + colour + "\">");
        return text;
    }

    /** Every property a text is set in, each stated by nothing. */
    static Map<String, String> unstated() {
        Map<String, String> text = new LinkedHashMap<>();
        FONT_SLOTS.forEach(slot -> text.put(font(slot), UNSTATED));
        List.of(SIZE, COMPLEX_SIZE, COLOUR, TEXT_FILL).forEach(property -> text.put(property, UNSTATED));
        return text;
    }

    /** The whole reading, a line under a line. */
    String text() {
        StringBuilder text = new StringBuilder();
        lines.forEach(line -> text.append(line.text()).append('\n'));
        return text.toString();
    }

    /**
     * The first place another reading differs from this one, with the text around it in both, or
     * nothing where the two are the same.
     */
    Optional<String> firstDifference(DocxSectionReading now) {
        String was = text();
        String is = now.text();
        if (was.equals(is)) {
            return Optional.empty();
        }
        int line = 0;
        while (line < lines.size() && line < now.lines.size()
               && lines.get(line).text().equals(now.lines.get(line).text())) {
            line++;
        }
        String place = line < now.lines.size() ? now.lines.get(line).place() : lines.get(line).place();
        return Optional.of(place + ": " + DocxPackageComparison.around(was.getBytes(StandardCharsets.UTF_8),
                is.getBytes(StandardCharsets.UTF_8)));
    }

    /** The parts of a package by name; refuses a package that holds a name twice. */
    static Map<String, byte[]> parts(String document, byte[] docx) throws IOException {
        Map<String, byte[]> parts = new LinkedHashMap<>();
        for (Entry entry : DocxPackageComparison.entries(document, docx)) {
            if (parts.put(entry.name(), entry.bytes()) != null) {
                throw new IllegalStateException(document + " holds " + entry.name() + " twice");
            }
        }
        return parts;
    }

    /** The root of an XML part. */
    static Element root(String part, byte[] xml) throws IOException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setCoalescing(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml)).getDocumentElement();
        } catch (ParserConfigurationException | SAXException unreadable) {
            throw new IOException(part + " cannot be read", unreadable);
        }
    }

    /** The elements directly in another. */
    static List<Element> elements(Element parent) {
        List<Element> elements = new ArrayList<>();
        if (parent != null) {
            for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (node instanceof Element element) {
                    elements.add(element);
                }
            }
        }
        return elements;
    }

    /** Word's own elements of a name directly in another. */
    static List<Element> elements(Element parent, String name) {
        return elements(parent).stream().filter(element -> is(element, W, name)).toList();
    }

    /** The first of Word's own elements down a path of names, or null where there is none. */
    static Element first(Element parent, String... path) {
        Element at = parent;
        for (String name : path) {
            List<Element> named = elements(at, name);
            if (named.isEmpty()) {
                return null;
            }
            at = named.get(0);
        }
        return at;
    }

    /** The elements of a name anywhere in another, itself included. */
    static List<Element> under(Element root, String namespace, String name) {
        List<Element> found = new ArrayList<>();
        if (is(root, namespace, name)) {
            found.add(root);
        }
        NodeList within = root.getElementsByTagNameNS(namespace, name);
        for (int i = 0; i < within.getLength(); i++) {
            found.add((Element) within.item(i));
        }
        return found;
    }

    /** Whether a paragraph's own properties give its lines an exact height. */
    static boolean isExact(Element paragraph) {
        Element spacing = first(paragraph, "pPr", "spacing");
        return spacing != null && spacing.getAttributeNS(W, "lineRule").equals("exact");
    }

    private static boolean is(Node node, String namespace, String name) {
        return namespace.equals(node.getNamespaceURI()) && name.equals(node.getLocalName());
    }

    private static boolean isOn(String value) {
        return value.equals("1") || value.equals("true") || value.equals("on");
    }

    /**
     * The body cut where a section's properties stand: on its last paragraph, or for the last
     * section at the end of the body. Counted by the structure, so a section is found whatever text
     * it holds.
     */
    private List<List<Element>> sections(Element body) {
        List<List<Element>> sections = new ArrayList<>();
        List<Element> open = new ArrayList<>();
        for (Element element : elements(body)) {
            open.add(element);
            if (is(element, W, "sectPr") || is(element, W, "p") && first(element, "pPr", "sectPr") != null) {
                sections.add(open);
                open = new ArrayList<>();
            }
        }
        int stated = under(body, W, "sectPr").size();
        if (!open.isEmpty() || sections.size() != 2 || stated != 2
            || !is(sections.get(1).get(sections.get(1).size() - 1), W, "sectPr")) {
            throw new IllegalStateException(document + " has to hold two sections and the last one's properties at its "
                                            + "end: it holds " + sections.size() + ", states the properties of "
                                            + stated + ", and " + open.size() + " elements stand after the last");
        }
        return sections;
    }

    /** The heights in the stack of every drawing of the section, its headers' and footers' included. */
    private List<Long> heights(Part body, List<Element> section) throws IOException {
        Set<Long> heights = new TreeSet<>();
        for (Element root : withItsBands(body, section)) {
            under(root, WP, "anchor").forEach(anchor -> heights.add(Long.valueOf(anchor.getAttribute("relativeHeight"))));
        }
        return List.copyOf(heights);
    }

    /** What a section holds in the body, and the headers and footers its properties name. */
    private List<Element> withItsBands(Part body, List<Element> section) throws IOException {
        List<Element> roots = new ArrayList<>(section);
        for (Element root : section) {
            List<Element> bands = new ArrayList<>(under(root, W, "headerReference"));
            bands.addAll(under(root, W, "footerReference"));
            for (Element band : bands) {
                roots.add(part(followed(band, band.getAttributeNS(R, "id"), body, "section").target()).root());
            }
        }
        return roots;
    }

    private void readAll(List<Element> elements, At at) throws IOException {
        Map<String, Integer> named = new HashMap<>();
        for (Element element : elements) {
            read(element, at.within(step(element, named)));
        }
    }

    private static String step(Element element, Map<String, Integer> named) {
        String name = element.getNodeName();
        return name + "[" + named.merge(name, 1, Integer::sum) + "]";
    }

    private void read(Element element, At at) throws IOException {
        boolean resolved = runs == Runs.RESOLVED;
        if (is(element, W, "p")) {
            line(at, tag(element, at));
            At paragraph = at.in(element);
            if (resolved) {
                readTheText(element, true, first(element, "pPr", "rPr"), paragraph.within("mark"));
            }
            readWithin(element, paragraph);
        } else if (is(element, W, "r")) {
            line(at, tag(element, at));
            if (resolved) {
                readTheText(element, false, first(element, "rPr"), at.within("formatting"));
            }
            readWithin(element, at);
        } else if (is(element, W, "rPr") && resolved) {
            // Read with the run or the paragraph it belongs to; anywhere else nobody has resolved it.
            if (!is(element.getParentNode(), W, "r")
                && !(is(element.getParentNode(), W, "pPr") && element.getParentNode().getParentNode() == at.paragraph())) {
                throw refused(at, "the run properties of a " + element.getParentNode().getNodeName()
                                  + " are not resolved here");
            }
        } else if (is(element, W, "pPr") && resolved && element.getParentNode() == at.paragraph()) {
            // The element itself says nothing, and a paragraph has one where only its mark needs it.
            readWithin(element, at);
        } else if (is(element, W, "pStyle")) {
            line(at, tag(element, at));
            readTheStyle(element.getAttributeNS(W, "val"), at);
        } else if (is(element, W, "rStyle") || is(element, W, "tblStyle")) {
            throw refused(at, "a " + element.getNodeName() + " is not followed here, and gives runs properties");
        } else if (is(element, W, "numPr")) {
            line(at, tag(element, at));
            readTheList(element, at);
        } else if (isBand(element)) {
            line(at, tag(element, at));
            Part band = part(followed(element, element.getAttributeNS(R, "id"), at.part(), at.place()).target());
            readWithin(band.root(), at.in(band));
        } else {
            line(at, tag(element, at));
            readWithin(element, at);
        }
    }

    /** What stands in an element: its elements, and its text where that is more than room between them. */
    private void readWithin(Element element, At at) throws IOException {
        boolean onlyText = elements(element).isEmpty();
        Map<String, Integer> named = new HashMap<>();
        for (Node node = element.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element child) {
                read(child, at.within(step(child, named)));
            } else if (node.getNodeType() == Node.TEXT_NODE) {
                String text = node.getNodeValue();
                if (onlyText || !text.isBlank()) {
                    line(at.within("text"), "\"" + (is(element, W, "instrText") ? field(text, at) : text) + "\"");
                }
            } else {
                throw refused(at, "a node that is neither an element nor text: " + node.getNodeName());
            }
        }
    }

    /** An element's name and attributes, each value that refers to something read as what it means. */
    private String tag(Element element, At at) throws IOException {
        refuseVml(element, at);
        StringBuilder tag = new StringBuilder("<").append(element.getNodeName());
        List<Attr> attributes = new ArrayList<>();
        NamedNodeMap all = element.getAttributes();
        for (int i = 0; i < all.getLength(); i++) {
            attributes.add((Attr) all.item(i));
        }
        attributes.sort(Comparator.comparing(Attr::getNodeName));
        for (Attr attribute : attributes) {
            refuseVml(attribute, at);
            if (!isADeclaration(attribute)) {
                tag.append(' ').append(attribute.getNodeName()).append("=\"").append(value(element, attribute, at))
                        .append('"');
            }
        }
        return tag.append('>').toString();
    }

    private void refuseVml(Node named, At at) {
        if (named.getNamespaceURI() != null && named.getNamespaceURI().startsWith(VML)) {
            throw refused(at, "a drawing in VML has no reading here: " + named.getNodeName());
        }
    }

    private static boolean isADeclaration(Attr attribute) {
        return XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(attribute.getNamespaceURI());
    }

    private String value(Element element, Attr attribute, At at) throws IOException {
        String name = attribute.getLocalName();
        String written = attribute.getValue();
        String namespace = attribute.getNamespaceURI();
        if (namespace != null && namespace.endsWith("/relationships")) {
            return target(element, attribute, at);
        }
        boolean drawing = is(element, WP, "docPr");
        boolean picture = is(element, PIC, "cNvPr");
        boolean bookmark = is(element, W, "bookmarkStart") || is(element, W, "bookmarkEnd");
        if (name.equals("id") && (drawing || picture || bookmark)) {
            return order(drawing ? DRAWING : picture ? "picture" : BOOKMARK, written);
        }
        if (name.equals("name") && is(element, W, "bookmarkStart") && bookmarksBefore.contains(written)) {
            return written + ", which the section before has too";
        }
        if (name.equals("name") && (drawing || picture)) {
            var number = COUNTED_NAME.matcher(written);
            return !number.matches() ? written
                    : number.group(1) + order("name of " + element.getParentNode().getNodeName() + " " + number.group(1),
                            number.group(2));
        }
        if (name.equals("relativeHeight") && is(element, WP, "anchor")) {
            return "number " + (heights.indexOf(Long.valueOf(written)) + 1) + " from the back";
        }
        if (name.equals("anchor") && is(element, W, "hyperlink")) {
            return written + ", " + bookmark(written);
        }
        if (name.equals("instr") && is(element, W, "fldSimple")) {
            return field(written, at);
        }
        if (AN_ID.matcher(name).matches() || name.equals("val") && AN_ID.matcher(element.getLocalName()).matches()) {
            throw refused(at, "the id " + attribute.getNodeName() + " of " + element.getNodeName()
                              + " has no reading here");
        }
        return written;
    }

    /** What a reference of the part leads to; refuses one this class does not know. */
    private String target(Element element, Attr attribute, At at) throws IOException {
        boolean id = R.equals(attribute.getNamespaceURI()) && attribute.getLocalName().equals("id");
        boolean link = id && (is(element, W, "hyperlink") || is(element, A, "hlinkClick"));
        boolean picture = R.equals(attribute.getNamespaceURI()) && attribute.getLocalName().equals("embed")
                          && is(element, A, "blip");
        if (!link && !picture && !(id && isBand(element))) {
            throw refused(at, "the reference " + attribute.getNodeName() + " of " + element.getNodeName()
                              + " has no reading here");
        }
        if (link) {
            Relationship relationship = relationship(attribute.getValue(), at.part(), at.place());
            return (relationship.external() ? "to " : "within the file to ") + relationship.target();
        }
        Relationship relationship = followed(element, attribute.getValue(), at.part(), at.place());
        if (!picture) {
            return "what follows";
        }
        byte[] pixels = bytes.get(relationship.target());
        if (pixels == null) {
            throw refused(at, "no part " + relationship.target());
        }
        return "a picture of " + pixels.length + " bytes, SHA-256 " + WordConversion.sha256(pixels);
    }

    private static boolean isBand(Element element) {
        return is(element, W, "headerReference") || is(element, W, "footerReference");
    }

    private Relationship relationship(String id, Part part, String place) {
        Relationship relationship = part.relationships().get(id);
        if (relationship == null) {
            throw new IllegalStateException(document + ", " + place + ": " + part.name() + " has no relationship \"" + id
                                            + "\"");
        }
        return relationship;
    }

    /** A relationship that has to lead to a part of the package. */
    private Relationship followed(Element element, String id, Part part, String place) {
        Relationship relationship = relationship(id, part, place);
        if (relationship.external()) {
            throw new IllegalStateException(document + ", " + place + ": " + element.getNodeName()
                                            + " leads out of the package, to " + relationship.target());
        }
        return relationship;
    }

    /**
     * A number that only counts, as its place in the order the section first uses its like. A
     * picture's own is not looked for in the section before: the export gives every picture set in a
     * line of text the same one, and it is the drawing around it that has to have its own.
     */
    private String order(String what, String number) {
        List<String> met = counted.computeIfAbsent(what, first -> new ArrayList<>());
        if (!met.contains(number)) {
            met.add(number);
        }
        return "#" + (met.indexOf(number) + 1)
               + (idsBefore.getOrDefault(what, Set.of()).contains(number) ? ", which the section before has too" : "");
    }

    /** Where a bookmark's name leads. */
    private String bookmark(String name) {
        if (bookmarks.containsKey(name)) {
            return "to bookmark " + order(BOOKMARK, bookmarks.get(name)) + " of this section";
        }
        return bookmarksBefore.contains(name) ? "to a bookmark of the section before" : "to no bookmark";
    }

    /** A field's code, with where it leads when it names a bookmark. */
    private String field(String code, At at) {
        String[] words = code.trim().split("\\s+");
        if (words[0].equals("PAGEREF") && words.length > 1) {
            return code + ", " + bookmark(words[1]);
        }
        if (!PAGE_FIELDS.contains(words[0])) {
            throw refused(at, "the field \"" + code + "\" has no reading here");
        }
        return code;
    }

    /**
     * What every paragraph of the document starts from beside the font, size, colour and text fill of
     * its runs: those are read with each run, where they matter. The default style's own name gives a
     * paragraph nothing and is left out where it is "Normal", so that a document with such a style and
     * one without any, which has no text to take one from, read alike where nothing else differs.
     */
    private void readTheDefaults(At at) throws IOException {
        for (Element property : elements(first(defaults, "pPrDefault"))) {
            read(property, at.within("defaults of paragraphs"));
        }
        readTheOthers(first(defaults, "rPrDefault", "rPr"), at.within("defaults of runs"));
        for (Element property : elements(defaultStyle)) {
            if (is(property, W, "rPr")) {
                readTheOthers(property, at.within("runs of the default style"));
            } else if (!is(property, W, "name") || !property.getAttributeNS(W, "val").equals("Normal")) {
                read(property, at.within("the default style"));
            }
        }
    }

    /** A paragraph's own style and those it is based on, without the default one ({@link #readTheDefaults}). */
    private void readTheStyle(String id, At at) throws IOException {
        for (Element style : chainOf(id, at)) {
            if (style == defaultStyle) {
                continue;
            }
            At inside = at.within("style " + style.getAttributeNS(W, "styleId"));
            line(inside, "the style " + style.getAttributeNS(W, "styleId"));
            for (Element property : elements(style)) {
                if (is(property, W, "rPr") && runs == Runs.RESOLVED) {
                    readTheOthers(property, inside);
                } else {
                    read(property, inside.within(property.getNodeName()));
                }
            }
        }
    }

    /** A style and those it is based on, the one furthest down first. */
    private List<Element> chainOf(String id, At at) {
        List<Element> chain = new ArrayList<>();
        for (String next = id; !next.isEmpty(); ) {
            Element style = styles.get(next);
            if (style == null || chain.contains(style)) {
                throw refused(at, "the style " + next + (style == null ? " is not in the document" : " is based on itself"));
            }
            chain.add(0, style);
            Element basedOn = first(style, "basedOn");
            next = basedOn == null ? "" : basedOn.getAttributeNS(W, "val");
        }
        return chain;
    }

    /** Where the text of the paragraph being read takes its formatting from before its own, the weakest first. */
    private List<Element> sourcesOf(At at) {
        if (at.paragraph() == null) {
            throw refused(at, "text that stands in no paragraph");
        }
        List<Element> sources = new ArrayList<>();
        sources.add(first(defaults, "rPrDefault", "rPr"));
        Element own = first(at.paragraph(), "pPr", "pStyle");
        List<Element> chain = own != null ? chainOf(own.getAttributeNS(W, "val"), at)
                : defaultStyle == null ? List.of() : chainOf(defaultStyle.getAttributeNS(W, "styleId"), at);
        chain.forEach(style -> sources.add(first(style, "rPr")));
        return sources;
    }

    /**
     * What a run is set in, or a paragraph's mark, which an editor continues the text from: followed
     * through the styles where it holds a character, and as written where it holds none.
     *
     * @param holder the run, or for the mark its paragraph
     * @param own    what the run or the mark states itself, or null
     */
    private void readTheText(Element holder, boolean mark, Element own, At at) throws IOException {
        String what = mark ? "mark" : "run";
        List<Element> sources = sourcesOf(at);
        sources.add(own);
        if (holdsACharacter(holder)) {
            readFormatting(what, sources, own, at);
            return;
        }
        line(at, what + " without a character, as written");
        Map<String, Integer> named = new HashMap<>();
        for (Element property : elements(own)) {
            read(property, at.within(step(property, named)));
        }
        Set<String> leaves = new TreeSet<>();
        formatting(Collections.singletonList(own), at).forEach((property, value) -> {
            if (value.equals(UNSTATED)) {
                leaves.add(property);
            }
        });
        withoutACharacter.add(new WithoutACharacter(at.place(), mark, isExact(at.paragraph()), leaves,
                formatting(sources, at)));
    }

    /**
     * Whether a run holds a character, or a paragraph any run that does.
     *
     * <p>A character is what is set in the run's font: text, a single space too, a tab, a symbol, a
     * field, the mark of a note. A drawing is none, whatever text stands in it, nor is a break, and
     * neither is text with nothing in it. What this class does not know counts as one.</p>
     */
    private static boolean holdsACharacter(Element element) {
        if (is(element, W, "r")) {
            return elements(element).stream().anyMatch(within -> is(within, W, "t")
                    ? !within.getTextContent().isEmpty()
                    : !W.equals(within.getNamespaceURI()) || !NO_CHARACTERS.contains(within.getLocalName()));
        }
        if (!W.equals(element.getNamespaceURI()) || is(element, W, "fldSimple")) {
            return true;
        }
        return elements(element).stream().filter(within -> !is(within, W, "pPr"))
                .anyMatch(DocxSectionReading::holdsACharacter);
    }

    /** The list a paragraph stands in: which of the section's, and all its level says. */
    private void readTheList(Element numPr, At at) throws IOException {
        for (Element property : elements(numPr)) {
            if (!is(property, W, "numId")) {
                read(property, at.within(property.getNodeName()));
            }
        }
        Element number = first(numPr, "numId");
        if (number == null) {
            throw refused(at, "a paragraph that takes its list from a style is not read here");
        }
        String id = number.getAttributeNS(W, "val");
        String definition = definitionOf(id).orElse(null);
        if (definition == null) {
            line(at.within("list"), "in no list");
            return;
        }
        line(at.within("list"), "in list " + order("list", id) + ", of definition " + order("list definition", definition)
                                + (definitionsBefore.contains(definition)
                                   ? ", counting on from the section before" : ", started in this section"));
        Element depth = first(numPr, "ilvl");
        String level = depth == null ? "0" : depth.getAttributeNS(W, "val");
        for (Element property : elements(numbered("abstractNum", "abstractNumId", definition))) {
            if (!is(property, W, "lvl")) {
                read(property, at.within("definition"));
            } else if (property.getAttributeNS(W, "ilvl").equals(level)) {
                readTheLevel(property, at.within("level"));
                level = null;
            }
        }
        if (level != null) {
            throw refused(at, "the list has no level " + level);
        }
    }

    private void readTheLevel(Element level, At at) throws IOException {
        line(at, tag(level, at));
        Element marker = first(level, "rPr");
        for (Element property : elements(level)) {
            if (property != marker || runs == Runs.AS_WRITTEN) {
                read(property, at.within(property.getNodeName()));
            }
        }
        if (runs == Runs.RESOLVED) {
            List<Element> sources = sourcesOf(at);
            sources.add(first(at.paragraph(), "pPr", "rPr"));
            sources.add(marker);
            readFormatting("marker", sources, marker, at.within("marker"));
        }
    }

    /** The definition a list's number stands for, or nothing for 0, which takes a paragraph out of its list. */
    private Optional<String> definitionOf(String number) throws IOException {
        if (number.equals("0")) {
            return Optional.empty();
        }
        Element num = numbered("num", "numId", number);
        if (first(num, "lvlOverride") != null) {
            throw new IllegalStateException(document + ": list " + number + " overrides a level, which is not read here");
        }
        return Optional.of(first(num, "abstractNumId").getAttributeNS(W, "val"));
    }

    private Element numbered(String name, String idName, String id) throws IOException {
        return elements(part("word/numbering.xml").root(), name).stream()
                .filter(element -> element.getAttributeNS(W, idName).equals(id)).findFirst()
                .orElseThrow(() -> new IllegalStateException(document + " has no " + name + " " + id));
    }

    /** What an editor sets a text in, a line for each property, then what else its own properties say. */
    private void readFormatting(String what, List<Element> sources, Element own, At at) throws IOException {
        for (Map.Entry<String, String> property : formatting(sources, at).entrySet()) {
            line(at, what + ", " + property.getKey() + ": " + property.getValue());
        }
        readTheOthers(own, at);
    }

    /** The font of each script, the sizes, the colour and the text fill the sources come to, each over the last. */
    private Map<String, String> formatting(List<Element> sources, At at) throws IOException {
        Map<String, String> formatting = unstated();
        for (Element source : sources) {
            for (Element property : elements(source)) {
                if (is(property, W, "rFonts")) {
                    NamedNodeMap fonts = property.getAttributes();
                    for (int i = 0; i < fonts.getLength(); i++) {
                        Attr slot = (Attr) fonts.item(i);
                        if (!isADeclaration(slot) && !FONT_SLOTS.contains(slot.getLocalName())) {
                            throw refused(at, "the font attribute " + slot.getNodeName() + " is not resolved here");
                        }
                        if (!isADeclaration(slot)) {
                            formatting.put(font(slot.getLocalName()), slot.getValue());
                        }
                    }
                } else if (is(property, W, "sz")) {
                    formatting.put(SIZE, halfPoints(property));
                } else if (is(property, W, "szCs")) {
                    formatting.put(COMPLEX_SIZE, halfPoints(property));
                } else if (is(property, W, "color")) {
                    formatting.put(COLOUR, tag(property, at));
                } else if (is(property, W14, "textFill")) {
                    formatting.put(TEXT_FILL, whole(property, at));
                }
            }
        }
        return formatting;
    }

    private static String font(String slot) {
        return "font for " + slot;
    }

    private static String halfPoints(Element size) {
        return size.getAttributeNS(W, "val") + HALF_POINTS;
    }

    private String whole(Element element, At at) throws IOException {
        StringBuilder whole = new StringBuilder(tag(element, at));
        for (Element child : elements(element)) {
            whole.append(whole(child, at));
        }
        return whole.append("</>").toString();
    }

    /** The properties of a run beside the ones {@link #formatting} resolves. */
    private void readTheOthers(Element properties, At at) throws IOException {
        Map<String, Integer> named = new HashMap<>();
        for (Element property : elements(properties)) {
            boolean resolved = List.of("rFonts", "sz", "szCs", "color").stream().anyMatch(name -> is(property, W, name))
                               || is(property, W14, "textFill");
            if (!resolved) {
                read(property, at.within(step(property, named)));
            }
        }
    }

    private Part part(String name) throws IOException {
        Part known = parts.get(name);
        if (known != null) {
            return known;
        }
        byte[] content = bytes.get(name);
        if (content == null) {
            throw new IllegalStateException(document + " has no part " + name);
        }
        int slash = name.lastIndexOf('/') + 1;
        String folder = name.substring(0, slash);
        Map<String, Relationship> relationships = new HashMap<>();
        byte[] listed = bytes.get(folder + "_rels/" + name.substring(slash) + ".rels");
        if (listed != null) {
            for (Element relationship : elements(root(name + "'s relationships", listed))) {
                boolean external = relationship.getAttribute("TargetMode").equals("External");
                String target = relationship.getAttribute("Target");
                relationships.put(relationship.getAttribute("Id"), new Relationship(
                        external ? target : URI.create("/" + folder).resolve(target).getPath().substring(1), external));
            }
        }
        Part part = new Part(name, root(name, content), relationships);
        parts.put(name, part);
        return part;
    }

    private void line(At at, String text) {
        lines.add(new Line(at.place(), "  ".repeat(at.depth()) + text.replace("\\", "\\\\").replace("\n", "\\n")));
    }

    private IllegalStateException refused(At at, String why) {
        return new IllegalStateException(document + ", " + at.place() + ": " + why);
    }
}
