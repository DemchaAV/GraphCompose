package com.demcha.compose.document.layout;

import com.demcha.compose.document.dsl.AbstractFlowBuilder;
import com.demcha.compose.document.dsl.ListBuilder;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.engine.components.style.Margin;
import com.demcha.compose.font.FontLibrary;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * A list inside a section, at any depth, splits at a page break as the same list does
 * directly in the flow: the section opens where the list's first line fits, not on the
 * next page because the list's whole first item does not fit there.
 *
 * <p>The canvas is 400×400 with 20pt margins: 360pt of content, 36 characters of 10pt
 * each per line, 10pt per line. A 320pt spacer leaves 40pt, four lines, on page 1. The
 * long item wraps to ten lines with its marker, 100pt. Depth 0 is the list directly in
 * the flow; depth 1 and 2 put it in one and two nested sections.</p>
 */
class ListInSectionSplitTest {

    private static final LayoutCanvas CANVAS = LayoutCanvas.from(400, 400, Margin.of(20));
    private static final double PAGE_BOTTOM = 20;
    private static final String LONG_ITEM = "lorem ipsum dolor ".repeat(16).trim();

    @ParameterizedTest(name = "depth {0}")
    @ValueSource(ints = {0, 1, 2})
    void aListWhoseFirstItemDoesNotFitSplitsAtEveryDepth(int depth) {
        Consumer<ListBuilder> list = l -> l.name("L").addItem(LONG_ITEM);
        LayoutGraph graph = compile(flow -> {
            spacer(flow, 320);
            nested(flow, depth, inner -> inner.addList(list));
        });

        assertListPages(graph, 0, 1);
        assertSectionsStartOn(graph, depth, 0);
        List<Piece> pieces = listFragments(graph);
        assertThat(pieces).hasSize(2);
        assertThat(pieces.get(0)).isEqualTo(new Piece(0, PAGE_BOTTOM, 40));
        assertThat(pieces.get(1).page()).isEqualTo(1);
        assertThat(pieces).isEqualTo(listFragments(compile(flow -> {
            spacer(flow, 320);
            flow.addList(list);
        })));
    }

    @ParameterizedTest(name = "depth {0}")
    @ValueSource(ints = {1, 2})
    void soDoesAHangingIndentList(int depth) {
        Consumer<ListBuilder> list = l -> l.name("L").hangingIndent(true).markerGap(6).addItem(LONG_ITEM);
        LayoutGraph graph = compile(flow -> {
            spacer(flow, 320);
            nested(flow, depth, inner -> inner.addList(list));
        });

        assertListPages(graph, 0, 1);
        assertSectionsStartOn(graph, depth, 0);
        assertThat(listFragments(graph)).isEqualTo(listFragments(compile(flow -> {
            spacer(flow, 320);
            flow.addList(list);
        })));
    }

    /** The section's top padding and the list's own count toward the first line. */
    @Test
    void theFirstLineCountsTheTopInsetsAboveIt() {
        LayoutGraph graph = compile(flow -> {
            spacer(flow, 320);
            flow.addSection("S0", section -> section
                    .padding(new DocumentInsets(10, 0, 0, 0))
                    .addList(list -> list.name("L").padding(new DocumentInsets(10, 0, 0, 0)).addItem(LONG_ITEM)));
        });

        assertListPages(graph, 0, 1);
        assertSectionsStartOn(graph, 1, 0);
        // 40pt left, 10pt of section padding: a 30pt piece holding 10pt of list padding and two lines.
        assertThat(listFragments(graph).get(0)).isEqualTo(new Piece(0, PAGE_BOTTOM, 30));
    }

    /** With 5pt left the first line does not fit: the section moves with the list. */
    @ParameterizedTest(name = "depth {0}")
    @ValueSource(ints = {1, 2})
    void aSectionWhoseListCannotStartHereStillMovesWithIt(int depth) {
        LayoutGraph graph = compile(flow -> {
            spacer(flow, 355);
            nested(flow, depth, inner -> inner.addList(list -> list.name("L").addItem(LONG_ITEM)));
        });

        assertListPages(graph, 1, 1);
        assertSectionsStartOn(graph, depth, 1);
    }

    /** So does a section whose top padding leaves less than a line of the 40pt. */
    @Test
    void aTopInsetThatLeavesNoLineMovesTheSection() {
        LayoutGraph graph = compile(flow -> {
            spacer(flow, 320);
            flow.addSection("S0", section -> section
                    .padding(new DocumentInsets(35, 0, 0, 0))
                    .addList(list -> list.name("L").addItem(LONG_ITEM)));
        });

        assertListPages(graph, 1, 1);
        assertSectionsStartOn(graph, 1, 1);
    }

    /** With exactly one line left the list starts here: the section stays and holds that line. */
    @ParameterizedTest(name = "depth {0}")
    @ValueSource(ints = {1, 2})
    void oneLineLeftIsEnoughToStartTheList(int depth) {
        LayoutGraph graph = compile(flow -> {
            spacer(flow, 350);
            nested(flow, depth, inner -> inner.addList(list -> list.name("L").addItem(LONG_ITEM)));
        });

        assertListPages(graph, 0, 1);
        assertSectionsStartOn(graph, depth, 0);
        assertThat(listFragments(graph).get(0)).isEqualTo(new Piece(0, PAGE_BOTTOM, 10));
    }

    /**
     * The split keeps room for the list's bottom margin under its first piece, so the first
     * line counts it: with 25pt left a 10pt line and a 20pt bottom margin do not fit, and the
     * section moves with the list instead of staying behind empty; a 10pt margin fits.
     */
    @Test
    void theListsBottomMarginCountsWithItsFirstLine() {
        LayoutGraph moved = compile(flow -> {
            spacer(flow, 335);
            flow.addSection("S0", section -> section.addList(list -> list.name("L")
                    .margin(new DocumentInsets(0, 0, 20, 0)).addItem(LONG_ITEM)));
        });
        assertSectionsStartOn(moved, 1, 1);
        assertListPages(moved, 1, 1);

        LayoutGraph split = compile(flow -> {
            spacer(flow, 335);
            flow.addSection("S0", section -> section.addList(list -> list.name("L")
                    .margin(new DocumentInsets(0, 0, 10, 0)).addItem(LONG_ITEM)));
        });
        assertSectionsStartOn(split, 1, 0);
        assertListPages(split, 0, 1);
    }

    /**
     * A section that opens with a keepWithNext run moves with it when the run moves: the
     * run, here a box holding the list, and the paragraph after it do not fit the 40pt left,
     * and the section is not left behind on page 1 holding nothing.
     */
    @Test
    void aSectionOpeningWithAKeepWithNextRunMovesWithTheRun() {
        LayoutGraph graph = compile(flow -> {
            spacer(flow, 320);
            flow.addSection("S0", section -> section
                    .addSection("K", run -> run.keepWithNext().addList(list -> list.name("L").addItem(LONG_ITEM)))
                    .addParagraph(p -> p.name("After").text("after")));
        });

        assertSectionsStartOn(graph, 1, 1);
        assertThat(graph.nodes()).filteredOn(node -> "K".equals(node.semanticName())).singleElement()
                .satisfies(node -> assertThat(node.startPage()).isEqualTo(1));
        assertListPages(graph, 1, 1);
    }

    /**
     * A keepWithNext run that ends its box introduces nothing and never moves by itself, so
     * the list inside it splits as it does outside one, and neither box moves.
     */
    @Test
    void aKeepWithNextRunThatEndsTheBoxSplitsItsList() {
        LayoutGraph graph = compile(flow -> {
            spacer(flow, 320);
            flow.addSection("S0", section -> section
                    .addSection("K", run -> run.keepWithNext().addList(list -> list.name("L").addItem(LONG_ITEM))));
        });

        assertSectionsStartOn(graph, 1, 0);
        assertThat(graph.nodes()).filteredOn(node -> "K".equals(node.semanticName())).singleElement()
                .satisfies(node -> assertThat(node.startPage()).isZero());
        assertListPages(graph, 0, 1);
    }

    /**
     * The unit never exceeds the whole first item it was before: a one-line first item with
     * a 20pt bottom margin reads as 10pt, as in 2.5.5, so with 25pt left the section stays
     * where it stood and the list starts on the next page. This pins the 2.5.5 layout, kept
     * on purpose so that no box that stayed before moves; it is not the intended outcome
     * (the section holds nothing on the first page).
     */
    @Test
    void aShortFirstItemReadsAsBefore() {
        LayoutGraph graph = compile(flow -> {
            spacer(flow, 335);
            flow.addSection("S0", section -> section.addList(list -> list.name("L")
                    .margin(new DocumentInsets(0, 0, 20, 0))
                    .addItem("lorem ipsum dolor")
                    .addItem(LONG_ITEM)));
        });

        assertSectionsStartOn(graph, 1, 0);
        assertListPages(graph, 1, 1);
    }

    /** The gap between lines does not count before the first line: a spaced list splits alike. */
    @ParameterizedTest(name = "depth {0}")
    @ValueSource(ints = {1, 2})
    void aListWithLineSpacingSplitsAsAtTopLevel(int depth) {
        Consumer<ListBuilder> list = l -> l.name("L").lineSpacing(4).itemSpacing(6).addItem(LONG_ITEM).addItem("lorem");
        LayoutGraph graph = compile(flow -> {
            spacer(flow, 350);
            nested(flow, depth, inner -> inner.addList(list));
        });

        assertListPages(graph, 0, 1);
        assertSectionsStartOn(graph, depth, 0);
        assertThat(listFragments(graph)).isEqualTo(listFragments(compile(flow -> {
            spacer(flow, 350);
            flow.addList(list);
        })));
    }

    @ParameterizedTest(name = "depth {0}")
    @ValueSource(ints = {0, 1, 2})
    void aListThatFitsStaysWhole(int depth) {
        LayoutGraph graph = compile(flow -> {
            spacer(flow, 200);
            nested(flow, depth, inner -> inner.addList(list -> list.name("L").addItem(LONG_ITEM)));
        });

        assertListPages(graph, 0, 0);
        assertThat(listFragments(graph)).containsExactly(new Piece(0, 380 - 200 - 100, 100));
    }

    /** A first item that fits whole still ends the page at an item boundary. */
    @ParameterizedTest(name = "depth {0}")
    @ValueSource(ints = {0, 1, 2})
    void aListWhoseFirstItemFitsSplitsBetweenItems(int depth) {
        LayoutGraph graph = compile(flow -> {
            spacer(flow, 320);
            nested(flow, depth, inner -> inner.addList(list -> list.name("L")
                    .addItem("lorem ipsum dolor")
                    .addItem(LONG_ITEM)));
        });

        assertListPages(graph, 0, 1);
        assertSectionsStartOn(graph, depth, 0);
        assertThat(listFragments(graph)).containsExactly(
                new Piece(0, 380 - 320 - 10, 10),
                new Piece(1, 380 - 100, 100));
    }

    @ParameterizedTest(name = "depth {0}")
    @ValueSource(ints = {1, 2})
    void aParagraphInASectionSplitsAsBefore(int depth) {
        LayoutGraph graph = compile(flow -> {
            spacer(flow, 320);
            nested(flow, depth, inner -> inner.addParagraph(p -> p.name("P").text(LONG_ITEM)));
        });

        assertThat(graph.nodes()).filteredOn(node -> "P".equals(node.semanticName())).singleElement()
                .satisfies(node -> {
                    assertThat(node.startPage()).isZero();
                    assertThat(node.endPage()).isEqualTo(1);
                });
        assertSectionsStartOn(graph, depth, 0);
    }

    /**
     * A keepWithNext heading still keeps the list's whole first item with it: the heading
     * and the first line fit the 40pt left, the heading and the item do not, so the
     * heading, the section and the list all start on the next page.
     */
    @Test
    void aKeepWithNextHeadingStillMovesWithTheWholeFirstItem() {
        LayoutGraph graph = compile(flow -> {
            spacer(flow, 320);
            flow.addSection("H", heading -> heading.keepWithNext().addParagraph(p -> p.text("Heading")));
            flow.addSection("S0", section -> section.addList(list -> list.name("L").addItem(LONG_ITEM)));
        });

        assertThat(graph.nodes()).filteredOn(node -> "H".equals(node.semanticName())).singleElement()
                .satisfies(node -> assertThat(node.startPage()).isEqualTo(1));
        assertSectionsStartOn(graph, 1, 1);
        assertListPages(graph, 1, 1);
    }

    private static void nested(AbstractFlowBuilder<?, ?> flow, int depth, Consumer<AbstractFlowBuilder<?, ?>> content) {
        nested(flow, 0, depth, content);
    }

    private static void nested(AbstractFlowBuilder<?, ?> flow, int level, int depth,
                               Consumer<AbstractFlowBuilder<?, ?>> content) {
        if (level == depth) {
            content.accept(flow);
            return;
        }
        flow.addSection("S" + level, section -> nested(section, level + 1, depth, content));
    }

    private static void spacer(AbstractFlowBuilder<?, ?> flow, double height) {
        flow.addSpacer(spacer -> spacer.name("Filler").width(5).height(height));
    }

    private static LayoutGraph compile(Consumer<AbstractFlowBuilder<?, ?>> content) {
        SectionBuilder flow = new SectionBuilder().name("Flow");
        content.accept(flow);
        DocumentLayoutPassContext pass = new DocumentLayoutPassContext(
                BuiltInNodeDefinitions.registerDefaults(new NodeRegistry()), CANVAS,
                mock(FontLibrary.class), new FixedWidthMeasurement(10.0), false,
                Map.of(), null, Map.of());
        return new LayoutCompiler(BuiltInNodeDefinitions.registerDefaults(new NodeRegistry()))
                .compile(new DocumentGraph(List.of(flow.build())), pass, pass, CapacityRefusals.strict());
    }

    private static void assertListPages(LayoutGraph graph, int startPage, int endPage) {
        assertThat(graph.nodes()).filteredOn(node -> "L".equals(node.semanticName())).singleElement()
                .satisfies(node -> {
                    assertThat(node.startPage()).as("list start page").isEqualTo(startPage);
                    assertThat(node.endPage()).as("list end page").isEqualTo(endPage);
                });
    }

    private static void assertSectionsStartOn(LayoutGraph graph, int depth, int page) {
        for (int level = 0; level < depth; level++) {
            String name = "S" + level;
            assertThat(graph.nodes()).filteredOn(node -> name.equals(node.semanticName())).singleElement()
                    .satisfies(node -> assertThat(node.startPage()).as(name + " start page").isEqualTo(page));
        }
    }

    /** The list's text fragments: one per item and piece, marker fragments left out. */
    private static List<Piece> listFragments(LayoutGraph graph) {
        return graph.fragments().stream()
                .filter(fragment -> fragment.path().matches(".*/L\\[\\d+]$"))
                .filter(fragment -> fragment.x() == firstX(graph))
                .map(fragment -> new Piece(fragment.pageIndex(), round(fragment.y()), round(fragment.height())))
                .toList();
    }

    private static double firstX(LayoutGraph graph) {
        return graph.fragments().stream()
                .filter(fragment -> fragment.path().matches(".*/L\\[\\d+]$"))
                .mapToDouble(PlacedFragment::x)
                .min()
                .orElse(0.0);
    }

    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private record Piece(int page, double y, double height) {
    }
}
