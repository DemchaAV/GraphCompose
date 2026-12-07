package com.demcha.compose.document.layout;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.demcha.compose.document.dsl.AbstractFlowBuilder;
import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.dsl.TableBuilder;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.layout.payloads.TableRowFragmentPayload;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableColumn;
import com.demcha.compose.engine.components.style.Margin;
import com.demcha.compose.font.FontLibrary;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.STRING;
import static org.mockito.Mockito.mock;

/**
 * A table row taller than the page it opens is placed there whole, past the page's bottom
 * margin, and the rest of the table, and what follows it, goes on from the next page. The
 * compile reports the row. A table splits only between rows, so this is the one place the
 * row can go; a renderer cuts what runs past the page edge.
 *
 * <p>Only a document's layout places such a row ({@link CapacityRefusals#forDocument()}); a
 * strict compile, as a page zone's band uses, still refuses the table, and any block that is
 * not a table row is still refused.</p>
 *
 * <p>The canvas is 400×400 with 20pt margins: 360pt of content. A table row of {@code n}
 * lines of 10pt text is {@code 10n + 8}pt tall, so a row of 40 lines, 408pt, is taller than
 * the page, and a row of one line is 18pt.</p>
 */
class TallTableRowTest {

    private static final LayoutCanvas CANVAS = LayoutCanvas.from(400, 400, Margin.of(20));
    private static final double PAGE_TOP = 380;
    private static final double PAGE_BOTTOM = 20;
    private static final int TALL = 40;

    private ListAppender<ILoggingEvent> appender;
    private ch.qos.logback.classic.Logger logger;

    @BeforeEach
    void captureWarnings() {
        logger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger("com.demcha.compose.engine.pagination");
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void releaseAppender() {
        logger.detachAppender(appender);
    }

    private List<String> warnings() {
        return appender.list.stream()
                .filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
    }

    @Test
    void aTallFirstRowFillsTheFirstPageAndTheRestFollowsOnTheNext() {
        LayoutGraph graph = compile(flow -> {
            flow.addTable(table(0, row("R1", TALL), row("R2", 1), row("R3", 1)));
            after(flow);
        });

        assertThat(pages(graph)).containsExactly(List.of("R1"), List.of("R2", "R3"));
        Placed tall = row(graph, "R1");
        assertThat(tall.top()).as("the row opens the page").isEqualTo(PAGE_TOP);
        assertThat(tall.bottom()).as("and runs past its bottom margin").isEqualTo(PAGE_TOP - 408);
        assertThat(row(graph, "R2").top()).as("the next row opens the next page").isEqualTo(PAGE_TOP);
        assertThat(startPage(graph, "AFTER")).isEqualTo(1);
    }

    @Test
    void aTallMiddleRowOpensItsOwnPage() {
        LayoutGraph graph = compile(flow -> {
            flow.addTable(table(0, row("R1", 1), row("R2", 1), row("R3", TALL), row("R4", 1)));
            after(flow);
        });

        assertThat(pages(graph)).containsExactly(List.of("R1", "R2"), List.of("R3"), List.of("R4"));
        assertThat(row(graph, "R3").top()).isEqualTo(PAGE_TOP);
        assertThat(row(graph, "R3").bottom()).isLessThan(PAGE_BOTTOM);
        assertThat(row(graph, "R4").top()).isEqualTo(PAGE_TOP);
        assertThat(startPage(graph, "AFTER")).isEqualTo(2);
    }

    @Test
    void whatFollowsATallLastRowStartsOnTheNextPage() {
        LayoutGraph graph = compile(flow -> {
            flow.addTable(table(0, row("R1", 1), row("R2", TALL)));
            after(flow);
        });

        assertThat(pages(graph)).containsExactly(List.of("R1"), List.of("R2"));
        assertThat(startPage(graph, "AFTER")).isEqualTo(2);
        assertThat(graph.totalPages()).isEqualTo(3);
    }

    @Test
    void twoTallRowsInARowEachTakeAPage() {
        LayoutGraph graph = compile(flow -> flow.addTable(table(0,
                row("R1", TALL), row("R2", TALL), row("R3", 1))));

        assertThat(pages(graph)).containsExactly(List.of("R1"), List.of("R2"), List.of("R3"));
    }

    @Test
    void aTallRowInNestedSectionsOpensItsOwnPageAsInTheFlow() {
        LayoutGraph graph = compile(flow -> flow.addSection("S0", outer -> outer
                .padding(DocumentInsets.of(8))
                .addSection("S1", inner -> {
                    inner.addParagraph(paragraph -> paragraph.name("BEFORE").text("before"));
                    inner.addTable(table(0, row("R1", 1), row("R2", TALL), row("R3", 1)));
                    after(inner);
                })));

        assertThat(pages(graph)).containsExactly(List.of("R1"), List.of("R2"), List.of("R3"));
        assertThat(row(graph, "R2").bottom()).isLessThan(PAGE_BOTTOM);
        assertThat(startPage(graph, "AFTER")).isEqualTo(2);
    }

    @Test
    void aTallRowUnderARepeatedHeaderOpensAPageWithoutTheCopy() {
        LayoutGraph graph = compile(flow -> flow.addTable(table(1,
                row("H", 1), row("R1", 1), row("R2", TALL), row("R3", 1))));

        assertThat(pages(graph)).containsExactly(List.of("H", "R1"), List.of("R2"), List.of("H", "R3"));
    }

    @Test
    void aRowSpanThatTheTallRowOpensIsCutAtTheRowsBoundary() {
        LayoutGraph graph = compile(flow -> flow.addTable(t -> t.name("T")
                .columns(DocumentTableColumn.fixed(100), DocumentTableColumn.fixed(100))
                .rowCells(lines("R1", 1), lines("v1", 1))
                .rowCells(lines("R2", TALL), lines("SPAN", 1).rowSpan(2))
                .rowCells(lines("R3", 1))
                .rowCells(lines("R4", 1), lines("v4", 1))));

        assertThat(pages(graph)).containsExactly(List.of("R1"), List.of("R2"), List.of("R3", "R4"));
    }

    @Test
    void theRowIsReportedOnceWithTheTableAndItsIndex() {
        // Two rows after the tall one: the index counts the rows above it, not those left.
        compile(flow -> flow.addTable(table(1, row("H", 1), row("R1", 1), row("R2", TALL), row("R3", 1),
                row("R4", 1))));

        assertThat(warnings()).singleElement(STRING)
                .contains("rowTallerThanPage", "path=Flow[0]/T[0]", "row=2", "outerHeight=408.0",
                        "pageCapacity=360.0", "page=2");
    }

    @Test
    void aRowThatFitsThePageWithoutTheTablesBottomInsetsIsPlacedWithoutAReport() {
        // 34 lines are 348pt. Under 10pt of padding on each side the table cannot place the
        // row with its bottom padding (368pt), but the row goes on alone, with the top padding
        // only: 358pt fits.
        LayoutGraph graph = compile(flow -> flow.addTable(t -> {
            table(0, row("R1", 34), row("R2", 1)).accept(t);
            t.padding(DocumentInsets.of(10));
        }));

        assertThat(pages(graph)).containsExactly(List.of("R1"), List.of("R2"));
        assertThat(row(graph, "R1").bottom()).isEqualTo(PAGE_BOTTOM + 2);
        assertThat(warnings()).isEmpty();
    }

    @Test
    void aStrictCompileStillRefusesTheTable() {
        assertThatThrownBy(() -> compile(flow -> flow.addTable(table(0, row("R1", 1), row("R2", TALL))),
                CapacityRefusals.strict()))
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("T[0]");
        assertThat(warnings()).isEmpty();
    }

    @Test
    void aBlockThatIsNotATableRowIsStillRefused() {
        assertThatThrownBy(() -> compile(flow -> flow.addShape(shape -> shape.name("Tall").width(40).height(400))))
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("Tall[0]");
    }

    @Test
    void aRowMadeTallByAParagraphInAComposedCellOpensItsOwnPage() {
        // The cell holds a paragraph of 400 short words, more lines than a page holds.
        LayoutGraph graph = compile(flow -> flow.addTable(t -> t.name("T")
                .columns(DocumentTableColumn.fixed(100), DocumentTableColumn.fixed(100))
                .rowCells(lines("R1", 1), lines("v1", 1))
                .rowCells(DocumentTableCell.node(new ParagraphBuilder().text("x ".repeat(400).trim()).build()),
                        lines("R2", 1))
                .rowCells(lines("R3", 1), lines("v3", 1))));

        assertThat(pages(graph)).containsExactly(List.of("R1"), List.of("R2"), List.of("R3"));
        assertThat(row(graph, "R2").top()).isEqualTo(PAGE_TOP);
        assertThat(row(graph, "R2").bottom()).isLessThan(PAGE_BOTTOM);
    }

    private record Row(String label, int lines) {
    }

    /** A row's first cell label, its page and its box, in page coordinates (y up). */
    private record Placed(String label, int page, double top, double bottom) {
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

    /** A table named T of two fixed columns, the first {@code headers} rows repeated. */
    private static Consumer<TableBuilder> table(int headers, Row... rows) {
        return t -> {
            t.name("T").columns(DocumentTableColumn.fixed(100), DocumentTableColumn.fixed(100));
            for (Row row : rows) {
                t.rowCells(lines(row.label(), row.lines()), DocumentTableCell.text("v"));
            }
            if (headers > 0) {
                t.repeatHeader(headers);
            }
        };
    }

    private static void after(AbstractFlowBuilder<?, ?> flow) {
        flow.addParagraph(paragraph -> paragraph.name("AFTER").text("after"));
    }

    private static LayoutGraph compile(Consumer<AbstractFlowBuilder<?, ?>> content) {
        return compile(content, CapacityRefusals.forDocument());
    }

    private static LayoutGraph compile(Consumer<AbstractFlowBuilder<?, ?>> content, CapacityRefusals refusals) {
        SectionBuilder flow = new SectionBuilder().name("Flow");
        content.accept(flow);
        DocumentLayoutPassContext pass = new DocumentLayoutPassContext(
                BuiltInNodeDefinitions.registerDefaults(new NodeRegistry()), CANVAS,
                mock(FontLibrary.class), new FixedWidthMeasurement(10.0), false,
                Map.of(), null, Map.of());
        return new LayoutCompiler(BuiltInNodeDefinitions.registerDefaults(new NodeRegistry()))
                .compile(new DocumentGraph(List.of(flow.build())), pass, pass, refusals);
    }

    private static int startPage(LayoutGraph graph, String name) {
        return graph.nodes().stream().filter(node -> name.equals(node.semanticName()))
                .findFirst().orElseThrow().startPage();
    }

    /**
     * The table's rows, labelled by the first line of their first text cell (a composed cell
     * carries no lines of its own).
     */
    private static List<Placed> rows(LayoutGraph graph) {
        List<Placed> rows = new ArrayList<>();
        for (PlacedFragment fragment : graph.fragments()) {
            if (fragment.payload() instanceof TableRowFragmentPayload row) {
                String label = row.cells().stream()
                        .filter(cell -> !cell.lines().isEmpty() && !cell.lines().get(0).isBlank())
                        .map(cell -> cell.lines().get(0)).findFirst().orElseThrow();
                rows.add(new Placed(label, fragment.pageIndex(),
                        round(fragment.y() + fragment.height()), round(fragment.y())));
            }
        }
        return rows;
    }

    private static Placed row(LayoutGraph graph, String label) {
        return rows(graph).stream().filter(row -> row.label().equals(label)).findFirst().orElseThrow();
    }

    /** The labels of the rows on each page that holds any, in page order. */
    private static List<List<String>> pages(LayoutGraph graph) {
        Map<Integer, List<String>> byPage = new TreeMap<>();
        rows(graph).forEach(row -> byPage.computeIfAbsent(row.page(), page -> new ArrayList<>()).add(row.label()));
        return List.copyOf(byPage.values());
    }

    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
