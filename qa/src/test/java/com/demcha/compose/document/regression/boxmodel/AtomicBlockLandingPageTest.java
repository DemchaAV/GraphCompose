package com.demcha.compose.document.regression.boxmodel;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageMarginRule;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/**
 * An atomic block that does not fit the space left on a page moves to the next page,
 * and with per-page margins that page can be shorter than the one it leaves. The block
 * must be measured against the page it lands on: one that cannot fit there throws
 * {@link AtomicNodeTooLargeException} instead of running past the page's bottom margin.
 */
class AtomicBlockLandingPageTest {

    /** 400×400 page: 360pt of content on page 1, 100pt from page 2 on. */
    private static DocumentSession sessionShortFromPageTwo() {
        DocumentSession session = GraphCompose.document()
                .pageSize(400, 400)
                .margin(DocumentInsets.of(20))
                .create();
        session.pageMargins(List.of(PageMarginRule.from(2, new DocumentInsets(150, 20, 150, 20))));
        return session;
    }

    @Test
    void atomicBlockMovedToAShorterPageThrowsInsteadOfOverflowingIt() {
        try (DocumentSession session = sessionShortFromPageTwo()) {
            session.pageFlow(flow -> flow
                    .addSpacer(s -> s.width(100).height(200))        // 160pt left on page 1
                    .addShape(s -> s.name("TooTallForPageTwo").width(100).height(220)
                            .fillColor(DocumentColor.GRAY)));

            assertThatThrownBy(session::layoutGraph)
                    .isInstanceOf(AtomicNodeTooLargeException.class)
                    .hasMessageContaining("TooTallForPageTwo");
        }
    }

    @Test
    void atomicBlockThatFitsTheShorterPageStillMovesThereWithinItsMargins() {
        try (DocumentSession session = sessionShortFromPageTwo()) {
            session.pageFlow(flow -> flow
                    .addSpacer(s -> s.width(100).height(300))        // 60pt left on page 1
                    .addShape(s -> s.name("FitsPageTwo").width(100).height(90)
                            .fillColor(DocumentColor.GRAY)));

            LayoutGraph graph = session.layoutGraph();
            PlacedNode block = node(graph, "FitsPageTwo");

            assertThat(block.startPage()).isEqualTo(1);
            assertThat(block.placementY())
                    .as("the block sits above page 2's 150pt bottom margin")
                    .isGreaterThanOrEqualTo(150 - 1e-6);
            assertThat(block.placementY() + block.placementHeight()).isCloseTo(250, within(1e-6));
        }
    }

    @Test
    void atomicBlockTallerThanAPartlyUsedShortFirstPageMovesToTheTallerSecond() {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(400, 400)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.pageMargins(List.of(PageMarginRule.page(1, new DocumentInsets(150, 20, 150, 20))));
            session.pageFlow(flow -> flow
                    .addSpacer(s -> s.width(100).height(40))         // page 1 holds 100pt
                    .addShape(s -> s.name("FitsPageTwoOnly").width(100).height(220)
                            .fillColor(DocumentColor.GRAY)));

            LayoutGraph graph = session.layoutGraph();
            PlacedNode block = node(graph, "FitsPageTwoOnly");

            assertThat(block.startPage()).isEqualTo(1);
            assertThat(block.placementY()).isGreaterThanOrEqualTo(20 - 1e-6);
        }
    }

    @Test
    void boxWhoseAtomicFirstChildMovesToTheTallerPageMovesWithIt() {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(400, 400)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.pageMargins(List.of(PageMarginRule.page(1, new DocumentInsets(150, 20, 150, 20))));
            session.pageFlow(flow -> flow
                    .addSpacer(s -> s.width(100).height(40))         // page 1 holds 100pt
                    .addSection("Card", section -> section
                            .fillColor(DocumentColor.rgb(235, 240, 248))
                            .addRow(row -> row
                                    .name("TallRow")
                                    .addSpacer(s -> s.width(80).height(220)))));

            LayoutGraph graph = session.layoutGraph();
            PlacedNode card = node(graph, "Card");
            PlacedNode row = node(graph, "TallRow");

            assertThat(row.startPage()).isEqualTo(1);
            assertThat(card.startPage())
                    .as("the box opens where its first unit lands, not on the page it leaves")
                    .isEqualTo(1);
            assertThat(graph.fragments().stream()
                    .filter(f -> f.path().contains("Card") && f.pageIndex() == 0))
                    .as("no fill is left on page 1 beside nothing")
                    .isEmpty();
        }
    }

    @Test
    void boxWhoseKeptTogetherFirstChildMovesToAShorterPageMovesWithIt() {
        // A first child kept whole moves by the keep-together rule, which measures it against
        // the page it leaves. The box must move with it, even when the page it lands on is
        // shorter than the child.
        try (DocumentSession session = sessionShortFromPageTwo()) {
            session.pageFlow(flow -> flow
                    .addSpacer(s -> s.width(100).height(200))        // 160pt left on page 1
                    .addSection("Card", section -> section
                            .fillColor(DocumentColor.rgb(235, 240, 248))
                            .addSection("KeptWhole", kept -> kept
                                    .keepTogether()                  // 220pt: fits page 1, not page 2
                                    .addSpacer(s -> s.width(80).height(55))
                                    .addSpacer(s -> s.width(80).height(55))
                                    .addSpacer(s -> s.width(80).height(55))
                                    .addSpacer(s -> s.width(80).height(55)))));

            LayoutGraph graph = session.layoutGraph();
            PlacedNode card = node(graph, "Card");
            PlacedNode kept = node(graph, "KeptWhole");

            assertThat(kept.startPage()).as("the child kept whole leaves page 1").isEqualTo(1);
            assertThat(card.startPage())
                    .as("the box opens where its first unit lands, not on the page it leaves")
                    .isEqualTo(1);
            assertThat(graph.fragments().stream()
                    .filter(f -> f.path().contains("Card") && f.pageIndex() == 0))
                    .as("no fill is left on page 1 beside nothing")
                    .isEmpty();
        }
    }

    @Test
    void atomicBlockTallerThanAnEmptyShortFirstPageStillThrows() {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(400, 400)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.pageMargins(List.of(PageMarginRule.page(1, new DocumentInsets(150, 20, 150, 20))));
            session.pageFlow(flow -> flow
                    .addShape(s -> s.name("TooTallForPageOne").width(100).height(220)
                            .fillColor(DocumentColor.GRAY)));

            assertThatThrownBy(session::layoutGraph)
                    .isInstanceOf(AtomicNodeTooLargeException.class)
                    .hasMessageContaining("TooTallForPageOne");
        }
    }

    private static PlacedNode node(LayoutGraph graph, String name) {
        return graph.nodes().stream()
                .filter(n -> name.equals(n.semanticName()))
                .findFirst()
                .orElseThrow();
    }
}
