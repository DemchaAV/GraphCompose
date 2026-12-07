package com.demcha.compose.document.layout;

import com.demcha.compose.document.backend.fixed.MeasurementResources;
import com.demcha.compose.document.dsl.AbstractFlowBuilder;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.dsl.SpacerBuilder;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.layout.payloads.TableRowFragmentPayload;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.style.DocumentColor;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A box whose closing inset the end of page 1 cuts short, and a page 2 too short for the
 * first piece of the block after it. A block that can split moves on to page 3 where page 3
 * is taller, and page 2 is left to the inset. Any other block is still refused on page 2,
 * where a document's layout places the table's first row, too tall for it, past its
 * bottom instead.
 *
 * <p>The canvas is 400×400 with 20pt margins, 360pt of content. Page 2 has 100pt, page 3
 * 360pt, unless a test says otherwise. The box holds 350pt and has 16pt of bottom padding,
 * so 10pt of it fits page 1. The table's rows are 150pt and 60pt.</p>
 */
class CutShortInsetPageTest {

    private static final LayoutCanvas CANVAS = LayoutCanvas.from(400, 400, Margin.of(20));
    private static final double PAGE_TOP = 380;

    @Test
    void aTableRefusedOnThePageAfterTheCutMovesToTheTallerPageAfterIt() {
        LayoutGraph graph = compile(geometry(100, 360), flow -> {
            box(flow, 16);
            table(flow);
        });

        assertThat(graph.totalPages()).isEqualTo(3);
        assertPlaced(graph, "Box", 0, 0, PAGE_TOP - 360);
        assertPlaced(graph, "T", 2, 2, PAGE_TOP - 210);
        assertThat(graph.fragments()).extracting(PlacedFragment::pageIndex).doesNotContain(1);
    }

    @Test
    void soDoesATableAfterAPageBreak() {
        LayoutGraph graph = compile(geometry(100, 360), flow -> {
            box(flow, 16);
            flow.addPageBreak(pageBreak -> {
            });
            table(flow);
        });

        assertThat(graph.totalPages()).isEqualTo(3);
        assertPlaced(graph, "T", 2, 2, PAGE_TOP - 210);
        assertThat(graph.fragments()).extracting(PlacedFragment::pageIndex).doesNotContain(1);
    }

    /** Page 2 has 8pt, less than one line. */
    @Test
    void soDoesAParagraphWhoseFirstLineDoesNotFit() {
        LayoutGraph graph = compile(geometry(8, 360), flow -> {
            box(flow, 16);
            flow.addParagraph(p -> p.name("P").text("one two three"));
        });

        assertThat(graph.totalPages()).isEqualTo(3);
        assertPlaced(graph, "P", 2, 2, PAGE_TOP - 10);
    }

    /** The outer box's closing padding is cut short too, after the inner one. */
    @Test
    void theCutCanCloseNestedBoxes() {
        LayoutGraph graph = compile(geometry(100, 360), flow -> {
            flow.addSection("Outer", outer -> {
                outer.padding(new DocumentInsets(0, 0, 4, 0));
                box(outer, 16);
            });
            table(flow);
        });

        assertPlaced(graph, "Outer", 0, 0, PAGE_TOP - 360);
        assertPlaced(graph, "T", 2, 2, PAGE_TOP - 210);
    }

    @Test
    void aTableInsideTheBoxWhoseChildWasCutMovesToo() {
        LayoutGraph graph = compile(geometry(100, 360), flow -> flow.addSection("Outer", outer -> {
            box(outer, 16);
            table(outer);
        }));

        assertPlaced(graph, "T", 2, 2, PAGE_TOP - 210);
    }

    /**
     * The table moves, and the box it opens stays where it opened, on page 2: its fill
     * covers that page, which holds nothing else.
     */
    @Test
    void aBoxThatOpensWithTheTableStaysOnThePageItOpenedOn() {
        LayoutGraph graph = compile(geometry(100, 360), flow -> {
            box(flow, 16);
            flow.addSection("S", section -> {
                section.fillColor(DocumentColor.LIGHT_GRAY);
                table(section);
            });
        });

        assertPlaced(graph, "S", 1, 2, 250 - 210);
        assertPlaced(graph, "T", 2, 2, PAGE_TOP - 210);
        assertThat(graph.fragments())
                .filteredOn(fragment -> fragment.pageIndex() == 1)
                .singleElement()
                .satisfies(fill -> {
                    assertThat(fill.path()).endsWith("S[1]");
                    assertThat(fill.y()).isCloseTo(150, within(0.01));
                    assertThat(fill.height()).isCloseTo(100, within(0.01));
                });
    }

    static Stream<Named<Consumer<AbstractFlowBuilder<?, ?>>>> atomicBlocks() {
        return Stream.of(
                Named.of("directly after the box", flow -> flow
                        .addSpacer(spacer -> spacer.name("Plate").width(50).height(150))),
                Named.of("after a page break", flow -> flow
                        .addPageBreak(pageBreak -> {
                        })
                        .addSpacer(spacer -> spacer.name("Plate").width(50).height(150))));
    }

    @ParameterizedTest
    @MethodSource("atomicBlocks")
    void aBlockThatCannotSplitIsStillRefused(Consumer<AbstractFlowBuilder<?, ?>> block) {
        assertRefusedOnPageTwo("Plate", 150, geometry(100, 360), flow -> {
            box(flow, 16);
            block.accept(flow);
        });
    }

    /** The 10pt of padding fill page 1 exactly, and nothing is cut. */
    @Test
    void anInsetThatFitsItsPageLeavesTheRefusal() {
        assertRefusedOnPageTwo("T", 210, geometry(100, 360), flow -> {
            box(flow, 10);
            table(flow);
        });
    }

    static Stream<Named<PageGeometry>> pageThreeNoTaller() {
        return Stream.of(
                Named.of("page 3 as tall as page 2", geometry(100, 100)),
                Named.of("page 3 shorter than page 2", geometry(100, 60)));
    }

    @ParameterizedTest
    @MethodSource("pageThreeNoTaller")
    void aPageAfterItThatIsNoTallerLeavesTheRefusal(PageGeometry geometry) {
        assertRefusedOnPageTwo("T", 210, geometry, flow -> {
            box(flow, 16);
            table(flow);
        });
    }

    /**
     * The outer box's negative bottom margin takes back less than the 16pt inset the page
     * end cut short, and the table still moves.
     */
    @ParameterizedTest
    @ValueSource(doubles = {-2, -8})
    void aNegativeClosingInsetThatTakesBackLessThanTheCutKeepsIt(double pullUp) {
        LayoutGraph graph = compile(geometry(100, 360), flow -> {
            flow.addSection("Outer", outer -> {
                outer.margin(new DocumentInsets(0, 0, pullUp, 0));
                box(outer, 16);
            });
            table(flow);
        });

        assertPlaced(graph, "T", 2, 2, PAGE_TOP - 210);
    }

    /** The 16pt and 4pt insets add up: an 18pt pull-up after both still leaves the cut. */
    @Test
    void theInsetsClosedAfterTheCutAddUp() {
        LayoutGraph graph = compile(geometry(100, 360), flow -> {
            flow.addSection("Outermost", outermost -> {
                outermost.margin(new DocumentInsets(0, 0, -18, 0));
                outermost.addSection("Outer", outer -> {
                    outer.padding(new DocumentInsets(0, 0, 4, 0));
                    box(outer, 16);
                });
            });
            table(flow);
        });

        assertPlaced(graph, "T", 2, 2, PAGE_TOP - 210);
    }

    /**
     * The outer box's negative bottom margin takes back 30pt, more than the 16pt inset the
     * page end cut short, so the table starts page 2 by itself, not after the cut.
     */
    @Test
    void aNegativeClosingInsetThatPullsTheCursorBackUpLeavesTheRefusal() {
        assertRefusedOnPageTwo("T", 210, geometry(100, 360), flow -> {
            flow.addSection("Outer", outer -> {
                outer.margin(new DocumentInsets(0, 0, -30, 0));
                box(outer, 16);
            });
            table(flow);
        });
    }

    /** Page 1 is short and page 2 tall, and nothing was cut before page 1. */
    @Test
    void aShortFirstPageLeavesTheRefusal() {
        PageGeometry geometry = PageGeometry.of(CANVAS, List.of(
                new PageMarginOverride(0, 1, verticalMargin(100))));

        assertRefusedOn("T", 210, 0, 100, geometry, CutShortInsetPageTest::table);
    }

    /** Page 3 is short too, and page 4 is tall: page 3 does not directly follow the cut. */
    @Test
    void aPageThatDoesNotDirectlyFollowTheCutLeavesTheRefusal() {
        PageGeometry geometry = PageGeometry.of(CANVAS, List.of(
                new PageMarginOverride(1, 3, new Margin(150, 20, 150, 20))));

        assertRefusedOn("T", 210, 2, 100, geometry, flow -> {
            box(flow, 16);
            flow.addPageBreak(pageBreak -> {
            });
            flow.addPageBreak(pageBreak -> {
            });
            table(flow);
        });
    }

    /** A first row of 370pt: page 3 is taller, and still too short. The table moves and is refused there. */
    @Test
    void aBlockTooTallForTheTallerPageIsRefusedThere() {
        assertRefusedOn("T", 430, 2, 360, geometry(100, 360), flow -> {
            box(flow, 16);
            flow.addTable(table -> table.name("T")
                    .columns(DocumentTableColumn.fixed(50))
                    .rowCells(DocumentTableCell.node(spacer(362)))
                    .rowCells(DocumentTableCell.node(spacer(52))));
        });
    }

    /**
     * Per-page margins lay a document out in several passes, each deferring its refusals,
     * until the start pages settle. The table moves in every pass, and the layout settles
     * with it on page 3.
     */
    @Test
    void theLayoutResolvedInSeveralPassesSettlesWithTheTableMoved() {
        DocumentGraph document = document(flow -> {
            box(flow, 16);
            table(flow);
        });
        NodeRegistry registry = BuiltInNodeDefinitions.registerDefaults(new NodeRegistry());
        MeasurementResources measurement = mock(MeasurementResources.class);
        when(measurement.fontLibrary()).thenReturn(mock(FontLibrary.class));
        when(measurement.textMeasurementSystem()).thenReturn(new FixedWidthMeasurement(10.0));
        DocumentLayoutResolver.Context context = mock(DocumentLayoutResolver.Context.class);
        when(context.registry()).thenReturn(registry);
        when(context.compiler()).thenReturn(new LayoutCompiler(registry));
        when(context.canvas()).thenReturn(CANVAS);
        when(context.measurementResources()).thenReturn(measurement);
        when(context.documentGraph()).thenReturn(document);
        when(context.pageGeometry()).thenReturn(geometry(100, 360));
        when(context.hasPageReference()).thenReturn(false);
        when(context.sessionId()).thenReturn("cut-short-inset");

        LayoutGraph graph = new DocumentLayoutResolver(context).resolve();

        assertThat(graph.totalPages()).isEqualTo(3);
        assertPlaced(graph, "T", 2, 2, PAGE_TOP - 210);
        assertThat(graph.fragments()).extracting(PlacedFragment::pageIndex).doesNotContain(1);
    }

    private static void assertRefusedOnPageTwo(String name, double height, PageGeometry geometry,
                                               Consumer<AbstractFlowBuilder<?, ?>> flow) {
        assertRefusedOn(name, height, 1, 100, geometry, flow);
    }

    /**
     * The block is refused on {@code page}, counted from 0, whose content height is
     * {@code capacity}: the strict compile throws it. A document's layout defers the
     * refusal, so the compile goes on and shows the page it was refused on, except for the
     * table: its first row, too tall for that page, is placed there, past the page's
     * bottom, and nothing is refused.
     */
    private static void assertRefusedOn(String name, double height, int page, double capacity,
                                        PageGeometry geometry, Consumer<AbstractFlowBuilder<?, ?>> flow) {
        String refusal = name + "[";
        String message = "requires outer height " + height + " but page capacity is " + capacity;
        CapacityRefusals refusals = CapacityRefusals.deferring();

        LayoutGraph graph = compile(geometry, flow, refusals);

        assertThat(graph.nodes())
                .filteredOn(node -> name.equals(node.semanticName()))
                .singleElement()
                .satisfies(node -> assertThat(node.startPage()).as(name + " start page").isEqualTo(page));
        if ("T".equals(name)) {
            assertThatCode(refusals::throwIfRefused).doesNotThrowAnyException();
            double bottom = geometry.marginForPage(page).bottom();
            assertThat(graph.fragments())
                    .as("the table's first row, placed on page %d past its bottom", page)
                    .anySatisfy(fragment -> {
                        assertThat(fragment.payload()).isInstanceOf(TableRowFragmentPayload.class);
                        assertThat(fragment.pageIndex()).isEqualTo(page);
                        assertThat(fragment.y()).isLessThan(bottom - 1);
                    });
        } else {
            assertThatThrownBy(refusals::throwIfRefused)
                    .isInstanceOf(AtomicNodeTooLargeException.class)
                    .hasMessageContaining(refusal)
                    .hasMessageContaining(message);
        }
        assertThatThrownBy(() -> compile(geometry, flow))
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining(refusal)
                .hasMessageContaining(message);
    }

    /** Page 2 has {@code page2} of content, every later page {@code page3}. */
    private static PageGeometry geometry(double page2, double page3) {
        List<PageMarginOverride> overrides = new ArrayList<>();
        overrides.add(new PageMarginOverride(1, 2, verticalMargin(page2)));
        overrides.add(new PageMarginOverride(2, Integer.MAX_VALUE, verticalMargin(page3)));
        return PageGeometry.of(CANVAS, overrides);
    }

    private static Margin verticalMargin(double content) {
        double vertical = (400 - content) / 2;
        return new Margin(vertical, 20, vertical, 20);
    }

    private static void box(AbstractFlowBuilder<?, ?> flow, double bottomPadding) {
        flow.addSection("Box", box -> box
                .padding(new DocumentInsets(0, 0, bottomPadding, 0))
                .addSpacer(spacer -> spacer.width(5).height(350)));
    }

    /** Two rows, 150pt and 60pt: a cell's default padding adds 8pt to its spacer. */
    private static void table(AbstractFlowBuilder<?, ?> flow) {
        flow.addTable(table -> table.name("T")
                .columns(DocumentTableColumn.fixed(50))
                .rowCells(DocumentTableCell.node(spacer(142)))
                .rowCells(DocumentTableCell.node(spacer(52))));
    }

    private static DocumentNode spacer(double height) {
        return new SpacerBuilder().width(10).height(height).build();
    }

    private static LayoutGraph compile(PageGeometry geometry, Consumer<AbstractFlowBuilder<?, ?>> content) {
        return compile(geometry, content, CapacityRefusals.strict());
    }

    private static DocumentGraph document(Consumer<AbstractFlowBuilder<?, ?>> content) {
        SectionBuilder flow = new SectionBuilder().name("Flow");
        content.accept(flow);
        return new DocumentGraph(List.of(flow.build()));
    }

    private static LayoutGraph compile(PageGeometry geometry, Consumer<AbstractFlowBuilder<?, ?>> content,
                                       CapacityRefusals refusals) {
        DocumentLayoutPassContext pass = new DocumentLayoutPassContext(
                BuiltInNodeDefinitions.registerDefaults(new NodeRegistry()), CANVAS,
                mock(FontLibrary.class), new FixedWidthMeasurement(10.0), false,
                Map.of(), geometry, Map.of());
        return new LayoutCompiler(BuiltInNodeDefinitions.registerDefaults(new NodeRegistry()))
                .compile(document(content), pass, pass, refusals);
    }

    private static void assertPlaced(LayoutGraph graph, String name, int startPage, int endPage, double y) {
        assertThat(graph.nodes())
                .filteredOn(node -> name.equals(node.semanticName()))
                .singleElement()
                .satisfies(node -> {
                    assertThat(node.startPage()).as(name + " start page").isEqualTo(startPage);
                    assertThat(node.endPage()).as(name + " end page").isEqualTo(endPage);
                    assertThat(node.placementY()).as(name + " y").isCloseTo(y, within(0.01));
                });
    }
}
