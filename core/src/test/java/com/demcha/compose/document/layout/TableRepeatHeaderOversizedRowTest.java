package com.demcha.compose.document.layout;

import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.layout.definitions.TableDefinition;
import com.demcha.compose.document.layout.payloads.TableRowFragmentPayload;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.TableNode;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableColumn;
import com.demcha.compose.engine.components.style.Margin;
import com.demcha.compose.font.FontLibrary;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * A table with a repeated header whose header rows and the next body row do not fit an
 * empty page together splits there as it would without a repeated header: the table's
 * own header ends a page by itself, the page that opens with that row carries no copy of
 * the header, and the copy comes back from the next page on. A header taller than a page
 * by itself is still refused; a body row taller than a page opens a page alone, without the
 * copy, and runs past its bottom ({@link TallTableRowTest}). A table whose header and next
 * row fit a page moves on as before.
 *
 * <p>Pages hold 200pt. A one-line row is 18pt and an eleven-line row 118pt, so the header
 * fits a page with one-line rows but not with an eleven-line row.</p>
 */
@Timeout(value = 10, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class TableRepeatHeaderOversizedRowTest {

    private static final LayoutCanvas CANVAS = LayoutCanvas.from(400, 272, Margin.of(36));
    /** Page 1 holds 200pt as before; from page 2 on, 10pt margins leave 252pt. */
    private static final PageGeometry TALLER_FROM_PAGE_TWO = PageGeometry.of(CANVAS,
            List.of(new PageMarginOverride(1, Integer.MAX_VALUE, Margin.of(10))));

    /** The label of the entry that records where the flow stands after the table. */
    private static final String END = "END";
    private static final int TALL = 11;
    private static final int TALLER_THAN_A_PAGE = 20;

    /** No insets, and a table with 4pt of padding and 6pt of margin on every side. */
    static Stream<Named<DocumentInsets[]>> insets() {
        return Stream.of(
                Named.of("no insets", new DocumentInsets[] {DocumentInsets.zero(), DocumentInsets.zero()}),
                Named.of("padding and margin", new DocumentInsets[] {DocumentInsets.of(4), DocumentInsets.of(6)}));
    }

    @ParameterizedTest
    @MethodSource("insets")
    void aTallHeaderAboveATallFirstRowEndsThePageAsWithoutRepeating(DocumentInsets[] insets) {
        List<Row> rows = List.of(row("H", TALL), row("R1", TALL), row("R2", 1));

        List<Placed> repeated = layout(table(1, rows, insets), null, 0);

        assertThat(pages(repeated)).containsExactly(List.of("H"), List.of("R1", "R2"));
        assertThat(repeated).isEqualTo(layout(table(0, rows, insets), null, 0));
    }

    @ParameterizedTest
    @MethodSource("insets")
    void aTallRowInTheMiddleOpensAPageWithoutTheHeaderAsWithoutRepeating(DocumentInsets[] insets) {
        List<Row> rows = List.of(row("H", TALL), row("R1", 1), row("R2", 1),
                row("R3", TALL), row("R4", 1), row("R5", 1));

        List<Placed> repeated = layout(table(1, rows, insets), null, 0);

        assertThat(pages(repeated)).containsExactly(List.of("H", "R1", "R2"), List.of("R3", "R4", "R5"));
        assertThat(repeated).isEqualTo(layout(table(0, rows, insets), null, 0));
    }

    @Test
    void twoHeaderRowsAboveATallFirstRowEndThePageAsWithoutRepeating() {
        List<Row> rows = List.of(row("H1", 6), row("H2", 5), row("R1", TALL), row("R2", 1));

        List<Placed> repeated = layout(table(2, rows), null, 0);

        assertThat(pages(repeated)).containsExactly(List.of("H1", "H2"), List.of("R1", "R2"));
        assertThat(repeated).isEqualTo(layout(table(0, rows), null, 0));
    }

    /**
     * A table at its declared width, with fixed columns and no insets: the piece below the
     * header that ends the first page has the same node, measurement and rows as the table,
     * and only the mark of a copy tells them apart, so the split still makes progress.
     */
    @Test
    void aPieceThatDiffersFromTheTableOnlyByTheCopyStillMovesOn() {
        List<List<DocumentTableCell>> cells = List.of(
                List.of(lines("H", TALL), DocumentTableCell.text("v")),
                List.of(lines("R1", TALL), DocumentTableCell.text("v")),
                List.of(lines("R2", 1), DocumentTableCell.text("v")));
        TableNode table = new TableNode("Grid",
                List.of(DocumentTableColumn.fixed(100), DocumentTableColumn.fixed(100)),
                cells, null, Map.of(), Map.of(), 200.0, null, null,
                DocumentInsets.zero(), DocumentInsets.zero(), 1, null);
        PreparedNode<TableNode> prepared = prepare(table, null);
        PreparedSplitResult<TableNode> first = split(prepared, 200);
        assertThat(first.tail().node()).isEqualTo(prepared.node());
        assertThat(first.tail().measureResult()).isEqualTo(prepared.measureResult());

        assertThat(pages(layout(table, null, 0))).containsExactly(List.of("H"), List.of("R1", "R2"));
    }

    /**
     * Pages after the first hold 152pt, less than the two header rows: the copy above the
     * rest of the table does not fit there by itself, and the table is refused, as before.
     */
    @Test
    void aHeaderCopyTallerThanASmallerLaterPageIsStillRefused() {
        PageGeometry smallerFromPageTwo = PageGeometry.of(CANVAS,
                List.of(new PageMarginOverride(1, Integer.MAX_VALUE, Margin.of(60))));
        List<Row> rows = List.of(row("H1", 8), row("H2", 8), row("R1", 1), row("R2", 1), row("R3", 1));

        assertThatThrownBy(() -> layout(table(2, rows), smallerFromPageTwo, 0))
                .isInstanceOf(AtomicNodeTooLargeException.class);
    }

    @Test
    void theHeaderRepeatsAgainFromThePageAfter() {
        List<Row> rows = new ArrayList<>(List.of(row("H", TALL), row("R1", 1), row("R2", TALL)));
        IntStream.rangeClosed(3, 8).forEach(i -> rows.add(row("R" + i, 1)));

        assertThat(pages(layout(table(1, rows), null, 0))).containsExactly(
                List.of("H", "R1"),
                List.of("R2", "R3", "R4", "R5", "R6"),
                List.of("H", "R7", "R8"));
    }

    @Test
    void twoTallRowsInARowEachOpenAPageWithoutTheHeader() {
        List<Row> rows = List.of(row("H", TALL), row("R1", 1), row("R2", TALL),
                row("R3", TALL), row("R4", 1));

        List<Placed> repeated = layout(table(1, rows), null, 0);

        assertThat(pages(repeated)).containsExactly(List.of("H", "R1"), List.of("R2"), List.of("R3", "R4"));
        assertThat(repeated).isEqualTo(layout(table(0, rows), null, 0));
    }

    @Test
    void aTableThatStartsLowerDownEndsThatPageWithItsHeaderAsWithoutRepeating() {
        List<Row> rows = List.of(row("H", TALL), row("R1", TALL), row("R2", 1));

        List<Placed> repeated = layout(table(1, rows), null, 50);

        assertThat(pages(repeated)).containsExactly(List.of("H"), List.of("R1", "R2"));
        assertThat(repeated.get(0).page()).isZero();
        assertThat(repeated).isEqualTo(layout(table(0, rows), null, 50));
    }

    /**
     * Where page margins differ, a later page can hold the header and the row together:
     * the table moves there first, as before, and does not end this page with its header.
     */
    @Test
    void whereMarginsDifferATableThatStartsLowerDownMovesToTheNextPageFirst() {
        List<Row> rows = List.of(row("H", TALL), row("R1", TALL), row("R2", 1));

        List<Placed> placed = layout(table(1, rows), TALLER_FROM_PAGE_TWO, 50);

        assertThat(placed.get(0).page()).isEqualTo(1);
        assertThat(pages(placed)).containsExactly(List.of("H", "R1"), List.of("H", "R2"));
    }

    /** At the top of a page no other page would help, and the copy returns where it fits. */
    @Test
    void whereMarginsDifferATableAtTheTopOfAPageEndsItWithItsHeader() {
        List<Row> rows = List.of(row("H", TALL), row("R1", TALL), row("R2", 1));

        List<Placed> placed = layout(table(1, rows), TALLER_FROM_PAGE_TWO, 0);

        assertThat(pages(placed)).containsExactly(List.of("H"), List.of("H", "R1"), List.of("H", "R2"));
    }

    @Test
    void aTableWhoseHeaderAndNextRowFitAPageStillMovesWholeToIt() {
        List<Row> rows = List.of(row("H", 1), row("R1", TALL), row("R2", 1));

        List<Placed> placed = layout(table(1, rows), null, 100);

        assertThat(placed.get(0).page()).isEqualTo(1);
        assertThat(pages(placed)).containsExactly(List.of("H", "R1", "R2"));
    }

    /**
     * A group of rows held together by a {@code rowSpan} cell that crosses the cut on a
     * page without the header moves to the next page, below the header, as it would in
     * any other piece of the table.
     */
    @Test
    void aSpanGroupOnAPageWithoutTheHeaderMovesWholeBelowTheHeader() {
        TableNode table = new TableNode("Grid",
                List.of(DocumentTableColumn.fixed(100), DocumentTableColumn.fixed(100)),
                List.of(
                        List.of(lines("H", TALL), DocumentTableCell.text("h")),
                        List.of(DocumentTableCell.text("R1"), DocumentTableCell.text("r1")),
                        List.of(lines("R2", TALL), DocumentTableCell.text("r2")),
                        List.of(DocumentTableCell.text("R3"), DocumentTableCell.text("r3")),
                        List.of(DocumentTableCell.text("R4"), DocumentTableCell.text("r4")),
                        List.of(DocumentTableCell.text("R5"), DocumentTableCell.text("r5")),
                        List.of(DocumentTableCell.text("SPAN").rowSpan(2), DocumentTableCell.text("s1")),
                        List.of(DocumentTableCell.text("s2")),
                        List.of(DocumentTableCell.text("R8"), DocumentTableCell.text("r8"))),
                null, Map.of(), Map.of(), null, null, null,
                DocumentInsets.zero(), DocumentInsets.zero(), 1, null);

        assertThat(pages(layout(table, null, 0))).containsExactly(
                List.of("H", "R1"),
                List.of("R2", "R3", "R4", "R5"),
                List.of("H", "SPAN", "s2", "R8"));
    }

    @Test
    void aHeaderTallerThanAPageIsStillRefused() {
        List<Row> rows = List.of(row("H", TALLER_THAN_A_PAGE), row("R1", 1));

        assertThatThrownBy(() -> layout(table(1, rows), null, 0))
                .isInstanceOf(AtomicNodeTooLargeException.class);
    }

    @Test
    void aFirstBodyRowTallerThanAPageOpensAPageAloneWithoutTheCopy() {
        List<Row> rows = List.of(row("H", 1), row("R1", TALLER_THAN_A_PAGE), row("R2", 1));

        assertThat(pages(layout(table(1, rows), null, 0)))
                .containsExactly(List.of("H"), List.of("R1"), List.of("H", "R2"));
    }

    @Test
    void aLaterBodyRowTallerThanAPageOpensAPageAloneWithoutTheCopy() {
        List<Row> rows = List.of(row("H", TALL), row("R1", 1), row("R2", TALLER_THAN_A_PAGE), row("R3", 1));

        assertThat(pages(layout(table(1, rows), null, 0)))
                .containsExactly(List.of("H", "R1"), List.of("R2"), List.of("H", "R3"));
    }

    /**
     * A row taller than a page that ends the table ends it with the table's bottom padding
     * and margin, which the flow counts after it: 208pt of row, 4pt and 6pt below it.
     */
    @Test
    void aTallLastRowKeepsTheTablesBottomInsets() {
        List<Row> rows = List.of(row("R1", 1), row("R2", TALLER_THAN_A_PAGE));

        List<Placed> placed = layout(table(0, rows, new DocumentInsets[] {DocumentInsets.of(4), DocumentInsets.of(6)}),
                null, 0);

        assertThat(pages(placed)).containsExactly(List.of("R1"), List.of("R2"));
        assertThat(placed.get(placed.size() - 1)).isEqualTo(new Placed(1, END, "218.00", ""));
    }

    @Test
    void aBodyRowTallerThanAPageIsRefusedByAStrictCompile() {
        List<Row> rows = List.of(row("H", 1), row("R1", TALLER_THAN_A_PAGE), row("R2", 1));

        assertThatThrownBy(() -> layout(table(1, rows), null, 0, CapacityRefusals.strict()))
                .isInstanceOf(AtomicNodeTooLargeException.class);
    }

    /**
     * The pieces say which header rows are the table's own: the header that ends the
     * first page is, the copy above the rest is not, and a page without the copy has no
     * header rows at all. A copy told to cut keeps that.
     */
    @Test
    void piecesTellTheTablesOwnHeaderFromACopy() {
        PreparedNode<TableNode> prepared = prepare(table(1, List.of(
                row("H", TALL), row("R1", 1), row("R2", TALL), row("R3", 1), row("R4", TALL))), null);

        PreparedSplitResult<TableNode> first = split(prepared, 200);
        assertThat(labels(first.head())).containsExactly("H", "R1");
        assertThat(headerRowsRepeated(first.head())).isFalse();
        assertThat(labels(first.tail())).containsExactly("H", "R2", "R3", "R4");
        assertThat(headerRowsRepeated(first.tail())).isTrue();
        assertThat(first.tail().node().repeatedHeaderRowCount()).isEqualTo(1);

        PreparedSplitResult<TableNode> second = split(first.tail(), 200);
        assertThat(labels(second.head())).containsExactly("R2", "R3");
        assertThat(second.head().node().repeatedHeaderRowCount()).isZero();
        assertThat(labels(second.tail())).containsExactly("H", "R4");
        assertThat(headerRowsRepeated(second.tail())).isTrue();

        assertThat(headerRowsRepeated(NodeDefinitionSupport.withSpanGroupMoves(first.tail(), false))).isTrue();
    }

    private static boolean headerRowsRepeated(PreparedNode<TableNode> piece) {
        return piece.requirePreparedLayout(TableLayoutSupport.PreparedTableLayout.class).headerRowsRepeated();
    }

    private static PreparedSplitResult<TableNode> split(PreparedNode<TableNode> prepared, double remaining) {
        return NodeDefinitionSupport.splitTable(prepared, new SplitRequest(
                new BoxConstraints(1000, remaining), remaining, 200, null));
    }

    private record Row(String label, int lines) {
    }

    /**
     * Where a table row landed: its page, its first cell's first line and its box. The last
     * entry, labelled {@link #END}, holds the page the table ends on and the height used there.
     */
    private record Placed(int page, String label, String y, String height) {
    }

    private static Row row(String label, int lines) {
        return new Row(label, lines);
    }

    private static DocumentTableCell lines(String label, int count) {
        String[] lines = new String[count];
        lines[0] = label;
        for (int i = 1; i < count; i++) {
            lines[i] = "x";
        }
        return DocumentTableCell.lines(lines);
    }

    /** The first {@code headers} of {@code rows} as repeated header rows (none when 0). */
    private static TableNode table(int headers, List<Row> rows) {
        return table(headers, rows, new DocumentInsets[] {DocumentInsets.zero(), DocumentInsets.zero()});
    }

    /** The same, with {@code insets[0]} as padding and {@code insets[1]} as margin. */
    private static TableNode table(int headers, List<Row> rows, DocumentInsets[] insets) {
        List<List<DocumentTableCell>> cells = rows.stream()
                .map(row -> List.of(lines(row.label(), row.lines()), DocumentTableCell.text("v")))
                .toList();
        return new TableNode("Grid",
                List.of(DocumentTableColumn.fixed(100), DocumentTableColumn.fixed(100)),
                cells, null, Map.of(), Map.of(), null, null, null,
                insets[0], insets[1], headers, null);
    }

    private static DocumentLayoutPassContext context(PageGeometry geometry) {
        return new DocumentLayoutPassContext(
                new NodeRegistry(), CANVAS, mock(FontLibrary.class), new FixedWidthMeasurement(10.0), false,
                Map.of(), geometry, Map.of());
    }

    private static PreparedNode<TableNode> prepare(TableNode table, PageGeometry geometry) {
        return NodeDefinitionSupport.prepareTable(table, context(geometry), BoxConstraints.unboundedHeight(1000));
    }

    /**
     * Places the table through the compiler's split loop, after {@code usedHeight} of the
     * first page, with refusals as a document laid out in one pass has them.
     */
    private static List<Placed> layout(TableNode table, PageGeometry geometry, double usedHeight) {
        return layout(table, geometry, usedHeight, CapacityRefusals.forDocument());
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static List<Placed> layout(TableNode table, PageGeometry geometry, double usedHeight,
                                       CapacityRefusals refusals) {
        DocumentLayoutPassContext context = context(geometry);
        PreparedNode prepared = NodeDefinitionSupport.prepareTable(table, context, BoxConstraints.unboundedHeight(1000));
        CompilerState state = new CompilerState(CANVAS, geometry, refusals);
        state.usedHeight = usedHeight;
        List<PlacedFragment> fragments = new ArrayList<>();
        SplittableLeafCompiler.compile((PreparedNode<DocumentNode>) prepared,
                (NodeDefinition<DocumentNode>) (NodeDefinition) new TableDefinition(),
                "Grid", "Grid", null, 0, 1, 36, 328, false,
                new CompileContext(state, context, mock(FragmentContext.class), new ArrayList<>(), fragments));
        List<Placed> placed = new ArrayList<>(fragments.stream()
                .filter(fragment -> fragment.payload() instanceof TableRowFragmentPayload)
                .map(fragment -> new Placed(fragment.pageIndex(),
                        ((TableRowFragmentPayload) fragment.payload()).cells().get(0).lines().get(0),
                        String.format(Locale.ROOT, "%.2f", fragment.y()),
                        String.format(Locale.ROOT, "%.2f", fragment.height())))
                .toList());
        // Where the table ends: its bottom padding and margin count here, not in the rows.
        placed.add(new Placed(state.pageIndex, END, String.format(Locale.ROOT, "%.2f", state.usedHeight), ""));
        return placed;
    }

    /** The labels of the rows on each page that holds any, in page order. */
    private static List<List<String>> pages(List<Placed> placed) {
        Map<Integer, List<String>> byPage = new TreeMap<>();
        placed.stream()
                .filter(p -> !END.equals(p.label()))
                .forEach(p -> byPage.computeIfAbsent(p.page(), page -> new ArrayList<>()).add(p.label()));
        return List.copyOf(byPage.values());
    }

    private static List<String> labels(PreparedNode<TableNode> piece) {
        assertThat(piece).as("piece").isNotNull();
        return piece.requirePreparedLayout(TableLayoutSupport.PreparedTableLayout.class).resolvedLayout().rows()
                .stream().map(cells -> cells.get(0).lines().get(0)).toList();
    }
}
