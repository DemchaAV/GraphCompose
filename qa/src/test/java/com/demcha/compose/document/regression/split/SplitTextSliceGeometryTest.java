package com.demcha.compose.document.regression.split;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.node.TextAlign;
import com.demcha.compose.document.node.TextDirection;
import com.demcha.compose.document.style.DocumentInsets;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Each page's piece of a paragraph or list item that breaks across pages is drawn in
 * the box the whole block was measured with.
 *
 * <p>A right-aligned paragraph — an RTL one included — fills its column, but the piece
 * placed on each page was measured by its own widest line, so its lines were aligned to
 * a box narrower than the column and pinned to its left edge: the right edge of the
 * text missed the column's on every page, and a page holding only a short last line
 * drew it near the left margin. A list item slice was measured at the list
 * style's line height per line, so a line holding a larger run overflowed the slice's
 * box.</p>
 */
class SplitTextSliceGeometryTest {

    private static final double COLUMN_LEFT = 20.0;
    private static final double COLUMN_WIDTH = 360.0;

    private static final String LATIN = ("Alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu nu xi "
            + "omicron pi rho sigma tau upsilon phi chi psi omega. ").repeat(4) + "End.";
    private static final String HEBREW = ("שלום עולם זהו טקסט ארוך בעברית שאמור להישבר לשורות רבות "
            + "ולעבור לעמוד הבא עם מילה קצרה בסוף. ").repeat(4) + "סוף.";

    /**
     * Page 400 x 110 with 20pt margins: 70pt of content, five lines a page.
     */
    @Test
    void rightAlignedParagraphKeepsTheColumnWidthOnEveryPage() {
        LayoutGraph graph = layout(400, 110, flow -> flow.addParagraph(p -> p
                .name("RightPara")
                .text(LATIN)
                .align(TextAlign.RIGHT)));

        assertEveryPieceSpansTheColumn(graph);
    }

    @Test
    void rtlParagraphKeepsTheColumnWidthOnEveryPage() {
        LayoutGraph graph = layout(400, 110, flow -> flow.addParagraph(p -> p
                .name("RtlPara")
                .text(HEBREW)
                .direction(TextDirection.RTL)));

        assertEveryPieceSpansTheColumn(graph);
    }

    @Test
    void centredParagraphKeepsTheColumnWidthOnEveryPage() {
        LayoutGraph graph = layout(400, 110, flow -> flow.addParagraph(p -> p
                .name("CentredPara")
                .text(LATIN)
                .align(TextAlign.CENTER)));

        assertEveryPieceSpansTheColumn(graph);
    }

    /**
     * A piece that is itself split again — the tail of a paragraph three pages long —
     * keeps the column width too, on every page it reaches.
     */
    @Test
    void rightAlignedParagraphKeepsTheColumnWidthAcrossThreePages() {
        LayoutGraph graph = layout(400, 110, flow -> flow.addParagraph(p -> p
                .name("LongRightPara")
                .text(LATIN + " " + LATIN)
                .align(TextAlign.RIGHT)));

        List<PlacedFragment> pieces = paragraphPieces(graph);
        assertThat(graph.totalPages()).isGreaterThanOrEqualTo(3);
        assertThat(pieces).extracting(PlacedFragment::pageIndex)
                .containsExactlyElementsOf(IntStream.range(0, graph.totalPages())
                        .boxed().toList());
        for (PlacedFragment piece : pieces) {
            assertThat(piece.x()).as("page %d x", piece.pageIndex()).isCloseTo(COLUMN_LEFT, within(0.01));
            assertThat(piece.width()).as("page %d width", piece.pageIndex()).isCloseTo(COLUMN_WIDTH, within(0.01));
        }
    }

    /**
     * A left-aligned paragraph is as wide as its text on every page: each piece is as
     * wide as its own widest line, starting at the column's left edge.
     */
    @Test
    void leftAlignedParagraphPieceIsAsWideAsItsOwnLines() {
        LayoutGraph graph = layout(400, 110, flow -> flow.addParagraph(p -> p
                .name("LeftPara")
                .text(LATIN)
                .align(TextAlign.LEFT)));

        List<PlacedFragment> pieces = paragraphPieces(graph);
        assertThat(pieces).hasSizeGreaterThanOrEqualTo(2);
        for (PlacedFragment piece : pieces) {
            ParagraphFragmentPayload payload = (ParagraphFragmentPayload) piece.payload();
            double widest = payload.lines().stream().mapToDouble(line -> line.width()).max().orElseThrow();
            assertThat(piece.x()).isCloseTo(COLUMN_LEFT, within(0.01));
            assertThat(piece.width()).as("page %d", piece.pageIndex()).isCloseTo(widest, within(0.01));
            assertThat(piece.width()).isLessThan(COLUMN_WIDTH);
        }
    }

    /**
     * Page 200 x 95 with 20pt margins: 55pt of content. The item's third line holds a
     * 28pt run, so it is taller than the others; the item breaks after it. Every piece
     * of item text is as tall as its own lines, and the marker shares its row's box.
     */
    @Test
    void richListItemPieceIsAsTallAsItsOwnLines() {
        LayoutGraph graph = layout(200, 95, flow -> flow.addList(list -> list
                .hangingIndent(true)
                .addItem(rich -> rich
                        .plain("Line one text that wraps across ")
                        .size("BIGWORD", 28)
                        .plain(" onto the next lines here to force a split across pages."))));

        assertThat(graph.totalPages()).isEqualTo(2);
        List<PlacedFragment> pieces = graph.fragments().stream()
                .filter(f -> f.payload() instanceof ParagraphFragmentPayload p && !p.lines().isEmpty())
                .toList();
        PlacedFragment marker = pieces.get(0);
        List<PlacedFragment> content = pieces.subList(1, pieces.size());
        assertThat(content).extracting(PlacedFragment::pageIndex).containsExactly(0, 1);
        assertThat(((ParagraphFragmentPayload) content.get(0).payload()).lines()
                .stream().mapToDouble(line -> line.lineHeight()).distinct().count())
                .as("the first page's lines are not all one height")
                .isGreaterThan(1);

        for (PlacedFragment piece : content) {
            ParagraphFragmentPayload payload = (ParagraphFragmentPayload) piece.payload();
            double lines = payload.lines().stream().mapToDouble(line -> line.lineHeight()).sum()
                    + Math.max(0, payload.lines().size() - 1) * payload.lineGap();
            assertThat(piece.height())
                    .as("page %d piece height", piece.pageIndex())
                    .isCloseTo(lines, within(0.01));
            assertThat(piece.y())
                    .as("page %d piece stays above the bottom margin", piece.pageIndex())
                    .isGreaterThanOrEqualTo(20.0 - 0.01);
        }
        assertThat(marker.pageIndex()).isZero();
        assertThat(marker.y()).isCloseTo(content.get(0).y(), within(0.01));
        assertThat(marker.height()).isCloseTo(content.get(0).height(), within(0.01));
    }

    private static void assertEveryPieceSpansTheColumn(LayoutGraph graph) {
        List<PlacedFragment> pieces = paragraphPieces(graph);
        assertThat(graph.totalPages()).isEqualTo(2);
        assertThat(pieces).extracting(PlacedFragment::pageIndex).containsExactly(0, 1);
        for (PlacedFragment piece : pieces) {
            assertThat(piece.x()).as("page %d x", piece.pageIndex()).isCloseTo(COLUMN_LEFT, within(0.01));
            assertThat(piece.width()).as("page %d width", piece.pageIndex()).isCloseTo(COLUMN_WIDTH, within(0.01));
        }
    }

    private static List<PlacedFragment> paragraphPieces(LayoutGraph graph) {
        return graph.fragments().stream()
                .filter(f -> f.payload() instanceof ParagraphFragmentPayload)
                .toList();
    }

    private static LayoutGraph layout(double width, double height, Consumer<PageFlowBuilder> content) {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(width, height)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.pageFlow(content::accept);
            return session.layoutGraph();
        }
    }
}
