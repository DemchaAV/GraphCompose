package com.demcha.compose.document.regression.boxmodel;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageMarginRule;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.RowBuilder;
import com.demcha.compose.document.layout.HorizontalBandContentNode;
import com.demcha.compose.document.layout.HorizontalBandsNode;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.regression.boxmodel.BoxMovePaginationPolicyFixtures.AxisSwitching;
import com.demcha.compose.document.regression.boxmodel.BoxMovePaginationPolicyFixtures.Copied;
import com.demcha.compose.document.regression.boxmodel.BoxMovePaginationPolicyFixtures.CopiedCut;
import com.demcha.compose.document.regression.boxmodel.BoxMovePaginationPolicyFixtures.CopyingBox;
import com.demcha.compose.document.regression.boxmodel.BoxMovePaginationPolicyFixtures.Cut;
import com.demcha.compose.document.regression.boxmodel.BoxMovePaginationPolicyFixtures.FreshChildren;
import com.demcha.compose.document.regression.boxmodel.BoxMovePaginationPolicyFixtures.Solid;
import com.demcha.compose.document.regression.boxmodel.BoxMovePaginationPolicyFixtures.WidthDependent;
import com.demcha.compose.document.style.DocumentInsets;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/**
 * Whether a box moves with its first unit depends on whether that unit's leaf can split,
 * and only the leaf's definition knows: a custom splittable block is measured against the
 * page the box leaves, a custom atomic one against the next page. The box asks the
 * definition's {@code paginationPolicy} before the leaf is placed, but only
 * when the two pages give different answers: the unit does not fit the space left, the
 * page already holds something, the unit fits exactly one of the two pages, and it ends
 * in a leaf. A box whose top margin and padding alone do not fit the space left moves
 * whatever the answer. The answer is kept for the pass by node identity, and placing the
 * leaf reads it.
 *
 * <p>The box asks about the leaf it finds when it prepares its first unit at its own
 * width. Placement can then place another object, place the leaf where it is not asked
 * about, or not place it in that pass, so a pass can ask about an object it does not
 * place. Three things hold all the same: no object is asked about twice in a pass, the
 * box asks only under the conditions above, and it asks only about that leaf, never
 * about a box or a page break.</p>
 *
 * <p>These tests count the calls custom definitions receive over a whole layout, every
 * pass included. Pages are 400 x 400 with a 20pt margin, which leaves 360pt. Unless a
 * test says otherwise, page 2 alone holds 100pt, and a 300pt spacer leaves 60pt on page
 * 1. A document here with per-page margins takes two passes, unless an error stops the
 * first; the one whose block is a leaf in one column and a box in another takes three.
 * A document without per-page margins takes one.</p>
 */
class BoxMovePaginationPolicyCallsTest {

    private static final double EPS = 0.01;
    private static final List<PageMarginRule> SHORT_PAGE_TWO =
            List.of(PageMarginRule.page(2, topAndBottom(150)));

    private final List<String> calls = new ArrayList<>();
    private final BoxMovePaginationPolicyFixtures fixtures = new BoxMovePaginationPolicyFixtures(calls);

    @Test
    void aBoxOpeningWithACustomSplittableBlockIsMeasuredAgainstThePageItLeaves() {
        LayoutGraph graph = layout(SHORT_PAGE_TWO, flow -> section(flow, new Cut("X", 1, 95)));

        assertThat(graph.totalPages()).isEqualTo(3);
        assertPlaced(graph, "Sec", 1, 2, 135);
        assertPlaced(graph, "X", 2, 2, 285);
        assertThat(policyCalls()).containsExactly("X", "X");
    }

    @Test
    void aBoxOpeningWithACustomAtomicBlockMovesOnlyWhereTheBlockLands() {
        LayoutGraph graph = layout(SHORT_PAGE_TWO, flow -> section(flow, new Solid("X", 95)));

        assertThat(graph.totalPages()).isEqualTo(2);
        assertPlaced(graph, "Sec", 0, 1, -35);
        assertPlaced(graph, "X", 1, 1, 155);
        assertThat(policyCalls()).containsExactly("X", "X");
    }

    @Test
    void ordinaryDocumentsAskOncePerLeafAndPass() {
        for (boolean splittable : new boolean[]{true, false}) {
            layout(List.of(), flow -> section(flow, leaf(splittable, 95)));
            assertThat(takePolicyCalls()).as("no page rules, one pass").containsExactly("X");

            layout(SHORT_PAGE_TWO, flow -> flow.addSection("A", a -> a.padding(DocumentInsets.of(5))
                    .addSection("B", b -> b.padding(DocumentInsets.of(5))
                            .addSection("C", c -> c.padding(DocumentInsets.of(5)).add(leaf(splittable, 95))))));
            assertThat(takePolicyCalls()).as("three boxes deep").containsExactly("X", "X");

            layout(SHORT_PAGE_TWO, flow -> flow.add(leaf(splittable, 95)));
            assertThat(takePolicyCalls()).as("not opening a box").containsExactly("X", "X");

            assertThatThrownBy(() -> layout(List.of(PageMarginRule.from(2, topAndBottom(150))),
                    flow -> section(flow, leaf(splittable, 228))))
                    .hasMessageContaining("requires outer height 228.0 but page capacity is 100.0");
            assertThat(takePolicyCalls()).as("refused in the last pass").containsExactly("X", "X");
        }
    }

    @Test
    void theBoxAsksBeforeTheBlockIsPlacedWhenOnlyThePageItLeavesHoldsTheUnit() {
        // Outer's unit is 105pt: 60pt are left, page 1 holds it and page 2 does not.
        layout(SHORT_PAGE_TWO, flow -> nested(flow, new Cut("X", 1, 95)));

        assertThat(sliceAndPolicyCalls()).as("Outer asks; on page 2, Inner's unit fits both pages")
                .containsExactly("slice", "policy", "slice", "slice", "policy", "slice");
    }

    @Test
    void theBoxDoesNotAskWhileTheUnitFitsTheSpaceLeft() {
        layout(SHORT_PAGE_TWO, 100, flow -> nested(flow, new Cut("X", 1, 95)));

        assertThat(sliceAndPolicyCalls()).containsExactly("slice", "slice", "policy", "slice", "slice", "policy");
    }

    @Test
    void theBoxDoesNotAskWhenItOpensItsPage() {
        // After the break Outer opens page 2, which holds 100pt, and page 3 holds its 105pt unit.
        layout(SHORT_PAGE_TWO, flow -> {
            flow.addPageBreak(pageBreak -> {
            });
            nested(flow, new Cut("X", 1, 95));
        });

        assertThat(sliceAndPolicyCalls()).containsExactly("slice", "slice", "policy", "slice", "slice", "policy");
    }

    @Test
    void theBoxDoesNotAskWhenBothPagesHoldTheSameHeight() {
        layout(List.of(PageMarginRule.page(2, new DocumentInsets(20, 60, 20, 60))), flow -> nested(flow, new Cut("X", 1, 95)));

        assertThat(sliceAndPolicyCalls()).containsExactly("slice", "slice", "policy", "slice", "slice", "policy");
    }

    @Test
    void theBoxDoesNotAskWhenTheUnitFitsBothPages() {
        // Outer's unit is 90pt: 60pt are left, and both page 1 and page 2 hold it.
        layout(SHORT_PAGE_TWO, flow -> nested(flow, new Cut("X", 1, 80)));

        assertThat(sliceAndPolicyCalls()).containsExactly("slice", "slice", "policy", "slice", "slice", "policy");
    }

    @Test
    void theBoxDoesNotAskWhenTheUnitFitsNeitherPage() {
        // Outer's unit is 410pt, taller than page 1's 360pt and page 2's 100pt.
        assertThatThrownBy(() -> layout(SHORT_PAGE_TWO, flow -> nested(flow, new Cut("X", 1, 400))))
                .hasMessageContaining("requires outer height 400.0");

        assertThat(sliceAndPolicyCalls()).containsExactly("slice", "slice", "policy", "slice", "slice", "policy");
    }

    @Test
    void theNextPageKeepsItsToleranceBothForTheMoveAndForAsking() {
        // A 100.3pt unit fits page 2's 100pt within the tolerance, so it fits both pages.
        LayoutGraph graph = layout(SHORT_PAGE_TWO, flow -> flow.addSection("Sec", section -> section
                .padding(DocumentInsets.of(5)).add(new Solid("X", 95.3))));
        assertThat(graph.totalPages()).isEqualTo(3);
        assertThat(node(graph, "Sec").startPage()).as("the atomic unit moves the box").isEqualTo(1);
        assertThat(takePolicyCalls()).containsExactly("X", "X");

        layout(SHORT_PAGE_TWO, flow -> nested(flow, new Cut("X", 1, 90.3)));
        assertThat(sliceAndPolicyCalls()).containsExactly("slice", "slice", "policy", "slice", "slice", "policy");
    }

    @Test
    void theBoxDoesNotAskWhenItsFirstUnitIsNotALeaf() {
        // The stack's 105pt unit fits page 1 and not page 2; a stack never splits.
        LayoutGraph graph = layout(SHORT_PAGE_TWO, flow -> flow.addSection("Sec", section -> section
                .padding(DocumentInsets.of(5))
                .addLayerStack(stack -> stack.name("Stack").layer(new Cut("X", 1, 100)))));

        assertPlaced(graph, "Sec", 0, 1, -30);
        assertThat(sliceAndPolicyCalls()).isEmpty();
    }

    @Test
    void theBoxNeverAsksAboutAPageBreak() {
        // The 120pt top padding is the unit: it fits page 1 and not page 2.
        layout(SHORT_PAGE_TWO, 300, flow -> flow.addSection("Sec", section -> section
                .padding(new DocumentInsets(120, 0, 0, 0))
                .addPageBreak(pageBreak -> {
                })
                .add(new Cut("X", 1, 50))), session -> session.registerNodeDefinition(fixtures.countingPageBreak()));

        assertThat(policyCalls()).containsExactly("X", "X");
    }

    @Test
    void aLeafPlacedTwiceIsAskedOncePerPass() {
        for (boolean splittable : new boolean[]{true, false}) {
            DocumentNode shared = leaf(splittable, 95);
            layout(SHORT_PAGE_TWO, flow -> {
                section(flow, shared);
                flow.add(shared);
            });
            assertThat(takePolicyCalls()).containsExactly("X", "X");
        }
    }

    @Test
    void equalButSeparateLeavesAreAskedEachTime() {
        for (boolean splittable : new boolean[]{true, false}) {
            layout(SHORT_PAGE_TWO, flow -> {
                section(flow, leaf(splittable, 95));
                flow.add(leaf(splittable, 95));
            });
            assertThat(takePolicyCalls()).containsExactly("X", "X", "X", "X");
        }
    }

    @Test
    void theBoxAsksAboutTheNodeThatPrepareReturns() {
        LayoutGraph graph = layout(SHORT_PAGE_TWO, flow -> section(flow, new Copied("X", 95)));

        assertPlaced(graph, "Sec", 0, 1, -35);
        assertThat(policyCalls()).containsExactly("X'", "X'");
    }

    @Test
    void aBoxWhoseDefinitionMakesNewChildrenAtEveryCallIsAskedOnceMorePerPass() {
        LayoutGraph graph = layout(SHORT_PAGE_TWO, flow -> flow.add(new FreshChildren("F", 95)));

        assertPlaced(graph, "F", 1, 2, 135);
        assertThat(policyCalls()).containsExactly("F.child", "F.child", "F.child", "F.child");
    }

    @Test
    void aBoxWhosePrepareReturnsACopyWithNewChildrenIsAskedOnceMorePerPass() {
        // Sec holds B, a box whose prepare returns a copy, B', holding new child objects
        // equal to B's. Sec's bound reads the block B holds; placement places a block that
        // a copy holds. The 95pt block fits page 1 and not page 2, so the bound asks, and
        // each pass asks about both objects. Sec moves to page 2 and holds only its padding
        // there; B' and its block go on to page 3.
        Cut block = new Cut("K", 1, 95);
        LayoutGraph graph = layout(SHORT_PAGE_TWO, flow -> section(flow, new CopyingBox("B", List.of(block))));

        assertThat(graph.totalPages()).isEqualTo(3);
        assertPlaced(graph, "Sec", 1, 2, 135);
        assertPlaced(graph, "B'", 2, 2, 285);
        assertPlaced(graph, "K", 2, 2, 285);
        assertThat(prepareAndPolicyCalls()).containsExactly(
                "prepare B 340", "policy K", "prepare B' 340", "policy K",
                "prepare B 340", "policy K", "prepare B' 340", "policy K");
        assertAskedAboutTheBlockAndThenACopyInEachPass(block);

        fixtures.clear();
        layout(SHORT_PAGE_TWO, flow -> section(flow, new CopyingBox("B", List.of(new Cut("K", 1, 50)))));
        assertThat(policyCalls()).as("a block that fits the space left, once per pass").containsExactly("K", "K");
    }

    @Test
    void aBoxWhosePrepareReturnsACopyWithNewChildrenLaysOutABlockTallerThanTheShortPage() {
        // The same box with a 101pt block: Sec's 111pt unit fits page 1 and not page 2, so
        // Sec moves to page 2 with B', and the block, too tall for what is left there, goes
        // on to page 3. Each pass asks about the block B holds and about a copy's.
        Cut block = new Cut("K", 1, 101);
        LayoutGraph graph = layout(SHORT_PAGE_TWO, flow -> section(flow, new CopyingBox("B", List.of(block))));

        assertThat(graph.totalPages()).isEqualTo(3);
        assertPlaced(graph, "Sec", 1, 2, 129);
        assertPlaced(graph, "B'", 1, 2, 139);
        assertPlaced(graph, "K", 2, 2, 279);
        assertThat(policyCalls()).containsExactly("K", "K", "K", "K");
        assertAskedAboutTheBlockAndThenACopyInEachPass(block);
    }

    @Test
    void aBlockThatIsALeafInOneColumnAndABoxInAnotherCanBeAskedOnceMorePerPass() {
        // A second root: the root box sees X as a leaf in page 1's 350pt column, but page 2's
        // column is 170pt, where X is a box. Page 1 holds X's 125pt unit and page 2 does not.
        List<PageMarginRule> narrowPageTwo = List.of(PageMarginRule.page(2, new DocumentInsets(150, 110, 150, 110)));
        LayoutGraph graph = layout(narrowPageTwo, 330, flow -> {
        }, session -> session.pageFlow(flow -> flow.spacing(0).padding(DocumentInsets.of(5))
                .add(new WidthDependent("X", 120, List.of(new Cut("X.child", 3, 40, 60))))));

        assertPlaced(graph, "X", 1, 2, 130);
        assertThat(policyCalls()).containsExactly("X", "X", "X.child", "X", "X.child");
    }

    @Test
    void aSplittableBlockThatPrepareCopiesIsAskedOnceMoreInTheFirstPassWhenItsBoxMovesToAnotherColumn() {
        // A second root: page 1's column is 350pt, page 2's is 170pt and 100pt tall. The root
        // box's unit is its 5pt padding and X's 101pt row: page 1 holds it and page 2 does not.
        // In the first pass the box asks about the copy prepared in page 1's column, moves to
        // page 2, and there the copy prepared in page 2's column is placed and asked about.
        // The next pass prepares X in page 2's column only, and asks once. A root box with a
        // fixed 250pt width measures X at 240pt on page 1 and is held to page 2's column there.
        List<PageMarginRule> narrowPageTwo = List.of(PageMarginRule.page(2, new DocumentInsets(150, 110, 150, 110)));
        for (double fixedWidth : new double[]{0, 250}) {
            LayoutGraph graph = layout(narrowPageTwo, 330, flow -> {
            }, session -> session.pageFlow(flow -> {
                flow.spacing(0).padding(DocumentInsets.of(5));
                if (fixedWidth > 0) {
                    flow.fixedWidth(fixedWidth);
                }
                flow.add(new CopiedCut("X", 1, 101));
            }));

            String pageOneWidth = fixedWidth > 0 ? "240" : "350";
            assertThat(graph.totalPages()).isEqualTo(3);
            assertThat(prepareAndPolicyCalls()).as("fixed width " + fixedWidth).containsExactly(
                    "prepare X " + pageOneWidth, "policy X'", "prepare X 170", "policy X'",
                    "prepare X 170", "policy X'");
            calls.clear();
        }
    }

    @Test
    void aSplittableBlockThatPrepareCopiesInABandColumnCanBeAskedOnceMoreInEveryPass() {
        // Page 1 is 180pt wide and holds 100pt; page 2 holds 360pt. A band row of a 60pt and a
        // 120pt column sits on page 1, and Sec's unit is its 5pt padding and X's 101pt row:
        // page 2 holds it and page 1 does not, so Sec stays. The box measures X in its own
        // 170pt column, the band places it at 120pt, and prepare returns a new copy at each
        // width, so both copies are asked about, in every pass.
        Object band = new Object();
        LayoutGraph graph = layout(List.of(PageMarginRule.page(1, new DocumentInsets(150, 110, 150, 110))), 20,
                flow -> flow
                        .add(new HorizontalBandsNode("", band, new RowBuilder().weights(1, 2).gap(0)
                                .addSection(column -> column.addSpacer(spacer -> spacer.width(5).height(10)))
                                .addSection(column -> column.addSpacer(spacer -> spacer.width(5).height(10)))
                                .build()))
                        .addSection("Sec", section -> section.padding(DocumentInsets.of(5))
                                .add(new HorizontalBandContentNode("", band, 1, new CopiedCut("X", 1, 101)))));

        assertPlaced(graph, "Sec", 0, 1, 109);
        assertThat(prepareAndPolicyCalls()).containsExactly(
                "prepare X 170", "policy X'", "prepare X 120", "policy X'",
                "prepare X 170", "policy X'", "prepare X 120", "policy X'");
    }

    @Test
    void aBlockInABoxThatIsAColumnWhereTheBoundMeasuresItAndARowWhereItIsPlacedIsAskedInTheFirstPassOnly() {
        // A second root: page 1 is 360pt wide and holds 100pt, page 2 is 180pt wide and holds
        // 360pt. R is a column in page 1's 350pt column and a row in page 2's 170pt one. The
        // root box's unit is its 5pt padding and L's 120pt: page 2 holds it and page 1 does
        // not, so the box asks about L and moves. On page 2, R is a row, and a row places L
        // without asking. The next pass prepares R in page 2's column only and asks nothing.
        List<PageMarginRule> wideThenNarrow = List.of(PageMarginRule.page(1, new DocumentInsets(150, 20, 150, 20)),
                PageMarginRule.page(2, new DocumentInsets(20, 110, 20, 110)));
        LayoutGraph graph = layout(wideThenNarrow, 20, flow -> {
        }, session -> session.pageFlow(flow -> flow.spacing(0).padding(DocumentInsets.of(5))
                .add(new AxisSwitching("R", List.of(new Solid("L", 120, 60))))));

        assertThat(graph.totalPages()).isEqualTo(2);
        assertPlaced(graph, "R", 1, 1, 255);
        assertPlaced(graph, "L", 1, 1, 255);
        assertThat(prepareAndPolicyCalls()).containsExactly("prepare R 350", "policy L", "prepare R 170", "prepare R 170");
    }

    @Test
    void theBoxNeverAsksAboutABoxItsUnitEndsIn() {
        // The same box with the pages' widths swapped: R is a row in page 1's 170pt column,
        // so the unit is the whole row, 125pt with the padding, and holds no leaf. Page 2
        // holds it and page 1 does not; the box moves without asking about R. L is asked
        // about where page 2's column places it, once in each pass.
        List<PageMarginRule> narrowThenWide = List.of(PageMarginRule.page(1, new DocumentInsets(150, 110, 150, 110)),
                PageMarginRule.page(2, DocumentInsets.of(20)));
        LayoutGraph graph = layout(narrowThenWide, 20, flow -> {
        }, session -> session.pageFlow(flow -> flow.spacing(0).padding(DocumentInsets.of(5))
                .add(new AxisSwitching("R", List.of(new Solid("L", 120, 60))))));

        assertThat(graph.totalPages()).isEqualTo(2);
        assertPlaced(graph, "R", 1, 1, 255);
        assertThat(prepareAndPolicyCalls())
                .containsExactly("prepare R 170", "prepare R 350", "policy L", "prepare R 350", "policy L");
    }

    @Test
    void theBoxNeverAsksAboutAColumnThatOpensWithARow() {
        // X is a column in Sec's 180pt column, and it opens with a row: the unit is Sec's
        // 10pt padding and the 95pt row, which page 1 holds and page 2 does not.
        LayoutGraph graph = layout(SHORT_PAGE_TWO, flow -> flow.addSection("Sec", section -> section
                .padding(new DocumentInsets(10, 90, 10, 90))
                .add(new WidthDependent("X", 95, List.of(new RowBuilder().name("Row")
                        .addSpacer(spacer -> spacer.width(10).height(95)).build())))));

        assertThat(graph.totalPages()).isEqualTo(2);
        assertThat(policyCalls()).isEmpty();
    }

    @Test
    void aPassThatAnotherErrorStopsCanAskBeforeTheBlockIsPlaced() {
        for (boolean splittable : new boolean[]{true, false}) {
            DocumentNode tooWide = splittable ? new Cut("X", 1, 95, 500) : new Solid("X", 95, 500);
            assertThatThrownBy(() -> layout(SHORT_PAGE_TWO, flow -> section(flow, tooWide)))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("measured width 500.0 exceeds available width 340.0");
            assertThat(takePolicyCalls()).containsExactly("X");
        }
    }

    private LayoutGraph layout(List<PageMarginRule> rules, Consumer<PageFlowBuilder> body) {
        return layout(rules, 300, body);
    }

    private LayoutGraph layout(List<PageMarginRule> rules, double used, Consumer<PageFlowBuilder> body) {
        return layout(rules, used, body, session -> {
        });
    }

    private LayoutGraph layout(List<PageMarginRule> rules, double used, Consumer<PageFlowBuilder> body,
                               Consumer<DocumentSession> more) {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(400, 400)
                .margin(DocumentInsets.of(20))
                .create()) {
            fixtures.register(session);
            if (!rules.isEmpty()) {
                session.pageMargins(rules);
            }
            session.pageFlow(flow -> {
                flow.spacing(0).addSpacer(spacer -> spacer.name("Fill").width(5).height(used));
                body.accept(flow);
            });
            more.accept(session);
            return session.layoutGraph();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void section(PageFlowBuilder flow, DocumentNode first) {
        flow.addSection("Sec", section -> section.padding(DocumentInsets.of(10)).add(first));
    }

    private static void nested(PageFlowBuilder flow, DocumentNode leaf) {
        flow.addSection("Outer", outer -> outer.padding(DocumentInsets.of(5))
                .addSection("Inner", inner -> inner.padding(DocumentInsets.of(5)).add(leaf)));
    }

    private static DocumentNode leaf(boolean splittable, double height) {
        return splittable ? new Cut("X", 1, height) : new Solid("X", height);
    }

    private List<String> policyCalls() {
        return calls.stream()
                .filter(call -> call.startsWith("policy "))
                .map(call -> call.substring("policy ".length()))
                .toList();
    }

    private List<String> takePolicyCalls() {
        List<String> taken = policyCalls();
        calls.clear();
        return taken;
    }

    private List<String> sliceAndPolicyCalls() {
        return calls.stream()
                .map(call -> call.substring(0, call.indexOf(' ')))
                .filter(kind -> kind.equals("slice") || kind.equals("policy"))
                .toList();
    }

    private List<String> prepareAndPolicyCalls() {
        return calls.stream()
                .filter(call -> call.startsWith("prepare ") || call.startsWith("policy "))
                .toList();
    }

    /** Two passes: each asks first about the block itself, then about a new copy of it. */
    private void assertAskedAboutTheBlockAndThenACopyInEachPass(Cut block) {
        List<DocumentNode> asked = fixtures.askedNodes();
        assertThat(asked).hasSize(4);
        assertThat(asked.get(0)).isSameAs(block);
        assertThat(asked.get(2)).isSameAs(block);
        assertThat(asked.get(1)).isEqualTo(block).isNotSameAs(block);
        assertThat(asked.get(3)).isEqualTo(block).isNotSameAs(block).isNotSameAs(asked.get(1));
    }

    private static DocumentInsets topAndBottom(double value) {
        return new DocumentInsets(value, 20, value, 20);
    }

    private static PlacedNode node(LayoutGraph graph, String name) {
        return graph.nodes().stream()
                .filter(node -> name.equals(node.semanticName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no node named " + name));
    }

    private static void assertPlaced(LayoutGraph graph, String name, int startPage, int endPage, double y) {
        PlacedNode placed = node(graph, name);
        assertThat(placed.startPage()).as(name + " start page").isEqualTo(startPage);
        assertThat(placed.endPage()).as(name + " end page").isEqualTo(endPage);
        assertThat(placed.placementY()).as(name + " y").isCloseTo(y, within(EPS));
    }
}
