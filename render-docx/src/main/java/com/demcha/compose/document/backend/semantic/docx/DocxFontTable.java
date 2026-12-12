package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.document.backend.semantic.docx.DocxFontFaces.Face;
import com.demcha.compose.document.backend.semantic.docx.DocxFontFaces.Slot;
import com.demcha.compose.document.layout.DocumentGraph;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.InlineHighlightRun;
import com.demcha.compose.document.node.InlineRun;
import com.demcha.compose.document.node.InlineTextRun;
import com.demcha.compose.document.node.ListItem;
import com.demcha.compose.document.node.ListNode;
import com.demcha.compose.document.node.PageFieldNode;
import com.demcha.compose.document.node.PageReferenceNode;
import com.demcha.compose.document.node.ParagraphNode;
import com.demcha.compose.document.node.TableNode;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableStyle;
import com.demcha.compose.font.DefaultFonts;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontLibrary;
import com.demcha.compose.font.FontName;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackagePart;
import org.apache.poi.openxml4j.opc.PackagePartName;
import org.apache.poi.openxml4j.opc.PackagingURIHelper;
import org.apache.poi.openxml4j.opc.TargetMode;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Puts the document's own faces inside the package, so it reads in the font it was
 * written in, and still does after an editor saves it.
 *
 * <p>A face was named and never shipped: the export declared {@code Lato} on its runs and
 * embedded nothing, so on a machine without Lato installed — which is most of them — Word
 * substituted another face. A substituted face has different glyph widths, so every line
 * breaks somewhere else and no amount of correct geometry above it survives. Measured on
 * this machine, where Lato is not installed, that is exactly what happened.</p>
 *
 * <p>Only a face the document may be edited in is written. An OpenType face states its
 * terms in {@code OS/2}, and the format takes them seriously enough to distinguish
 * "embeddable for reading and printing" from "embeddable in a document someone will type
 * into" — the export writes the second and refuses the first ({@link DocxFontFaces}, which reads
 * each face's terms), with a line in the log naming the family rather than a silent omission.</p>
 *
 * <p>One face set per name. A document can ask two families to travel under one name —
 * {@link FontFamilyDefinition#wordFamily()} defaults to the name a family is registered under and
 * can be set apart from it — and where both are set in text in the same slot an editor draws both
 * families' text from one of them, which is all it can do, since a {@code w:font} holds one child
 * per slot: measured in Word 16.0.20527 and LibreOffice 24.2, a document declaring two face sets
 * under one name, and one declaring two whose names differ only in case, had both paragraphs set
 * in the face of the element declared first and the other program used for neither. So the family
 * that comes to a name already shipped under is given up here instead, and named
 * ({@link #refuseForASharedName}) — whole, so a face of it bound for a slot the holder left empty
 * is given up too, and that is the one case where the refusal gives up a program an editor would
 * have read.</p>
 *
 * <p>The standard PDF faces are never written, and not because of their terms: they are
 * names, not files. Nothing ships Helvetica, and a reader opening the document has Word's
 * own substitution for it, which is what a PDF viewer does with the same document.</p>
 *
 * @author Artem Demchyshyn
 */
final class DocxFontTable {

    private static final Logger LOG = LoggerFactory.getLogger(DocxFontTable.class);

    private static final String FONT_TABLE_TYPE =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.fontTable+xml";
    private static final String FONT_TABLE_RELATION =
            "http://schemas.openxmlformats.org/officeDocument/2006/relationships/fontTable";
    private static final String FONT_PART_TYPE =
            "application/vnd.openxmlformats-officedocument.obfuscatedFont";
    private static final String FONT_RELATION =
            "http://schemas.openxmlformats.org/officeDocument/2006/relationships/font";

    private static final String W_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String R_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";

    private DocxFontTable() {
    }

    /**
     * Writes a font table for every family the document uses that can be embedded, and, when
     * it ships at least one face, asks in the settings for embedded fonts to be saved back.
     *
     * @param document  the document being written
     * @param graph     the document's own tree, read for the faces it names
     * @param zones     the content of every section's page zones, which the header and footer parts
     *                  are written from, read for the faces it names
     * @param bands     the style each header and footer band of text sets its text in, and its text
     * @param custom    families the session registered, which win over the bundled ones
     * @param cut       how the runs are cut into the families that draw them, the one the body
     *                  is written with ({@link DocxFallbackRuns})
     * @param report    where a face that may not travel is recorded
     * @return the line an editor sets each shipped face in
     * @throws IOException if a part cannot be written
     */
    static DocxShippedLines write(XWPFDocument document,
                                  DocumentGraph graph,
                                  List<DocumentNode> zones,
                                  List<Band> bands,
                                  Collection<FontFamilyDefinition> custom,
                                  DocxFallbackRuns.Cut cut,
                                  DocxExportReport.Builder report) throws IOException {
        Map<FontName, FontFamilyDefinition> families = familiesByName(custom);
        List<Embedded> embedded = resolve(graph, zones, bands, families, cut, report);
        DocxShippedLines lines = new DocxShippedLines(families, embedded);
        if (embedded.isEmpty()) {
            return lines;
        }

        OPCPackage pkg = document.getPackage();
        PackagePartName tableName = partName("/word/fontTable.xml");
        PackagePart table = pkg.createPart(tableName, FONT_TABLE_TYPE);
        document.getPackagePart().addRelationship(tableName, TargetMode.INTERNAL, FONT_TABLE_RELATION);

        int index = 0;
        for (Embedded family : embedded) {
            for (Face face : family.faces()) {
                PackagePartName facePart = partName("/word/fonts/font" + (++index) + ".odttf");
                PackagePart part = pkg.createPart(facePart, FONT_PART_TYPE);
                try (OutputStream out = part.getOutputStream()) {
                    out.write(face.bytes());
                }
                face.relationshipId(table.addRelationship(facePart, TargetMode.INTERNAL, FONT_RELATION)
                        .getId());
            }
        }

        try (OutputStream out = table.getOutputStream()) {
            out.write(toXml(embedded).getBytes(StandardCharsets.UTF_8));
        }
        keepTheFacesWhenTheDocumentIsSaved(document);
        return lines;
    }

    /**
     * Asks the editor that saves the document to write its faces back into it.
     *
     * <p>In LibreOffice a face in the package travels only as far as the first save. LibreOffice
     * 24.2 and 26.8 read the faces a document ships, but save them again only when the settings
     * ask for embedded fonts. Without that request their save leaves every face behind, and the
     * document reopens in substitutes. Word 16 turned the request on by itself when it opened an
     * export without it, and kept the faces through a save.</p>
     *
     * <p>The request is the whole of it. {@code w:saveSubsetFonts} is never written: with it,
     * Word saved only the characters typed so far, and characters typed after the document was
     * reopened, on a machine without the family, were set in another face.</p>
     *
     * @param document the document whose faces were just written
     */
    private static void keepTheFacesWhenTheDocumentIsSaved(XWPFDocument document) {
        var settings = document.getSettings().getCTSettings();
        if (!settings.isSetEmbedTrueTypeFonts()) {
            settings.addNewEmbedTrueTypeFonts();
        }
    }

    /**
     * Every family an export can name, by the logical name a style asks for.
     *
     * <p>A family the session registered wins over a bundled one of the same name: it was
     * registered to be used, and the document was laid out with it.</p>
     *
     * @param custom families the session registered, possibly null
     * @return the families, bundled ones first
     */
    static Map<FontName, FontFamilyDefinition> familiesByName(Collection<FontFamilyDefinition> custom) {
        Map<FontName, FontFamilyDefinition> families = new LinkedHashMap<>();
        for (FontFamilyDefinition family : DefaultFonts.bundledFamilies()) {
            families.put(family.name(), family);
        }
        if (custom != null) {
            for (FontFamilyDefinition family : custom) {
                families.put(family.name(), family);
            }
        }
        return families;
    }

    /**
     * One family that will be written, and the faces of it that may be.
     *
     * @param registered the name the family was registered under, which a refusal crossing two
     *                   families needs: their {@code wordFamily} may be the same string, since
     *                   the names are compared ignoring case, and then this is the only thing
     *                   that tells them apart
     * @param wordFamily the name the font table declares the family under
     * @param faces      the faces of it the document ships
     */
    record Embedded(FontName registered, String wordFamily, List<Face> faces) {
    }

    /**
     * A header or footer band of text: the one style it sets its text in, and its slots' text.
     *
     * @param style the band's style
     * @param slots the text of each slot it sets, its tokens unresolved
     */
    record Band(DocumentTextStyle style, List<String> slots) {
    }

    /**
     * Reads every face the document could be set in, and keeps the ones it may ship.
     *
     * <p>A face name resolves to its family first: a style naming {@code Helvetica-Bold}
     * asks for the Helvetica family, which is a name rather than a file and ships
     * nothing.</p>
     *
     * <p>One face set per name. Two families can declare one name — the same name, or one
     * differing only in case — because the families are kept by the name they were
     * registered under, while the name they declare defaults to that one and may be set apart
     * from it. One of the two set apart is enough, which is what a family declaring a bundled
     * family's name does. The first to ship a face keeps the name and the rest are given up
     * ({@link #refuseForASharedName}). Which is
     * first is decided by the document: the faces are read in the order the document's tree names
     * them, then the page zones', then the header and footer bands', so a family registered
     * earlier and set in text later gives way to one set in text before it, and a family set only
     * in a page zone or a band gives way to any family the body is set in. That is the opposite of
     * the PPTX backend, where a registered family is carried before anything is drawn and so holds
     * the name whether its text is on a slide or not.</p>
     *
     * <p>A family whose every face is given up — one that may not travel, one that cannot be read
     * — writes no {@code w:font} and so keeps no name: the name is taken where a face is
     * actually shipped under it, not where one was asked for.</p>
     *
     * <p>A fallback family is read only where the cut the runs are written with gives it a
     * stretch of text, in the slot of the style that text is set in ({@link #addCut}): a family's
     * chain names faces the document may never draw a letter in, and each one shipped is a file
     * in the package. Text the page may read as markdown is cut both as authored and as read, as
     * its pieces' own faces are read above, so a session that reads none can ship a fallback face
     * in a slot it does not use. Read right after the style whose text it draws, so it takes its place in
     * the order the document names faces in — and holds a Word name it shares with a family set
     * in text after it, as any family read first does.</p>
     */
    private static List<Embedded> resolve(DocumentGraph graph,
                                          List<DocumentNode> zones,
                                          List<Band> bands,
                                          Map<FontName, FontFamilyDefinition> families,
                                          DocxFallbackRuns.Cut cut,
                                          DocxExportReport.Builder report) {
        Map<FontName, Set<Slot>> used = new LinkedHashMap<>();
        for (DocumentNode root : graph.roots()) {
            collectFonts(root, cut, used);
        }
        for (DocumentNode zone : zones) {
            collectFonts(zone, cut, used);
        }
        for (Band band : bands) {
            add(band.style(), used);
            band.slots().forEach(slot -> addCut(band.style(), slot, cut, used));
        }
        if (used.isEmpty()) {
            return List.of();
        }

        // Read by family and not by the name a style used: a style can name a face of a family
        // and the family itself, and both ask for that one family. Folded first, the family is
        // read once with every slot asked of it anywhere, so it writes one element holding them
        // all; read per name it wrote one element per name, which is the collision below with a
        // family on both sides of it.
        Map<FontName, Set<Slot>> byFamily = new LinkedHashMap<>();
        used.forEach((named, slots) -> byFamily
                .computeIfAbsent(FontLibrary.resolveFamily(named), key -> java.util.EnumSet.noneOf(Slot.class))
                .addAll(slots));

        List<Embedded> embedded = new ArrayList<>();
        for (Map.Entry<FontName, Set<Slot>> entry : byFamily.entrySet()) {
            FontFamilyDefinition family = families.get(entry.getKey());
            if (family == null || family.fontSourceSet().isEmpty()) {
                // A standard-14 name, or one nothing registered: there is no file to ship.
                continue;
            }
            Embedded holder = declaring(embedded, family.wordFamily());
            if (holder != null) {
                refuseForASharedName(family, holder, report);
                continue;
            }
            List<Face> faces = DocxFontFaces.facesOf(family, entry.getValue(), report);
            if (!faces.isEmpty()) {
                embedded.add(new Embedded(family.name(), family.wordFamily(), faces));
            }
        }
        return embedded;
    }

    /**
     * The family already written under that name, or null where the name is free.
     *
     * <p>A list walked with {@link String#equalsIgnoreCase}, not a map on a case-folded key:
     * the comparison has to be case-insensitive, because both editors were measured to draw a
     * run from a face set declared under the name in another case, and it has to fold the same
     * way wherever the export runs. {@code FontName}'s own equality, which this would otherwise
     * reuse, does not: it normalizes with {@code toLowerCase()} and so follows the default locale,
     * which would fold two names together on one machine and not on another. A document declares
     * a handful of families, so the walk costs nothing worth saving.</p>
     */
    private static Embedded declaring(List<Embedded> embedded, String wordFamily) {
        for (Embedded written : embedded) {
            if (written.wordFamily().equalsIgnoreCase(wordFamily)) {
                return written;
            }
        }
        return null;
    }

    /**
     * Gives up a family whose name another one already declares, and says so.
     *
     * <p>Whole, and not face by face the way a face's own terms or an unreadable file are:
     * {@code DocxFontFaces.addFace} gives up that one face and the family ships the rest under its
     * name. Here a face bound for a slot the holder left empty does not travel either — measured,
     * a family declaring only {@code embedBold} built from a different typeface, beside a holder
     * declaring only {@code embedRegular}, had its bold program ignored by both editors — Word's
     * half of that unconfirmed since, as the measurement of a free slot below says. A free
     * slot is the only place where the second program could have been read at all: where the two
     * families are set in text in the same slot, a {@code w:font} has one child for it and an
     * editor has one program to draw from whatever the two are.</p>
     *
     * <p>For a free slot, what decides whether that second program is read turns out not to be how
     * it is written.
     * The PPTX sibling ({@code PptxSlotLedger}) decides the same refusal per slot, so two
     * families sharing a name both travel there where their slots do not clash, and
     * the format would allow the same here twice over: as a second {@code w:font} element under
     * the name, or as another child of the holder's element, since a {@code w:font} holds one
     * child per face ({@link #toXml}). Both shapes were measured in Word 16.0.20527 and
     * LibreOffice 24.2, on a 45-character line at 14pt with a regular and a bold paragraph, and
     * both gave the same answer twice. The two-children document is not one two registrations can
     * write — this refusal comes first — so it was written by one registration whose two slots
     * hold programs of two typefaces, which an editor cannot tell from the other: the runs carry
     * one name and differ only in {@code w:b}. With Lato regular in {@code embedRegular} and IBM Plex Mono
     * bold in {@code embedBold}, both paragraphs were drawn from the Lato program and the Plex
     * Mono one was used by neither — as two elements and as two children of one element alike, and
     * whichever of the two children was written first. With Lato regular and Lato bold, both
     * programs were read in either shape, each paragraph drawn from its own. That pair is the
     * ordinary case of one family filling two slots, so the format is not the limit. Those were
     * measured under {@code Lato}, which Word also has from Office's cloud font cache, so what they
     * show of Word is its own Lato; under a name no font on the machine answers, Word 16 drew a bold
     * program of another typeface written as the second child of one element, and the two-element
     * shape was not measured again there.</p>
     *
     * <p>In LibreOffice, then, giving the family up whole, rather than only the slot it clashes
     * on, costs nothing more except in one case; for Word, which drew a second child of another
     * typeface, what it costs was not measured. The one case, as the note on a family of two
     * typefaces classes them: the given-up face is bound for a slot the holder left empty
     * <em>and</em> is a face of the same typeface as the holder's program — a family declaring a bundled family's Word name and built from that same
     * typeface's files. There it gives up a program LibreOffice 24.2 read for Lato beside Lato,
     * whose bold program's family record names the holder's family; for a face whose family
     * record names something else, as {@code Oswald-SemiBold}'s does, it is unmeasured, and Word's
     * half was measured only under {@code Lato}, so it is unknown. LibreOffice 26.8 was since seen
     * to read the family record ({@code name} id 1), on one program; what it compares the record
     * with — the regular program's family or the declared name, which the probe gave the same
     * string — and whether it reads the typographic one first, is not isolated. Word 16, under a
     * name no font on the machine answers, read a program of another typeface whatever its names
     * said.
     * Which program sat in {@code embedRegular} was never swapped either, so for two elements
     * "survived because its element came first" and "survived because it is the regular face"
     * stay unseparated; within one element the two children's order was swapped and did not
     * decide.</p>
     *
     * <p>Its runs still name it, so they are set in whatever that name resolves to where the
     * document is read, which is the holder's face — in both editors where the runs spell the
     * holder's name, and in Word 16 where they spell it in another case — except where the
     * editor knows the name itself: Word 16 drew its own Lato for a document declaring Lato over
     * another family's program. What this does not do is make the given-up family's text right —
     * it is still set in a face it was not laid out in. It makes the export say so.</p>
     *
     * <p>This comes before the family's faces are read, so a family given up for its name is
     * reported for that and not for the terms or the readability of faces that are never opened:
     * one line about a family, naming what stopped it first.</p>
     */
    private static void refuseForASharedName(FontFamilyDefinition family,
                                             Embedded holder,
                                             DocxExportReport.Builder report) {
        LOG.warn("DocxSemanticBackend: '{}' travels under the Word name '{}', which '{}' already "
                 + "ships as '{}'; a document ships one face set per name, matched without case, so '{}' "
                 + "travels with nothing and its text is set in whatever that name resolves to",
                family.name().name(),
                family.wordFamily(), holder.registered().name(), holder.wordFamily(),
                family.name().name());
        // Both families by the name they were registered under, where the other notes on an
        // embedded font name a family by the name it declares: these two may declare the same
        // string, since the names are compared ignoring case, and then the registered one is the
        // only thing that tells them apart.
        report.add(DocxExportReport.Severity.DROPPED, "embedded font", null,
                "'" + family.name().name() + "' travels under the Word name '" + family.wordFamily()
                + "', which '" + holder.registered().name() + "' already ships as '"
                + holder.wordFamily() + "'; a document ships one face set per name, matched "
                + "without case, so '" + family.name().name() + "' travels with nothing and its "
                + "runs, which carry its own name, are set in whatever that name resolves to — the "
                + "face '" + holder.registered().name() + "' ships under it, or, where the editor "
                + "knows the name itself, its own");
    }

    /**
     * Collects every face the tree names, wherever a style can sit — a table's cell built from a
     * node, a page reference and a page number, a list's items and markers made of runs among them
     * — and the faces the markdown of a paragraph or a list's item sets pieces of it in
     * ({@link DocxMarkdown}): the table is written before any paragraph is, so a face the pieces
     * ask for is shipped whether or not the page sets them — a session that reads no markdown
     * ships one it does not use.
     */
    private static void collectFonts(DocumentNode node, DocxFallbackRuns.Cut cut, Map<FontName, Set<Slot>> into) {
        if (node instanceof ParagraphNode paragraph) {
            add(paragraph.textStyle(), into);
            // Its text as authored and, as the faces above, the pieces the page may read its markdown
            // into: which of the two is written is the layout's to say, and the table comes first.
            if (paragraph.inlineRuns().isEmpty()) {
                addCut(paragraph.textStyle(), paragraph.text(), cut, into);
            }
            if (paragraph.textStyle() != null && DocxMarkdown.mayRead(paragraph)) {
                DocxMarkdown.read(paragraph.text(), paragraph.textStyle()).forEach(piece -> {
                    add(piece.style(), into);
                    addCut(piece.style(), piece.text(), cut, into);
                });
            }
            addRuns(paragraph.inlineRuns(), paragraph.textStyle(), cut, into);
        } else if (node instanceof PageReferenceNode reference) {
            add(reference.textStyle(), into);
            addCut(reference.textStyle(), reference.placeholderText(), cut, into);
        } else if (node instanceof PageFieldNode field) {
            add(field.textStyle(), into);
        } else if (node instanceof ListNode list) {
            add(list.textStyle(), into);
            if (list.textStyle() != null) {
                addCut(list.textStyle(), list.marker().prefix(), cut, into);
                // Read as the page reads them: a typed marker taken off, a tree's indent and
                // marker read with the item, in the face the page sets them in.
                for (DocxMarkdown.ItemReading item : DocxMarkdown.items(list)) {
                    addCut(list.textStyle(), item.text(), cut, into);
                    if (DocxMarkdown.holdsAMark(item.text())) {
                        DocxMarkdown.read(item.text(), list.textStyle()).forEach(piece -> {
                            add(piece.style(), into);
                            addCut(piece.style(), piece.text(), cut, into);
                        });
                    }
                }
            }
            addRuns(list.marker().runs(), list.textStyle(), cut, into);
            addItems(list.nestedItems(), list.textStyle(), cut, into);
        } else if (node instanceof TableNode table) {
            add(styleOf(table.defaultCellStyle()), into);
            table.rowStyles().values().forEach(style -> add(styleOf(style), into));
            table.columnStyles().values().forEach(style -> add(styleOf(style), into));
            table.rows().forEach(row -> row.forEach(cell -> add(styleOf(cell), into)));
            for (List<com.demcha.compose.document.layout.TableGrid.Placement> row
                    : cut == DocxFallbackRuns.Cut.NONE ? List.<List<com.demcha.compose.document.layout.TableGrid.Placement>>of()
                    : com.demcha.compose.document.layout.TableGrid.resolve(table)) {
                for (com.demcha.compose.document.layout.TableGrid.Placement placement : row) {
                    // In the face the cell is written in, its cascade's: a style the cascade
                    // overrides draws none of its text.
                    DocumentTextStyle style = DocxSemanticBackend.resolveCellTextStyle(table, placement);
                    for (String line : placement.cell().lines()) {
                        addCut(style, line, cut, into);
                    }
                }
            }
        }
        for (DocumentNode child : DocxWrittenTree.under(node)) {
            collectFonts(child, cut, into);
        }
    }

    /**
     * The faces a sequence of runs is set in: a run's text and a chip's, in their own styles, and
     * the fallback families their text is cut into, in the style it is written in — the run's own,
     * or {@code style} where it has none.
     */
    private static void addRuns(List<InlineRun> runs, DocumentTextStyle style, DocxFallbackRuns.Cut cut,
                                Map<FontName, Set<Slot>> into) {
        for (InlineRun run : runs) {
            if (run instanceof InlineTextRun text) {
                add(text.textStyle(), into);
                addCut(text.textStyle() != null ? text.textStyle() : style, text.text(), cut, into);
            } else if (run instanceof InlineHighlightRun highlight) {
                add(highlight.textStyle(), into);
                addCut(highlight.textStyle() != null ? highlight.textStyle() : style, highlight.text(), cut, into);
            }
        }
    }

    /** The faces a tree of list items is set in, their own markers' included. */
    private static void addItems(List<ListItem> items, DocumentTextStyle style, DocxFallbackRuns.Cut cut,
                                 Map<FontName, Set<Slot>> into) {
        for (ListItem item : items) {
            if (item.isRich()) {
                addRuns(item.runs(), style, cut, into);
            } else {
                addCut(style, item.label(), cut, into);
            }
            if (item.marker() != null) {
                addCut(style, item.marker().prefix(), cut, into);
                addRuns(item.marker().runs(), style, cut, into);
            }
            addItems(item.children(), style, cut, into);
        }
    }

    /**
     * The fallback families a text is cut into ({@link DocxFallbackRuns}), each in the slot of the
     * style it is set in; none where the style's own family draws all of it.
     */
    private static void addCut(DocumentTextStyle style, String text, DocxFallbackRuns.Cut cut,
                               Map<FontName, Set<Slot>> into) {
        if (style == null || text == null || text.isEmpty()) {
            return;
        }
        FontName own = FontLibrary.resolveFamily(style.fontName());
        for (com.demcha.compose.font.FontFallbackResolver.Segment segment : cut.runs(style, text)) {
            if (!segment.family().equals(own)) {
                into.computeIfAbsent(segment.family(), key -> java.util.EnumSet.noneOf(Slot.class))
                        .add(Slot.of(style));
            }
        }
    }

    private static DocumentTextStyle styleOf(DocumentTableCell cell) {
        return cell == null ? null : styleOf(cell.style());
    }

    private static DocumentTextStyle styleOf(DocumentTableStyle style) {
        return style == null ? null : style.textStyle();
    }

    private static void add(DocumentTextStyle style, Map<FontName, Set<Slot>> into) {
        if (style != null && style.fontName() != null) {
            into.computeIfAbsent(style.fontName(), key -> java.util.EnumSet.noneOf(Slot.class))
                    .add(Slot.of(style));
        }
    }

    /** The font table part, naming each family and pointing at the faces shipped for it. */
    private static String toXml(List<Embedded> embedded) {
        StringBuilder xml = new StringBuilder(512);
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<w:fonts xmlns:w=\"").append(W_NS).append("\" xmlns:r=\"").append(R_NS).append("\">");
        for (Embedded family : embedded) {
            xml.append("<w:font w:name=\"").append(escape(family.wordFamily())).append("\">");
            for (Face face : family.faces()) {
                xml.append("<w:").append(face.element())
                        .append(" r:id=\"").append(face.relationshipId())
                        .append("\" w:fontKey=\"").append(face.fontKey())
                        .append("\"/>");
            }
            xml.append("</w:font>");
        }
        return xml.append("</w:fonts>").toString();
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;");
    }

    private static PackagePartName partName(String path) throws IOException {
        try {
            return PackagingURIHelper.createPartName(path);
        } catch (org.apache.poi.openxml4j.exceptions.InvalidFormatException failure) {
            throw new IOException("cannot name the part " + path, failure);
        }
    }
}
