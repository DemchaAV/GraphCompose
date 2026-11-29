package com.demcha.compose.document.regression.split;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.node.TextAlign;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentLetterSpacing;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableColumn;
import com.demcha.compose.document.table.DocumentTableStyle;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Tracking is added once per code point, and a negative value moves the pen backwards,
 * so a word of narrow letters set tight measures narrower than nothing: "ill" at 10pt
 * with -4pt tracking is about 6.7pt of glyphs and -12pt of tracking. The measurement
 * keeps that value — it is where the next glyph starts — but a box built from it was
 * negative, and the layout refused the document.
 *
 * <p>A block that sizes itself to its text counts a line narrower than nothing as
 * nothing: it is as wide as its padding, and a block that fills its column is as wide
 * as the column, as it already was.</p>
 */
class NegativeTrackingBoxWidthTest {

    private static final double EPS = 1e-6;
    private static final double COLUMN_WIDTH = 360.0;
    private static final DocumentTextStyle TIGHT = DocumentTextStyle.DEFAULT
            .withSize(10)
            .withLetterSpacing(DocumentLetterSpacing.points(-4.0));

    @Test
    void aLeftAlignedParagraphNarrowerThanNothingMeasuresAsWideAsItsPadding() {
        LayoutGraph bare = layout(400, 300, flow -> flow.addParagraph(p -> p
                .name("Tight")
                .text("ill")
                .textStyle(TIGHT)));
        LayoutGraph padded = layout(400, 300, flow -> flow.addParagraph(p -> p
                .name("Tight")
                .text("ill")
                .textStyle(TIGHT)
                .padding(new DocumentInsets(0, 6, 0, 4))));

        assertThat(bare.totalPages()).isEqualTo(1);
        assertThat(widestLine(bare)).as("the line itself stays as measured").isNegative();
        assertThat(node(bare, "Tight").placementWidth()).isCloseTo(0.0, within(EPS));
        assertThat(node(padded, "Tight").placementWidth()).isCloseTo(10.0, within(EPS));
    }

    @Test
    void aRightAlignedParagraphNarrowerThanNothingStillFillsTheColumn() {
        LayoutGraph graph = layout(400, 300, flow -> flow.addParagraph(p -> p
                .name("Tight")
                .text("ill")
                .textStyle(TIGHT)
                .align(TextAlign.RIGHT)));

        assertThat(node(graph, "Tight").placementWidth()).isCloseTo(COLUMN_WIDTH, within(EPS));
    }

    /**
     * A 400 x 55 page holds one line, so each line of the paragraph is a piece of its
     * own on its own page.
     */
    @Test
    void everyPieceOfASplitParagraphNarrowerThanNothingMeasuresAsNothing() {
        LayoutGraph graph = layout(400, 55, flow -> flow.addParagraph(p -> p
                .name("Tight")
                .text("ill\nill\nill")
                .textStyle(TIGHT)));

        assertThat(graph.totalPages()).isEqualTo(3);
        List<PlacedFragment> pieces = paragraphFragments(graph);
        assertThat(pieces).hasSize(3);
        assertThat(pieces).allSatisfy(piece -> assertThat(piece.width()).isCloseTo(0.0, within(EPS)));
    }

    @Test
    void aPrefixedListNarrowerThanNothingMeasuresAsNothing() {
        LayoutGraph graph = layout(400, 300, flow -> flow.addList(list -> list
                .name("TightList")
                .textStyle(TIGHT)
                .items("ill", "ill")));

        assertThat(node(graph, "TightList").placementWidth()).isCloseTo(0.0, within(EPS));
    }

    /**
     * Each item of a list on a 400 x 55 page is a piece on its own page.
     */
    @Test
    void everyPieceOfASplitPrefixedListNarrowerThanNothingMeasuresAsNothing() {
        LayoutGraph graph = layout(400, 55, flow -> flow.addList(list -> list
                .name("TightList")
                .textStyle(TIGHT)
                .items("ill", "ill", "ill")));

        assertThat(graph.totalPages()).isEqualTo(3);
        List<PlacedFragment> pieces = paragraphFragments(graph);
        assertThat(pieces).hasSize(3);
        assertThat(pieces).allSatisfy(piece -> assertThat(piece.width()).isCloseTo(0.0, within(EPS)));
    }

    /**
     * Each column of an auto-width table is as wide as its widest cell: a text cell and a
     * cell holding a paragraph, both narrower than nothing, are as wide as their 2pt
     * padding on each side, so the table is 8pt.
     */
    @Test
    void aTableOfCellsNarrowerThanNothingIsAsWideAsTheirPadding() {
        DocumentTableStyle tightCell = DocumentTableStyle.builder().textStyle(TIGHT).padding(2).build();
        LayoutGraph graph = layout(400, 300, flow -> flow.addTable(table -> table
                .name("TightTable")
                .columns(DocumentTableColumn.auto(), DocumentTableColumn.auto())
                .rowCells(
                        DocumentTableCell.text("ill").withStyle(tightCell),
                        DocumentTableCell.node(new ParagraphBuilder().text("ill").textStyle(TIGHT).build())
                                .withStyle(tightCell))));

        assertThat(graph.totalPages()).isEqualTo(1);
        assertThat(node(graph, "TightTable").placementWidth()).isCloseTo(8.0, within(EPS));
    }

    /**
     * The zero-width boxes reach the PDF writer, which draws each line where its pen
     * starts.
     */
    @Test
    void aDocumentOfBlocksNarrowerThanNothingRendersToPdf() throws Exception {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(400, 55)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.pageFlow(flow -> flow
                    .addParagraph(p -> p.text("ill\nill").textStyle(TIGHT))
                    .addList(list -> list.textStyle(TIGHT).items("ill", "ill")));

            byte[] pdf = session.toPdfBytes();

            try (PDDocument document = Loader.loadPDF(pdf)) {
                assertThat(document.getNumberOfPages()).isEqualTo(4);
            }
        }
    }

    private static LayoutGraph layout(double width, double height, Consumer<PageFlowBuilder> content) {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(width, height)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.pageFlow(content);
            return session.layoutGraph();
        }
    }

    private static PlacedNode node(LayoutGraph graph, String name) {
        return graph.nodes().stream()
                .filter(node -> name.equals(node.semanticName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no node named " + name));
    }

    private static List<PlacedFragment> paragraphFragments(LayoutGraph graph) {
        return graph.fragments().stream()
                .filter(fragment -> fragment.payload() instanceof ParagraphFragmentPayload)
                .toList();
    }

    private static double widestLine(LayoutGraph graph) {
        return paragraphFragments(graph).stream()
                .flatMap(fragment -> ((ParagraphFragmentPayload) fragment.payload()).lines().stream())
                .mapToDouble(line -> line.width())
                .max()
                .orElseThrow();
    }
}
