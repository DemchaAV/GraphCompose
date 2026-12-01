package com.demcha.compose.document.regression.boxmodel;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageMarginRule;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.RowBuilder;
import com.demcha.compose.document.layout.BoxConstraints;
import com.demcha.compose.document.layout.CompositeLayoutSpec;
import com.demcha.compose.document.layout.FragmentContext;
import com.demcha.compose.document.layout.FragmentPlacement;
import com.demcha.compose.document.layout.HorizontalBandContentNode;
import com.demcha.compose.document.layout.HorizontalBandsNode;
import com.demcha.compose.document.layout.LayoutFragment;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.MeasureResult;
import com.demcha.compose.document.layout.NodeDefinition;
import com.demcha.compose.document.layout.PaginationPolicy;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.layout.PrepareContext;
import com.demcha.compose.document.layout.PreparedNode;
import com.demcha.compose.document.layout.PreparedSplitResult;
import com.demcha.compose.document.layout.SplitRequest;
import com.demcha.compose.document.layout.definitions.PageBreakDefinition;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.PageBreakNode;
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
 * when the answer can change the move: the unit does not fit the space left, the page
 * already holds something, the unit fits exactly one of the two pages, and it ends in a
 * leaf. The answer is kept for the pass by node identity, and placing the leaf reads it.
 *
 * <p>These tests count the calls custom definitions receive over a whole layout, every
 * pass included. Pages are 400 x 400 with a 20pt margin, which leaves 360pt. Unless a
 * test says otherwise, page 2 alone holds 100pt, and a 300pt spacer leaves 60pt on page
 * 1. The documents here with per-page margins take two passes, except the one whose block
 * is a leaf in one column and a box in another, which takes three; one without per-page
 * margins takes one.</p>
 */
class BoxMovePaginationPolicyCallsTest {

    private static final double EPS = 0.01;
    private static final List<PageMarginRule> SHORT_PAGE_TWO =
            List.of(PageMarginRule.page(2, topAndBottom(150)));

    private final List<String> calls = new ArrayList<>();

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
            assertThat(takePolicyCalls()).as("not in a box").containsExactly("X", "X");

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
        layout(SHORT_PAGE_TWO, flow -> flow.addSection("Sec", section -> section
                .padding(new DocumentInsets(120, 0, 0, 0))
                .addPageBreak(pageBreak -> {
                })
                .add(new Cut("X", 1, 50))), new CountingPageBreakDefinition());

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

    private LayoutGraph layout(List<PageMarginRule> rules, Consumer<PageFlowBuilder> body, NodeDefinition<?> extra) {
        return layout(rules, 300, body, session -> session.registerNodeDefinition(extra));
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
            session.registerNodeDefinition(new CutDefinition())
                    .registerNodeDefinition(new SolidDefinition())
                    .registerNodeDefinition(new CopiedDefinition())
                    .registerNodeDefinition(new CopiedCutDefinition())
                    .registerNodeDefinition(new FreshChildrenDefinition())
                    .registerNodeDefinition(new WidthDependentDefinition());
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

    private static DocumentInsets topAndBottom(double value) {
        return new DocumentInsets(value, 20, value, 20);
    }

    private static void assertPlaced(LayoutGraph graph, String name, int startPage, int endPage, double y) {
        PlacedNode placed = graph.nodes().stream()
                .filter(node -> name.equals(node.semanticName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no node named " + name));
        assertThat(placed.startPage()).as(name + " start page").isEqualTo(startPage);
        assertThat(placed.endPage()).as(name + " end page").isEqualTo(endPage);
        assertThat(placed.placementY()).as(name + " y").isCloseTo(y, within(EPS));
    }

    /** A block of equal rows that splits between them. */
    record Cut(String name, int rows, double rowHeight, double width) implements DocumentNode {
        Cut(String name, int rows, double rowHeight) {
            this(name, rows, rowHeight, 100);
        }
    }

    /** A block that never splits. */
    record Solid(String name, double height, double width) implements DocumentNode {
        Solid(String name, double height) {
            this(name, height, 100);
        }
    }

    /** An atomic block whose prepare returns a copy of the node. */
    record Copied(String name, double height) implements DocumentNode {
    }

    /** A block of equal rows whose prepare returns a copy of the node. */
    record CopiedCut(String name, int rows, double rowHeight) implements DocumentNode {
    }

    /** A box whose children are new objects every time they are asked for. */
    record FreshChildren(String name, double height) implements DocumentNode {
        @Override
        public DocumentInsets padding() {
            return DocumentInsets.of(10);
        }

        @Override
        public List<DocumentNode> children() {
            return List.of(new Cut(name + ".child", 1, height));
        }
    }

    /** A leaf in a column wider than 200pt, a box in a narrower one. */
    record WidthDependent(String name, double height, List<DocumentNode> children) implements DocumentNode {
    }

    private final class CutDefinition implements NodeDefinition<Cut> {
        @Override
        public Class<Cut> nodeType() {
            return Cut.class;
        }

        @Override
        public PreparedNode<Cut> prepare(Cut node, PrepareContext ctx, BoxConstraints constraints) {
            return PreparedNode.leaf(node, new MeasureResult(node.width(), node.rows() * node.rowHeight()));
        }

        @Override
        public PaginationPolicy paginationPolicy(Cut node) {
            calls.add("policy " + node.name());
            return PaginationPolicy.SPLITTABLE;
        }

        @Override
        public double firstSliceHeight(PreparedNode<Cut> prepared) {
            calls.add("slice " + prepared.node().name());
            return prepared.node().rowHeight();
        }

        @Override
        public PreparedSplitResult<Cut> split(PreparedNode<Cut> prepared, SplitRequest request) {
            Cut node = prepared.node();
            int fit = (int) Math.floor((request.remainingHeight() + 1e-6) / node.rowHeight());
            if (fit <= 0) {
                return new PreparedSplitResult<>(null, prepared);
            }
            if (fit >= node.rows()) {
                return PreparedSplitResult.whole(prepared);
            }
            return new PreparedSplitResult<>(rows(node, fit), rows(node, node.rows() - fit));
        }

        private PreparedNode<Cut> rows(Cut node, int count) {
            Cut part = new Cut(node.name(), count, node.rowHeight(), node.width());
            return PreparedNode.leaf(part, new MeasureResult(node.width(), count * node.rowHeight()));
        }

        @Override
        public List<LayoutFragment> emitFragments(PreparedNode<Cut> prepared, FragmentContext ctx,
                                                  FragmentPlacement placement) {
            return List.of();
        }
    }

    private final class SolidDefinition implements NodeDefinition<Solid> {
        @Override
        public Class<Solid> nodeType() {
            return Solid.class;
        }

        @Override
        public PreparedNode<Solid> prepare(Solid node, PrepareContext ctx, BoxConstraints constraints) {
            return PreparedNode.leaf(node, new MeasureResult(node.width(), node.height()));
        }

        @Override
        public PaginationPolicy paginationPolicy(Solid node) {
            calls.add("policy " + node.name());
            return PaginationPolicy.ATOMIC;
        }

        @Override
        public double firstSliceHeight(PreparedNode<Solid> prepared) {
            calls.add("slice " + prepared.node().name());
            return prepared.measureResult().height();
        }

        @Override
        public List<LayoutFragment> emitFragments(PreparedNode<Solid> prepared, FragmentContext ctx,
                                                  FragmentPlacement placement) {
            return List.of();
        }
    }

    private final class CopiedDefinition implements NodeDefinition<Copied> {
        @Override
        public Class<Copied> nodeType() {
            return Copied.class;
        }

        @Override
        public PreparedNode<Copied> prepare(Copied node, PrepareContext ctx, BoxConstraints constraints) {
            return PreparedNode.leaf(new Copied(node.name() + "'", node.height()), new MeasureResult(60, node.height()));
        }

        @Override
        public PaginationPolicy paginationPolicy(Copied node) {
            calls.add("policy " + node.name());
            return PaginationPolicy.ATOMIC;
        }

        @Override
        public List<LayoutFragment> emitFragments(PreparedNode<Copied> prepared, FragmentContext ctx,
                                                  FragmentPlacement placement) {
            return List.of();
        }
    }

    private final class CopiedCutDefinition implements NodeDefinition<CopiedCut> {
        @Override
        public Class<CopiedCut> nodeType() {
            return CopiedCut.class;
        }

        @Override
        public PreparedNode<CopiedCut> prepare(CopiedCut node, PrepareContext ctx, BoxConstraints constraints) {
            calls.add("prepare " + node.name() + " " + Math.round(constraints.availableWidth()));
            return rows(new CopiedCut(node.name() + "'", node.rows(), node.rowHeight()), node.rows());
        }

        @Override
        public PaginationPolicy paginationPolicy(CopiedCut node) {
            calls.add("policy " + node.name());
            return PaginationPolicy.SPLITTABLE;
        }

        @Override
        public double firstSliceHeight(PreparedNode<CopiedCut> prepared) {
            return prepared.node().rowHeight();
        }

        @Override
        public PreparedSplitResult<CopiedCut> split(PreparedNode<CopiedCut> prepared, SplitRequest request) {
            CopiedCut node = prepared.node();
            int fit = (int) Math.floor((request.remainingHeight() + 1e-6) / node.rowHeight());
            if (fit <= 0) {
                return new PreparedSplitResult<>(null, prepared);
            }
            if (fit >= node.rows()) {
                return PreparedSplitResult.whole(prepared);
            }
            return new PreparedSplitResult<>(rows(node, fit), rows(node, node.rows() - fit));
        }

        private PreparedNode<CopiedCut> rows(CopiedCut node, int count) {
            CopiedCut part = new CopiedCut(node.name(), count, node.rowHeight());
            return PreparedNode.leaf(part, new MeasureResult(60, count * node.rowHeight()));
        }

        @Override
        public List<LayoutFragment> emitFragments(PreparedNode<CopiedCut> prepared, FragmentContext ctx,
                                                  FragmentPlacement placement) {
            return List.of();
        }
    }

    private final class FreshChildrenDefinition implements NodeDefinition<FreshChildren> {
        @Override
        public Class<FreshChildren> nodeType() {
            return FreshChildren.class;
        }

        @Override
        public PreparedNode<FreshChildren> prepare(FreshChildren node, PrepareContext ctx, BoxConstraints constraints) {
            return PreparedNode.composite(node, new MeasureResult(120, node.height() + 20),
                    new CompositeLayoutSpec(0, CompositeLayoutSpec.Axis.VERTICAL));
        }

        @Override
        public PaginationPolicy paginationPolicy(FreshChildren node) {
            calls.add("policy " + node.name());
            return PaginationPolicy.SPLITTABLE;
        }

        @Override
        public List<LayoutFragment> emitFragments(PreparedNode<FreshChildren> prepared, FragmentContext ctx,
                                                  FragmentPlacement placement) {
            return List.of();
        }
    }

    private final class WidthDependentDefinition implements NodeDefinition<WidthDependent> {
        @Override
        public Class<WidthDependent> nodeType() {
            return WidthDependent.class;
        }

        @Override
        public PreparedNode<WidthDependent> prepare(WidthDependent node, PrepareContext ctx,
                                                    BoxConstraints constraints) {
            MeasureResult measure = new MeasureResult(60, node.height());
            return constraints.availableWidth() > 200
                    ? PreparedNode.leaf(node, measure)
                    : PreparedNode.composite(node, measure, new CompositeLayoutSpec(0, CompositeLayoutSpec.Axis.VERTICAL));
        }

        @Override
        public PaginationPolicy paginationPolicy(WidthDependent node) {
            calls.add("policy " + node.name());
            return PaginationPolicy.ATOMIC;
        }

        @Override
        public List<LayoutFragment> emitFragments(PreparedNode<WidthDependent> prepared, FragmentContext ctx,
                                                  FragmentPlacement placement) {
            return List.of();
        }
    }

    /** The built-in page break, with its pagination policy counted. */
    private final class CountingPageBreakDefinition implements NodeDefinition<PageBreakNode> {
        private final PageBreakDefinition delegate = new PageBreakDefinition();

        @Override
        public Class<PageBreakNode> nodeType() {
            return PageBreakNode.class;
        }

        @Override
        public PreparedNode<PageBreakNode> prepare(PageBreakNode node, PrepareContext ctx, BoxConstraints constraints) {
            return delegate.prepare(node, ctx, constraints);
        }

        @Override
        public PaginationPolicy paginationPolicy(PageBreakNode node) {
            calls.add("policy page-break");
            return delegate.paginationPolicy(node);
        }

        @Override
        public List<LayoutFragment> emitFragments(PreparedNode<PageBreakNode> prepared, FragmentContext ctx,
                                                  FragmentPlacement placement) {
            return delegate.emitFragments(prepared, ctx, placement);
        }
    }
}
