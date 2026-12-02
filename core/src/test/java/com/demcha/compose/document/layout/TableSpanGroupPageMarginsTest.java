package com.demcha.compose.document.layout;

import com.demcha.compose.document.node.TableNode;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableColumn;
import com.demcha.compose.engine.components.style.Margin;
import com.demcha.compose.font.FontLibrary;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;

/**
 * A table moves rows held together by {@code rowSpan} cells to the next page only where
 * every page has the same margin. Where page margins differ it is cut after the last row
 * that fits. The table reads this when it is prepared, and its heads and tails keep it:
 * the split requests here carry no context to read it from. The first-slice height
 * follows the same rule, and a copy of a prepared table can be told the other one.
 *
 * <p>Every row is one line of one height, and a page holds ten rows, so every group fits
 * an empty page and only the page margins decide whether it moves.</p>
 */
class TableSpanGroupPageMarginsTest {

    private static final LayoutCanvas CANVAS = LayoutCanvas.from(400, 600, Margin.of(36));
    private static final PageGeometry DIFFERENT_MARGINS = PageGeometry.of(CANVAS,
            List.of(new PageMarginOverride(1, 2, Margin.of(50))));

    static Stream<Named<PageGeometry>> geometriesWithOneMargin() {
        return Stream.of(
                Named.of("no page geometry", null),
                Named.of("an override that changes nothing", PageGeometry.of(CANVAS,
                        List.of(new PageMarginOverride(1, 2, Margin.of(36))))));
    }

    @ParameterizedTest
    @MethodSource("geometriesWithOneMargin")
    void aGroupMovesWhereEveryPageHasTheSameMargin(PageGeometry geometry) {
        PreparedSplitResult<TableNode> result = split(prepare(oneGroup(0), geometry), 2.5);

        assertThat(firstCells(result.head())).containsExactly("A");
        assertThat(firstCells(result.tail())).containsExactly("SPAN", "b2", "b3", "C");
    }

    @Test
    void aTableIsCutInsideAGroupWherePageMarginsDiffer() {
        PreparedSplitResult<TableNode> result = split(prepare(oneGroup(0), DIFFERENT_MARGINS), 2.5);

        assertThat(firstCells(result.head())).containsExactly("A", "SPAN");
        assertThat(firstCells(result.tail())).containsExactly("b2", "b3", "C");
    }

    @Test
    void theSameHoldsUnderARepeatedHeader() {
        PreparedSplitResult<TableNode> moved = split(prepare(oneGroup(1), null), 3.5);
        assertThat(firstCells(moved.head())).containsExactly("H", "A");
        assertThat(firstCells(moved.tail())).containsExactly("H", "SPAN", "b2", "b3", "C");

        PreparedSplitResult<TableNode> cut = split(prepare(oneGroup(1), DIFFERENT_MARGINS), 3.5);
        assertThat(firstCells(cut.head())).containsExactly("H", "A", "SPAN");
        assertThat(firstCells(cut.tail())).containsExactly("H", "b2", "b3", "C");
    }

    /** A table whose first group does not fit the space left moves whole, or is cut inside it. */
    @Test
    void theFirstGroupOfATableFollowsTheSameRule() {
        TableNode table = table(0, List.of(
                List.of(text("SPAN").rowSpan(3), text("a1")),
                List.of(text("a2")),
                List.of(text("a3")),
                List.of(text("B"), text("b"))));

        assertThat(split(prepare(table, null), 1.5).head()).isNull();
        assertThat(firstCells(split(prepare(table, DIFFERENT_MARGINS), 1.5).head())).containsExactly("SPAN");
    }

    @Test
    void onlyTheRepeatedHeaderIsStillNoHeadWherePageMarginsDiffer() {
        assertThat(split(prepare(oneGroup(1), DIFFERENT_MARGINS), 1.5).head()).isNull();
    }

    /**
     * The first cut falls after a group, before a plain row, so both tables give the same
     * head and the same tail. Their pieces, and a piece of a piece, are then split inside
     * a group.
     */
    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void headsAndTailsKeepTheRuleOfTheirTable(int headers) {
        PreparedSplitResult<TableNode> same = split(prepare(threeGroups(headers), null), headers + 3.5);
        PreparedSplitResult<TableNode> differ = split(prepare(threeGroups(headers), DIFFERENT_MARGINS), headers + 3.5);
        assertThat(bodyCells(same.head(), headers)).containsExactly("A", "SPAN1", "x2");
        assertThat(bodyCells(differ.head(), headers)).containsExactly("A", "SPAN1", "x2");
        assertThat(bodyCells(same.tail(), headers)).isEqualTo(bodyCells(differ.tail(), headers));

        assertThat(bodyCells(split(same.head(), headers + 2.5).head(), headers)).containsExactly("A");
        assertThat(bodyCells(split(differ.head(), headers + 2.5).head(), headers)).containsExactly("A", "SPAN1");

        PreparedSplitResult<TableNode> sameTail = split(same.tail(), headers + 2.5);
        PreparedSplitResult<TableNode> differTail = split(differ.tail(), headers + 2.5);
        assertThat(bodyCells(sameTail.head(), headers)).containsExactly("B");
        assertThat(bodyCells(differTail.head(), headers)).containsExactly("B", "SPAN2");

        assertThat(bodyCells(split(sameTail.tail(), headers + 4.5).head(), headers))
                .containsExactly("SPAN2", "y2", "y3");
        assertThat(bodyCells(split(differTail.tail(), headers + 3.5).head(), headers))
                .containsExactly("y2", "y3", "SPAN3");
    }

    /**
     * The first slice is the smallest head the split gives: the whole first group where
     * it moves the group, the header rows and the first body row where it cuts it.
     */
    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void theFirstSliceIsTheSmallestHeadOfTheSplitTheTableGets(int headers) {
        TableNode table = table(headers, List.of(
                List.of(text("SPAN").rowSpan(3), text("a1")),
                List.of(text("a2")),
                List.of(text("a3")),
                List.of(text("B"), text("b"))));
        PreparedNode<TableNode> same = prepare(table, null);
        PreparedNode<TableNode> differ = prepare(table, DIFFERENT_MARGINS);

        assertThat(NodeDefinitionSupport.tableFirstSliceHeight(same))
                .isCloseTo(rowHeight(same) * (headers + 3), within(0.01));
        assertThat(NodeDefinitionSupport.tableFirstSliceHeight(differ))
                .isCloseTo(rowHeight(differ) * (headers + 1), within(0.01));
        assertThat(firstCells(split(differ, headers + 1.5).head())).hasSize(headers + 1);
    }

    /**
     * The smallest head a keepWithNext heading can keep under it if the first group is
     * cut. Only a table whose split moves that group has one to give.
     */
    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void onlyATableThatMovesItsFirstGroupHasASmallerHead(int headers) {
        PreparedNode<TableNode> moving = prepare(oneGroup(headers), null);
        TableNode opensWithGroup = table(headers, List.of(
                List.of(text("SPAN").rowSpan(2), text("a1")),
                List.of(text("a2")),
                List.of(text("B"), text("b"))));

        assertThat(NodeDefinitionSupport.tableSmallestHeadHeight(prepare(opensWithGroup, null)))
                .isCloseTo(rowHeight(moving) * (headers + 1), within(0.01));
        assertThat(NodeDefinitionSupport.tableSmallestHeadHeight(prepare(opensWithGroup, DIFFERENT_MARGINS)))
                .as("the split already cuts the group").isNaN();
        assertThat(NodeDefinitionSupport.tableSmallestHeadHeight(moving))
                .as("a plain first row").isNaN();
        PreparedNode<TableNode> prepared = prepare(opensWithGroup, null);
        assertThat(NodeDefinitionSupport.tableSmallestHeadHeight(
                PreparedNode.leaf(prepared.node(), prepared.measureResult())))
                .as("not a table's prepared layout").isNaN();
    }

    /**
     * A copy told to cut gives the head the moving table would not, keeps the node, its
     * measurement and its rows, and its tail can be given its moves back.
     */
    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void aCopyToldToCutCutsTheGroupAndItsTailMovesAgain(int headers) {
        PreparedNode<TableNode> moving = prepare(threeGroups(headers), null);
        PreparedNode<TableNode> opening = split(moving, headers + 1.5).tail();
        assertThat(split(opening, headers + 1.5).head()).as("the group moves whole").isNull();

        PreparedNode<TableNode> cutting = NodeDefinitionSupport.withSpanGroupMoves(opening, false);
        assertThat(cutting.node()).isSameAs(opening.node());
        assertThat(cutting.measureResult()).isEqualTo(opening.measureResult());
        PreparedSplitResult<TableNode> cut = split(cutting, headers + 1.5);
        assertThat(bodyCells(cut.head(), headers)).containsExactly("SPAN1");

        PreparedNode<TableNode> tail = NodeDefinitionSupport.withSpanGroupMoves(cut.tail(), true);
        assertThat(bodyCells(split(tail, headers + 3.5).head(), headers)).containsExactly("x2", "B");
        assertThat(bodyCells(split(cut.tail(), headers + 3.5).head(), headers)).containsExactly("x2", "B", "SPAN2");

        assertThat(NodeDefinitionSupport.withSpanGroupMoves(moving, true)).isSameAs(moving);
        assertThat(NodeDefinitionSupport.withSpanGroupMoves(
                PreparedNode.leaf(opening.node(), opening.measureResult()), false))
                .as("not a table's prepared layout").isNull();
    }

    private static TableNode oneGroup(int headers) {
        return table(headers, List.of(
                List.of(text("A"), text("a")),
                List.of(text("SPAN").rowSpan(3), text("b1")),
                List.of(text("b2")),
                List.of(text("b3")),
                List.of(text("C"), text("c"))));
    }

    private static TableNode threeGroups(int headers) {
        return table(headers, List.of(
                List.of(text("A"), text("a")),
                List.of(text("SPAN1").rowSpan(2), text("x1")),
                List.of(text("x2")),
                List.of(text("B"), text("b")),
                List.of(text("SPAN2").rowSpan(3), text("y1")),
                List.of(text("y2")),
                List.of(text("y3")),
                List.of(text("SPAN3").rowSpan(2), text("z1")),
                List.of(text("z2")),
                List.of(text("C"), text("c"))));
    }

    private static DocumentTableCell text(String value) {
        return DocumentTableCell.text(value);
    }

    /** {@code headers} (0 or 1) repeated header rows, then {@code body}. */
    private static TableNode table(int headers, List<List<DocumentTableCell>> body) {
        List<List<DocumentTableCell>> rows = headers == 0
                ? body
                : Stream.concat(Stream.of(List.of(text("H"), text("h"))), body.stream()).toList();
        return new TableNode("Grid",
                List.of(DocumentTableColumn.fixed(100), DocumentTableColumn.fixed(100)),
                rows, null, Map.of(), Map.of(), null, null, null,
                DocumentInsets.zero(), DocumentInsets.zero(), headers, null);
    }

    private static PreparedNode<TableNode> prepare(TableNode node, PageGeometry geometry) {
        DocumentLayoutPassContext context = new DocumentLayoutPassContext(
                new NodeRegistry(), CANVAS, mock(FontLibrary.class), new FixedWidthMeasurement(10.0), false,
                Map.of(), geometry, Map.of());
        return NodeDefinitionSupport.prepareTable(node, context, BoxConstraints.unboundedHeight(1000));
    }

    /** Splits with room for {@code rows} rows, on a page that holds ten. */
    private static PreparedSplitResult<TableNode> split(PreparedNode<TableNode> prepared, double rows) {
        double remaining = rowHeight(prepared) * rows;
        return NodeDefinitionSupport.splitTable(prepared, new SplitRequest(
                new BoxConstraints(1000, remaining), remaining, rowHeight(prepared) * 10, null));
    }

    private static double rowHeight(PreparedNode<TableNode> prepared) {
        List<Double> heights = prepared.requirePreparedLayout(TableLayoutSupport.PreparedTableLayout.class)
                .resolvedLayout().rowHeights();
        assertThat(heights).allSatisfy(h -> assertThat(h).isCloseTo(heights.get(0), within(0.01)));
        return heights.get(0);
    }

    private static List<String> firstCells(PreparedNode<TableNode> piece) {
        assertThat(piece).as("piece").isNotNull();
        return piece.node().rows().stream().map(row -> row.get(0).lines().get(0)).toList();
    }

    private static List<String> bodyCells(PreparedNode<TableNode> piece, int headers) {
        List<String> cells = firstCells(piece);
        return cells.subList(headers, cells.size());
    }
}
