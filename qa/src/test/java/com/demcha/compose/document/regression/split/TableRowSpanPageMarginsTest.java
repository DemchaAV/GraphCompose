package com.demcha.compose.document.regression.split;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageMarginRule;
import com.demcha.compose.document.dsl.SpacerBuilder;
import com.demcha.compose.document.dsl.TableBuilder;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.layout.payloads.TableRowFragmentPayload;
import com.demcha.compose.document.output.DocumentHeaderFooter;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableColumn;
import com.demcha.compose.engine.components.content.table.TableResolvedCell;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Where page margins differ, a table is cut after the last row that fits, even inside a
 * {@code rowSpan} group, and lays out as it did in 2.5.3. Moved to the next page, the
 * group could meet a page that cannot hold it, or push a later row onto one that cannot
 * hold that row. The spanning cell can then run past the bottom margin, as it did then.
 *
 * <p>Where every page has the same margin, a group that fits a page still moves whole.
 * Margins are the ones the pages end up with, not the ones the rules name, and a page
 * the document never reaches counts.</p>
 *
 * <p>Pages are 400 x 400. Unless a test says otherwise the document's margin is 20pt,
 * which leaves 360pt, and a 200pt spacer stands above the table. The expected positions
 * where margins differ are 2.5.3's.</p>
 */
class TableRowSpanPageMarginsTest {

    private static final double EPS = 0.01;

    /** A group of 184.35pt, with 160pt left on page 1 and 100pt on each later page. */
    @Test
    void aGroupThatFitsNoLaterPageIsCutAfterItsFirstRow() {
        LayoutGraph graph = layout(rules(PageMarginRule.from(2, content(100))), table -> {
            textColumns(table);
            group(table, 9, 4);
        });

        assertThat(graph.totalPages()).isEqualTo(2);
        assertRows(graph,
                spanning(1, 55.45, 124.55, -4.35),
                row(2, 190.20, 59.80));
    }

    /** The same group below a 20.95pt row, with 190pt left on page 1 under a 170pt spacer. */
    @Test
    void aGroupBelowAPlainRowIsCutAfterItsFirstRowToo() {
        LayoutGraph graph = layout(170, rules(PageMarginRule.from(2, content(100))), table -> {
            textColumns(table);
            table.row("a", "b");
            group(table, 9, 4);
        });

        assertThat(graph.totalPages()).isEqualTo(2);
        assertRows(graph,
                row(1, 189.05, 20.95),
                spanning(1, 64.50, 124.55, 4.70),
                row(2, 190.20, 59.80));
    }

    /** The whole table fits page 1 by itself, but not with its bottom margin. */
    @Test
    void aTableThatOnlyItsBottomMarginKeepsOffThePageIsCut() {
        LayoutGraph graph = layout(rules(PageMarginRule.from(2, content(100))), table -> table
                .margin(new DocumentInsets(0, 0, 30, 0))
                .columns(DocumentTableColumn.fixed(50), DocumentTableColumn.fixed(45))
                .rowCells(DocumentTableCell.text("Span").rowSpan(2), spacer(72))
                .rowCells(spacer(60)));

        assertThat(graph.totalPages()).isEqualTo(2);
        assertRows(graph,
                spanning(1, 100, 80, 32),
                row(2, 182, 68));
        assertPlaced(graph, "Table", 1, 2, 100, 148);
    }

    /** Page 2 (200pt) could hold the group, but page 3 (100pt) could not hold a row after it. */
    @Test
    void aGroupThatTheNextPageCouldHoldIsCutAsWell() {
        Consumer<DocumentSession> margins = rules(
                PageMarginRule.from(2, content(200)), PageMarginRule.from(3, content(100)));

        LayoutGraph alone = layout(margins, table -> {
            textColumns(table);
            group(table, 9, 4);
        });
        assertThat(alone.totalPages()).isEqualTo(2);
        assertRows(alone,
                spanning(1, 55.45, 124.55, -4.35),
                row(2, 240.20, 59.80));

        LayoutGraph withALaterRow = layout(margins, table -> {
            textColumns(table);
            group(table, 9, 4);
            table.rowCells(DocumentTableCell.text("Later"), lines(9));
        });
        assertThat(withALaterRow.totalPages()).isEqualTo(2);
        assertRows(withALaterRow,
                spanning(1, 55.45, 124.55, -4.35),
                row(2, 240.20, 59.80),
                row(2, 115.65, 124.55));
    }

    /** Pages 2 and on (150pt) can hold the group's first row, but not the group. */
    @Test
    void aGroupWhoseFirstRowFitsTheNextPageIsCutOnThisOne() {
        Consumer<DocumentSession> margins = rules(
                PageMarginRule.from(2, new DocumentInsets(120, 20, 130, 20)));
        LayoutGraph graph = layout(margins, table -> {
            textColumns(table);
            group(table, 9, 4);
        });

        assertThat(graph.totalPages()).isEqualTo(2);
        assertRows(graph,
                spanning(1, 55.45, 124.55, -4.35),
                row(2, 220.20, 59.80));
    }

    /** The header and the group take 210pt, and the later pages hold 160pt. */
    @Test
    void aGroupUnderARepeatedHeaderIsCutAndTheHeaderRepeated() {
        LayoutGraph graph = layout(rules(PageMarginRule.from(2, content(160))), table -> table
                .columns(DocumentTableColumn.fixed(50), DocumentTableColumn.fixed(45))
                .rowCells(DocumentTableCell.text("H"), spacer(22))
                .repeatHeader()
                .rowCells(DocumentTableCell.text("Span").rowSpan(2), spacer(112))
                .rowCells(spacer(52)));

        assertThat(graph.totalPages()).isEqualTo(2);
        assertRows(graph,
                row(1, 150, 30),
                spanning(1, 30, 120, -30),
                row(2, 250, 30),
                row(2, 190, 60));
    }

    /**
     * Pages 1 to 3 hold 100, 380 and 100pt, in columns of 220, 380 and 100pt. The first
     * pass sets the caption in page 1's column, where it is too tall to leave page 2 room
     * for the whole group. The group is cut there, so the next pass starts the 150pt wide
     * table on page 2, where the group fits under the caption. Had the group moved to
     * page 3, that pass would have failed: the table is wider than page 3's column.
     */
    @Test
    void aGroupThatWouldBeTooWideForTheNextPageStaysUnderItsCaption() {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(400, 400)
                .margin(DocumentInsets.of(150))
                .create()) {
            session.pageMargins(List.of(
                    PageMarginRule.page(1, new DocumentInsets(150, 90, 150, 90)),
                    PageMarginRule.page(2, DocumentInsets.of(10))));
            session.pageFlow(flow -> flow
                    .addSpacer(s -> s.width(5).height(98))
                    .addParagraph(p -> p.name("Caption").text(
                            "A caption of some length that the first page column wraps over more lines than the "
                            + "second page column does, since the second page is wider than the first one."))
                    .addTable(table -> table.name("Table")
                            .columns(DocumentTableColumn.fixed(50), DocumentTableColumn.fixed(100))
                            .rowCells(DocumentTableCell.text("Span").rowSpan(2), spacer(262))
                            .rowCells(spacer(52))));

            LayoutGraph graph = session.layoutGraph();

            assertThat(graph.totalPages()).isEqualTo(2);
            assertPlaced(graph, "Table", 2, 2, 21.15, 330);
        }
    }

    static Stream<Named<Consumer<DocumentSession>>> marginsThatDiffer() {
        return Stream.of(
                Named.of("a page the document does not reach", rules(PageMarginRule.page(5, content(100)))),
                Named.of("only a left margin",
                        rules(PageMarginRule.page(2, new DocumentInsets(20, 20, 20, 30)))),
                Named.of("a bottom margin",
                        rules(PageMarginRule.page(2, new DocumentInsets(20, 20, 30, 20)))));
    }

    @ParameterizedTest
    @MethodSource("marginsThatDiffer")
    void aPageWithAnyOtherMarginIsEnoughToCutTheGroup(Consumer<DocumentSession> margins) {
        LayoutGraph graph = layout(margins, TableRowSpanPageMarginsTest::groupOf180pt);

        assertThat(graph.totalPages()).isEqualTo(2);
        assertRows(graph,
                spanning(1, 60, 120, 0),
                row(2, 320, 60));
    }

    static Stream<Named<Consumer<DocumentSession>>> marginsThatComeOutTheSame() {
        return Stream.of(
                Named.of("no rules", rules()),
                Named.of("the document's own margin", rules(PageMarginRule.page(2, DocumentInsets.of(20)))),
                Named.of("another margin that a later rule covers",
                        rules(PageMarginRule.page(2, content(100)), PageMarginRule.range(1, 3, DocumentInsets.of(20)))));
    }

    @ParameterizedTest
    @MethodSource("marginsThatComeOutTheSame")
    void aRuleThatChangesNoPageStillMovesTheGroupWhole(Consumer<DocumentSession> margins) {
        LayoutGraph graph = layout(margins, TableRowSpanPageMarginsTest::groupOf180pt);

        assertThat(graph.totalPages()).isEqualTo(2);
        assertRows(graph,
                spanning(2, 260, 120, 200),
                row(2, 200, 60));
    }

    /** Not the document's margin, but the same one on every page. */
    @Test
    void aNewMarginOnEveryPageMovesTheGroupWhole() {
        LayoutGraph graph = layout(rules(PageMarginRule.from(1, DocumentInsets.of(25))),
                TableRowSpanPageMarginsTest::groupOf180pt);

        assertThat(graph.totalPages()).isEqualTo(2);
        assertRows(graph,
                spanning(2, 255, 120, 195),
                row(2, 195, 60));
    }

    /**
     * The rule's 30pt bottom margin differs from the document's 20pt, but the footer
     * reserves 40pt on every page.
     */
    @Test
    void marginsThatAFooterMakesEqualMoveTheGroupWhole() {
        LayoutGraph graph = layout(session -> {
            session.pageMargins(List.of(PageMarginRule.page(2, new DocumentInsets(20, 20, 30, 20))));
            session.footer(DocumentHeaderFooter.builder().height(40f).reserveSpace(true).build());
        }, TableRowSpanPageMarginsTest::groupOf180pt);

        assertThat(graph.totalPages()).isEqualTo(2);
        assertRows(graph,
                spanning(2, 260, 120, 200),
                row(2, 200, 60));
    }

    private static LayoutGraph layout(Consumer<DocumentSession> margins, Consumer<TableBuilder> rows) {
        return layout(200, margins, rows);
    }

    private static LayoutGraph layout(double above, Consumer<DocumentSession> margins, Consumer<TableBuilder> rows) {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(400, 400)
                .margin(DocumentInsets.of(20))
                .create()) {
            margins.accept(session);
            session.pageFlow(flow -> flow
                    .addSpacer(s -> s.width(5).height(above))
                    .addTable(table -> {
                        table.name("Table");
                        rows.accept(table);
                    }));
            return session.layoutGraph();
        }
    }

    private static Consumer<DocumentSession> rules(PageMarginRule... rules) {
        return session -> session.pageMargins(List.of(rules));
    }

    /** Margins that leave a page {@code height} of content, between 20pt sides. */
    private static DocumentInsets content(double height) {
        return new DocumentInsets((400 - height) / 2, 20, (400 - height) / 2, 20);
    }

    private static void textColumns(TableBuilder table) {
        table.columns(DocumentTableColumn.fixed(120), DocumentTableColumn.fixed(180));
    }

    /** A cell spanning two rows of this many text lines. */
    private static void group(TableBuilder table, int firstRowLines, int secondRowLines) {
        table.rowCells(DocumentTableCell.text("Span").rowSpan(2), lines(firstRowLines));
        table.rowCells(lines(secondRowLines));
    }

    /** A cell spanning a 120pt row and a 60pt row. */
    private static void groupOf180pt(TableBuilder table) {
        table.columns(DocumentTableColumn.fixed(50), DocumentTableColumn.fixed(45))
                .rowCells(DocumentTableCell.text("Span").rowSpan(2), spacer(112))
                .rowCells(spacer(52));
    }

    private static DocumentTableCell lines(int count) {
        return DocumentTableCell.lines(Collections.nCopies(count, "line").toArray(String[]::new));
    }

    /** A cell that makes its row 8pt taller than {@code height}, by the cell's own padding. */
    private static DocumentTableCell spacer(double height) {
        return DocumentTableCell.node(new SpacerBuilder().width(10).height(height).build());
    }

    private static Row row(int page, double y, double height) {
        return new Row(page, y, height, null);
    }

    private static Row spanning(int page, double y, double height, double cellBottom) {
        return new Row(page, y, height, cellBottom);
    }

    private static void assertRows(LayoutGraph graph, Row... expected) {
        List<Row> rows = graph.fragments().stream()
                .filter(f -> f.payload() instanceof TableRowFragmentPayload)
                .map(Row::of)
                .toList();
        assertThat(rows).hasSameSizeAs(expected);
        for (int i = 0; i < expected.length; i++) {
            Row actual = rows.get(i);
            assertThat(actual.page()).as("page of row %d", i).isEqualTo(expected[i].page());
            assertThat(actual.y()).as("y of row %d", i).isCloseTo(expected[i].y(), within(EPS));
            assertThat(actual.height()).as("height of row %d", i).isCloseTo(expected[i].height(), within(EPS));
            if (expected[i].spanBottom() == null) {
                assertThat(actual.spanBottom()).as("spanning cell of row %d", i).isNull();
            } else {
                assertThat(actual.spanBottom()).as("bottom of row %d's spanning cell", i)
                        .isCloseTo(expected[i].spanBottom(), within(EPS));
            }
        }
    }

    private static void assertPlaced(LayoutGraph graph, String name, int startPage, int endPage,
                                     double y, double height) {
        PlacedNode node = graph.nodes().stream()
                .filter(n -> name.equals(n.semanticName()))
                .findFirst()
                .orElseThrow();
        assertThat(node.startPage()).isEqualTo(startPage - 1);
        assertThat(node.endPage()).isEqualTo(endPage - 1);
        assertThat(node.placementY()).isCloseTo(y, within(EPS));
        assertThat(node.placementHeight()).isCloseTo(height, within(EPS));
    }

    /**
     * A placed table row. {@code page} counts from 1, and {@code spanBottom} is the bottom
     * of the "Span" cell that starts in the row, or {@code null}.
     */
    private record Row(int page, double y, double height, Double spanBottom) {

        private static Row of(PlacedFragment fragment) {
            Double spanBottom = null;
            for (TableResolvedCell cell : ((TableRowFragmentPayload) fragment.payload()).cells()) {
                if (cell.lines().contains("Span")) {
                    spanBottom = fragment.y() + cell.yOffset();
                }
            }
            return new Row(fragment.pageIndex() + 1, fragment.y(), fragment.height(), spanBottom);
        }
    }
}
