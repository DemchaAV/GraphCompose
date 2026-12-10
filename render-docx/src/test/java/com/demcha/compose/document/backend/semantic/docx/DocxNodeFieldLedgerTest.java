package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.document.node.AlignNode;
import com.demcha.compose.document.node.BarcodeNode;
import com.demcha.compose.document.node.CanvasLayerNode;
import com.demcha.compose.document.node.ChartNode;
import com.demcha.compose.document.node.ContainerNode;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.EllipseNode;
import com.demcha.compose.document.node.ImageNode;
import com.demcha.compose.document.node.LayerStackNode;
import com.demcha.compose.document.node.LineNode;
import com.demcha.compose.document.node.ListNode;
import com.demcha.compose.document.node.PageBreakNode;
import com.demcha.compose.document.node.PageFieldNode;
import com.demcha.compose.document.node.PageReferenceNode;
import com.demcha.compose.document.node.ParagraphNode;
import com.demcha.compose.document.node.PathNode;
import com.demcha.compose.document.node.PolygonNode;
import com.demcha.compose.document.node.RowNode;
import com.demcha.compose.document.node.SectionNode;
import com.demcha.compose.document.node.ShapeContainerNode;
import com.demcha.compose.document.node.ShapeNode;
import com.demcha.compose.document.node.SpacerNode;
import com.demcha.compose.document.node.TableNode;
import com.demcha.compose.document.output.DocumentOutputOptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarFile;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the DOCX export does with every field of every node, and with every output option:
 * writes it, reports it when the author set it, or has nothing for Word to carry. A field the
 * export loses in a case its report does not name yet is a gap, and its entry says which case: a
 * known defect, held here so the ledger stays true while it is open. A field the export neither
 * writes nor names, with no gap to say where, is not one this ledger can hold.
 *
 * <p>The export's report promises a caller that what the file does not carry is said, not
 * approximated in silence. That promise is only as good as the fields someone thought about:
 * a field added to a node later is written by the PDF backend at once and, until the DOCX export
 * decides, lost from the Word file without a word. This ledger fails on any node kind or field
 * it has no entry for, so the decision is made when the field is added, not when a reader finds
 * the loss.</p>
 *
 * <p>A node's entries are about the body. A page zone is written as one line of its
 * paragraphs' runs, page fields and tabs, which loses more of a paragraph and a row than the
 * body does: where its parts stand and what its paragraphs lose of their own is reported, once,
 * as the {@code zones} output option's entry.</p>
 *
 * <p>The entries are claims about the export, not proofs of it: a {@code WRITTEN} field is
 * proved by the export's own tests, a {@code REPORTED} one by a report test. A field added later
 * takes a fate in the change that adds it. The values a field holds have their own entries, in
 * {@link DocxValueFieldLedgerTest}, which shares the gaps' notes below.</p>
 */
class DocxNodeFieldLedgerTest {

    enum Fate {
        /** Reaches the Word file, directly or through the geometry the layout resolved. */
        WRITTEN,
        /**
         * Not in the Word file in some or all cases, and named in the export's report there when
         * the author set it; the entry says which, where it is not every case.
         */
        REPORTED,
        /**
         * Nothing for a Word file to carry: a name the report addresses the node by, an
         * identity the layout resolves a wrapper's place by, or a field the page itself does
         * not apply.
         */
        INERT,
        /**
         * Lost in a case the export knows of and its report does not name yet: the note opens with
         * that case, one of the known ones below, then says the field's fate in every other.
         * Closing the gap moves the field to one of the fates above.
         */
        GAP
    }

    /** A field's fate, and a note on it: for a report the cases it names, for another fate why. */
    record Entry(Fate fate, String note) {
    }

    // A text colour's alpha is written, as Word's text fill, and a drawing's in DrawingML; what a
    // cell's shading or a border holds is opaque, so a translucent one is flattened and reported.
    private static final String PANEL_TRANSLUCENCY = "its translucency, as a panel's, flattened against the colour "
                                                     + "under it, a border's against the panel's fill where it has "
                                                     + "one; any other is written";
    // Word draws a border from a quarter of a point to 12pt wide, in eighths of a point.
    private static final String BORDER_WIDTH = "a width that, rounded to the eighth of a point, is below a quarter "
                                               + "of a point or past 12pt, drawn at Word's thinnest or widest";
    // Word draws a panel's borders above and below past its box; what the space round it and its
    // padding do not take stands the content, or the block below, lower, and is reported.
    private static final String PANEL_BORDERS = "its translucency, as a panel's, flattened against the colour "
                                                + "under it, a border's against the panel's fill where it has one; "
                                                + "what of a border above Word draws past the panel's box that "
                                                + "neither the space above it, its padding nor the room over its "
                                                + "first line takes, on the panel; below, what neither the space "
                                                + "below it nor its padding takes, on the block below "
                                                + "(space above); " + BORDER_WIDTH + "; any other is written";
    // A paragraph's, a page reference's or a rule's own edge below zero is taken out of what is
    // round it (standsIntoTheSpaceAbove); Word has no space above below zero.
    private static final String PULLED_UP = "anywhere else, a top below zero out of the space above it and, a "
                                            + "paragraph's, the foot of the one line above and the top of its own "
                                            + "line, as far as they give; what none gives, named (space above)";
    // An edge below zero pulls the next block up; Word sets no block over another.
    private static final String PULL = "below zero below it, the pull the space under it and the next block's own "
                                       + "top edge do not give back, on the next block (space above); any other is "
                                       + "written";
    // A drawing is drawn where the layout puts it, and only where a shape can show it: what the
    // export drops, a note names, whatever the reason.
    private static final String DRAWING_DROPPED = "where the export drops what is drawn, which a note names — with no "
                                                  + "layout, in a page zone, painted only with a gradient or nothing, on "
                                                  + "a page no paragraph is written on, among its reasons; any other is "
                                                  + "written";
    private static final String RULE_TRANSLUCENCY = "its translucency, as a rule's, flattened against the colour "
                                                    + "under it; drawn, its alpha is written; " + DRAWING_DROPPED;
    // A rule is a paragraph's border, no wider than 12pt (DocxRules): only a hairline is held.
    private static final String RULE_WIDTH = "as a rule, " + BORDER_WIDTH + "; " + DRAWING_DROPPED;
    private static final String CELL_TRANSLUCENCY = "the translucency of a cell's fill, flattened against the colour "
                                                    + "under the cell, and of its rules, against its fill where it has "
                                                    + "one; of its rules, " + BORDER_WIDTH + ", and the room Word "
                                                    + "makes for them in a row where a text cell its padding leaves "
                                                    + "short of it then needs more than the page's height, the row "
                                                    + "taller; any other is written";

    // Word cuts off what passes a table cell's edge, and draws a nested table's right border
    // outside the table: a panel reaching its cell's edge is narrowed out of its right margin.
    static final String RIGHT_BORDER = "a panel's right border reaching its table cell's edge, its table written "
                                       + "narrower out of its right margin so the border ends half a point short "
                                       + "of the edge, which would cut it off; how much narrower than the page, "
                                       + "and about how far what the margin cannot take in still passes the edge, "
                                       + "named (right border)";

    // A panel's text is given a point of slack past the page's width, out of its right margin; a
    // table's auto column's, out of its cells' margins (DocxValueFieldLedgerTest).
    static final String RIGHT_END = "a panel's right end, written past the page's by the slack an editor's face is "
                                    + "given where its right margin cannot hold it, alone or beside a line Word sets "
                                    + "wider than the page, and by what a hung left border gave up that such a line "
                                    + "takes back, named (right end)";

    // A row's auto column's text is given a point of slack, out of the gap beside it where that
    // holds it (DocxEditorSlackTest).
    static final String ROW_AUTO_ROOM = "the room an editor's face is given in a row's auto column, held in the "
                                        + "room its child leaves and, for a paragraph set left, the gap after "
                                        + "it; what they do not hold, out of its weight columns, what "
                                        + "stands at the edges between them up to that much off the page's, "
                                        + "named unless they hold only spacers or it is under a tenth of a "
                                        + "point (right end)";

    // LibreOffice and Word start a nested table at its cell's text.
    static final String LEFT_EDGE = "a panel's left edge in a table cell, its left border hanging out of the cell or "
                                    + "its margin below zero, which LibreOffice and Word set at the cell's text: up "
                                    + "to about how far right, named (left edge)";

    // A badge's initials, written as its shape's text, stand off its middle by the page's seat.
    static final String BADGE_SEAT = "in a text badge, its text set off the shape's middle by as much";

    // A row in the flow is written as a panel holding its columns, its paint the panel's.
    private static final String ROW_PAINT = "composed in a table cell, drawn as a shape where it frames no text "
                                            + "and not written where it does; in a page zone's line, in a band of "
                                            + "layers or where a stack's column measures the space round it to its "
                                            + "text, with a padding below zero or a column hanging into it, and "
                                            + "with a margin below zero above or below it or at a side in a cell; "
                                            + "its translucency, as a panel's, and what of a border above or below "
                                            + "Word draws past the panel's box nothing round it takes, and of "
                                            + "a border, " + BORDER_WIDTH + ", as a panel's; any other is "
                                            + "written, as a panel";

    // The gaps: losses the export knows of and its report does not name yet.
    static final String TOP_PULL = "a top below zero: on a picture, a barcode or a block written as a table, a "
                                   + "table, a row or a panel, not written; on another block, what the space above "
                                   + "it and the lines round it cannot give, not written; neither named";
    static final String PULL_UNRECKONED = "a top below zero on the first block of a band's layer or of a row of "
                                          + "columns' later layer, which resumes at the page's distance from what is "
                                          + "above it; on a block opening a page in the flow, a section's first, one "
                                          + "the layout moves to a new page or one after a page break; or on a side "
                                          + "of an overlay's line pair, which takes it out of the space above alone: "
                                          + "not reckoned against the space Word writes there, not named";
    static final String BOTTOM_PULL = "a bottom below zero on a list, a table, a row, a stack, a canvas, a shape "
                                      + "container in the flow or a block with no paint of its own: the next block "
                                      + "not pulled up by it, set that much lower, not named";
    static final String PADDING_BELOW_ZERO = "a table cell's or a panel's padding below zero, and a row's at its "
                                             + "sides, written as none, not named";
    static final String SPACE_BELOW_AT_THE_FOOT = "below a block written as a table that ends a table cell or a "
                                                  + "row's column set at its middle or foot, which Word does not "
                                                  + "count there, the block set that much lower, not named but for "
                                                  + "a shape container";
    static final String SEAT_UNREAD = "composed in a table cell, where the export finds no line of its text among the "
                                      + "cell's, no seat written, not named; with no layout, in the section's note";
    static final String DRAWING_OVER_TEXT = "a drawing the page paints over a text or picture layer, drawn behind it, "
                                            + "not named";
    static final String LAYER_PAST_THE_EDGE = "set past its stack's right edge in a table cell the layout places, its "
                                              + "lines held to the edge and broken narrower, not named";
    static final String STAND_IN_LEFT_EMPTY = "of a layer, level with another layer's content in a band or a stack "
                                              + "written as columns, where that content is not written in its place, "
                                              + "not written, not named";
    static final String LINE_GAP_UNREAD = "composed in a table cell, where no line the layout set carries its text, "
                                          + "no line gap written, not named";
    // A marker's role says what it means beside what it draws; the export reads only what it draws, for now.
    static final String MARKER_ROLE_UNREAD = "a numbered or task marker's meaning, which the export does not read: a "
                                             + "number written as the text its marker draws, not as a Word list that "
                                             + "numbers itself, and a task box as its runs are written, not as a Word "
                                             + "check box; that meaning not named";
    // The model carries an item's blocks; no layout places them yet. A gap, not inert, though the page
    // drops them too: they are the author's content, lost without a word, and the entry moves when a
    // layout places them.
    static final String ITEM_BLOCKS_UNLAID = "an item's blocks after its lead content, which the page does not lay "
                                             + "out either: not written, not named";
    // A standard font family's runs carry its registered name; the face the page draws it in is
    // not read, so a name that is not the face's reaches Word as a name Word may not know.
    static final String STANDARD_FACE_UNREAD = "a standard font family registered under a name that is not its "
                                               + "face's, written under that name and not as the face the page "
                                               + "draws, not named";
    // The font table reads the text it ships faces for apart from the writer that cuts it.
    static final String FALLBACK_UNSHIPPED = "a fallback member only a badge's joined text, a band's resolved date "
                                             + "or a page field's digits draw, named in its run and not embedded, "
                                             + "not named";
    // A picture's description is its own, wherever the picture is written (DocxImageAltTextTest).
    static final String DESCRIPTION = "as the picture's description, Word's alternative text, in the flow, drawn "
                                      + "where the page puts it, in a page zone or inline in a line; characters "
                                      + "that draw nothing left out";
    // Where the export writes these off the page's, the report says so (DocxUnmeasuredPlacementNotesTest).
    static final String CELL_PADDING = "a top or bottom a cell keeps where Word sets it, one opening with a table or "
                                       + "spanning rows, which Word gives the row's other cells too, named from a "
                                       + "tenth of a point (cell padding)";
    static final String LIST_PICTURE = "in a list's item or marker, placed by the list's first line and the item's "
                                       + "own tallest picture rather than the line of the item holding it, named "
                                       + "where its raise in Word's half points is not the one that line gives, "
                                       + "and where the item's lines are not known; where no line of the list is "
                                       + "read, on the baseline, named as a paragraph's is (list picture); with no "
                                       + "layout, off the baseline, in the section's note";
    static final String ROW_COLUMNS_UNLAID = "with no layout, a row's fixed or weighted column beside an auto one, "
                                             + "written with no width, in the section's note";
    static final String COMPOSED_STACK_LAYER = "of the one layer a stack composed in a table cell writes beside drawn "
                                               + "ones, set as the cell's text, as its text's alignment and the cell's "
                                               + "set it, rather than where the stack sets it, named (overlapping "
                                               + "layer)";
    static final String LAYER_UNLAID = "with no layout, a stack's layer its offset moves up or down written where the "
                                       + "stack starts, in the section's note";
    static final String PANEL_WIDER_THAN_ITS_CELL = "as a panel in a table cell narrower than it, held to the cell "
                                                    + "where the page draws it past, named from a tenth of a point "
                                                    + "(panel width)";
    // A keep is written only for a block the layout keeps on one page.
    private static final String KEEP = "with no layout, in the section's note; inside a panel the layout runs on to "
                                       + "the next page, named as one Word may break; composed in a table cell, "
                                       + "where the table row it stands in is what is kept, not written; in any other "
                                       + "table cell its lines kept together and nothing kept with the next, as Word "
                                       + "reads keep-with-next there as keeping the row with what follows the table; "
                                       + "any other is written";
    // A page field is a zone line's part: anywhere else it is dropped with a note.
    private static final String FIELD_OUTSIDE_A_ZONE = "outside a page zone's line, not written, which its note "
                                                       + "names; any other is written";
    // A row whose children the layout does not place has columns Word sizes to their text.
    private static final String ROW_COLUMNS = "its columns Word's, sized to their text, where the layout does not "
                                              + "show where its children start: composed in a table cell with a "
                                              + "child it does not place, or in a panel or another table in its "
                                              + "cell; with no layout, in the section's note; any other is written";

    /** The known cases: a gap's note opens with one of them, or the ledger fails. */
    private static final List<String> GAPS = List.of(TOP_PULL, BOTTOM_PULL, PADDING_BELOW_ZERO, SPACE_BELOW_AT_THE_FOOT,
            PULL_UNRECKONED, SEAT_UNREAD, DRAWING_OVER_TEXT, LAYER_PAST_THE_EDGE, STAND_IN_LEFT_EMPTY,
            LINE_GAP_UNREAD, MARKER_ROLE_UNREAD, ITEM_BLOCKS_UNLAID, STANDARD_FACE_UNREAD, FALLBACK_UNSHIPPED);

    private static final Map<Class<?>, Map<String, Entry>> NODES = new LinkedHashMap<>();
    private static final Map<String, Entry> OUTPUT_OPTIONS = fields(
            "metadata:WRITTEN",
            "watermark:REPORTED",
            "protection:REPORTED",
            "viewerPreferences:REPORTED",
            "headersAndFooters:REPORTED:a band's translucent separator, flattened against white; of a separator, "
            + BORDER_WIDTH + ", one of no width at Word's thinnest, and one below zero or not a number, not "
            + "written; a band too shallow for its line, whose text and separator Word stands further in from "
            + "the edge; page numbers in letters from 28 on, which Word letters otherwise; slots that overlap "
            + "where the page sets them, and a slot wider than the line; any other is written, or reported "
            + "where Word's parts cannot hold it",
            // The node entries below are the body's. A zone is written as one line of its
            // paragraphs' runs, page fields, pictures and tabs, and has its own entry here.
            "zones:REPORTED:where its parts stand across the line, a part the page sets lower than the line "
            + "holds below Word's baseline or past the page's edge, what its paragraphs and pictures lose of "
            + "their own — an anchor, an outline entry, a picture's transform, a picture's place among a "
            + "paragraph's runs — what else a zone holds, lines reaching past the page margin, a line the "
            + "layout does not measure, and a zone built as nothing for no page in particular; its line's "
            + "height, its lines, its tallest part's baseline, each other one-line part's own, raised or "
            + "lowered to it, and the room that part holds above and below its text are written, as exact "
            + "lines placed from the edge, in a frame at its height where a measured zone shares its kind "
            + "with another page zone; its pictures are written in the line at the size the page draws them");

    // What a session hands a semantic export beside the tree and its output options, and what
    // the layout it hands carries: a session's input reaches the export through these.
    private static final Map<String, Entry> EXPORT_CONTEXT = fields(
            "canvas:WRITTEN:the page's size, its margins with no layout, and its side margins on every page, which "
            + "the body is written against, a page's that differ from them named",
            "customFontFamilies:REPORTED:a face that may not travel or cannot be read, named as an embedded "
            + "font; any other is embedded; each family's parts as their own entries",
            "outputFile:INERT:where the bytes go, nothing in them",
            "outputOptions:WRITTEN:as its own entries",
            "layoutGraph:WRITTEN:as its own entries",
            "layoutFailure:REPORTED:as the end of the measured geometry note on the section that could not be "
            + "laid out");
    private static final Map<String, Entry> LAYOUT = fields(
            "canvas:WRITTEN:the page's size",
            "totalPages:WRITTEN:as a page total field's placeholder, which Word counts again and LibreOffice "
            + "shows as it is",
            "nodes:WRITTEN:where the nodes' entries say",
            "fragments:WRITTEN:where the nodes' entries say",
            "pageGeometry:REPORTED:a page's side margins, written as the document's, named where they differ; "
            + "top and bottom margins that differ from those Word sets a page with, where it starts inside a "
            + "block or where no block starts it, after a page whose content reaches its foot under a table, or in "
            + "a document of sections "
            + "whose header or footer counts a section's pages, named; any other is written, a later page's top "
            + "and bottom margins as a Word section starting where it does");
    // What each family a session registers carries. The value ledger reads the values the nodes
    // and the output options hold, and a family is held by neither: the export context's
    // customFontFamilies hands it over, and that entry stops at the collection.
    private static final Map<String, Entry> FONT_FAMILY = fields(
            "name:INERT:the identity a style's font name resolves the family by; nothing Word reads",
            "wordFamily:REPORTED:a Word name another family ships faces under already, its own faces not "
            + "shipped, named; any other is written as the name its runs carry, and the font table's where a "
            + "face of it is shipped",
            "standard14Family:GAP:" + STANDARD_FACE_UNREAD + "; not read: the family is written under its "
            + "wordFamily, with no file to ship",
            "fontSourceSet:REPORTED:a face that may not travel or cannot be read, named as an embedded font; a "
            + "face of another typeface than the regular's, embedded and named; any other is embedded, in the "
            + "slots the document's text is set in",
            "fallbacks:GAP:" + FALLBACK_UNSHIPPED + "; a font of the chain that cannot be read, its text "
            + "written whole in the family, named once; a member no family registers, the chain refused and "
            + "the document written without a layout, as the layoutFailure entry says, the member named "
            + "nowhere; any other is written: a run's text cut where the fonts the layout measured with cut "
            + "it, each stretch a member draws written as a run of its own, all four of its w:rFonts slots "
            + "naming that member's Word name, and the member declared in the font table and embedded as its "
            + "own fontSourceSet entry says where a stretch uses it; a member no stretch uses is not named; "
            + "with no chain on any family registered, text is written as one run, as before");

    static {
        node(AlignNode.class, "name:INERT", "child:WRITTEN",
                "align:REPORTED:composed in a table cell where the layout does not say where its child stands, "
                + "written from the cell's left; with no layout, in the section's note; any other is written",
                "margin:GAP:" + TOP_PULL + "; " + BOTTOM_PULL + "; any other is written");
        node(BarcodeNode.class, "name:INERT", "barcodeOptions:WRITTEN", "width:WRITTEN", "height:WRITTEN",
                "linkTarget:REPORTED", "bookmarkOptions:REPORTED",
                "padding:GAP:" + TOP_PULL + "; its left side; its right moves nothing in a paragraph set from the "
                + "left",
                "margin:GAP:" + TOP_PULL + "; its left side; its right moves nothing in a paragraph set from the "
                + "left",
                "transform:REPORTED", "anchor:WRITTEN");
        node(CanvasLayerNode.class, "name:INERT",
                "width:REPORTED:the width its text wraps at",
                "height:REPORTED:where what it writes, one block under another, runs past it, where a drawing "
                + "in what it writes takes no room in Word, and where it is not measured, composed in a table "
                + "cell or with no layout; where it only draws, before a band's layer's first block, inside "
                + "drawings held whole, as a layer laid over another or in a block a canvas round it counts "
                + "as taking no room, the room is theirs; any other is written, as the room under what it "
                + "writes, or as its whole box where it only draws",
                "placements:REPORTED:where what it writes stands, but in the body's flow, holding only drawing "
                + "and plain paragraphs it places side by side or out of reading order, whose paragraphs stand "
                + "in text boxes where it places them; its drawings stand where it places them",
                "clipPolicy:INERT:the page clips no canvas",
                "padding:GAP:" + TOP_PULL + "; " + BOTTOM_PULL + "; any other is written",
                "margin:GAP:" + TOP_PULL + "; " + BOTTOM_PULL + "; any other is written");
        node(ChartNode.class, "name:INERT", "spec:REPORTED:as a Word chart, as its kind's entries say",
                "style:REPORTED:as its parts' entries say",
                "margin:REPORTED:on the left, in the chart's note; above and below, written as its paragraph's space; "
                + "written as its data table, above and below in its note too, below a block a band or a column "
                + "measures from written",
                "padding:REPORTED:on the left, in the chart's note; above and below, written as its paragraph's space; "
                + "written as its data table, above and below in its note too, below a block a band or a column "
                + "measures from written");
        node(ContainerNode.class, "name:INERT", "children:WRITTEN", "spacing:WRITTEN",
                "padding:GAP:" + PADDING_BELOW_ZERO + "; " + TOP_PULL + "; " + BOTTOM_PULL + "; any other is written",
                "margin:GAP:" + TOP_PULL + "; " + BOTTOM_PULL + "; " + SPACE_BELOW_AT_THE_FOOT + "; " + PULL + "; "
                + LEFT_EDGE,
                "fillColor:REPORTED:" + RIGHT_END + "; " + LEFT_EDGE + "; " + PANEL_TRANSLUCENCY,
                "stroke:REPORTED:" + RIGHT_BORDER + "; " + RIGHT_END + "; " + LEFT_EDGE + "; " + PANEL_BORDERS,
                "cornerRadius:REPORTED", "borders:REPORTED:" + RIGHT_BORDER + "; " + RIGHT_END + "; " + LEFT_EDGE + "; " + PANEL_BORDERS,
                "anchor:REPORTED:where it writes no paragraph and no paragraph carries the first drawing of its "
                + "own — it draws nothing, its first drawing stands on a page nothing is written on, or it is "
                + "composed in a table's cell — which has no bookmark; otherwise, in the flow or as a layer "
                + "stack's column, it is bookmarked round what it writes, or, of drawings alone, where its first "
                + "drawing is anchored",
                "bookmarkOptions:REPORTED", "flowWidth:REPORTED:of an unpainted one, a panel in a table cell and a layer stack's column");
        node(EllipseNode.class, "name:INERT", "width:REPORTED:" + DRAWING_DROPPED, "height:REPORTED:" + DRAWING_DROPPED,
                "fillColor:REPORTED:" + DRAWING_DROPPED, "stroke:REPORTED:" + DRAWING_DROPPED, "linkTarget:REPORTED",
                "bookmarkOptions:REPORTED", "padding:REPORTED:" + DRAWING_DROPPED, "margin:REPORTED:" + DRAWING_DROPPED,
                "transform:REPORTED",
                "anchor:REPORTED");
        node(ImageNode.class, "name:INERT", "imageData:WRITTEN", "width:WRITTEN", "height:WRITTEN",
                "scale:WRITTEN", "fitMode:WRITTEN", "linkTarget:REPORTED",
                "bookmarkOptions:REPORTED",
                "padding:GAP:" + TOP_PULL + "; its left side; its right moves nothing in a paragraph set from the "
                + "left; drawn beside its text or over its badge, all of it",
                "margin:GAP:" + TOP_PULL + "; its left side; its right moves nothing in a paragraph set from the "
                + "left",
                "transform:REPORTED",
                "anchor:WRITTEN",
                "altText:WRITTEN:" + DESCRIPTION);
        node(LayerStackNode.class, "name:INERT",
                "layers:GAP:" + DRAWING_OVER_TEXT + "; " + LAYER_PAST_THE_EDGE + "; " + COMPOSED_STACK_LAYER + "; "
                + LAYER_UNLAID + "; one the page starts above where the layers before it end, which is written under "
                + "them; composed in a table cell or with no layout, more than one of them written, not measured; "
                + "their drawings stack as the page paints them, by their z-index, among those behind the text "
                + "and among those in front of it; the one of a stack of one layer its offset moves down or up, "
                + "or across in a table cell, or at all with no place of its own in the layout, and one set left "
                + "of the stack in a table cell further than the indents round it give",
                "padding:GAP:" + TOP_PULL + "; " + BOTTOM_PULL + "; " + SPACE_BELOW_AT_THE_FOOT
                + "; any other is written",
                "margin:GAP:" + TOP_PULL + "; " + BOTTOM_PULL + "; " + SPACE_BELOW_AT_THE_FOOT
                + "; any other is written",
                "clipToBounds:REPORTED:where it cuts what its layers paint; composed in a table cell, on its table");
        node(LineNode.class, "name:INERT", "width:REPORTED:" + DRAWING_DROPPED, "height:REPORTED:" + DRAWING_DROPPED,
                "startX:REPORTED:" + DRAWING_DROPPED, "startY:REPORTED:" + DRAWING_DROPPED,
                "endX:REPORTED:" + DRAWING_DROPPED, "endY:REPORTED:" + DRAWING_DROPPED,
                "stroke:REPORTED:its translucency, as a rule's, flattened against the colour under it, and as a "
                + "rule, " + BORDER_WIDTH + "; drawn, its alpha is written; " + DRAWING_DROPPED,
                "linkTarget:REPORTED",
                "bookmarkOptions:REPORTED",
                "padding:GAP:" + PULL_UNRECKONED + "; as a rule, " + PULLED_UP + "; " + DRAWING_DROPPED,
                "margin:GAP:" + PULL_UNRECKONED + "; as a rule, " + PULLED_UP + "; " + DRAWING_DROPPED,
                "transform:REPORTED",
                "dashPattern:REPORTED:a rule's, in Word's own dash or dots for a border, not the pattern's lengths; "
                + "drawn, it is written; " + DRAWING_DROPPED,
                "anchor:REPORTED:drawn; a rule in the flow is bookmarked",
                "lineCap:REPORTED:a rule's other than butt, a border ending flat; drawn, it is written; "
                + DRAWING_DROPPED,
                "fillWidth:WRITTEN",
                "keepWithNext:REPORTED:of a line drawn in the flow the page keeps blocks together in; " + KEEP);
        node(ListNode.class, "name:INERT",
                "items:REPORTED:" + LIST_PICTURE + "; a blank one a hangingIndent list draws as its marker alone, the "
                + "marks of one "
                + "the page reads as markdown, and a chip's translucent fill, flattened against the colour under "
                + "it; any other is written",
                "nestedItems:GAP:" + MARKER_ROLE_UNREAD + "; " + ITEM_BLOCKS_UNLAID + "; " + LIST_PICTURE
                + "; the marks of one the page reads as markdown, and a chip's "
                + "translucent fill, "
                + "flattened against the colour under it; any other is written",
                "marker:GAP:" + MARKER_ROLE_UNREAD + "; " + LIST_PICTURE + "; any other is written",
                "textStyle:WRITTEN", "align:REPORTED",
                "lineSpacing:REPORTED:where the layout's items are not its own and one wraps, an item run "
                + "onto the next page among them; composed in a table cell, its wrapping not measured; "
                + "with no layout, in the section's note",
                "itemSpacing:WRITTEN",
                "continuationIndent:REPORTED:where an item wraps, or its lines are not read, in a markerless "
                + "list or a tree of items without hangingIndent, the only lists the page sets it in",
                "normalizeMarkers:WRITTEN", "padding:GAP:" + TOP_PULL + "; " + BOTTOM_PULL + "; any other is written",
                "margin:GAP:" + TOP_PULL + "; " + BOTTOM_PULL + "; any other is written",
                "hangingIndent:REPORTED:where an item stands at a stated column, a space past its marker or "
                + "two spaces a level in",
                "markerGap:REPORTED:where an item stands at a stated column, a space past its marker or "
                + "two spaces a level in");
        node(PageBreakNode.class, "name:INERT", "margin:INERT");
        node(PageFieldNode.class, "name:INERT", "kind:REPORTED:" + FIELD_OUTSIDE_A_ZONE,
                "textStyle:REPORTED:" + FIELD_OUTSIDE_A_ZONE,
                "align:REPORTED:the page sets a field in a box a point wider than its number, which its "
                + "alignment moves it up to that point within; in a page zone, where its part stands is the "
                + "zone's note; " + FIELD_OUTSIDE_A_ZONE,
                "padding:REPORTED:at its sides, and above and below beside other parts, where they stand the "
                + "field off the place Word sets it on the zone's line; a lone or tallest field's above and "
                + "below are written, where its line stands; " + FIELD_OUTSIDE_A_ZONE,
                "margin:REPORTED:at its sides, and above and below beside other parts, where they stand the "
                + "field off the place Word sets it on the zone's line; a lone or tallest field's above and "
                + "below are written, where its line stands; " + FIELD_OUTSIDE_A_ZONE);
        node(PageReferenceNode.class, "name:INERT",
                "anchor:REPORTED:where the anchor has no bookmark, its number is written as text",
                "textStyle:WRITTEN", "align:WRITTEN", "placeholderText:WRITTEN",
                "padding:GAP:" + PULL_UNRECKONED + "; " + PULLED_UP + "; the sides its alignment sets it from",
                "margin:GAP:" + PULL_UNRECKONED + "; " + PULLED_UP + "; the sides its alignment sets it from");
        node(ParagraphNode.class, "name:INERT",
                "text:REPORTED:where the page reads it as markdown, written as the page sets it where its lines "
                + "hold the pieces read so, a heading written taller than its line named; its marks written as letters "
                + "where the lines hold other letters or none, and not measured where they are not read and the "
                + "page's parser drops a mark; any other is written",
                "inlineRuns:REPORTED:a chip's translucent fill, flattened against the colour under it, with what "
                + "else of its shape Word cannot hold; a run's translucent colour is written as Word's text fill",
                "textStyle:WRITTEN", "align:WRITTEN",
                "lineSpacing:GAP:" + LINE_GAP_UNREAD + "; with no layout, in the section's note; in a page zone, "
                + "where its part stands is the zone's note; any other is written",
                "bulletOffset:REPORTED:its letters before the first line; over the flow, as a side of an "
                + "overlay's pair or as a badge's text, the room it sets lines in by where that moves one",
                "indentStrategy:REPORTED:as its bulletOffset's: a prefix's letters before the first line, and over "
                + "the flow the room it sets lines in by where that moves one; any other is written",
                "linkTarget:WRITTEN",
                "bookmarkOptions:REPORTED:a title that is not the text Word lists it by, a pair's whole line for "
                + "a side of one; a level past Word's ninth that shares it with another; the right side's of a "
                + "pair whose left holds the level",
                "padding:GAP:" + PULL_UNRECKONED + "; " + PULLED_UP + "; " + PULL,
                "margin:GAP:" + PULL_UNRECKONED + "; " + PULLED_UP + "; " + PULL,
                "autoSize:REPORTED:where the layout does not tell the size the page fits the text in the "
                + "paragraph's style to — no lines read, lines in sizes that do not say which is the "
                + "paragraph's, or one paragraph added at more than one place — the text written at its "
                + "style's, not measured; any other is written, at the size the page fits it to",
                "verticalAlign:GAP:" + SEAT_UNREAD + "; its first text line's seat for all its lines, a line in "
                + "another size or face named from half a point; " + BADGE_SEAT + "; any other is written",
                "anchor:WRITTEN", "direction:WRITTEN");
        node(PathNode.class, "name:INERT", "width:REPORTED:" + DRAWING_DROPPED, "height:REPORTED:" + DRAWING_DROPPED,
                "segments:REPORTED:" + DRAWING_DROPPED, "fillColor:REPORTED:" + DRAWING_DROPPED, "fillPaint:REPORTED",
                "stroke:REPORTED:" + DRAWING_DROPPED, "strokePaint:REPORTED", "padding:REPORTED:" + DRAWING_DROPPED,
                "margin:REPORTED:" + DRAWING_DROPPED, "dashPattern:REPORTED:" + DRAWING_DROPPED,
                "lineCap:REPORTED:" + DRAWING_DROPPED,
                "lineJoin:REPORTED:" + DRAWING_DROPPED);
        node(PolygonNode.class, "name:INERT", "width:REPORTED:" + DRAWING_DROPPED, "height:REPORTED:" + DRAWING_DROPPED,
                "points:REPORTED:" + DRAWING_DROPPED, "fillColor:REPORTED:" + DRAWING_DROPPED,
                "stroke:REPORTED:" + DRAWING_DROPPED, "padding:REPORTED:" + DRAWING_DROPPED,
                "margin:REPORTED:" + DRAWING_DROPPED);
        node(RowNode.class, "name:INERT", "children:WRITTEN", "weights:WRITTEN", "gap:WRITTEN",
                "padding:GAP:" + TOP_PULL + "; " + BOTTOM_PULL + "; " + SPACE_BELOW_AT_THE_FOOT + "; "
                + PADDING_BELOW_ZERO + "; any other is written",
                "margin:GAP:" + TOP_PULL + "; " + BOTTOM_PULL + "; " + SPACE_BELOW_AT_THE_FOOT
                + "; any other is written",
                "fillColor:REPORTED:" + RIGHT_END + "; " + LEFT_EDGE + "; " + ROW_PAINT,
                "stroke:REPORTED:" + RIGHT_BORDER + "; " + RIGHT_END + "; " + LEFT_EDGE + "; " + ROW_PAINT,
                "cornerRadius:REPORTED:a panel's corners, which a Word table cell does not round; with no paint "
                + "it paints nothing",
                "borders:REPORTED:" + RIGHT_BORDER + "; " + RIGHT_END + "; " + LEFT_EDGE + "; " + ROW_PAINT,
                "columns:REPORTED:" + ROW_COLUMNS_UNLAID + "; " + ROW_AUTO_ROOM + "; " + ROW_COLUMNS,
                "verticalAlign:WRITTEN",
                "arrangement:REPORTED:" + ROW_COLUMNS);
        // The wrappers the layout adds round a timeline's parts, public records the export writes
        // through to their child.
        node(com.demcha.compose.document.layout.LayoutAnchorNode.class, "name:INERT", "id:INERT", "child:WRITTEN");
        node(com.demcha.compose.document.layout.HorizontalBandsNode.class, "name:INERT", "key:INERT",
                "child:WRITTEN");
        node(com.demcha.compose.document.layout.HorizontalBandContentNode.class, "name:INERT", "key:INERT",
                "slot:WRITTEN", "child:WRITTEN");
        node(SectionNode.class, "name:INERT", "children:WRITTEN", "spacing:WRITTEN",
                "padding:GAP:" + PADDING_BELOW_ZERO + "; " + TOP_PULL + "; " + BOTTOM_PULL + "; any other is written",
                "margin:GAP:" + TOP_PULL + "; " + BOTTOM_PULL + "; " + SPACE_BELOW_AT_THE_FOOT + "; " + PULL + "; "
                + LEFT_EDGE,
                "fillColor:REPORTED:" + RIGHT_END + "; " + LEFT_EDGE + "; " + PANEL_TRANSLUCENCY,
                "stroke:REPORTED:" + RIGHT_BORDER + "; " + RIGHT_END + "; " + LEFT_EDGE + "; " + PANEL_BORDERS,
                "cornerRadius:REPORTED", "borders:REPORTED:" + RIGHT_BORDER + "; " + RIGHT_END + "; " + LEFT_EDGE + "; " + PANEL_BORDERS,
                "keepTogether:REPORTED:" + KEEP,
                "anchor:REPORTED:where it writes no paragraph and no paragraph carries the first drawing of its "
                + "own — it draws nothing, its first drawing stands on a page nothing is written on, or it is "
                + "composed in a table's cell — which has no bookmark; otherwise, in the flow or as a layer "
                + "stack's column, it is bookmarked round what it writes, or, of drawings alone, where its first "
                + "drawing is anchored",
                "bleed:REPORTED:of a panel the page bleeds, in the flow it pages",
                "bookmarkOptions:REPORTED", "keepWithNext:REPORTED:" + KEEP,
                "flowWidth:REPORTED:of an unpainted one, a panel in a table cell and a layer stack's column");
        node(ShapeContainerNode.class, "name:INERT",
                "outline:REPORTED:" + PANEL_WIDER_THAN_ITS_CELL + "; drawn as a shape, corners whose radii differ once "
                + "held to half its shorter side "
                + "at the largest of them; a painted box holding text "
                + "written as a panel, in a table cell or placed in the body — but a badge's few letters and a title "
                + "and its dates on one line — its corners square; one no shape "
                + "draws, or composed in a table cell with nowhere to draw it, dropped",
                "layers:GAP:" + DRAWING_OVER_TEXT + "; written inline one after another in source order where it "
                + "writes them in the "
                + "flow; drawn where the page puts them where they are all drawing, the shape named as written "
                + "as one drawn shape holding its text where they are its letters, or as drawing alone where it "
                + "holds its room in the flow, and unreported where it holds none — nested in another overlay "
                + "that gives it no place — stacked as the "
                + "page paints them among those behind the text and among those in front of it; a panel's in its "
                + "cell, at its first written layer's height, held across to its box — a paragraph's, and in the "
                + "body any layer set away from the shape's left or of a width of its own — and named where "
                + "one follows the first, is moved down or up, is set past the shape's side, or is set across by "
                + "a box the layout does not give, or where a body panel's run past its outline's foot unclipped; "
                + "one set left of its content in a table cell further than the "
                + "indents round it give",
                "clipPolicy:REPORTED:where it cuts what its layers paint; composed in a table cell, on its table; a "
                + "body panel's cutting past its outline's foot written as the panel's exact height, square",
                "fillColor:REPORTED:" + RIGHT_END + "; " + LEFT_EDGE + "; its translucency, as a panel's, flattened "
                + "against the colour under it; drawn, its alpha is written; any other is written",
                "stroke:REPORTED:" + RIGHT_BORDER + "; " + RIGHT_END + "; " + LEFT_EDGE + "; its translucency, as a "
                + "panel's border, "
                + "flattened against the "
                + "panel's fill or "
                + "the colour under it, and as a panel's, " + BORDER_WIDTH + "; drawn, its alpha and its width "
                + "are written; any other is written",
                "padding:GAP:" + TOP_PULL + "; " + BOTTOM_PULL + "; " + LEFT_EDGE + "; written as a panel's, in a "
                + "table cell or the body, round its outline as a margin "
                + "is, and below it, where its table ends its cell and the cell sets what it holds at its middle or "
                + "foot, as far as Word does not count it there; any other is written",
                "margin:GAP:" + TOP_PULL + "; " + BOTTOM_PULL + "; " + LEFT_EDGE + "; written as a panel's in a "
                + "table cell, below it, "
                + "where its table ends "
                + "its cell "
                + "and the cell sets what it holds at its middle or foot, as far as Word does not count it "
                + "there; any other is written",
                "transform:REPORTED");
        node(ShapeNode.class, "name:INERT", "width:REPORTED:" + DRAWING_DROPPED, "height:REPORTED:" + RULE_WIDTH,
                "fillColor:REPORTED:" + RULE_TRANSLUCENCY,
                "stroke:REPORTED:" + DRAWING_DROPPED,
                "cornerRadius:REPORTED:corners unequal once held to half its shorter side, drawn at the largest "
                + "radius; " + DRAWING_DROPPED,
                "linkTarget:REPORTED", "bookmarkOptions:REPORTED",
                "padding:GAP:" + TOP_PULL + "; " + DRAWING_DROPPED,
                "margin:GAP:" + TOP_PULL + "; " + DRAWING_DROPPED, "transform:REPORTED", "fillPaint:REPORTED",
                "anchor:REPORTED:drawn; a rule in the flow is bookmarked",
                "divider:WRITTEN:which Word object the box becomes — a divider in the flow, only a "
                + "fill and no taller than Word's thickest border, is the bordered paragraph that "
                + "is Word's own rule; one thicker than that border, stroked wide enough to draw, "
                + "rounded or transformed, one inside a layer stack — of one layer too —, a "
                + "canvas or a shape container, and any box of a "
                + "colour that is no divider, a drawing; one that paints nothing — no fill and no "
                + "stroke — or only a gradient, dropped; " + DRAWING_DROPPED);
        node(SpacerNode.class, "name:INERT", "width:WRITTEN",
                "height:GAP:" + STAND_IN_LEFT_EMPTY + "; any other is written",
                "padding:REPORTED:above and below; below a block a band or a column measures from, written",
                "margin:REPORTED:above and below; below a block a band or a column measures from, written",
                "grow:WRITTEN");
        node(TableNode.class, "name:INERT",
                "columns:REPORTED:where one is auto and the layout does not show their widths — composed in a "
                + "table cell, or with a column edge no row shows — the editor's, a fixed one beside it with "
                + "them; with no layout, in the section's note; an auto one's room for an editor's face, where "
                + "its cells' margins do not hold it, written past the page's width, named (right end); any "
                + "other is written",
                "rows:GAP:" + PADDING_BELOW_ZERO + "; " + CELL_PADDING + "; " + CELL_TRANSLUCENCY,
                "defaultCellStyle:GAP:" + PADDING_BELOW_ZERO + "; " + CELL_PADDING + "; " + CELL_TRANSLUCENCY,
                "rowStyles:GAP:" + PADDING_BELOW_ZERO + "; " + CELL_PADDING + "; " + CELL_TRANSLUCENCY,
                "columnStyles:GAP:" + PADDING_BELOW_ZERO + "; " + CELL_PADDING + "; " + CELL_TRANSLUCENCY,
                "width:WRITTEN", "linkTarget:REPORTED",
                "bookmarkOptions:REPORTED",
                "padding:GAP:" + TOP_PULL + "; " + BOTTOM_PULL + "; " + SPACE_BELOW_AT_THE_FOOT
                + "; any other is written",
                "margin:GAP:" + TOP_PULL + "; " + BOTTOM_PULL + "; " + SPACE_BELOW_AT_THE_FOOT
                + "; any other is written",
                "repeatedHeaderRowCount:WRITTEN",
                "anchor:WRITTEN");
    }

    @Test
    void everyNodeKindGraphComposeShipsHasAnEntry() throws Exception {
        // Every concrete one, nested or not, public or not: the export counts all of them as its
        // own (DocxSemanticBackend.isBuiltIn), so none may go undecided — but the layout pieces no
        // document holds.
        assertThat(names(nodeClasses()))
                .as("the node classes of %s: a kind with no entry has fields nobody decided "
                    + "the DOCX export's answer for", PACKAGES)
                .containsExactlyInAnyOrderElementsOf(names(NODES.keySet()));
    }

    @Test
    void everyNodeKindGraphComposeShipsIsARecord() throws Exception {
        // The ledger reads a node's fields as its record components; a node class that is not a
        // record would have fields this test cannot see, and so no decision for any of them.
        assertThat(nodeClasses()).as("node classes that are not records")
                .filteredOn(kind -> !kind.isRecord()).isEmpty();
    }

    @Test
    void everyFieldOfEveryNodeHasAnEntry() {
        Map<String, Set<String>> undecided = new LinkedHashMap<>();
        Map<String, Set<String>> stale = new LinkedHashMap<>();
        NODES.forEach((kind, entries) -> {
            Set<String> fields = components(kind);
            Set<String> missing = new TreeSet<>(fields);
            missing.removeAll(entries.keySet());
            Set<String> extra = new TreeSet<>(entries.keySet());
            extra.removeAll(fields);
            if (!missing.isEmpty()) {
                undecided.put(kind.getSimpleName(), missing);
            }
            if (!extra.isEmpty()) {
                stale.put(kind.getSimpleName(), extra);
            }
        });
        assertThat(undecided).as("fields with no entry: decide whether the DOCX export writes them, "
                                 + "reports them, or has nothing to carry, and say which here").isEmpty();
        assertThat(stale).as("entries for fields the node no longer has").isEmpty();
    }

    @Test
    void everyOutputOptionHasAnEntry() {
        assertThat(components(DocumentOutputOptions.class))
                .as("the output options a session hands every export")
                .containsExactlyInAnyOrderElementsOf(OUTPUT_OPTIONS.keySet());
    }

    @Test
    void everyPartOfWhatASessionHandsAnExportHasAnEntry() {
        assertThat(components(com.demcha.compose.document.backend.semantic.SemanticExportContext.class))
                .as("the context a session hands a semantic export")
                .containsExactlyInAnyOrderElementsOf(EXPORT_CONTEXT.keySet());
        assertThat(components(com.demcha.compose.document.layout.LayoutGraph.class))
                .as("the layout it hands")
                .containsExactlyInAnyOrderElementsOf(LAYOUT.keySet());
    }

    @Test
    void everyPartOfAFontFamilyASessionRegistersHasAnEntry() {
        Class<?> family = com.demcha.compose.font.FontFamilyDefinition.class;
        // A final class, read as its own instance fields: one that could be extended would have
        // parts of its subclasses' no entry here could name.
        assertThat(Modifier.isFinal(family.getModifiers())).as("a font family definition is final").isTrue();
        Set<String> fields = Arrays.stream(family.getDeclaredFields())
                .filter(field -> !Modifier.isStatic(field.getModifiers()) && !field.isSynthetic())
                .map(java.lang.reflect.Field::getName)
                .collect(Collectors.toCollection(TreeSet::new));
        assertThat(fields)
                .as("the parts of each font family the export context hands: a part with no entry is one "
                    + "nobody decided the DOCX export's answer for")
                .containsExactlyInAnyOrderElementsOf(FONT_FAMILY.keySet());
        // The two descriptors are read as their four faces, which the entries above speak of: a
        // part added to either is one those entries do not cover.
        assertThat(components(com.demcha.compose.font.FontFamilyDefinition.FontSourceSet.class))
                .as("the faces a family's files give").containsExactlyInAnyOrder("regular", "bold", "italic",
                        "boldItalic");
        assertThat(components(com.demcha.compose.font.FontFamilyDefinition.Standard14Family.class))
                .as("the faces a standard font family names").containsExactlyInAnyOrder("regular", "bold",
                        "italic", "boldItalic");
    }

    private static void node(Class<? extends DocumentNode> kind, String... specs) {
        NODES.put(kind, fields(specs));
    }

    /** {@code field:FATE}, or {@code field:FATE:a note}, as {@code field:REPORTED:the cases the report names}. */
    static Map<String, Entry> fields(String... specs) {
        Map<String, Entry> entries = new LinkedHashMap<>();
        for (String spec : specs) {
            String[] parts = spec.split(":", 3);
            Entry entry = new Entry(Fate.valueOf(parts[1]), parts.length > 2 ? parts[2] : "");
            if (entry.fate() == Fate.GAP && GAPS.stream().noneMatch(entry.note()::startsWith)) {
                throw new IllegalStateException("a gap whose note opens with no known case, for " + parts[0]);
            }
            if (entries.put(parts[0], entry) != null) {
                throw new IllegalStateException("two entries for " + parts[0]);
            }
        }
        return entries;
    }

    private static Set<String> components(Class<?> record) {
        return Arrays.stream(record.getRecordComponents()).map(RecordComponent::getName)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> names(java.util.Collection<Class<?>> kinds) {
        return kinds.stream().map(Class::getName).collect(Collectors.toCollection(TreeSet::new));
    }

    /**
     * The packages whose node kinds the export counts as its own: the public node records, and
     * the wrappers the layout adds (see {@code DocxSemanticBackend.isBuiltIn}).
     */
    private static final List<String> PACKAGES = List.of(DocumentNode.class.getPackageName(),
            com.demcha.compose.document.layout.LayoutAnchorNode.class.getPackageName());

    /**
     * Node kinds of {@link #PACKAGES} the export never receives: the pieces a list whose items
     * hold blocks is laid out as, which live only in that list's prepared layout. No author can
     * build one, and the document the export reads holds the list itself, so they have no field
     * for the export to answer for.
     */
    private static final Set<String> LAYOUT_PIECES = Set.of(
            "com.demcha.compose.document.layout.ListItemBlocks$Rows",
            "com.demcha.compose.document.layout.ListItemBlocks$Blocks");

    @Test
    void theLayoutPiecesLeftOutAreNodesNoAuthorCanBuild() throws Exception {
        for (String name : LAYOUT_PIECES) {
            Class<?> piece = Class.forName(name, false, DocumentNode.class.getClassLoader());
            assertThat(DocumentNode.class.isAssignableFrom(piece)).as("%s is a node", name).isTrue();
            assertThat(Modifier.isPublic(piece.getModifiers())
                       || Modifier.isPublic(piece.getEnclosingClass().getModifiers()))
                    .as("%s or the class it is nested in is public", name).isFalse();
        }
    }

    /**
     * The concrete node classes the core module ships in {@link #PACKAGES} — nested ones, and
     * ones not public, included — but the {@link #LAYOUT_PIECES}.
     */
    static List<Class<?>> nodeClasses() throws IOException, URISyntaxException, ClassNotFoundException {
        Path source = Path.of(DocumentNode.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        List<String> classFiles = new ArrayList<>();
        for (String pkg : PACKAGES) {
            String folder = pkg.replace('.', '/') + "/";
            if (Files.isDirectory(source)) {
                try (Stream<Path> files = Files.list(source.resolve(folder))) {
                    files.map(file -> folder + file.getFileName()).forEach(classFiles::add);
                }
            } else {
                try (JarFile jar = new JarFile(source.toFile())) {
                    jar.stream().map(java.util.zip.ZipEntry::getName)
                            .filter(name -> name.startsWith(folder) && name.indexOf('/', folder.length()) < 0)
                            .forEach(classFiles::add);
                }
            }
        }
        List<Class<?>> kinds = new ArrayList<>();
        for (String file : classFiles) {
            if (!file.endsWith(".class") || file.endsWith("package-info.class")) {
                continue;
            }
            // Loaded without initialising: a nested class's binary name keeps its '$'.
            Class<?> type = Class.forName(file.substring(0, file.length() - ".class".length()).replace('/', '.'),
                    false, DocumentNode.class.getClassLoader());
            if (DocumentNode.class.isAssignableFrom(type)
                && !type.isInterface() && !Modifier.isAbstract(type.getModifiers())
                && !LAYOUT_PIECES.contains(type.getName())) {
                kinds.add(type);
            }
        }
        return kinds;
    }
}
