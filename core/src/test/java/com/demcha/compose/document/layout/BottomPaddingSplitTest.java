package com.demcha.compose.document.layout;

import com.demcha.compose.document.dsl.AbstractFlowBuilder;
import com.demcha.compose.document.dsl.ListBuilder;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.engine.components.style.Margin;
import com.demcha.compose.font.FontLibrary;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;

/**
 * A list or paragraph with bottom padding whose remaining lines or items fit an empty page
 * under its top padding but not together with its bottom padding. The piece ends earlier
 * on that page and the bottom padding goes on with the rest, instead of the page refusing
 * the piece. Where the page already holds content, the piece still moves on whole.
 *
 * <p>The canvas is 400×400 with 20pt margins, 360pt of content. Text is measured at 10pt
 * per character with 10pt lines, so a one-character item is 10pt tall.</p>
 */
class BottomPaddingSplitTest {

    private static final LayoutCanvas CANVAS = LayoutCanvas.from(400, 400, Margin.of(20));
    private static final double PAGE_TOP = 380;
    private static final double PAGE_BOTTOM = 20;

    @Test
    void aListWhoseItemsFitAnEmptyPageOnlyWithoutItsBottomPaddingEndsOneItemEarlier() {
        // 36 items fill the 360pt page; with 8pt of bottom padding they need 368.
        LayoutGraph graph = compile(flow -> list(flow, 36, new DocumentInsets(0, 0, 8, 0)));

        assertPlaced(graph, "L", 0, 1);
        assertItemsPerPage(graph, 35, 1);
        assertThat(lastFragment(graph).height()).isCloseTo(10 + 8, within(0.01));
        assertWithinMargins(graph);
    }

    @Test
    void aListWhoseRestFitsTheNextPageOnlyWithoutItsBottomPaddingEndsOneItemEarlierThere() {
        // 20pt left: the top padding and the first item. The other 36 items reach page 2.
        LayoutGraph graph = compile(flow -> {
            flow.addSpacer(spacer -> spacer.name("S").width(5).height(340));
            list(flow, 37, new DocumentInsets(8, 0, 8, 0));
        });

        assertPlaced(graph, "L", 0, 2);
        assertItemsPerPage(graph, 1, 35, 1);
        assertWithinMargins(graph);
    }

    @Test
    void aListInsideASectionEndsOneItemEarlierToo() {
        // Under the section's 10pt top padding and the spacer, 20pt is left on page 1: the
        // list's top padding and its first item. The other 36 items reach page 2.
        LayoutGraph graph = compile(flow -> flow.addSection("Box", box -> {
            box.padding(DocumentInsets.of(10));
            box.addSpacer(spacer -> spacer.name("S").width(5).height(330));
            list(box, 37, new DocumentInsets(8, 0, 8, 0));
        }));

        assertPlaced(graph, "L", 0, 2);
        assertItemsPerPage(graph, 1, 35, 1);
        assertWithinMargins(graph);
    }

    @Test
    void aBottomPaddingTallerThanAnItemStillSendsOnOnlyTheLastItem() {
        // The bottom padding goes with the tail, so the head need not leave room for it.
        LayoutGraph graph = compile(flow -> list(flow, 36, new DocumentInsets(0, 0, 12, 0)));

        assertPlaced(graph, "L", 0, 1);
        assertItemsPerPage(graph, 35, 1);
        assertThat(lastFragment(graph).height()).isCloseTo(10 + 12, within(0.01));
        assertWithinMargins(graph);
    }

    @Test
    void aParagraphWhoseLinesFitAnEmptyPageOnlyWithoutItsBottomPaddingEndsOneLineEarlier() {
        LayoutGraph graph = compile(flow -> flow.addParagraph(paragraph -> paragraph
                .name("P")
                .padding(new DocumentInsets(0, 0, 8, 0))
                .text(String.join("\n", Collections.nCopies(36, "x")))));

        assertPlaced(graph, "P", 0, 1);
        assertThat(graph.fragments())
                .extracting(PlacedFragment::pageIndex, PlacedFragment::height)
                .containsExactly(
                        tuple(0, 350.0),
                        tuple(1, 18.0));
        assertWithinMargins(graph);
    }

    @Test
    void aOneItemListWhoseLinesFitAnEmptyPageOnlyWithoutItsBottomPaddingEndsOneLineEarlier() {
        LayoutGraph graph = compile(flow -> flow.addList((ListBuilder list) -> list
                .name("L")
                .padding(new DocumentInsets(0, 0, 8, 0))
                .addItem(String.join("\n", Collections.nCopies(36, "x")))));

        assertPlaced(graph, "L", 0, 1);
        assertThat(graph.fragments())
                .extracting(PlacedFragment::pageIndex, PlacedFragment::height)
                .containsExactly(
                        tuple(0, 350.0),
                        tuple(1, 18.0));
        assertWithinMargins(graph);
    }

    @Test
    void aListWithMarginsEndsEarlierToo() {
        // The split is asked for the room inside both margins, 350pt: 35 items fill it,
        // and with 8pt of bottom padding they need 358.
        LayoutGraph graph = compile(flow -> flow.addList((ListBuilder list) -> {
            list.name("L").padding(new DocumentInsets(0, 0, 8, 0)).margin(new DocumentInsets(5, 0, 5, 0));
            for (int i = 0; i < 35; i++) {
                list.addItem("x");
            }
        }));

        assertPlaced(graph, "L", 0, 1);
        assertItemsPerPage(graph, 34, 1);
        assertWithinMargins(graph);
    }

    @Test
    void aListWhoseItemsFitTheRestOfAPageHoldingContentOnlyWithoutItsBottomPaddingStillMovesWhole() {
        // 260pt left: the 26 items fit it, with 8pt of bottom padding they do not.
        LayoutGraph graph = compile(flow -> {
            flow.addSpacer(spacer -> spacer.name("S").width(5).height(100));
            list(flow, 26, new DocumentInsets(0, 0, 8, 0));
        });

        assertPlaced(graph, "L", 1, 1);
        assertItemsPerPage(graph, 0, 26);
    }

    @Test
    void aListWhoseBottomPaddingLeavesNoRoomForAnItemIsStillRefused() {
        assertThatThrownBy(() -> compile(flow -> list(flow, 1, new DocumentInsets(0, 0, 355, 0))))
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("requires outer height 365.0 but page capacity is 360.0");
    }

    private static void list(AbstractFlowBuilder<?, ?> flow, int items, DocumentInsets padding) {
        flow.addList((ListBuilder list) -> {
            list.name("L").padding(padding);
            for (int i = 0; i < items; i++) {
                list.addItem("x");
            }
        });
    }

    private static LayoutGraph compile(Consumer<AbstractFlowBuilder<?, ?>> content) {
        SectionBuilder flow = new SectionBuilder().name("Flow");
        content.accept(flow);
        DocumentLayoutPassContext pass = new DocumentLayoutPassContext(
                BuiltInNodeDefinitions.registerDefaults(new NodeRegistry()), CANVAS,
                mock(FontLibrary.class), new FixedWidthMeasurement(10.0), false,
                Map.of(), PageGeometry.of(CANVAS, List.of()), Map.of());
        return new LayoutCompiler(BuiltInNodeDefinitions.registerDefaults(new NodeRegistry()))
                .compile(new DocumentGraph(List.of(flow.build())), pass, pass, CapacityRefusals.strict());
    }

    private static void assertPlaced(LayoutGraph graph, String name, int startPage, int endPage) {
        assertThat(graph.nodes())
                .filteredOn(node -> name.equals(node.semanticName()))
                .singleElement()
                .satisfies(node -> {
                    assertThat(node.startPage()).as(name + " start page").isEqualTo(startPage);
                    assertThat(node.endPage()).as(name + " end page").isEqualTo(endPage);
                });
    }

    /** One fragment per item: the count of the list's fragments on each page, in order. */
    private static void assertItemsPerPage(LayoutGraph graph, int... perPage) {
        int[] counted = new int[perPage.length];
        for (PlacedFragment fragment : graph.fragments()) {
            if (fragment.path().contains("/L[")) {
                counted[fragment.pageIndex()]++;
            }
        }
        assertThat(counted).as("items per page").containsExactly(perPage);
    }

    private static PlacedFragment lastFragment(LayoutGraph graph) {
        List<PlacedFragment> fragments = graph.fragments();
        return fragments.get(fragments.size() - 1);
    }

    private static void assertWithinMargins(LayoutGraph graph) {
        assertThat(graph.fragments()).allSatisfy(fragment -> {
            assertThat(fragment.y()).as(fragment.path() + " bottom").isGreaterThanOrEqualTo(PAGE_BOTTOM - 0.01);
            assertThat(fragment.y() + fragment.height()).as(fragment.path() + " top")
                    .isLessThanOrEqualTo(PAGE_TOP + 0.01);
        });
    }
}
