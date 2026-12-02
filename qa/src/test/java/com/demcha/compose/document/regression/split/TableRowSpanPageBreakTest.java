package com.demcha.compose.document.regression.split;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.payloads.TableRowFragmentPayload;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableColumn;
import com.demcha.compose.engine.components.content.table.TableResolvedCell;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Where every page has the same margin, a table that breaks across pages keeps a
 * {@code rowSpan} cell whole on one page, if its rows fit a page.
 *
 * <p>Cutting between two rows a spanning cell covers drew the cell from its first row
 * down past the bottom margin, and started the next page with the covered rows and an
 * empty slot where the spanning column was. The page break now moves up to the last row
 * no span crosses. Each page here is 400 x 160 with 20pt margins: 120pt of content.</p>
 */
class TableRowSpanPageBreakTest {

    private static final double EPS = 0.01;

    /**
     * Three plain rows, then a cell spanning four rows that straddles the bottom of the
     * page: the whole group moves to the next page.
     */
    @Test
    void spanGroupStraddlingThePageBottomMovesWholeToTheNextPage() {
        LayoutGraph graph = layout(flow -> flow.addTable(table -> {
            table.name("SpanTable")
                    .columns(DocumentTableColumn.fixed(120), DocumentTableColumn.fixed(180));
            for (int i = 1; i <= 3; i++) {
                table.row("R" + i, "Detail " + i);
            }
            table.rowCells(new DocumentTableCell(List.of("SPAN-4"), null, 1, 4),
                    DocumentTableCell.text("Span child 1"));
            table.rowCells(DocumentTableCell.text("Span child 2"));
            table.rowCells(DocumentTableCell.text("Span child 3"));
            table.rowCells(DocumentTableCell.text("Span child 4"));
        }));

        assertThat(graph.totalPages()).isEqualTo(2);
        assertNoCellBelowTheBottomMargin(graph);
        assertThat(cellTexts(graph, 0)).containsExactly("R1", "Detail 1", "R2", "Detail 2", "R3", "Detail 3");
        assertThat(cellTexts(graph, 1)).containsExactly(
                "SPAN-4", "Span child 1", "Span child 2", "Span child 3", "Span child 4");
        assertThat(firstRowMinCellX(graph, 1))
                .as("the first row of page 2 starts at column 0")
                .isCloseTo(0.0, within(EPS));
    }

    /**
     * With a repeated header the continuation page starts with the header and then the
     * whole group, never the header and the middle of the group.
     */
    @Test
    void repeatedHeaderIsFollowedByTheWholeSpanGroupOnTheContinuationPage() {
        LayoutGraph graph = layout(flow -> flow.addTable(table -> {
            table.name("HeadedSpanTable")
                    .columns(DocumentTableColumn.fixed(120), DocumentTableColumn.fixed(180))
                    .header("Key", "Value")
                    .repeatHeader();
            for (int i = 1; i <= 3; i++) {
                table.row("R" + i, "Detail " + i);
            }
            table.rowCells(DocumentTableCell.text("SPAN-3").rowSpan(3), DocumentTableCell.text("Span child 1"));
            table.rowCells(DocumentTableCell.text("Span child 2"));
            table.rowCells(DocumentTableCell.text("Span child 3"));
        }));

        assertThat(graph.totalPages()).isEqualTo(2);
        assertNoCellBelowTheBottomMargin(graph);
        assertThat(cellTexts(graph, 0)).containsExactly(
                "Key", "Value", "R1", "Detail 1", "R2", "Detail 2", "R3", "Detail 3");
        assertThat(cellTexts(graph, 1)).containsExactly(
                "Key", "Value", "SPAN-3", "Span child 1", "Span child 2", "Span child 3");
    }

    /**
     * A table whose first group does not fit the space left on the page, but fits an
     * empty one, moves to the next page instead of opening with half a group.
     */
    @Test
    void tableWhoseFirstSpanGroupDoesNotFitTheSpaceLeftMovesToTheNextPage() {
        LayoutGraph graph = layout(flow -> flow
                .addSpacer(spacer -> spacer.name("Filler").height(70))
                .addTable(table -> {
                    table.name("LateSpanTable")
                            .columns(DocumentTableColumn.fixed(120), DocumentTableColumn.fixed(180));
                    table.rowCells(DocumentTableCell.text("SPAN-4").rowSpan(4), DocumentTableCell.text("Span child 1"));
                    table.rowCells(DocumentTableCell.text("Span child 2"));
                    table.rowCells(DocumentTableCell.text("Span child 3"));
                    table.rowCells(DocumentTableCell.text("Span child 4"));
                    table.row("After", "the group");
                }));

        assertThat(cellTexts(graph, 0)).isEmpty();
        assertThat(cellTexts(graph, 1)).containsExactly(
                "SPAN-4", "Span child 1", "Span child 2", "Span child 3", "Span child 4", "After", "the group");
        assertNoCellBelowTheBottomMargin(graph);
    }

    /**
     * A group taller than an empty page cannot be kept whole anywhere: the table still
     * lays out, split at a row boundary on the page it starts on.
     */
    @Test
    void spanGroupTallerThanAnEmptyPageStillSplitsOnThePageItStartsOn() {
        LayoutGraph graph = layout(flow -> flow
                .addSpacer(spacer -> spacer.name("Filler").height(30))
                .addTable(table -> {
                    table.name("TallSpanTable")
                            .columns(DocumentTableColumn.fixed(120), DocumentTableColumn.fixed(180));
                    table.rowCells(DocumentTableCell.text("SPAN-10").rowSpan(10), DocumentTableCell.text("Child 1"));
                    for (int i = 2; i <= 10; i++) {
                        table.rowCells(DocumentTableCell.text("Child " + i));
                    }
                }));

        assertThat(graph.totalPages()).isGreaterThanOrEqualTo(2);
        assertThat(cellTexts(graph, 0)).startsWith("SPAN-10", "Child 1");
    }

    private static LayoutGraph layout(Consumer<PageFlowBuilder> content) {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(400, 160)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.pageFlow(content);
            return session.layoutGraph();
        }
    }

    private static void assertNoCellBelowTheBottomMargin(LayoutGraph graph) {
        double bottom = graph.canvas().margin().bottom();
        for (PlacedFragment fragment : graph.fragments()) {
            if (fragment.payload() instanceof TableRowFragmentPayload row) {
                for (TableResolvedCell cell : row.cells()) {
                    assertThat(fragment.y() + cell.yOffset())
                            .as("bottom of cell %s on page %d", cell.name(), fragment.pageIndex())
                            .isGreaterThanOrEqualTo(bottom - EPS);
                }
            }
        }
    }

    private static List<String> cellTexts(LayoutGraph graph, int page) {
        List<String> texts = new ArrayList<>();
        for (PlacedFragment fragment : graph.fragments()) {
            if (fragment.pageIndex() == page && fragment.payload() instanceof TableRowFragmentPayload row) {
                for (TableResolvedCell cell : row.cells()) {
                    texts.add(String.join(" ", cell.lines()));
                }
            }
        }
        return texts;
    }

    private static double firstRowMinCellX(LayoutGraph graph, int page) {
        TableRowFragmentPayload row = graph.fragments().stream()
                .filter(f -> f.pageIndex() == page && f.payload() instanceof TableRowFragmentPayload)
                .map(f -> (TableRowFragmentPayload) f.payload())
                .findFirst().orElseThrow();
        return row.cells().stream().mapToDouble(TableResolvedCell::x).min().orElseThrow();
    }
}
