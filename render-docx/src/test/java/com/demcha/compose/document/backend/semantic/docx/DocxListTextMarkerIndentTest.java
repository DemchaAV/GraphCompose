package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.document.dsl.ListBuilder;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.RichText;
import com.demcha.compose.document.node.ListMarker;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentTextStyle;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A {@code hangingIndent} list's marker made of runs of text — a number written as a styled
 * run, {@code marker(m -> m.style("10.", body))} — stands in the column the page sets it in,
 * as a marker given as text and a drawn one do: the marker, a tab to a stop at the page's text,
 * and every line of the item hung there.
 *
 * <p>It was followed by a space: in Word its text stood 3.3pt left of the page's and its
 * wrapped lines went back under the number. The column is written where the gap after the
 * marker covers what Word may set it wider — each run at its own size, to the half point, and
 * half a point more; a marker that draws a picture beside its text keeps its space.</p>
 */
class DocxListTextMarkerIndentTest {

    private static final DocumentTextStyle BODY = DocumentTextStyle.DEFAULT.withSize(10);
    private static final String LONG = "MARK the item's text, long enough to run onto a second line and a third "
                                       + "line of the page, so that its wrapped lines show where they hang";

    @Test
    void aMarkerOfRunsOfTextHangsItsItemsAtTheColumnAsAMarkerOfTextDoes() throws Exception {
        // The marker given as text is a Word list's level, whose column is the page's.
        long text = column(numbered(l -> l.marker("10."), true));
        XWPFParagraph runs = item(numbered(l -> l.marker((RichText m) -> m.style("10.", BODY)), true));
        XWPFParagraph dot = item(numbered(l -> l.marker((RichText m) -> m.dot(3, DocumentColor.BLACK)), true));

        assertThat(runs.getText()).as("the number, a tab, the item").startsWith("10.\tMARK");
        assertThat(dot.getText()).startsWith("\tMARK");
        for (XWPFParagraph paragraph : List.of(runs, dot)) {
            assertThat(firstLineStart(paragraph)).as("the marker at the item's start").isZero();
            assertThat(leftIndent(paragraph)).as("every line after the first at the text").isEqualTo(tabStop(paragraph));
        }
        assertThat(tabStop(runs)).as("the page's column, as the marker given as text takes it")
                .isEqualTo(text).isGreaterThan(Math.round(6 * 20));
        assertThat(tabStop(dot)).as("the dot's width and the gap").isEqualTo(Math.round((3 + 6) * 20));
    }

    @Test
    void aListOfPlainItemsWithAMarkerOfRunsHangsThemToo() throws Exception {
        long text = column(numbered(l -> l.marker("10."), true));
        XWPFParagraph runs = item(numbered(l -> l.marker((RichText m) -> m.style("10.", BODY)), false));

        assertThat(runs.getText()).startsWith("10.\tMARK");
        assertThat(firstLineStart(runs)).isZero();
        assertThat(leftIndent(runs)).isEqualTo(tabStop(runs)).isEqualTo(text);
    }

    @Test
    void aMarkerOfRunsInSeveralStylesHangsItsItems() throws Exception {
        XWPFParagraph runs = item(numbered(l -> l.marker((RichText m) -> m.style("10", BODY.withSize(12))
                .color(".", DocumentColor.rgb(0, 128, 128))), true));

        assertThat(runs.getText()).startsWith("10.\tMARK");
        assertThat(leftIndent(runs)).isEqualTo(tabStop(runs)).isGreaterThan(Math.round(6 * 20));
        // Each run keeps its own style ahead of the tab.
        assertThat(runs.getRuns().stream().limit(4).map(XWPFRun::text).toList())
                .containsExactly("", "10", ".", "\t");
        assertThat(runs.getRuns().get(1).getFontSizeAsDouble()).as("the number's own size").isEqualTo(12.0);
        assertThat(runs.getRuns().get(2).getColor()).as("the stop's own colour").isEqualTo("008080");
    }

    @Test
    void aMarkerOfRunsInANestingListKeepsItsSpace() throws Exception {
        // Its nested levels are not measured, as for a marker given as text: a top level at the
        // page's column could stand right of the text of the items nested under it. A list that
        // declares depth hands its top level to the depth cascade unless markerFor(0, …) says.
        ListMarker number = ListMarker.ofRuns(RichText.empty().style("10.", BODY).runs());
        XWPFParagraph parent = item(document(l -> l.marker(number).markerFor(0, number)
                .markerGap(6).hangingIndent(true).textStyle(BODY)
                .addItem((RichText t) -> t.style(LONG, BODY), child -> child.addItem("Child"))));

        assertThat(parent.getText()).startsWith("10. MARK").doesNotContain("\t");
        assertThat(parent.getCTP().getPPr() == null || !parent.getCTP().getPPr().isSetTabs()).isTrue();
    }

    @Test
    void aMarkerOfRunsStartingWithASpaceKeepsItsSpace() throws Exception {
        // The layout's marker line does not hold a space ahead of its letters, which Word sets.
        XWPFParagraph paragraph = item(document(l -> l.marker((RichText m) -> m.style(" 10.", BODY))
                .markerGap(12).hangingIndent(true).textStyle(BODY).addItem((RichText t) -> t.style(LONG, BODY))));

        assertThat(paragraph.getText()).doesNotContain("\t");
        assertThat(paragraph.getCTP().getPPr() == null || !paragraph.getCTP().getPPr().isSetTabs()).isTrue();
    }

    @Test
    void aListOfAMarkerOfRunsHangingAtThePagesColumnIsNotNamed() throws Exception {
        assertThat(statedColumnNotes(l -> l.marker((RichText m) -> m.style("10.", BODY)).markerGap(6)))
                .as("its items stand where the page sets them").isEmpty();
        assertThat(statedColumnNotes(l -> l.marker((RichText m) -> m.style("a)", BODY)).markerGap(0)))
                .as("one kept at a space is still named").singleElement().asString().contains("1 of its 1 items");
    }

    @Test
    void aMarkerOfRunsWithNoGapToCoverWordsWidthKeepsItsSpace() throws Exception {
        // Word may set the letters a few hundredths wider: a stop at the page's column could
        // then fall inside the marker, and the tab run on half an inch.
        XWPFParagraph paragraph = item(document(l -> l.marker((RichText m) -> m.style("a)", BODY))
                .markerGap(0).hangingIndent(true).textStyle(BODY).addItem((RichText t) -> t.style(LONG, BODY))));

        assertThat(paragraph.getText()).startsWith("a) MARK");
        assertThat(paragraph.getCTP().getPPr() == null || !paragraph.getCTP().getPPr().isSetTabs()).isTrue();
    }

    @Test
    void aMarkerRunWordSetsLargerTakesItsOwnSizeIntoTheGap() throws Exception {
        // Word sets 10.25pt at 10.5: the number a third of a point wider than the page's, which a
        // gap of 0.7pt does not cover with the half point past it. Weighed at the list's 10pt,
        // which Word sets as it is, the gap would have seemed enough.
        XWPFParagraph paragraph = item(document(l -> l.marker((RichText m) -> m.style("10.", BODY.withSize(10.25)))
                .markerGap(0.7).hangingIndent(true).textStyle(BODY).addItem((RichText t) -> t.style(LONG, BODY))));

        assertThat(paragraph.getText()).startsWith("10. MARK");
    }

    @Test
    void aMarkerOfAChipKeepsItsSpace() throws Exception {
        // A chip's letters stand inside its fill and padding, which Word does not draw around them.
        XWPFParagraph paragraph = item(document(l -> l
                .marker((RichText m) -> m.chip("10.", DocumentColor.BLACK, DocumentColor.rgb(230, 230, 230)))
                .markerGap(12).hangingIndent(true).textStyle(BODY).addItem((RichText t) -> t.style(LONG, BODY))));

        assertThat(paragraph.getText()).doesNotContain("\t").contains("10. MARK");
        assertThat(paragraph.getCTP().getPPr() == null || !paragraph.getCTP().getPPr().isSetTabs()).isTrue();
    }

    @Test
    void aMarkerOfRunsEndingInASpaceKeepsItsSpace() throws Exception {
        // Word sets the run's space ahead of any tab: a stop measured past the letters could
        // fall inside it.
        XWPFParagraph paragraph = item(document(l -> l.marker((RichText m) -> m.style("10. ", BODY))
                .markerGap(12).hangingIndent(true).textStyle(BODY).addItem((RichText t) -> t.style(LONG, BODY))));

        assertThat(paragraph.getText()).doesNotContain("\t");
    }

    private static XWPFDocument numbered(Consumer<ListBuilder> marker, boolean itemsOfRuns) throws Exception {
        return document(l -> {
            l.hangingIndent(true).markerGap(6).textStyle(BODY);
            marker.accept(l);
            if (itemsOfRuns) {
                l.addItem((RichText t) -> t.style(LONG, BODY));
            } else {
                l.addItem(LONG);
            }
        });
    }

    private static XWPFDocument document(Consumer<ListBuilder> list) throws Exception {
        return DocxExports.withLayout(400, 300, 20, page -> page.addList(list));
    }

    private static List<String> statedColumnNotes(Consumer<ListBuilder> list) throws Exception {
        Consumer<PageFlowBuilder> content = page -> page.addList(l -> {
            l.hangingIndent(true).textStyle(BODY);
            list.accept(l);
            l.addItem((RichText t) -> t.style(LONG, BODY));
        });
        return DocxExports.report(400, 300, 20, content).bySubject().getOrDefault("ListNode", List.of()).stream()
                .map(DocxExportReport.Note::detail).filter(detail -> detail.contains("stated column")).toList();
    }

    private static XWPFParagraph item(XWPFDocument document) throws Exception {
        try (document) {
            return document.getParagraphs().stream().filter(p -> p.getText().contains("MARK")).findFirst().orElseThrow();
        }
    }

    /** The column the document's first Word list sets its top level in. */
    private static long column(XWPFDocument document) throws Exception {
        try (document) {
            return DocxListLevels.column(document);
        }
    }

    private static long tabStop(XWPFParagraph paragraph) {
        var stops = paragraph.getCTP().getPPr().getTabs().getTabArray();
        assertThat(stops).hasSize(1);
        return DocxTwips.of(stops[0].getPos());
    }

    /** Where an item's first line starts: its left indent less what it hangs by. */
    private static long firstLineStart(XWPFParagraph paragraph) {
        var properties = paragraph.getCTP().getPPr();
        long hanging = properties == null || !properties.isSetInd() || !properties.getInd().isSetHanging()
                ? 0 : DocxTwips.of(properties.getInd().getHanging());
        return leftIndent(paragraph) - hanging;
    }

    private static long leftIndent(XWPFParagraph paragraph) {
        var properties = paragraph.getCTP().getPPr();
        return properties == null || !properties.isSetInd() || !properties.getInd().isSetLeft()
                ? 0 : DocxTwips.of(properties.getInd().getLeft());
    }
}
