package com.demcha.compose.document.regression.boxmodel;

import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.layout.BoxConstraints;
import com.demcha.compose.document.layout.CompositeLayoutSpec;
import com.demcha.compose.document.layout.FragmentContext;
import com.demcha.compose.document.layout.FragmentPlacement;
import com.demcha.compose.document.layout.LayoutFragment;
import com.demcha.compose.document.layout.MeasureResult;
import com.demcha.compose.document.layout.NodeDefinition;
import com.demcha.compose.document.layout.PaginationPolicy;
import com.demcha.compose.document.layout.PrepareContext;
import com.demcha.compose.document.layout.PreparedNode;
import com.demcha.compose.document.layout.PreparedSplitResult;
import com.demcha.compose.document.layout.SplitRequest;
import com.demcha.compose.document.layout.definitions.PageBreakDefinition;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.PageBreakNode;
import com.demcha.compose.document.style.DocumentInsets;

import java.util.ArrayList;
import java.util.List;

/**
 * Custom node types for {@link BoxMovePaginationPolicyCallsTest}, whose definitions log
 * every call the test counts: {@code "policy <name>"} for a pagination-policy question,
 * {@code "slice <name>"} for a first-slice height, and {@code "prepare <name> <width>"}
 * where a test reads the width a node was prepared at. The nodes a block definition was
 * asked about are kept as well, so a test can tell equal nodes apart.
 */
final class BoxMovePaginationPolicyFixtures {

    private final List<String> calls;
    private final List<DocumentNode> askedNodes = new ArrayList<>();

    BoxMovePaginationPolicyFixtures(List<String> calls) {
        this.calls = calls;
    }

    /** Registers every definition here, the counting page break excepted. */
    void register(DocumentSession session) {
        session.registerNodeDefinition(new CutDefinition())
                .registerNodeDefinition(new SolidDefinition())
                .registerNodeDefinition(new CopiedDefinition())
                .registerNodeDefinition(new CopiedCutDefinition())
                .registerNodeDefinition(new FreshChildrenDefinition())
                .registerNodeDefinition(new CopyingBoxDefinition())
                .registerNodeDefinition(new WidthDependentDefinition())
                .registerNodeDefinition(new AxisSwitchingDefinition());
    }

    /** The built-in page break, with its pagination policy counted. */
    NodeDefinition<PageBreakNode> countingPageBreak() {
        return new CountingPageBreakDefinition();
    }

    /** The {@link Cut} nodes the cut definition was asked about, in order. */
    List<DocumentNode> askedNodes() {
        return askedNodes;
    }

    /** Forgets the calls and the nodes asked about so far. */
    void clear() {
        calls.clear();
        askedNodes.clear();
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

    /**
     * A box whose prepare returns a copy of itself, named with a prime, holding new
     * child objects equal to the old ones. Its children are the same objects at every
     * call.
     */
    record CopyingBox(String name, List<DocumentNode> children) implements DocumentNode {
    }

    /** A leaf in a column wider than 200pt, a box in a narrower one. */
    record WidthDependent(String name, double height, List<DocumentNode> children) implements DocumentNode {
    }

    /**
     * A box that stacks its {@link Solid} children in a column wider than 200pt and lays
     * them out in a row in a narrower one. Prepare returns the same node at both widths.
     */
    record AxisSwitching(String name, List<DocumentNode> children) implements DocumentNode {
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
            askedNodes.add(node);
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

    private final class CopyingBoxDefinition implements NodeDefinition<CopyingBox> {
        @Override
        public Class<CopyingBox> nodeType() {
            return CopyingBox.class;
        }

        @Override
        public PreparedNode<CopyingBox> prepare(CopyingBox node, PrepareContext ctx, BoxConstraints constraints) {
            calls.add("prepare " + node.name() + " " + Math.round(constraints.availableWidth()));
            List<DocumentNode> copies = new ArrayList<>();
            double height = 0;
            for (DocumentNode child : node.children()) {
                Cut cut = (Cut) child;
                copies.add(new Cut(cut.name(), cut.rows(), cut.rowHeight(), cut.width()));
                height += cut.rows() * cut.rowHeight();
            }
            return PreparedNode.composite(new CopyingBox(node.name() + "'", copies), new MeasureResult(120, height),
                    new CompositeLayoutSpec(0, CompositeLayoutSpec.Axis.VERTICAL));
        }

        @Override
        public PaginationPolicy paginationPolicy(CopyingBox node) {
            calls.add("policy " + node.name());
            return PaginationPolicy.SPLITTABLE;
        }

        @Override
        public List<LayoutFragment> emitFragments(PreparedNode<CopyingBox> prepared, FragmentContext ctx,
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

    private final class AxisSwitchingDefinition implements NodeDefinition<AxisSwitching> {
        @Override
        public Class<AxisSwitching> nodeType() {
            return AxisSwitching.class;
        }

        @Override
        public PreparedNode<AxisSwitching> prepare(AxisSwitching node, PrepareContext ctx,
                                                   BoxConstraints constraints) {
            calls.add("prepare " + node.name() + " " + Math.round(constraints.availableWidth()));
            boolean column = constraints.availableWidth() > 200;
            double height = 0;
            for (DocumentNode child : node.children()) {
                double childHeight = ((Solid) child).height();
                height = column ? height + childHeight : Math.max(height, childHeight);
            }
            return PreparedNode.composite(node, new MeasureResult(60, height), new CompositeLayoutSpec(0,
                    column ? CompositeLayoutSpec.Axis.VERTICAL : CompositeLayoutSpec.Axis.HORIZONTAL));
        }

        @Override
        public PaginationPolicy paginationPolicy(AxisSwitching node) {
            calls.add("policy " + node.name());
            return PaginationPolicy.ATOMIC;
        }

        @Override
        public List<LayoutFragment> emitFragments(PreparedNode<AxisSwitching> prepared, FragmentContext ctx,
                                                  FragmentPlacement placement) {
            return List.of();
        }
    }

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
