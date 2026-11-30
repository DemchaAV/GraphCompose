package com.demcha.compose.document.regression.passes;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageMarginRule;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.SpacerBuilder;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.layout.payloads.TableRowFragmentPayload;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableColumn;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/**
 * A document with per-page margins or page references is laid out in several passes, and
 * only the layout that is returned may refuse a block that does not fit its page.
 *
 * <p>In the documents below that lay out, the first pass sets the caption in page 1's
 * narrower column, although it lands on page 2. It is taller there than it ends up, and
 * sends the block after it, the table or the table's last row on to page 3. Page 3
 * cannot hold it, except where a test says otherwise. The next pass sets the caption in
 * page 2's column, and the block or the whole table fits under it.</p>
 */
class MultiPassCapacityRefusalTest {

    private static final double EPS = 0.01;
    private static final String CAPTION =
            "A caption of some length that the first page column wraps over more lines than the second "
            + "page column does, since the second page is wider than the first one.";

    /** A4: 662pt of content on every page but page 2, which has 770pt and a wider column. */
    private static DocumentSession a4WithAWidePageTwo() {
        DocumentSession session = GraphCompose.document()
                .pageSize(595, 842)
                .margin(DocumentInsets.of(90))
                .create();
        session.pageMargins(List.of(PageMarginRule.page(2, DocumentInsets.of(36))));
        return session;
    }

    /** 400×400: a 100pt square of content on every page but page 2, where it is 380pt. */
    private static DocumentSession smallWithALargePageTwo() {
        DocumentSession session = GraphCompose.document()
                .pageSize(400, 400)
                .margin(DocumentInsets.of(150))
                .create();
        session.pageMargins(List.of(PageMarginRule.page(2, DocumentInsets.of(10))));
        return session;
    }

    private static DocumentNode spacer(double height) {
        return new SpacerBuilder().width(10).height(height).build();
    }

    static Stream<Named<Consumer<PageFlowBuilder>>> platesOf740pt() {
        return Stream.of(
                Named.of("leaf", flow -> flow.addShape(shape -> shape.name("Plate")
                        .width(300).height(740).fillColor(DocumentColor.GRAY))),
                Named.of("row", flow -> flow.addRow(row -> row.name("Plate")
                        .addSpacer(s -> s.width(80).height(740)))),
                Named.of("layer stack", flow -> flow.addLayerStack(stack -> stack.name("Plate")
                        .back(spacer(740)))));
    }

    @ParameterizedTest
    @MethodSource("platesOf740pt")
    void aBlockThatFitsItsFinalPageIsLaidOutThere(Consumer<PageFlowBuilder> plate) {
        try (DocumentSession session = a4WithAWidePageTwo()) {
            session.pageFlow(flow -> {
                flow.addSpacer(s -> s.width(5).height(655));
                flow.addParagraph(p -> p.name("Caption").text(CAPTION));
                plate.accept(flow);
                flow.addParagraph(p -> p.name("After").text(CAPTION));
            });

            LayoutGraph graph = session.layoutGraph();

            assertThat(graph.totalPages()).isEqualTo(3);
            assertPlaced(graph, "Caption", 2, 780.10, 25.90);
            assertPlaced(graph, "Plate", 2, 40.10, 740);
            assertPlaced(graph, "After", 3, 713.15, 38.85);
        }
    }

    /**
     * Page margins differ, so the first pass cuts the group, and page 3 holds its second
     * row. Nothing is refused.
     */
    @Test
    void aSpanGroupThatFitsItsFinalPageIsLaidOutWhole() {
        try (DocumentSession session = smallWithALargePageTwo()) {
            session.pageFlow(flow -> flow
                    .addSpacer(s -> s.width(5).height(98))
                    .addParagraph(p -> p.name("Caption").text(CAPTION))
                    .addTable(table -> table.name("Table")
                            .columns(DocumentTableColumn.fixed(50), DocumentTableColumn.fixed(45))
                            .rowCells(DocumentTableCell.text("Span").rowSpan(2), DocumentTableCell.node(spacer(150)))
                            .rowCells(DocumentTableCell.node(spacer(90)))));

            LayoutGraph graph = session.layoutGraph();

            assertThat(graph.totalPages()).isEqualTo(2);
            assertPlaced(graph, "Caption", 2, 351.15, 38.85);
            assertPlaced(graph, "Table", 2, 95.15, 256);
            assertThat(tableRowPages(graph)).containsExactly(1, 1);
        }
    }

    /**
     * In the first pass page 2 has no room for the group's first row, and the table is
     * refused on page 3 before any of it is placed.
     */
    @Test
    void aSpanGroupWhoseTableIsRefusedOnlyInTheFirstPassIsLaidOutWhole() {
        try (DocumentSession session = smallWithALargePageTwo()) {
            session.pageFlow(flow -> flow
                    .addSpacer(s -> s.width(5).height(98))
                    .addParagraph(p -> p.name("Caption").text(CAPTION))
                    .addTable(table -> table.name("Table")
                            .columns(DocumentTableColumn.fixed(50), DocumentTableColumn.fixed(45))
                            .rowCells(DocumentTableCell.text("Span").rowSpan(2), DocumentTableCell.node(spacer(230)))
                            .rowCells(DocumentTableCell.node(spacer(70)))));

            LayoutGraph graph = session.layoutGraph();

            assertThat(graph.totalPages()).isEqualTo(2);
            assertPlaced(graph, "Caption", 2, 351.15, 38.85);
            assertPlaced(graph, "Table", 2, 35.15, 316);
            assertThat(tableRowPages(graph)).containsExactly(1, 1);
        }
    }

    /**
     * In the first pass the table's first row stands on page 2 and its second is refused on
     * page 3. The settled layout holds both rows on page 2.
     */
    @Test
    void aTableWhoseLaterRowIsRefusedOnlyInTheFirstPassIsLaidOut() {
        try (DocumentSession session = smallWithALargePageTwo()) {
            session.pageFlow(flow -> flow
                    .addSpacer(s -> s.width(5).height(98))
                    .addParagraph(p -> p.name("Caption").text(CAPTION))
                    .addTable(table -> table.name("Table")
                            .columns(DocumentTableColumn.fixed(95))
                            .rowCells(DocumentTableCell.node(spacer(130)))
                            .rowCells(DocumentTableCell.node(spacer(150)))));

            LayoutGraph graph = session.layoutGraph();

            assertThat(graph.totalPages()).isEqualTo(2);
            assertPlaced(graph, "Table", 2, 55.15, 296);
            assertThat(tableRowPages(graph)).containsExactly(1, 1);
        }
    }

    /**
     * The first pass refuses the plate and then the last block; the settled layout holds
     * the plate and refuses only the last block, on page 3.
     */
    @Test
    void aBlockThatCannotFitItsFinalPageIsTheOneRefused() {
        try (DocumentSession session = a4WithAWidePageTwo()) {
            session.pageFlow(flow -> flow
                    .addSpacer(s -> s.width(5).height(655))
                    .addParagraph(p -> p.name("Caption").text(CAPTION))
                    .addShape(s -> s.name("Plate").width(300).height(740).fillColor(DocumentColor.GRAY))
                    .addShape(s -> s.name("TooTall").width(300).height(700).fillColor(DocumentColor.GRAY)));

            assertThatThrownBy(session::layoutGraph)
                    .isInstanceOf(AtomicNodeTooLargeException.class)
                    .hasMessageContaining("TooTall")
                    .hasMessageContaining("requires outer height 700.0 but page capacity is 662.0");
        }
    }

    /**
     * The section's closing inset stops at the end of page 1, so the page break opens the
     * 100pt page 2, the block's final page.
     */
    @Test
    void aBlockAfterAPageBreakOntoAShortPageThrowsWithThatPagesCapacity() {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(400, 400)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.pageMargins(List.of(PageMarginRule.page(2, new DocumentInsets(150, 20, 150, 20))));
            session.pageFlow(flow -> flow
                    .addSection("Box", box -> box
                            .padding(new DocumentInsets(0, 0, 16, 0))
                            .margin(new DocumentInsets(0, 0, 16, 0))
                            .addSpacer(s -> s.width(5).height(350)))
                    .addPageBreak(b -> {
                    })
                    .addShape(s -> s.name("TooTall").width(100).height(220).fillColor(DocumentColor.GRAY)));

            assertThatThrownBy(session::layoutGraph)
                    .isInstanceOf(AtomicNodeTooLargeException.class)
                    .hasMessageContaining("TooTall")
                    .hasMessageContaining("requires outer height 220.0 but page capacity is 100.0");
        }
    }

    @Test
    void aPageReferenceDocumentStillThrowsForABlockTallerThanAPage() {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(400, 400)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.pageFlow(flow -> flow
                    .addPageReference("end")
                    .addShape(s -> s.name("TooTall").width(100).height(361).fillColor(DocumentColor.GRAY))
                    .addParagraph(p -> p.text("The end").anchor("end")));

            assertThatThrownBy(session::layoutGraph)
                    .isInstanceOf(AtomicNodeTooLargeException.class)
                    .hasMessageContaining("TooTall")
                    .hasMessageContaining("requires outer height 361.0 but page capacity is 360.0");
        }
    }

    /**
     * The pass that refuses the block goes on and fails on the shape, which is wider than
     * its section. The block was refused first, and it is the error reported.
     */
    @Test
    void aBlockRefusedBeforeAnotherErrorInTheSamePassIsTheErrorReported() {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(400, 400)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.pageFlow(flow -> flow
                    .addPageReference("end")
                    .addShape(s -> s.name("TooTall").width(100).height(361).fillColor(DocumentColor.GRAY))
                    .addSection("Box", box -> box
                            .padding(DocumentInsets.of(10))
                            .addShape(s -> s.name("TooWide").width(355).height(20).fillColor(DocumentColor.GRAY)))
                    .addParagraph(p -> p.text("The end").anchor("end")));

            assertThatThrownBy(session::layoutGraph)
                    .isInstanceOf(AtomicNodeTooLargeException.class)
                    .hasMessageContaining("TooTall")
                    .satisfies(refusal -> assertThat(refusal.getSuppressed()).singleElement()
                            .satisfies(failure -> assertThat(failure).hasMessageContaining("TooWide")));
        }
    }

    private static void assertPlaced(LayoutGraph graph, String name, int page, double y, double height) {
        PlacedNode node = graph.nodes().stream()
                .filter(n -> name.equals(n.semanticName()))
                .findFirst()
                .orElseThrow();
        assertThat(node.startPage()).as("%s start page", name).isEqualTo(page - 1);
        assertThat(node.endPage()).as("%s end page", name).isEqualTo(page - 1);
        assertThat(node.placementY()).as("%s y", name).isCloseTo(y, within(EPS));
        assertThat(node.placementHeight()).as("%s height", name).isCloseTo(height, within(EPS));
    }

    private static List<Integer> tableRowPages(LayoutGraph graph) {
        return graph.fragments().stream()
                .filter(f -> f.payload() instanceof TableRowFragmentPayload)
                .map(PlacedFragment::pageIndex)
                .toList();
    }
}
