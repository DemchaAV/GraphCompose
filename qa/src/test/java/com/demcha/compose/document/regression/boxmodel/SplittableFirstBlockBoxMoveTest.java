package com.demcha.compose.document.regression.boxmodel;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageMarginRule;
import com.demcha.compose.document.dsl.AbstractFlowBuilder;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.SpacerBuilder;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableColumn;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/**
 * A box whose first unit does not fit the space left moves to the next page with it, but
 * which page the unit has to fit depends on what it is. Where page margins differ, the
 * first slice of a block that can split (a table's first row, a paragraph's first line, a
 * list's first item) is measured against the page the box leaves, as in 2.5.3: the split
 * places the block wherever it fits, so the box can be left holding only its padding on a
 * page. An atomic unit (a shape, a row, a layer stack, an empty box) is measured against
 * the next page, where it lands, and the box moves exactly when it does. A unit kept whole
 * is measured against this page by the keep-together rule.
 *
 * <p>Pages are 400 x 400 with a 20pt margin, which leaves 360pt. Unless a test says
 * otherwise, page 2 alone has 150pt top and bottom margins and holds 100pt, and a 300pt
 * spacer leaves 60pt on page 1. Tables hold one row of a spacer and the cell's 8pt of
 * padding. Where a test says "as in 2.5.3", the pages and positions are 2.5.3's.</p>
 */
class SplittableFirstBlockBoxMoveTest {

    private static final double EPS = 0.01;

    private static final List<PageMarginRule> SHORT_PAGE_TWO = List.of(PageMarginRule.page(2, topAndBottom(150)));
    private static final List<PageMarginRule> SHORT_FROM_PAGE_TWO = List.of(PageMarginRule.from(2, topAndBottom(150)));

    /** A one-row 228pt table fits page 1 but not page 2: as in 2.5.3. */
    @Test
    void aPaddedSectionWhoseTableFitsOnlyThisPageMovesAndLeavesItsPaddingOnTheNextPage() {
        LayoutGraph graph = layout(SHORT_PAGE_TWO, 300, flow -> flow
                .addSection("Section", section -> table(section.padding(DocumentInsets.of(10)), "Table", 228)));

        assertThat(graph.totalPages()).isEqualTo(3);
        assertPlaced(graph, "Section", 1, 2, 2, 248);
        assertPlaced(graph, "Table", 2, 2, 152, 228);
    }

    /** Pages 2 and 3 hold 100pt; the later 228pt table lands on page 4: as in 2.5.3. */
    @Test
    void aSectionThatMovesLeavesALaterTallTableAPageThatHoldsIt() {
        List<PageMarginRule> twoShortPages = List.of(
                PageMarginRule.page(2, topAndBottom(150)), PageMarginRule.page(3, topAndBottom(150)));
        LayoutGraph graph = layout(twoShortPages, 300, flow -> {
            flow.addSection("Section", section -> table(section.padding(new DocumentInsets(10, 0, 0, 0)), "Table", 95));
            table(flow, "Later", 228);
        });

        assertThat(graph.totalPages()).isEqualTo(4);
        assertPlaced(graph, "Section", 1, 2, 145, 105);
        assertPlaced(graph, "Table", 2, 2, 155, 95);
        assertPlaced(graph, "Later", 3, 3, 152, 228);
    }

    /** The 95pt row fits page 2 by itself, but not below the padding: as in 2.5.3. */
    @Test
    void aSectionWhoseTableFitsTheNextPageOnlyWithoutItsPaddingStillMoves() {
        LayoutGraph graph = layout(SHORT_PAGE_TWO, 300, flow -> flow
                .addSection("Section", section -> table(section.padding(DocumentInsets.of(10)), "Table", 95)));

        assertThat(graph.totalPages()).isEqualTo(3);
        assertPlaced(graph, "Section", 1, 2, 135, 115);
        assertPlaced(graph, "Table", 2, 2, 285, 95);
    }

    /**
     * The same with every later page 100pt. The section moves as in 2.5.3, but 2.5.3 gives 4
     * pages: page 3 has 5pt left below the table, and 2.5.3 opened page 4 for the section's
     * 10pt bottom padding and recorded the section as ending there. A closing inset that
     * does not fit now stops at the page end, so the section ends with its table on page 3.
     */
    @Test
    void aSectionWhoseTableFitsNoLaterPageWithItsPaddingEndsWithTheTable() {
        LayoutGraph graph = layout(SHORT_FROM_PAGE_TWO, 300, flow -> flow
                .addSection("Section", section -> table(section.padding(DocumentInsets.of(10)), "Table", 95)));

        assertThat(graph.totalPages()).isEqualTo(3);
        assertPlaced(graph, "Section", 1, 2, 135, 115);
        assertPlaced(graph, "Table", 2, 2, 155, 95);
    }

    @Test
    void aFirstBlockThatCannotFitThePageItLandsOnIsStillRefused() {
        assertRefused(SHORT_PAGE_TWO, flow -> flow
                .addSection("Section", section -> section.padding(DocumentInsets.of(10))
                        .addShape(shape -> shape.name("Shape").width(100).height(228).fillColor(DocumentColor.GRAY))), 228);
    }

    /** A table splits only between rows: a first row no page holds is placed past the bottom. */
    @Test
    void aFirstTableRowThatCannotFitThePageItLandsOnRunsPastItsBottom() {
        assertRunsPastTheBottom(layout(SHORT_FROM_PAGE_TWO, 300, flow -> flow
                .addSection("Section", section -> table(section.padding(DocumentInsets.of(10)), "Table", 228))), "Table");
        assertRunsPastTheBottom(layout(SHORT_PAGE_TWO, 300, flow -> flow
                .addSection("Section", section -> table(section, "Table", 228))), "Table");
    }

    /** 5pt used, 355pt left: the section's first unit is 10pt of padding over the row. */
    @Test
    void theCurrentPageBoundKeepsItsTolerance() {
        LayoutGraph within = layout(SHORT_PAGE_TWO, 5, flow -> flow
                .addSection("Section", section -> table(section.padding(DocumentInsets.of(10)), "Table", 350.5)));
        assertThat(node(within, "Section").startPage()).as("360.5pt fits 360pt within the tolerance").isEqualTo(1);
        assertPlaced(within, "Table", 2, 2, 29.5, 350.5);

        assertRunsPastTheBottom(layout(SHORT_PAGE_TWO, 5, flow -> flow
                .addSection("Section", section -> table(section.padding(DocumentInsets.of(10)), "Table", 350.6))),
                "Table");
    }

    /** With equal page heights both bounds are the same number, so nothing changes. */
    @Test
    void pagesOfEqualHeightLayOutAsWithoutPageRules() {
        Consumer<PageFlowBuilder> body = flow -> flow
                .addSection("Section", section -> table(section.padding(DocumentInsets.of(10)), "Table", 228));
        LayoutGraph plain = layout(List.of(), 300, body);
        LayoutGraph unchanged = layout(List.of(PageMarginRule.page(2, DocumentInsets.of(20))), 300, body);
        LayoutGraph sidesOnly = layout(List.of(PageMarginRule.page(2, new DocumentInsets(20, 60, 20, 60))), 300, body);

        assertThat(plain.totalPages()).isEqualTo(2);
        assertPlaced(plain, "Section", 1, 1, 132, 248);
        assertPlaced(plain, "Table", 1, 1, 142, 228);
        for (LayoutGraph graph : List.of(unchanged, sidesOnly)) {
            assertThat(graph.totalPages()).isEqualTo(2);
            assertPlaced(graph, "Section", 1, 1, 132, 248);
            assertPlaced(graph, "Table", 1, 1, 142, 228);
        }
        assertThat(node(sidesOnly, "Section").placementX()).isCloseTo(60, within(EPS));
    }

    /** Both sections move with the table's first row: as in 2.5.3. */
    @Test
    void nestedSectionsMoveWithTheirTable() {
        LayoutGraph tall = layout(SHORT_PAGE_TWO, 300, flow -> nested(flow, 228));
        assertThat(tall.totalPages()).isEqualTo(3);
        assertPlaced(tall, "Outer", 1, 2, -18, 268);
        assertPlaced(tall, "Inner", 1, 2, -8, 248);
        assertPlaced(tall, "Table", 2, 2, 152, 228);

        LayoutGraph shorter = layout(SHORT_PAGE_TWO, 300, flow -> nested(flow, 95));
        assertThat(shorter.totalPages()).isEqualTo(3);
        assertPlaced(shorter, "Outer", 1, 2, 115, 135);
        assertPlaced(shorter, "Inner", 1, 2, 125, 115);
        assertPlaced(shorter, "Table", 2, 2, 285, 95);
    }

    /** Page 2 holds 10pt, less than a line with the padding above it: as in 2.5.3. */
    @Test
    void aParagraphOrListThatFitsOnlyThisPageTakesItsSectionToTheNextPage() {
        List<PageMarginRule> tinyPageTwo = List.of(PageMarginRule.page(2, topAndBottom(195)));

        LayoutGraph paragraph = layout(tinyPageTwo, 345, flow -> flow.addSection("Section", section -> section
                .padding(DocumentInsets.of(10)).addParagraph(p -> p.name("Body").text(words(60)))));
        assertThat(paragraph.totalPages()).isEqualTo(3);
        assertThat(node(paragraph, "Section").startPage()).isEqualTo(1);
        assertThat(node(paragraph, "Body").startPage()).isEqualTo(2);
        assertThat(node(paragraph, "Body").placementY()).isCloseTo(302.30, within(EPS));

        LayoutGraph list = layout(tinyPageTwo, 345, flow -> flow.addSection("Section", section -> section
                .padding(DocumentInsets.of(10)).addList(l -> l.name("Body").items(words(20), words(20), words(20)))));
        assertThat(list.totalPages()).isEqualTo(3);
        assertThat(node(list, "Section").startPage()).isEqualTo(1);
        assertThat(node(list, "Body").startPage()).isEqualTo(2);
        assertThat(node(list, "Body").placementY()).isCloseTo(263.45, within(EPS));
    }

    /**
     * Page 1 holds 40pt and 20pt are left; the first line or item, 25pt below the section's
     * 10pt padding, fits only page 2. The section stays with its padding: as in 2.5.3.
     */
    @Test
    void aParagraphOrListThatFitsOnlyTheNextPageLeavesItsSectionOnThisPage() {
        List<PageMarginRule> shortPageOne = List.of(PageMarginRule.page(1, topAndBottom(180)));
        DocumentInsets gap = new DocumentInsets(25, 0, 0, 0);

        LayoutGraph paragraph = layout(shortPageOne, 20, flow -> flow.addSection("Section", section -> section
                .padding(DocumentInsets.of(10)).addParagraph(p -> p.name("Body").margin(gap).text(words(60)))));
        assertThat(paragraph.totalPages()).isEqualTo(2);
        assertPlaced(paragraph, "Section", 0, 1, 77.30, 122.70);
        assertThat(node(paragraph, "Body").startPage()).isEqualTo(1);
        assertThat(node(paragraph, "Body").placementY()).isCloseTo(277.30, within(EPS));

        LayoutGraph list = layout(shortPageOne, 20, flow -> flow.addSection("Section", section -> section
                .padding(DocumentInsets.of(10)).addList(l -> l.name("Body").margin(gap).items(words(20), words(20), words(20)))));
        assertThat(list.totalPages()).isEqualTo(2);
        assertPlaced(list, "Section", 0, 1, 38.45, 161.55);
        assertThat(node(list, "Body").startPage()).isEqualTo(1);
        assertThat(node(list, "Body").placementY()).isCloseTo(238.45, within(EPS));
    }

    /** The 30pt header and the first 70pt row fit page 1, not page 2: as in 2.5.3. */
    @Test
    void aTableWithARepeatedHeaderCountsTheHeaderInItsFirstSlice() {
        LayoutGraph graph = layout(SHORT_PAGE_TWO, 300, flow -> flow.addSection("Section", section -> section
                .padding(DocumentInsets.of(10))
                .addTable(table -> table.name("Table").columns(DocumentTableColumn.fixed(100)).repeatHeader()
                        .headerCells(cell(30))
                        .rowCells(cell(70)).rowCells(cell(70)).rowCells(cell(70)))));

        assertThat(graph.totalPages()).isEqualTo(3);
        assertPlaced(graph, "Section", 1, 2, -10, 260);
        assertPlaced(graph, "Table", 2, 2, 140, 240);
    }

    /**
     * 40pt left; the table opens with a group of two 50pt rows held together by a rowSpan
     * cell. The section moves, and page 2 cuts the group after its first row: as in 2.5.3.
     */
    @Test
    void aTableThatOpensWithARowSpanGroupTakesItsSectionToTheNextPage() {
        LayoutGraph graph = layout(SHORT_PAGE_TWO, 320, flow -> flow.addSection("Section", section -> section
                .padding(DocumentInsets.of(10))
                .addTable(table -> table.name("Table").columns(DocumentTableColumn.fixed(50), DocumentTableColumn.fixed(50))
                        .rowCells(DocumentTableCell.text("S").rowSpan(2), cell(50))
                        .rowCells(cell(50))
                        .rowCells(DocumentTableCell.text("a"), cell(50)))));

        assertThat(graph.totalPages()).isEqualTo(3);
        assertPlaced(graph, "Section", 1, 2, 80, 170);
        assertPlaced(graph, "Table", 1, 2, 190, 150);
    }

    /**
     * A 95pt atomic unit below 10pt of padding fits page 1 but not page 2, so the section
     * stays and the unit moves to page 2 by itself. 2.5.3 moved the section to page 2 and
     * the unit on to page 3.
     */
    @Test
    void anAtomicFirstUnitIsStillMeasuredAgainstTheNextPage() {
        List<Consumer<AbstractFlowBuilder<?, ?>>> atomicUnits = List.of(
                section -> section.addShape(shape -> shape.name("Unit").width(100).height(95).fillColor(DocumentColor.GRAY)),
                section -> section.addRow(row -> row.name("Unit").add(spacer(95))),
                section -> section.addLayerStack(stack -> stack.name("Unit").layer(spacer(95))));
        for (Consumer<AbstractFlowBuilder<?, ?>> unit : atomicUnits) {
            LayoutGraph graph = layout(SHORT_PAGE_TWO, 300, flow -> flow.addSection("Section", section -> {
                section.padding(DocumentInsets.of(10));
                unit.accept(section);
            }));
            assertThat(graph.totalPages()).isEqualTo(2);
            assertPlaced(graph, "Section", 0, 1, -35, 115);
            assertPlaced(graph, "Unit", 1, 1, 155, 95);
        }

        LayoutGraph empty = layout(SHORT_PAGE_TWO, 300, flow -> flow.addSection("Section", section -> section
                .padding(DocumentInsets.of(10)).addSection("Unit", box -> box.padding(DocumentInsets.of(48)))));
        assertThat(empty.totalPages()).isEqualTo(2);
        assertPlaced(empty, "Section", 0, 1, -36, 116);
        assertPlaced(empty, "Unit", 1, 1, 154, 96);
    }

    /**
     * Page 1 holds 40pt and 20pt are left: the 45pt unit fits only page 2, so the section
     * moves with it. 2.5.3 left the section on page 1 holding only its padding.
     */
    @Test
    void anAtomicFirstUnitThatFitsOnlyTheNextPageTakesItsSectionThere() {
        LayoutGraph graph = layout(List.of(PageMarginRule.page(1, topAndBottom(180))), 20, flow -> flow
                .addSection("Section", section -> section.padding(DocumentInsets.of(10))
                        .addShape(shape -> shape.name("Unit").width(100).height(35).fillColor(DocumentColor.GRAY))));

        assertThat(graph.totalPages()).isEqualTo(2);
        assertPlaced(graph, "Section", 1, 1, 325, 55);
        assertPlaced(graph, "Unit", 1, 1, 335, 35);
    }

    @Test
    void aFirstUnitKeptWholeMovesByTheKeepTogetherRule() {
        LayoutGraph graph = layout(SHORT_PAGE_TWO, 300, flow -> flow.addSection("Section", section -> section
                .padding(DocumentInsets.of(10))
                .addSection("Kept", kept -> table(kept.keepTogether(), "Table", 95))));

        assertThat(graph.totalPages()).isEqualTo(3);
        assertPlaced(graph, "Section", 1, 2, 135, 115);
        assertPlaced(graph, "Kept", 2, 2, 285, 95);
    }

    private static LayoutGraph layout(List<PageMarginRule> rules, double used, Consumer<PageFlowBuilder> body) {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(400, 400)
                .margin(DocumentInsets.of(20))
                .create()) {
            if (!rules.isEmpty()) {
                session.pageMargins(rules);
            }
            session.pageFlow(flow -> {
                flow.spacing(0).addSpacer(spacer -> spacer.name("Fill").width(5).height(used));
                body.accept(flow);
            });
            return session.layoutGraph();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void assertRefused(List<PageMarginRule> rules, Consumer<PageFlowBuilder> body, double height) {
        assertRefused(rules, 300, body, height);
    }

    private static void assertRefused(List<PageMarginRule> rules, double used, Consumer<PageFlowBuilder> body,
                                      double height) {
        assertThatThrownBy(() -> layout(rules, used, body))
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("requires outer height " + height + " but page capacity is 100.0");
    }

    private static void nested(PageFlowBuilder flow, double rowHeight) {
        flow.addSection("Outer", outer -> outer.padding(DocumentInsets.of(10))
                .addSection("Inner", inner -> table(inner.padding(DocumentInsets.of(10)), "Table", rowHeight)));
    }

    private static void table(AbstractFlowBuilder<?, ?> parent, String name, double rowHeight) {
        parent.addTable(table -> table.name(name).columns(DocumentTableColumn.fixed(100)).rowCells(cell(rowHeight)));
    }

    /** A cell whose row is {@code rowHeight} tall: the cell adds 8pt of padding to its spacer. */
    private static DocumentTableCell cell(double rowHeight) {
        return DocumentTableCell.node(spacer(rowHeight - 8));
    }

    private static DocumentNode spacer(double height) {
        return new SpacerBuilder().width(10).height(height).build();
    }

    private static DocumentInsets topAndBottom(double value) {
        return new DocumentInsets(value, 20, value, 20);
    }

    private static String words(int count) {
        return "word ".repeat(count).trim();
    }

    private static void assertPlaced(LayoutGraph graph, String name, int startPage, int endPage, double y,
                                     double height) {
        PlacedNode placed = node(graph, name);
        assertThat(placed.startPage()).as(name + " start page").isEqualTo(startPage);
        assertThat(placed.endPage()).as(name + " end page").isEqualTo(endPage);
        assertThat(placed.placementY()).as(name + " y").isCloseTo(y, within(EPS));
        assertThat(placed.placementHeight()).as(name + " height").isCloseTo(height, within(EPS));
    }

    /** The table lies on one page and runs past that page's bottom margin. */
    private static void assertRunsPastTheBottom(LayoutGraph graph, String name) {
        PlacedNode placed = node(graph, name);
        double bottom = graph.pageGeometry().marginForPage(placed.startPage()).bottom();
        assertThat(placed.endPage()).as(name + " end page").isEqualTo(placed.startPage());
        assertThat(placed.placementY()).as(name + " y, past the bottom margin " + bottom).isLessThan(bottom - EPS);
    }

    private static PlacedNode node(LayoutGraph graph, String name) {
        return graph.nodes().stream()
                .filter(placed -> name.equals(placed.semanticName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no node named " + name));
    }
}
