package com.demcha.compose.document.regression.split;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageMarginRule;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.node.TextAlign;
import com.demcha.compose.document.style.DocumentInsets;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * A paragraph that breaks onto a page whose {@link PageMarginRule} sets another left
 * and right margin keeps, on that page, the column of the page it started on.
 *
 * <p>This is the documented per-page-margin contract: each block of content is laid
 * out at the width of the page it begins on, so a margin that changes the content
 * width takes effect where content breaks onto a page the rule covers, and a block is
 * not re-wrapped mid-flow across that page boundary. A block that starts on the page
 * the rule covers is laid out in that page's column.</p>
 *
 * <p>The page is 400 x 110. Page 1 has no left or right margin: a 400pt column at
 * x 0. From page 2 on, pages have a 60pt left and a 20pt right margin: a 320pt column at x 60.
 * Both have 20pt top and bottom margins, so every page holds the same 70pt of
 * content.</p>
 */
class SplitParagraphStartPageColumnTest {

    private static final double START_COLUMN_LEFT = 0.0;
    private static final double START_COLUMN_WIDTH = 400.0;
    private static final double RULE_COLUMN_LEFT = 60.0;
    private static final double RULE_COLUMN_WIDTH = 320.0;

    private static final String TEXT = ("Alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu nu xi "
            + "omicron pi rho sigma tau upsilon phi chi psi omega. ").repeat(3) + "End.";

    @Test
    void splitParagraphContinuationKeepsTheColumnOfThePageItStartedOn() {
        LayoutGraph graph = layout(TextAlign.RIGHT);

        List<PlacedFragment> pieces = pieces(graph, "Spanning");
        assertThat(pieces).extracting(PlacedFragment::pageIndex).containsExactly(0, 1);
        for (PlacedFragment piece : pieces) {
            assertThat(piece.x()).as("page %d x", piece.pageIndex())
                    .isCloseTo(START_COLUMN_LEFT, within(0.01));
            assertThat(piece.width()).as("page %d width", piece.pageIndex())
                    .isCloseTo(START_COLUMN_WIDTH, within(0.01));
        }
    }

    @Test
    void paragraphStartingOnThePageTheRuleCoversUsesThatPagesColumn() {
        LayoutGraph graph = layout(TextAlign.RIGHT);

        assertThat(pieces(graph, "Next")).singleElement().satisfies(next -> {
            assertThat(next.pageIndex()).isEqualTo(1);
            assertThat(next.x()).isCloseTo(RULE_COLUMN_LEFT, within(0.01));
            assertThat(next.width()).isCloseTo(RULE_COLUMN_WIDTH, within(0.01));
        });
    }

    /**
     * A left-aligned piece is as wide as its own lines, so its width alone would not
     * show the column: its lines were broken for the start page's 400pt column and are
     * wider than the 320pt column of the page they continue on.
     */
    @Test
    void leftAlignedContinuationKeepsTheLineBreaksOfItsStartPageColumn() {
        LayoutGraph graph = layout(TextAlign.LEFT);

        List<PlacedFragment> pieces = pieces(graph, "Spanning");
        assertThat(pieces).extracting(PlacedFragment::pageIndex).containsExactly(0, 1);
        PlacedFragment continuation = pieces.get(1);
        ParagraphFragmentPayload payload = (ParagraphFragmentPayload) continuation.payload();
        double widest = payload.lines().stream().mapToDouble(line -> line.width()).max().orElseThrow();

        assertThat(continuation.pageIndex()).isEqualTo(1);
        assertThat(continuation.x()).isCloseTo(START_COLUMN_LEFT, within(0.01));
        assertThat(continuation.width()).isCloseTo(widest, within(0.01));
        assertThat(widest).isGreaterThan(RULE_COLUMN_WIDTH).isLessThanOrEqualTo(START_COLUMN_WIDTH);
    }

    private static List<PlacedFragment> pieces(LayoutGraph graph, String name) {
        return graph.fragments().stream()
                .filter(f -> f.payload() instanceof ParagraphFragmentPayload)
                .filter(f -> f.path() != null && f.path().contains(name + "["))
                .toList();
    }

    private static LayoutGraph layout(TextAlign align) {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(400, 110)
                .margin(DocumentInsets.symmetric(20, 0))
                .create()) {
            session.pageMargins(List.of(
                    PageMarginRule.from(2, new DocumentInsets(20, 20, 20, 60))));
            session.pageFlow(flow -> flow
                    .addParagraph(p -> p.name("Spanning").text(TEXT).align(align))
                    .addParagraph(p -> p.name("Next").text("Next block.").align(align)));
            return session.layoutGraph();
        }
    }
}
