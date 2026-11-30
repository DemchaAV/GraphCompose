package com.demcha.compose.document.layout;

import com.demcha.compose.document.node.TableNode;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableColumn;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Where {@link NodeDefinitionSupport#splitTable} may cut a table that holds
 * {@code rowSpan} cells, and the first-slice height that mirrors its smallest head,
 * where every page has the same margin.
 *
 * <p>A cut never falls between two rows a spanning cell covers: the boundary moves up
 * to the last row no span crosses, and when that leaves nothing but the repeated header
 * the split gives no head, so the table moves to the next page. A group that would not
 * fit an empty page either keeps the row-boundary cut, because moving it gains nothing
 * and a head-less split on an empty page throws. The fixtures measure every character
 * at a fixed width, so every row is one line of one height.</p>
 */
class TableRowSpanSplitTest {

    private static final double EPS = 0.01;

    /**
     * Rows: 0 plain, 1..3 one group, 4 plain. A remaining height that ends inside the
     * group cuts before it; one that reaches its last row cuts after it.
     */
    @Test
    void splitBoundaryNeverFallsInsideASpanGroup() {
        PreparedNode<TableNode> prepared = prepare(table(0, List.of(
                List.of(text("A"), text("a")),
                List.of(text("SPAN").rowSpan(3), text("b1")),
                List.of(text("b2")),
                List.of(text("b3")),
                List.of(text("C"), text("c")))));
        double row = rowHeight(prepared);

        for (int rowsThatFit = 2; rowsThatFit <= 3; rowsThatFit++) {
            assertThat(headRows(split(prepared, row * rowsThatFit + row / 2, row * 10)))
                    .as("remaining height for %d rows", rowsThatFit)
                    .isEqualTo(1);
        }
        assertThat(headRows(split(prepared, row * 4 + row / 2, row * 10))).isEqualTo(4);
    }

    /**
     * Two spans that overlap — one over rows 1..2, one over rows 2..4 — chain into one
     * group: no boundary between rows 1 and 5 is free.
     */
    @Test
    void overlappingSpansChainIntoOneGroup() {
        PreparedNode<TableNode> prepared = prepare(table(0, List.of(
                List.of(text("A"), text("a")),
                List.of(text("LEFT").rowSpan(2), text("r1")),
                List.of(text("RIGHT").rowSpan(3)),
                List.of(text("l3")),
                List.of(text("l4")),
                List.of(text("Z"), text("z")))));
        // Row 2 holds only a spanning cell, so the rows are not all one height here.
        double page = sumRows(prepared, 0, 6);

        assertThat(headRows(split(prepared, firstRowsAndAHalf(prepared, 4), page))).isEqualTo(1);
        assertThat(headRows(split(prepared, firstRowsAndAHalf(prepared, 5), page))).isEqualTo(5);
    }

    /**
     * The fit test measures the whole chained group, down to its last row: on a page
     * shorter than rows 1..4 the group does not fit, and the row-boundary cut stays.
     * The last row is tall so that page can still be taller than the space left.
     */
    @Test
    void chainedGroupIsMeasuredToItsLastRowWhenDecidingWhetherItFits() {
        PreparedNode<TableNode> prepared = prepare(table(0, List.of(
                List.of(text("A"), text("a")),
                List.of(text("LEFT").rowSpan(2), text("r1")),
                List.of(text("RIGHT").rowSpan(3)),
                List.of(text("l3")),
                List.of(DocumentTableCell.lines("l4", "x", "x", "x", "x", "x", "x", "x")),
                List.of(text("Z"), text("z")))));
        double remaining = firstRowsAndAHalf(prepared, 4);
        double group = sumRows(prepared, 1, 5);
        double page = (remaining + group) / 2;
        assertThat(remaining).isLessThan(page);
        assertThat(page).isLessThan(group);

        assertThat(headRows(split(prepared, remaining, page))).isEqualTo(4);
    }

    /** A table without spans keeps cutting after the last row that fits. */
    @Test
    void tableWithoutSpansCutsAfterTheLastRowThatFits() {
        PreparedNode<TableNode> prepared = prepare(table(0, List.of(
                List.of(text("A"), text("a")),
                List.of(text("B"), text("b")),
                List.of(text("C"), text("c")))));
        double row = rowHeight(prepared);

        assertThat(headRows(split(prepared, row * 2 + row / 2, row * 10))).isEqualTo(2);
    }

    /** A first group that does not fit the space left, but fits an empty page, gives no head. */
    @Test
    void firstSpanGroupThatDoesNotFitGivesNoHead() {
        PreparedNode<TableNode> prepared = prepare(table(0, List.of(
                List.of(text("SPAN").rowSpan(3), text("a1")),
                List.of(text("a2")),
                List.of(text("a3")),
                List.of(text("B"), text("b")))));
        double row = rowHeight(prepared);

        PreparedSplitResult<TableNode> result = split(prepared, row * 2 + row / 2, row * 10);

        assertThat(result.head()).isNull();
        assertThat(result.tail()).isSameAs(prepared);
    }

    /** With a repeated header, a cut that would leave only the header gives no head. */
    @Test
    void cutThatWouldLeaveOnlyTheRepeatedHeaderGivesNoHead() {
        PreparedNode<TableNode> prepared = prepare(table(1, List.of(
                List.of(text("H1"), text("H2")),
                List.of(text("SPAN").rowSpan(2), text("a1")),
                List.of(text("a2")),
                List.of(text("B"), text("b")))));
        double row = rowHeight(prepared);

        assertThat(split(prepared, row * 2 + row / 2, row * 10).head()).isNull();
    }

    /**
     * The tail of a split repeats the header above the group it moved, and starts with
     * the spanning cell's own row.
     */
    @Test
    void tailRepeatsTheHeaderAboveTheWholeGroup() {
        PreparedNode<TableNode> prepared = prepare(table(1, List.of(
                List.of(text("H1"), text("H2")),
                List.of(text("A"), text("a")),
                List.of(text("SPAN").rowSpan(2), text("b1")),
                List.of(text("b2")))));
        double row = rowHeight(prepared);

        PreparedSplitResult<TableNode> result = split(prepared, row * 3 + row / 2, row * 10);

        assertThat(headRows(result)).isEqualTo(2);
        List<List<DocumentTableCell>> tailRows = result.tail().node().rows();
        assertThat(tailRows).hasSize(3);
        assertThat(tailRows.get(0).get(0).lines()).containsExactly("H1");
        assertThat(tailRows.get(1).get(0).lines()).containsExactly("SPAN");
        assertThat(tailRows.get(1).get(0).rowSpan()).isEqualTo(2);
    }

    /**
     * A group taller than an empty page keeps the row-boundary split, so a table that
     * laid out before does not start throwing on an empty page.
     */
    @Test
    void spanGroupTallerThanAnEmptyPageKeepsTheRowBoundarySplit() {
        PreparedNode<TableNode> prepared = prepare(table(0, List.of(
                List.of(text("A"), text("a")),
                List.of(text("SPAN").rowSpan(4), text("b1")),
                List.of(text("b2")),
                List.of(text("b3")),
                List.of(text("b4")))));
        double row = rowHeight(prepared);

        // The page holds 3.5 rows; the group needs 4.
        PreparedSplitResult<TableNode> result = split(prepared, row * 3 + row / 2, row * 3 + row / 2);

        assertThat(headRows(result)).isEqualTo(3);
    }

    /**
     * The tail of that row-boundary split opens on rows the span covers, which hold no
     * spanning cell of their own: on the next page it splits again at the last row that
     * fits, and gives a head rather than moving on as a group that cannot fit anywhere.
     */
    @Test
    void tailOfASpanGroupTallerThanAnEmptyPageSplitsAgainAtARowBoundary() {
        PreparedNode<TableNode> prepared = prepare(table(0, List.of(
                List.of(text("A"), text("a")),
                List.of(text("SPAN").rowSpan(4), text("b1")),
                List.of(text("b2")),
                List.of(text("b3")),
                List.of(text("b4")),
                List.of(text("C"), text("c")),
                List.of(text("D"), text("d")))));
        double row = rowHeight(prepared);
        double page = row * 3 + row / 2;
        PreparedNode<TableNode> tail = split(prepared, page, page).tail();
        assertThat(tail.node().rows()).as("the tail opens on the covered rows b3 and b4").hasSize(4);
        assertThat(tail.node().rows().get(0)).singleElement()
                .satisfies(cell -> assertThat(cell.lines()).containsExactly("b3"));

        PreparedSplitResult<TableNode> again = split(tail, page, page);

        assertThat(headRows(again)).isEqualTo(3);
        assertThat(again.tail().node().rows()).singleElement()
                .satisfies(cells -> assertThat(cells.get(0).lines()).containsExactly("D"));
    }

    /**
     * A first group taller than an empty page also keeps the row-boundary split rather
     * than moving the table to a page it cannot fit either.
     */
    @Test
    void firstSpanGroupTallerThanAnEmptyPageKeepsTheRowBoundarySplit() {
        PreparedNode<TableNode> prepared = prepare(table(0, List.of(
                List.of(text("SPAN").rowSpan(4), text("a1")),
                List.of(text("a2")),
                List.of(text("a3")),
                List.of(text("a4")),
                List.of(text("B"), text("b")))));
        double row = rowHeight(prepared);

        assertThat(headRows(split(prepared, row * 2 + row / 2, row * 3 + row / 2))).isEqualTo(2);
    }

    /**
     * The continuation of a split table carries no top margin or padding, so a group
     * that fits an empty page only without them is still moved to the next page whole.
     */
    @Test
    void groupThatFitsTheContinuationPieceIsMovedEvenWhenTheTableTopInsetsWouldNotFit() {
        double topInset = 6.0;
        PreparedNode<TableNode> prepared = prepare(table(0, DocumentInsets.top(topInset), List.of(
                List.of(text("A"), text("a")),
                List.of(text("SPAN").rowSpan(3), text("b1")),
                List.of(text("b2")),
                List.of(text("b3")))));
        double row = rowHeight(prepared);
        // pageInnerHeight is the box height left by this piece's own margins: the
        // 3-row group fits a fresh page only once the first piece's top margin is gone.
        double pageInnerHeight = row * 3 - topInset / 2;

        assertThat(headRows(split(prepared, row * 2 + row / 2, pageInnerHeight))).isEqualTo(1);
    }

    /**
     * The tail's bottom padding stays with it, so a group that fits an empty page only
     * without that padding keeps the row-boundary cut.
     */
    @Test
    void tailBottomPaddingCountsAgainstTheGroup() {
        double padding = 6.0;
        PreparedNode<TableNode> prepared = prepare(table(0, DocumentInsets.zero(), DocumentInsets.bottom(padding),
                List.of(
                        List.of(text("A"), text("a")),
                        List.of(text("SPAN").rowSpan(3), text("b1")),
                        List.of(text("b2")),
                        List.of(text("b3")))));
        double row = rowHeight(prepared);
        double pageInnerHeight = row * 3 + padding / 2;

        assertThat(headRows(split(prepared, row * 2 + row / 2 + padding, pageInnerHeight))).isEqualTo(2);
    }

    /**
     * A piece that would move whole keeps its own top and bottom padding, so a first
     * group that fits an empty page only without that padding keeps the row-boundary cut.
     */
    @Test
    void wholePiecePaddingCountsAgainstTheFirstGroup() {
        double padding = 6.0;
        PreparedNode<TableNode> prepared = prepare(table(0, DocumentInsets.zero(), DocumentInsets.top(padding),
                List.of(
                        List.of(text("SPAN").rowSpan(3), text("a1")),
                        List.of(text("a2")),
                        List.of(text("a3")),
                        List.of(text("B"), text("b")))));
        double row = rowHeight(prepared);
        double pageInnerHeight = row * 3 + padding / 2;

        assertThat(headRows(split(prepared, row * 2 + row / 2 + padding, pageInnerHeight))).isEqualTo(2);
    }

    /**
     * A tail is split again by the same rule: it carries the repeated header, and its
     * own cut still never falls inside a group.
     */
    @Test
    void tailWithARepeatedHeaderIsSplitOutsideItsGroupsToo() {
        PreparedNode<TableNode> prepared = prepare(table(1, List.of(
                List.of(text("H1"), text("H2")),
                List.of(text("A"), text("a")),
                List.of(text("SPAN").rowSpan(2), text("s1")),
                List.of(text("s2")),
                List.of(text("B"), text("b")),
                List.of(text("SPAN2").rowSpan(2), text("t1")),
                List.of(text("t2")))));
        double row = rowHeight(prepared);

        PreparedSplitResult<TableNode> first = split(prepared, row * 3 + row / 2, row * 10);
        assertThat(headRows(first)).isEqualTo(2);

        PreparedSplitResult<TableNode> second = split(first.tail(), row * 5 + row / 2, row * 10);
        assertThat(headRows(second)).isEqualTo(4);
        List<List<DocumentTableCell>> lastPage = second.tail().node().rows();
        assertThat(lastPage).hasSize(3);
        assertThat(lastPage.get(0).get(0).lines()).containsExactly("H1");
        assertThat(lastPage.get(1).get(0).lines()).containsExactly("SPAN2");
    }

    @Test
    void firstSliceHeightFollowsChainedSpans() {
        PreparedNode<TableNode> prepared = prepare(table(0, List.of(
                List.of(text("LEFT").rowSpan(2), text("r0")),
                List.of(text("RIGHT").rowSpan(2)),
                List.of(text("l2")),
                List.of(text("Z"), text("z")))));

        assertThat(NodeDefinitionSupport.tableFirstSliceHeight(prepared))
                .isCloseTo(sumRows(prepared, 0, 3), within(EPS));
    }

    @Test
    void firstSliceHeightCoversTheWholeFirstSpanGroup() {
        PreparedNode<TableNode> prepared = prepare(table(0, List.of(
                List.of(text("SPAN").rowSpan(3), text("a1")),
                List.of(text("a2")),
                List.of(text("a3")),
                List.of(text("B"), text("b")))));

        assertThat(NodeDefinitionSupport.tableFirstSliceHeight(prepared))
                .isCloseTo(sumRows(prepared, 0, 3), within(EPS));
    }

    @Test
    void firstSliceHeightCoversTheRepeatedHeaderAndTheFirstBodyGroup() {
        PreparedNode<TableNode> prepared = prepare(table(1, List.of(
                List.of(text("H1"), text("H2")),
                List.of(text("SPAN").rowSpan(2), text("a1")),
                List.of(text("a2")),
                List.of(text("B"), text("b")))));

        assertThat(NodeDefinitionSupport.tableFirstSliceHeight(prepared))
                .isCloseTo(sumRows(prepared, 0, 3), within(EPS));
    }

    @Test
    void firstSliceHeightWithoutSpansIsTheHeaderAndOneRow() {
        PreparedNode<TableNode> prepared = prepare(table(1, List.of(
                List.of(text("H1"), text("H2")),
                List.of(text("A"), text("a")),
                List.of(text("B"), text("b")))));

        assertThat(NodeDefinitionSupport.tableFirstSliceHeight(prepared))
                .isCloseTo(sumRows(prepared, 0, 2), within(EPS));
    }

    private static DocumentTableCell text(String value) {
        return DocumentTableCell.text(value);
    }

    private static TableNode table(int repeatedHeaderRows, List<List<DocumentTableCell>> rows) {
        return table(repeatedHeaderRows, DocumentInsets.zero(), rows);
    }

    private static TableNode table(int repeatedHeaderRows, DocumentInsets margin,
                                   List<List<DocumentTableCell>> rows) {
        return table(repeatedHeaderRows, margin, DocumentInsets.zero(), rows);
    }

    private static TableNode table(int repeatedHeaderRows, DocumentInsets margin, DocumentInsets padding,
                                   List<List<DocumentTableCell>> rows) {
        return new TableNode("Grid",
                List.of(DocumentTableColumn.fixed(100), DocumentTableColumn.fixed(100)),
                rows, null, Map.of(), Map.of(), null, null, null,
                padding, margin, repeatedHeaderRows, null);
    }

    private static PreparedNode<TableNode> prepare(TableNode node) {
        TableLayoutSupport.ResolvedTableLayout layout = TableLayoutSupport.resolveTableLayout(
                node, null, new FixedWidthMeasurement(10.0), 1000).layout();
        return PreparedNode.leaf(node, new MeasureResult(layout.finalWidth(), layout.totalHeight()),
                new TableLayoutSupport.PreparedTableLayout(layout, false, false, Map.of(), true));
    }

    private static PreparedSplitResult<TableNode> split(PreparedNode<TableNode> prepared,
                                                        double remainingHeight,
                                                        double pageInnerHeight) {
        return NodeDefinitionSupport.splitTable(prepared, new SplitRequest(
                new BoxConstraints(1000, remainingHeight), remainingHeight, pageInnerHeight, null));
    }

    private static int headRows(PreparedSplitResult<TableNode> result) {
        assertThat(result.head()).as("split head").isNotNull();
        return result.head().node().rows().size();
    }

    private static List<Double> rowHeights(PreparedNode<TableNode> prepared) {
        return prepared.requirePreparedLayout(TableLayoutSupport.PreparedTableLayout.class)
                .resolvedLayout().rowHeights();
    }

    /** Every row of these fixtures is one line of one height; a test that relies on it checks it. */
    private static double rowHeight(PreparedNode<TableNode> prepared) {
        List<Double> heights = rowHeights(prepared);
        assertThat(heights).allSatisfy(h -> assertThat(h).isCloseTo(heights.get(0), within(EPS)));
        return heights.get(0);
    }

    /** A remaining height that holds the first {@code rows} rows and half of the next. */
    private static double firstRowsAndAHalf(PreparedNode<TableNode> prepared, int rows) {
        return sumRows(prepared, 0, rows) + rowHeights(prepared).get(rows) / 2;
    }

    private static double sumRows(PreparedNode<TableNode> prepared, int from, int to) {
        return rowHeights(prepared).subList(from, to).stream().mapToDouble(Double::doubleValue).sum();
    }
}
