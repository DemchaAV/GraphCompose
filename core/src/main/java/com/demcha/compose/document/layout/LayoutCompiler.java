package com.demcha.compose.document.layout;

import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.layout.definitions.ListDefinition;
import com.demcha.compose.document.layout.definitions.TableDefinition;
import com.demcha.compose.document.layout.payloads.PreparedStackLayout;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.LayerStackNode;
import com.demcha.compose.document.node.PageBreakNode;
import com.demcha.compose.document.node.RowNode;
import com.demcha.compose.document.node.RowVerticalAlign;
import com.demcha.compose.document.style.DocumentBleed;
import com.demcha.compose.engine.components.style.Margin;
import com.demcha.compose.engine.components.style.Padding;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static com.demcha.compose.document.layout.DocumentNodeAdapters.toMargin;
import static com.demcha.compose.document.layout.DocumentNodeAdapters.toPadding;

/**
 * Compiles a semantic document graph into a canonical fixed-layout graph.
 */
public final class LayoutCompiler {
    private static final Logger LAYOUT_LOG = LoggerFactory.getLogger("com.demcha.compose.engine.layout");
    private static final Logger PAGINATION_LOG = LoggerFactory.getLogger("com.demcha.compose.engine.pagination");
    private static final double EPS = 1e-6;

    /**
     * Tolerance applied when comparing a node's required outer height
     * against the full page capacity. EPS (1e-6) is floating-point noise
     * tolerance; CAPACITY_TOLERANCE absorbs the discrepancy between
     * rounded human input (e.g. {@code 842.0} for an A4 height) and the
     * exact PDF point value ({@code DocumentPageSize.A4.height() ==
     * 841.88977}). 0.5 pt ≈ 0.18 mm — visually indistinguishable, while
     * a > 1 pt overflow still throws {@link AtomicNodeTooLargeException}.
     *
     * <p>Use EPS for floating-point noise inside split / remaining-height
     * decisions; reserve CAPACITY_TOLERANCE for the "does this fit on a
     * full page at all?" check.</p>
     */
    private static final double CAPACITY_TOLERANCE = 0.5;
    private final NodeRegistry registry;

    /**
     * Creates a compiler with the node definition registry used for measurement,
     * splitting, and fragment emission.
     *
     * @param registry semantic node definition registry
     */
    public LayoutCompiler(NodeRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    /**
     * Compiles semantic roots into placed nodes and renderable fragments.
     *
     * <p>Every block that cannot fit its page is refused here, a table row taller than
     * its page included, as a page zone's band needs: content cannot run past a band's
     * bottom. A document's own layout ({@link DocumentLayoutResolver}) places such a row
     * whole, past the page's bottom, instead.</p>
     *
     * @param graph           semantic document graph
     * @param prepareContext  node preparation context
     * @param fragmentContext fragment emission context
     * @return fixed-layout graph ready for rendering or snapshot extraction
     */
    public LayoutGraph compile(DocumentGraph graph, PrepareContext prepareContext, FragmentContext fragmentContext) {
        return compile(graph, prepareContext, fragmentContext, CapacityRefusals.strict());
    }

    /**
     * Compiles semantic roots, handing every block that cannot fit its page to
     * {@code capacityRefusals}.
     *
     * @param graph            semantic document graph
     * @param prepareContext   node preparation context
     * @param fragmentContext  fragment emission context
     * @param capacityRefusals what to do with a block that cannot fit its page; with a
     *                         deferring instance the graph can hold blocks past a page's bottom
     * @return the compiled graph
     * @throws AtomicNodeTooLargeException if a block cannot fit its page and
     *                                     {@code capacityRefusals} is strict
     */
    LayoutGraph compile(DocumentGraph graph,
                        PrepareContext prepareContext,
                        FragmentContext fragmentContext,
                        CapacityRefusals capacityRefusals) {
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(prepareContext, "prepareContext");
        Objects.requireNonNull(fragmentContext, "fragmentContext");
        Objects.requireNonNull(capacityRefusals, "capacityRefusals");

        long startNanos = System.nanoTime();
        LayoutCanvas canvas = prepareContext.canvas();
        LAYOUT_LOG.debug("layout.compile.start roots={} canvas={}x{}", graph.roots().size(), Math.round(canvas.width()), Math.round(canvas.height()));
        PAGINATION_LOG.debug("pagination.compile.start roots={} innerHeight={}", graph.roots().size(), Math.round(canvas.innerHeight()));
        PageGeometry pageGeometry = prepareContext.pageGeometry();
        CompilerState state = new CompilerState(canvas, pageGeometry, capacityRefusals);
        List<PlacedNode> nodes = new ArrayList<>();
        List<PlacedFragment> fragments = new ArrayList<>();

        for (int index = 0; index < graph.roots().size(); index++) {
            DocumentNode root = graph.roots().get(index);
            // Each top-level block is measured at the content width of the page it
            // begins on. The start page is carried over from the previous layout
            // pass (the per-page-margin fixed point); on the first pass it falls back
            // to the page the previous block ended on. With no per-page margins the
            // path lookup is skipped and the width is the single canvas width, so the
            // layout — and the work done — is byte-identical.
            int startPage = state.pageIndex;
            if (state.hasPageGeometry()) {
                startPage = prepareContext.assignedStartPage(pathFor(root, null, index), state.pageIndex);
            }
            double regionWidth = state.innerWidthForPage(startPage);
            double regionX = state.marginLeftForPage(startPage);
            compileNode(
                    prepareForRegionWidth(prepareContext, root, regionWidth),
                    null,
                    index,
                    1,
                    regionX,
                    regionWidth,
                    state,
                    prepareContext,
                    fragmentContext,
                    nodes,
                    fragments);
        }

        int totalPages = nodes.isEmpty() && fragments.isEmpty()
                ? 0
                : state.maxTouchedPage + 1;
        LayoutGraph layoutGraph = new LayoutGraph(canvas, totalPages, nodes, fragments, pageGeometry);
        PAGINATION_LOG.debug(
                "pagination.compile.end roots={} pages={} nodes={} fragments={} durationMs={}",
                graph.roots().size(),
                totalPages,
                nodes.size(),
                fragments.size(),
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
        LAYOUT_LOG.debug(
                "layout.compile.end roots={} pages={} nodes={} fragments={} durationMs={}",
                graph.roots().size(),
                totalPages,
                nodes.size(),
                fragments.size(),
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
        return layoutGraph;
    }

    private void compileNode(PreparedNode<DocumentNode> prepared,
                             String parentPath,
                             int childIndex,
                             int depth,
                             double regionX,
                             double regionWidth,
                             CompilerState state,
                             PrepareContext prepareContext,
                             FragmentContext fragmentContext,
                             List<PlacedNode> nodes,
                             List<PlacedFragment> fragments) {
        DocumentNode node = prepared.node();
        @SuppressWarnings("unchecked")
        NodeDefinition<DocumentNode> definition = (NodeDefinition<DocumentNode>) registry.definitionFor(node);
        String path = pathFor(node, parentPath, childIndex);
        String semanticName = semanticName(node);
        double availableWidth = childAvailableWidth(regionWidth, node);
        boolean introducedByHeadingRun = state.takeIntroducedByHeadingRun();

        if (node instanceof PageBreakNode) {
            compilePageBreak(path, semanticName, parentPath, childIndex, depth, regionX, state, nodes);
            return;
        }

        if (node instanceof HorizontalBandsNode bands) {
            // The row inside is what gets compiled next, and nothing else is compiled in
            // between, so this is where it learns whose columns it is resolving. The key is
            // taken back as the row reads it, so an unwrapped row publishes nothing.
            state.expectBands(bands.key());
        }

        if (availableWidth <= EPS) {
            // Name the node's own fixed width when it has one: a sub-point request
            // survives DocumentFlowWidth.of and dies here, and blaming the parent's
            // padding would send the author to the wrong knob.
            throw new IllegalStateException("Node '" + path
                                            + "' has no horizontal layout space. "
                                            + (node.flowWidth().isFixed()
                                               ? "Its fixed width of " + node.flowWidth().points()
                                                 + "pt leaves nothing to lay out in — raise it above "
                                                 + EPS + "pt."
                                               : "Reduce padding or margin on the parent, or increase the page width."));
        }

        MeasureResult naturalMeasure = prepared.measureResult();
        if (naturalMeasure.width() > availableWidth + EPS) {
            throw new IllegalStateException("Node '" + path + "' measured width " + naturalMeasure.width()
                                            + " exceeds available width " + availableWidth + ". "
                                            + "Reduce the node width, shorten inline content, or wrap content in a smaller container.");
        }

        if (prepared.isComposite()) {
            compileComposite(prepared, definition, path, semanticName, parentPath, childIndex, depth, regionX, regionWidth,
                    introducedByHeadingRun, state, prepareContext, fragmentContext, nodes, fragments);
            return;
        }

        if (canSplit(node, state)) {
            SplittableLeafCompiler.compile(prepared, definition, path, semanticName, parentPath, childIndex, depth, regionX,
                    availableWidth, introducedByHeadingRun,
                    new CompileContext(state, prepareContext, fragmentContext, nodes, fragments));
            return;
        }

        compileAtomicLeaf(prepared, definition, path, semanticName, parentPath, childIndex, depth, regionX,
                state, prepareContext, fragmentContext, nodes, fragments);
    }

    private void compilePageBreak(String path,
                                  String semanticName,
                                  String parentPath,
                                  int childIndex,
                                  int depth,
                                  double regionX,
                                  CompilerState state,
                                  List<PlacedNode> nodes) {
        boolean touchedDocument = state.maxTouchedPage >= 0 || state.usedHeight > EPS;
        if (touchedDocument) {
            state.touchPage();
            state.newPage();
        }

        double placementX = regionX;
        double placementY = state.pageTop();
        nodes.add(new PlacedNode(
                path,
                semanticName,
                PageBreakNode.class.getSimpleName(),
                parentPath,
                childIndex,
                depth,
                depth,
                placementX,
                placementY,
                placementX,
                placementY,
                0.0,
                0.0,
                state.pageIndex,
                state.pageIndex,
                0.0,
                0.0,
                Margin.zero(),
                Padding.zero()));
    }

    private void compileComposite(PreparedNode<DocumentNode> prepared,
                                  NodeDefinition<DocumentNode> definition,
                                  String path,
                                  String semanticName,
                                  String parentPath,
                                  int childIndex,
                                  int depth,
                                  double regionX,
                                  double regionWidth,
                                  boolean introducedByHeadingRun,
                                  CompilerState state,
                                  PrepareContext prepareContext,
                                  FragmentContext fragmentContext,
                                  List<PlacedNode> nodes,
                                  List<PlacedFragment> fragments) {
        DocumentNode node = prepared.node();
        Margin margin = toMargin(node.margin());
        Padding padding = toPadding(node.padding());
        double availableWidth = childAvailableWidth(regionWidth, node);
        CompositeLayoutSpec layoutSpec = prepared.requireCompositeLayout();
        MeasureResult naturalMeasure = prepared.measureResult();

        if (layoutSpec.axis() == CompositeLayoutSpec.Axis.HORIZONTAL) {
            compileHorizontalRow(prepared, definition, path, semanticName, parentPath, childIndex, depth,
                    regionX, state, prepareContext, fragmentContext, nodes, fragments,
                    margin, padding, availableWidth, layoutSpec, naturalMeasure);
            return;
        }

        if (layoutSpec.axis() == CompositeLayoutSpec.Axis.STACK) {
            StackedLayerCompiler.compile(this, prepared, definition, path, semanticName, parentPath, childIndex,
                    depth, regionX, margin, padding, naturalMeasure,
                    new CompileContext(state, prepareContext, fragmentContext, nodes, fragments));
            return;
        }

        // Opt-in keep-together: a node that requests it relocates whole to the
        // next page when it does not fit in the remaining space but would fit on a
        // fresh page — avoiding an orphaned heading above atomic content (e.g. a
        // chart). Nodes taller than a full page must still flow. Default-off, so
        // existing layouts are unchanged.
        double outerHeight = naturalMeasure.height() + margin.vertical();
        boolean keepWhole = node.keepTogether()
                            && outerHeight <= state.activeInnerHeight() + CAPACITY_TOLERANCE;
        double startReservation = margin.top() + padding.top();

        // A box must not open on a page its first indivisible unit cannot start on.
        // The box is recorded here and its children are placed afterwards, so when the
        // first thing inside it has to move — it asked to be kept whole, or it is
        // indivisible and too tall for the space left — the box stays behind spanning a
        // page it holds nothing on. Every consumer of that box then believes it: a
        // section's accent paints a stub at the foot of the page beside nothing, and
        // anything deriving an extent from it runs to the bottom margin, which is how a
        // timeline's rail grew a tail below its last entry.
        //
        // So the box relocates too. This is the keep-together rule above asked of the
        // leading unit instead of the whole node, and the same fallback applies: a unit
        // that would not fit a fresh page either has nothing to gain from the break, so
        // it flows where it stands. A box whose first unit does fit is untouched, which
        // is why this moves no content — the content had already moved.
        //
        // Which page counts as fresh depends on what the unit is. With per-page margins
        // this page and the next can differ; without them they are the same number, and
        // every bound below is too. A unit kept whole moves by the keep-together rule
        // above, which measures it against this page. An atomic unit (an indivisible
        // leaf, a row, a layer stack, an empty box) lands on the next page, the page
        // admitAtomicBlock checks a leading atomic unit against, so the box moves exactly
        // when the unit does. The first slice of a block that can split is measured
        // against this page, as 2.5.3 measured every unit, because the split places that
        // block wherever it fits. The two bounds give different answers only when the
        // unit fits one page and not the other, and only then is the block's pagination
        // policy asked (leadingUnitFitsItsPage). So a box that opens with such a block
        // does not always move with it. When the first slice fits only the next page, the
        // box stays, and holds nothing on this page but its padding and fill. When it fits
        // only this page, the box moves, and can again hold only its padding there while
        // the block moves on.
        // There are other exceptions. With a deferred refusal, an atomic unit too tall for
        // the next page still moves there, and so does the first piece of a split too tall
        // for both pages; the box stays. A table that opens with a rowSpan group counts
        // the whole group here where every page has the same margin, because the split
        // moves such a group whole; a group taller than this page then leaves the box
        // here, even when the table moves on by itself. Where page margins differ, the
        // split cuts inside the group, and the unit is the header rows and the first body
        // row, as in 2.5.3. And a box that a keepWithNext run standing at the top of this page introduces does not
        // move away from the run when its first unit is such a group and the table's
        // header rows and first body row, with its bottom insets, fit the space left: the
        // group is cut under the run instead (see the keepWithNext lookahead below).
        LeadingUnit leadingUnit = leadingUnit(node, regionWidth, prepareContext, state.activeInnerHeight(), true);
        boolean relocateWithLeadingUnit =
                leadingUnit.height() > state.remainingHeight() + EPS
                && state.usedHeight > EPS
                && !(introducedByHeadingRun && leadingUnit.smallestHeadFits(state))
                && leadingUnitFitsItsPage(leadingUnit, state);
        // The page of the keepWithNext run this box is introduced by. It is handed on to
        // the first child, which leads to the table whose group is cut under the run, and
        // reaches it only while the box has not left that page.
        int headingRunPageAbove = introducedByHeadingRun && leadingUnit.smallestHeadFits(state) ? state.pageIndex : -1;

        if (keepWhole && outerHeight > state.remainingHeight() + EPS && state.usedHeight > EPS) {
            state.newPage();
        } else if (relocateWithLeadingUnit) {
            state.newPage();
        } else if (startReservation > state.remainingHeight() + EPS && state.usedHeight > EPS) {
            state.newPage();
        }
        state.touchPage();

        int startPage = state.pageIndex;
        double placementX = regionX + margin.left();
        double placementTopY = state.pageTop() - state.usedHeight - margin.top();
        double placementY = placementTopY - naturalMeasure.height();
        int decorationInsertIndex = fragments.size();
        int nodeIndex = nodes.size();
        nodes.add(null);

        state.advanceBlankSpace(startReservation);
        List<DocumentNode> children = PreparedChildren.of(node, prepared, definition);
        double childRegionX = placementX + padding.left();
        // A fixed-width box seats its children inside the width it was MEASURED at,
        // not inside the one re-derived here. The two are not always the same
        // number: a row column prepares its child against the slot less the child's
        // margin and then hands placement the whole slot, so a re-derivation would
        // wrap text at one width while the box paints at another. Taking the
        // measured width makes the painted box and the wrapping width the same
        // number by construction, whatever base the caller used.
        boolean fixedWidth = node.flowWidth().isFixed();
        double childRegionWidth = Math.max(0.0,
                (fixedWidth ? naturalMeasure.width() : availableWidth) - padding.horizontal());
        // At the root level the page margin defines the document's content column, so
        // each direct child is measured at the content width of the page it begins on
        // (carried over from the previous pass via the fixed point). Nested composites
        // keep their parent-allocated geometry. With no per-page margins both branches
        // resolve to the same width, so the layout is byte-identical.
        boolean pageColumn = depth == 1 && state.hasPageGeometry();
        // The child a keepWithNext run standing at the top of its page introduces, and
        // that page; -1 while there is none.
        int headingRunEnd = -1;
        int headingRunPage = -1;

        for (int index = 0; index < children.size(); index++) {
            DocumentNode child = children.get(index);
            double thisChildRegionX = childRegionX;
            double thisChildRegionWidth = childRegionWidth;
            if (pageColumn) {
                int childStartPage = prepareContext.assignedStartPage(
                        pathFor(child, path, index), state.pageIndex);
                double pageAvailableWidth =
                        Math.max(0.0, state.innerWidthForPage(childStartPage) - margin.horizontal());
                // A fixed-width box keeps its own width from page to page — but never
                // more than the column of the page the child starts on. Without that
                // cap the width stays the start page's while the x below moves to a
                // later page's margin, which walks the child off a narrower page.
                if (fixedWidth) {
                    pageAvailableWidth = Math.min(naturalMeasure.width(), pageAvailableWidth);
                }
                thisChildRegionWidth = Math.max(0.0, pageAvailableWidth - padding.horizontal());
                thisChildRegionX = state.marginLeftForPage(childStartPage) + margin.left() + padding.left();
            }
            if (child instanceof HorizontalBandContentNode consumer) {
                // A column an earlier row already resolved, standing in for the region this
                // child would otherwise get. It has to happen here, before the measurement
                // on the next line: the width decides the wrapping, the wrapping decides the
                // height, and the height decides the pagination — which is why this cannot
                // be a post-layout pass.
                ResolvedHorizontalBand band =
                        state.band(consumer.key(), consumer.slot(), pathFor(child, path, index));
                thisChildRegionX = band.x();
                thisChildRegionWidth = band.width();
            }
            PreparedNode<DocumentNode> childPrepared =
                    prepareForRegionWidth(prepareContext, child, thisChildRegionWidth);

            // Opt-in keep-with-next: at the start of a run of consecutive
            // keep-with-next siblings, ensure the whole run plus the first line of the
            // block it introduces shares one page. Hoisting the break to before the
            // run's first member lets a multi-part heading (rule + banner + rule)
            // relocate as a unit, so no part is stranded above its body. Inert when
            // the run ends the flow (nothing to introduce) and best-effort when the
            // run plus one line cannot fit even on a fresh page — matching
            // keepTogether's fallback. Gated on keepWithNext(), so layouts that do not
            // opt in are byte-identical.
            //
            // A table whose split moves a rowSpan group whole (every page has the same
            // margin) and that opens with one introduces its run with that group, so the
            // check also counts the table's bottom insets, which the split counts. When
            // the run and the group do not fit one page together, the group is cut under
            // the run (keepWithNextMoves), and the split is told so when the run stands at
            // the top of its page (SplittableLeafCompiler).
            if (child.keepWithNext()
                && (index == 0 || !children.get(index - 1).keepWithNext())) {
                int runEnd = index;
                while (runEnd < children.size() && children.get(runEnd).keepWithNext()) {
                    runEnd++;
                }
                if (runEnd < children.size() && state.usedHeight > EPS) {
                    double run = 0.0;
                    for (int k = index; k < runEnd; k++) {
                        PreparedNode<DocumentNode> memberPrepared = k == index
                                ? childPrepared
                                : prepareForRegionWidth(prepareContext, children.get(k), childRegionWidth);
                        run += memberPrepared.measureResult().height()
                               + toMargin(children.get(k).margin()).vertical()
                               + layoutSpec.spacing();
                    }
                    LeadingUnit introduced = leadingUnit(children.get(runEnd), childRegionWidth, prepareContext,
                                                         state.activeInnerHeight(), false);
                    if (keepWithNextMoves(run, introduced, state)) {
                        state.newPage();
                    }
                }
                headingRunEnd = runEnd < children.size() && state.atTopOfPage() ? runEnd : -1;
                headingRunPage = state.pageIndex;
            }
            if (index == headingRunEnd) {
                state.introducedByHeadingRun(headingRunPage);
            } else if (index == 0 && headingRunPageAbove >= 0) {
                state.introducedByHeadingRun(headingRunPageAbove);
            }

            compileNode(
                    childPrepared,
                    path,
                    index,
                    depth + 1,
                    thisChildRegionX,
                    thisChildRegionWidth,
                    state,
                    prepareContext,
                    fragmentContext,
                    nodes,
                    fragments);
            if (index < children.size() - 1) {
                state.advanceBlankSpace(layoutSpec.spacing());
            }
        }

        // The band's bottom is read before the close: the content ends at the cursor and
        // the bottom padding is inside the box. The close itself stops at the page end,
        // so where the page is too short for the padding the band clamps to the content
        // area, and the content above it is never cut.
        int endPage = state.pageIndex;
        double endPageBottomY = state.pageTop() - state.usedHeight - padding.bottom();
        state.closeBottomSpace(padding.bottom() + margin.bottom());

        // Content bleed extends the decoration box to the trimmed page edge on the
        // declared edges while children stay in the content region; without bleed the
        // box is the in-margin geometry (see CompositeDecoration#resolveBleedBox).
        DocumentBleed bleed = node.bleed();
        CompositeDecoration.BleedBox decor = CompositeDecoration.resolveBleedBox(
                bleed, placementX, naturalMeasure.width(), placementTopY, endPageBottomY, state.canvas);
        List<PlacedFragment> decorationFragments = CompositeDecoration.fill(
                prepared,
                definition,
                path,
                parentPath,
                childIndex,
                depth,
                decor.x(),
                decor.topY(),
                decor.bottomY(),
                decor.width(),
                startPage,
                endPage,
                margin,
                padding,
                state.canvas,
                bleed,
                fragmentContext);
        if (!decorationFragments.isEmpty()) {
            fragments.addAll(decorationInsertIndex, decorationFragments);
        }
        // A box on one page is recorded inside that page's content area where its close
        // stopped at the page end: its bottom is the content area's bottom, never a point
        // inside the bottom margin that its natural height would reach. Never above where
        // its content ended, though: content admitted within the capacity tolerance can
        // end a hair below the content area, and the box still holds it.
        double recordedY = placementY;
        double recordedHeight = naturalMeasure.height();
        double recordedBottomY = Math.min(state.pageTop() - state.activeInnerHeight(),
                                          endPageBottomY + padding.bottom());
        if (startPage == endPage && placementY < recordedBottomY - EPS) {
            recordedY = recordedBottomY;
            recordedHeight = placementTopY - recordedBottomY;
        }
        nodes.set(nodeIndex, new PlacedNode(
                path,
                semanticName,
                node.nodeKind(),
                parentPath,
                childIndex,
                depth,
                depth,
                placementX,
                recordedY,
                placementX,
                recordedY,
                naturalMeasure.width(),
                recordedHeight,
                startPage,
                endPage,
                naturalMeasure.width(),
                naturalMeasure.height(),
                margin,
                padding));
    }

    private void compileHorizontalRow(PreparedNode<DocumentNode> prepared,
                                      NodeDefinition<DocumentNode> definition,
                                      String path,
                                      String semanticName,
                                      String parentPath,
                                      int childIndex,
                                      int depth,
                                      double regionX,
                                      CompilerState state,
                                      PrepareContext prepareContext,
                                      FragmentContext fragmentContext,
                                      List<PlacedNode> nodes,
                                      List<PlacedFragment> fragments,
                                      Margin margin,
                                      Padding padding,
                                      double availableWidth,
                                      CompositeLayoutSpec layoutSpec,
                                      MeasureResult naturalMeasure) {
        DocumentNode node = prepared.node();
        double rowOuterHeight = naturalMeasure.height() + margin.vertical();
        admitAtomicBlock(rowOuterHeight, path, state);

        int startPage = state.pageIndex;
        double placementX = regionX + margin.left();
        double placementTopY = state.pageTop() - state.usedHeight - margin.top();
        double placementY = placementTopY - naturalMeasure.height();
        int decorationInsertIndex = fragments.size();
        int rowNodeIndex = nodes.size();
        nodes.add(null);

        List<DocumentNode> children = definition.children(node);
        double childRegionWidth = Math.max(0.0, availableWidth - padding.horizontal());
        double rowInnerY = placementTopY - padding.top();

        if (!children.isEmpty()) {
            RowSlots.SlotLayout slotLayout = RowSlots.resolveLayout(
                    node, children, layoutSpec, childRegionWidth, prepareContext, semanticName);
            double[] slotWidths = slotLayout.widths();
            double flexLeading = slotLayout.leading();
            double flexExtraGap = slotLayout.extraGap();
            RowVerticalAlign verticalAlign = node instanceof RowNode rowNode
                    ? rowNode.verticalAlign() : RowVerticalAlign.TOP;
            double bandContentHeight = naturalMeasure.height() - padding.vertical();
            double cursorX = placementX + padding.left() + flexLeading;

            // Whose columns these are, if anyone asked. Read once, before the loop that
            // resolves them, because the loop is also where the slots stop existing.
            Object bandKey = state.takeExpectedBandKey();
            List<ResolvedHorizontalBand> publishedBands =
                    bandKey == null ? null : new ArrayList<>(children.size());

            for (int index = 0; index < children.size(); index++) {
                DocumentNode child = children.get(index);
                Margin childMargin = toMargin(child.margin());
                double slotWidth = slotWidths[index];
                double childRegionX = cursorX + childMargin.left();
                if (publishedBands != null) {
                    // The slot, not the child's box: a band means the same thing whatever
                    // was put in the column, so content laid out in it later is seated
                    // exactly as a child of that column would be.
                    publishedBands.add(new ResolvedHorizontalBand(cursorX, slotWidth));
                }

                // The whole slot goes in — prepareForRegionWidth removes the child's
                // margin itself. Pre-subtracting it here took it off twice, so the
                // child was prepared at slot - 2 * margin while measureRow had sized
                // the band from slot - margin, and the extra wrap tripped the guard
                // below.
                PreparedNode<DocumentNode> childPrepared =
                        prepareForRegionWidth(prepareContext, child, slotWidth);
                MeasureResult childMeasure = childPrepared.measureResult();
                @SuppressWarnings("unchecked")
                NodeDefinition<DocumentNode> childDefinition =
                        (NodeDefinition<DocumentNode>) registry.definitionFor(child);
                if (childMeasure.height() > naturalMeasure.height() - padding.vertical() + EPS) {
                    throw new IllegalStateException("Row '" + path + "' child '" + child.nodeKind()
                                                    + "' measured height " + childMeasure.height() + " exceeds row inner height. "
                                                    + "Reduce the child height, shorten its content, or increase the row height.");
                }

                // Cross-axis seating within the row band. TOP yields offset 0.0,
                // so the band-top expression below is byte-identical to the
                // pre-verticalAlign placement; only CENTER/BOTTOM shift the child.
                // The slack is never negative: the measure phase sets the band to
                // the tallest child's margin-box, so bandContentHeight >=
                // childMargin.vertical() + childMeasure.height() for every child.
                double verticalOffset = verticalAlign == RowVerticalAlign.TOP
                        ? 0.0
                        : (bandContentHeight - childMargin.vertical() - childMeasure.height())
                          * (verticalAlign == RowVerticalAlign.CENTER ? 0.5 : 1.0);

                if (childPrepared.isComposite()) {
                    PlacementContext slotCtx = new FixedSlotPlacementContext(
                            state.pageIndex, state.canvas, prepareContext, fragmentContext, nodes, fragments);
                    // Column of a horizontal row band — keep the strict
                    // ROW_SLOT validator so a nested horizontal row is
                    // rejected (would compete with the parent row band).
                    compileNodeInFixedSlot(
                            childPrepared,
                            path,
                            index,
                            depth + 1,
                            cursorX,
                            rowInnerY - verticalOffset,
                            slotWidth,
                            FixedSlotKind.ROW_SLOT,
                            slotCtx);
                    cursorX += slotWidth + layoutSpec.spacing()
                               + (index < children.size() - 1 ? flexExtraGap : 0.0);
                    continue;
                }

                String childPath = pathFor(child, path, index);
                String childSemanticName = semanticName(child);
                double childTopY = rowInnerY - childMargin.top() - verticalOffset;
                double childPlacementY = childTopY - childMeasure.height();
                Padding childPadding = toPadding(child.padding());

                FragmentPlacement childPlacement = new FragmentPlacement(
                        childPath,
                        path,
                        index,
                        depth + 1,
                        state.pageIndex,
                        childRegionX,
                        childPlacementY,
                        childMeasure.width(),
                        childMeasure.height(),
                        state.pageIndex,
                        state.pageIndex,
                        childMargin,
                        childPadding);
                addPlacedFragments(childDefinition.emitFragments(childPrepared, fragmentContext, childPlacement),
                        childPlacement, fragments);

                nodes.add(new PlacedNode(
                        childPath,
                        childSemanticName,
                        child.nodeKind(),
                        path,
                        index,
                        depth + 1,
                        depth + 1,
                        childRegionX,
                        childPlacementY,
                        childRegionX,
                        childPlacementY,
                        childMeasure.width(),
                        childMeasure.height(),
                        state.pageIndex,
                        state.pageIndex,
                        childMeasure.width(),
                        childMeasure.height(),
                        childMargin,
                        childPadding));

                cursorX += slotWidth + layoutSpec.spacing()
                           + (index < children.size() - 1 ? flexExtraGap : 0.0);
            }

            if (publishedBands != null) {
                state.publishBands(bandKey, publishedBands);
            }
        }

        int endPage = state.pageIndex;
        // The band ends at the box's own bottom edge. placementTopY is already below the
        // top margin, so the bottom margin lies under this edge, outside the band.
        double endPageBottomY = placementY;
        List<PlacedFragment> decorationFragments = CompositeDecoration.fill(
                prepared,
                definition,
                path,
                parentPath,
                childIndex,
                depth,
                placementX,
                placementTopY,
                endPageBottomY,
                naturalMeasure.width(),
                startPage,
                endPage,
                margin,
                padding,
                state.canvas,
                DocumentBleed.none(),
                fragmentContext);
        if (!decorationFragments.isEmpty()) {
            fragments.addAll(decorationInsertIndex, decorationFragments);
        }

        nodes.set(rowNodeIndex, new PlacedNode(
                path,
                semanticName,
                node.nodeKind(),
                parentPath,
                childIndex,
                depth,
                depth,
                placementX,
                placementY,
                placementX,
                placementY,
                naturalMeasure.width(),
                naturalMeasure.height(),
                startPage,
                endPage,
                naturalMeasure.width(),
                naturalMeasure.height(),
                margin,
                padding));

        state.usedHeight += rowOuterHeight;
    }

    private void compileAtomicLeaf(PreparedNode<DocumentNode> prepared,
                                   NodeDefinition<DocumentNode> definition,
                                   String path,
                                   String semanticName,
                                   String parentPath,
                                   int childIndex,
                                   int depth,
                                   double regionX,
                                   CompilerState state,
                                   PrepareContext prepareContext,
                                   FragmentContext fragmentContext,
                                   List<PlacedNode> nodes,
                                   List<PlacedFragment> fragments) {
        DocumentNode node = prepared.node();
        Margin margin = toMargin(node.margin());
        Padding padding = toPadding(node.padding());
        MeasureResult naturalMeasure = prepared.measureResult();
        double outerHeight = naturalMeasure.height() + margin.vertical();
        admitAtomicBlock(outerHeight, path, state);

        double placementX = regionX + margin.left();
        double placementY = state.pageTop() - state.usedHeight - margin.top() - naturalMeasure.height();

        PlacementContext leafCtx = new FixedSlotPlacementContext(
                state.pageIndex, state.canvas, prepareContext, fragmentContext, nodes, fragments);
        placeAtomicLeafFragments(
                prepared, definition, path, semanticName, parentPath, childIndex, depth,
                placementX, placementY, margin, padding, naturalMeasure, leafCtx);
        state.usedHeight += outerHeight;
    }

    /**
     * Builds the fragment placement, emits the fragments, and records the
     * placed-node entry for an atomic leaf. Shared between
     * {@link #compileAtomicLeaf} (mutating placement path that updates
     * {@code CompilerState}) and the atomic branch of
     * {@link #compileNodeInFixedSlot} (non-mutating placement inside a
     * row slot). Pure plumbing &mdash; no pagination state is touched
     * here; callers own page/usedHeight bookkeeping.
     */
    private void placeAtomicLeafFragments(PreparedNode<DocumentNode> prepared,
                                          NodeDefinition<DocumentNode> definition,
                                          String path,
                                          String semanticName,
                                          String parentPath,
                                          int childIndex,
                                          int depth,
                                          double placementX,
                                          double placementY,
                                          Margin margin,
                                          Padding padding,
                                          MeasureResult naturalMeasure,
                                          PlacementContext ctx) {
        DocumentNode node = prepared.node();
        int pageIndex = ctx.pageIndex();
        FragmentPlacement placement = new FragmentPlacement(
                path,
                parentPath,
                childIndex,
                depth,
                pageIndex,
                placementX,
                placementY,
                naturalMeasure.width(),
                naturalMeasure.height(),
                pageIndex,
                pageIndex,
                margin,
                padding);
        addPlacedFragments(definition.emitFragments(prepared, ctx.fragmentContext(), placement), placement, ctx.fragments());
        ctx.nodes().add(new PlacedNode(
                path,
                semanticName,
                node.nodeKind(),
                parentPath,
                childIndex,
                depth,
                depth,
                placementX,
                placementY,
                placementX,
                placementY,
                naturalMeasure.width(),
                naturalMeasure.height(),
                pageIndex,
                pageIndex,
                naturalMeasure.width(),
                naturalMeasure.height(),
                margin,
                padding));
    }

    /**
     * Places a single layer inside a stack composite at the given inner-box
     * coordinates. Shared between {@link StackedLayerCompiler} (mutating
     * placement path) and the STACK branch of {@link #compileNodeInFixedSlot}
     * (non-mutating placement path). Both feed per-layer offsets from
     * {@link PreparedStackLayout}, so a {@code position(node, dx, dy, align)}
     * layer is nudged from its anchor identically whether the stack is placed
     * at the root or nested inside a fixed slot (a row column or outer layer).
     *
     * <p>Layer placement is delegated to {@link #compileNodeInFixedSlot}
     * because each layer occupies a single fixed page slot whose origin
     * has already been resolved by the alignment + offset math here.</p>
     */
    void placeStackLayer(DocumentNode child,
                         int sourceIndex,
                         String parentPath,
                         int parentDepth,
                         double innerStartX,
                         double innerTopY,
                         double innerWidth,
                         double innerHeight,
                         com.demcha.compose.document.node.LayerAlign align,
                         double layerOffsetX,
                         double layerOffsetY,
                         PlacementContext ctx) {
        PreparedNode<DocumentNode> childPrepared =
                prepareForRegionWidth(ctx.prepareContext(), child, innerWidth);
        MeasureResult childMeasure = childPrepared.measureResult();
        Margin childMargin = toMargin(child.margin());
        double childOuterWidth = childMeasure.width() + childMargin.horizontal();
        double childOuterHeight = childMeasure.height() + childMargin.vertical();

        // Anchor placement, then apply on-screen offsets:
        // offsetX > 0 nudges the layer right; offsetY > 0 nudges it down
        // (PDF y grows upward, so "down" subtracts from the top-Y).
        double alignedSlotX = innerStartX
                              + LayerStackGeometry.horizontalOffset(align, innerWidth, childOuterWidth)
                              + layerOffsetX;
        double alignedSlotTopY = innerTopY
                                 - LayerStackGeometry.verticalOffset(align, innerHeight, childOuterHeight)
                                 - layerOffsetY;

        // Layers always paint into a fixed page band — even when the
        // surrounding flow is mutating, the overlay is pinned to ctx's
        // current page, so we narrow to a fixed-slot context here.
        PlacementContext layerCtx = ctx instanceof FixedSlotPlacementContext fixed
                ? fixed
                : new FixedSlotPlacementContext(
                ctx.pageIndex(),
                ctx.canvas(),
                ctx.prepareContext(),
                ctx.fragmentContext(),
                ctx.nodes(),
                ctx.fragments());

        // Child sits inside a LayerStack layer rectangle — the validator
        // can relax for STACK_LAYER_SLOT because there is no competing
        // horizontal row band, only the layer's own fixed area.
        compileNodeInFixedSlot(
                childPrepared,
                parentPath,
                sourceIndex,
                parentDepth + 1,
                alignedSlotX,
                alignedSlotTopY,
                childOuterWidth,
                FixedSlotKind.STACK_LAYER_SLOT,
                layerCtx);
    }

    /**
     * Lays out a prepared sub-tree inside a fixed rectangle and returns the
     * fragments it produced, without touching the surrounding document's
     * placement state.
     *
     * <p>Used by primitives that own a child sub-tree inside their own
     * geometry — a {@code TableNode} cell built with
     * {@link com.demcha.compose.document.table.DocumentTableCell#node} — and
     * therefore have to place that sub-tree themselves during fragment
     * emission. Dispatching to the child's own
     * {@link NodeDefinition#emitFragments} is not enough for a composite
     * child: a composite emits only its decoration and leaves its children
     * to the compiler, so the sub-tree would be measured, reserved, and then
     * silently dropped. Routing through {@link #compileNodeInFixedSlot} gives
     * such a child the same column / row / stack layout it gets anywhere else
     * in the document.</p>
     *
     * <p>The placed nodes the walk produces are discarded: the box already
     * exists inside its owner's geometry, so re-publishing its interior into
     * the document's semantic node list would double-count it.</p>
     *
     * @param prepared        prepared sub-tree root
     * @param parentPath      path of the node that owns the box
     * @param childIndex      index of the box within its owner
     * @param depth           depth of the box within its owner
     * @param slotX           left edge of the box, in absolute page coordinates
     * @param slotTopY        top edge of the box, in absolute page coordinates
     * @param slotWidth       width of the box
     * @param pageIndex       page the box lands on
     * @param canvas          active layout canvas
     * @param prepareContext  prepare context used to (re)measure descendants
     * @param fragmentContext fragment context forwarded to descendant definitions
     * @return fragments placed inside the box, in absolute page coordinates
     */
    List<PlacedFragment> compileFixedBoxSubtree(PreparedNode<DocumentNode> prepared,
                                                String parentPath,
                                                int childIndex,
                                                int depth,
                                                double slotX,
                                                double slotTopY,
                                                double slotWidth,
                                                int pageIndex,
                                                LayoutCanvas canvas,
                                                PrepareContext prepareContext,
                                                FragmentContext fragmentContext) {
        List<PlacedNode> discardedNodes = new ArrayList<>();
        List<PlacedFragment> fragments = new ArrayList<>();
        PlacementContext ctx = new FixedSlotPlacementContext(
                pageIndex, canvas, prepareContext, fragmentContext, discardedNodes, fragments);
        compileNodeInFixedSlot(
                prepared,
                parentPath,
                childIndex,
                depth,
                slotX,
                slotTopY,
                slotWidth,
                FixedSlotKind.FIXED_BOX_SLOT,
                ctx);
        return List.copyOf(fragments);
    }

    /**
     * Compiles a composite or leaf node inside a fixed slot.
     *
     * <p>The slot is constrained to a single page: composite children are
     * laid out with a local top-down y-cursor. No global pagination state
     * is mutated; the parent's outer height check guarantees the column
     * fits.</p>
     *
     * <p>{@code kind} identifies whether the slot is a horizontal row
     * band ({@link FixedSlotKind#ROW_SLOT}) or a
     * {@link com.demcha.compose.document.node.LayerStackNode} layer
     * rectangle ({@link FixedSlotKind#STACK_LAYER_SLOT}). The validator
     * uses it to relax the "no nested horizontal row" rule for stack
     * layers, where a {@code Row} is a normal column-row inside an
     * already-fixed layer rectangle rather than a competing horizontal
     * band.</p>
     *
     * @return outer height (measured height + vertical margin) consumed by the
     * node, used by the caller's local y-cursor
     */
    private double compileNodeInFixedSlot(PreparedNode<DocumentNode> prepared,
                                          String parentPath,
                                          int childIndex,
                                          int depth,
                                          double slotX,
                                          double slotTopY,
                                          double slotWidth,
                                          FixedSlotKind kind,
                                          PlacementContext ctx) {
        // Alias locals so the body keeps the same names it had before the
        // PlacementContext refactor; the context is the only authoritative
        // source of pagination state for this branch.
        int pageIndex = ctx.pageIndex();
        PrepareContext prepareContext = ctx.prepareContext();
        FragmentContext fragmentContext = ctx.fragmentContext();
        LayoutCanvas canvas = ctx.canvas();
        List<PlacedNode> nodes = ctx.nodes();
        List<PlacedFragment> fragments = ctx.fragments();

        DocumentNode node = prepared.node();
        @SuppressWarnings("unchecked")
        NodeDefinition<DocumentNode> definition = (NodeDefinition<DocumentNode>) registry.definitionFor(node);
        String path = pathFor(node, parentPath, childIndex);
        String semanticName = semanticName(node);
        Margin margin = toMargin(node.margin());
        Padding padding = toPadding(node.padding());
        double availableWidth = childAvailableWidth(slotWidth, node);

        if (node instanceof HorizontalBandContentNode) {
            // Only the vertical flow narrows a child to a published band, and a fixed slot
            // is not the vertical flow. Refusing here rather than laying the content out in
            // the slot it happens to be in: content silently seated somewhere other than the
            // column it named is the failure this whole mechanism exists to prevent.
            throw new IllegalStateException("Node '" + path + "' lays out inside a published column, "
                                            + "which only works in a vertical flow. It is in a fixed slot "
                                            + "here — a row column or a stack layer — where the surrounding "
                                            + "rectangle is already decided.");
        }
        MeasureResult measure = prepared.measureResult();
        double placementX = slotX + margin.left();
        double placementTopY = slotTopY - margin.top();
        double placementY = placementTopY - measure.height();

        if (prepared.isComposite()) {
            CompositeLayoutSpec layoutSpec = prepared.requireCompositeLayout();
            // Horizontal rows remain forbidden inside a ROW_SLOT (column
            // of a row band) because they would compete with the parent
            // row's horizontal band. Inside a STACK_LAYER_SLOT, however,
            // the surrounding rectangle is already fixed by the layer's
            // alignment — a "horizontal row" there is just a normal
            // column-row inside the layer area, not a competing band.
            // STACK composites (e.g. LayerStackNode) are always allowed
            // because they are atomic and anchor their children inside
            // the existing slot.
            if (layoutSpec.axis() == CompositeLayoutSpec.Axis.HORIZONTAL
                && kind == FixedSlotKind.ROW_SLOT) {
                throw new IllegalStateException("Row '" + path
                                                + "' cannot contain a nested horizontal row. "
                                                + "Wrap the inner row in a LayerStack layer (allowed since v1.6.2), "
                                                + "or stack horizontal content as sections inside a vertical column.");
            }

            int decorationInsertIndex = fragments.size();
            int nodeIndex = nodes.size();
            nodes.add(null);

            List<DocumentNode> children = PreparedChildren.of(node, prepared, definition);

            if (layoutSpec.axis() == CompositeLayoutSpec.Axis.STACK) {
                PreparedStackLayout stackLayout =
                        prepared.requirePreparedLayout(PreparedStackLayout.class);
                double stackInnerWidth = Math.max(0.0, measure.width() - padding.horizontal());
                double stackInnerHeight = Math.max(0.0, measure.height() - padding.vertical());
                double stackInnerStartX = placementX + padding.left();
                double stackInnerTopY = placementTopY - padding.top();

                // Same z-index iteration order as StackedLayerCompiler
                // (root-level case). Source-order semantic paths are
                // preserved — only render order shifts.
                int[] iterationOrder = LayerStackGeometry.zOrder(stackLayout.zIndices());
                for (int slot = 0; slot < iterationOrder.length; slot++) {
                    int i = iterationOrder[slot];
                    placeStackLayer(
                            children.get(i),
                            i,
                            path,
                            depth,
                            stackInnerStartX,
                            stackInnerTopY,
                            stackInnerWidth,
                            stackInnerHeight,
                            stackLayout.alignments().get(i),
                            stackLayout.offsetsX().get(i),
                            stackLayout.offsetsY().get(i),
                            ctx);
                }

                // Both bands end at the box's own bottom edge (placementY); the bottom
                // margin lies under it, outside the band.
                List<PlacedFragment> stackDecorations = CompositeDecoration.fill(
                        prepared,
                        definition,
                        path,
                        parentPath,
                        childIndex,
                        depth,
                        placementX,
                        placementTopY,
                        placementY,
                        measure.width(),
                        pageIndex,
                        pageIndex,
                        margin,
                        padding,
                        canvas,
                        DocumentBleed.none(),
                        fragmentContext);
                if (!stackDecorations.isEmpty()) {
                    fragments.addAll(decorationInsertIndex, stackDecorations);
                }

                List<PlacedFragment> stackOverlays = CompositeDecoration.overlay(
                        prepared,
                        definition,
                        path,
                        parentPath,
                        childIndex,
                        depth,
                        placementX,
                        placementTopY,
                        placementY,
                        measure.width(),
                        pageIndex,
                        pageIndex,
                        margin,
                        padding,
                        canvas,
                        fragmentContext);
                if (!stackOverlays.isEmpty()) {
                    fragments.addAll(stackOverlays);
                }

                nodes.set(nodeIndex, new PlacedNode(
                        path,
                        semanticName,
                        node.nodeKind(),
                        parentPath,
                        childIndex,
                        depth,
                        depth,
                        placementX,
                        placementY,
                        placementX,
                        placementY,
                        measure.width(),
                        measure.height(),
                        pageIndex,
                        pageIndex,
                        measure.width(),
                        measure.height(),
                        margin,
                        padding));

                return measure.height() + margin.vertical();
            }

            double childRegionX = placementX + padding.left();
            // Same rule as the flow walk: a fixed-width box seats its children inside
            // the width it was measured at, so a row slot that hands placement a wider
            // base than prepare saw cannot wrap text past the painted box.
            double childRegionWidth = Math.max(0.0,
                    (node.flowWidth().isFixed() ? measure.width() : availableWidth) - padding.horizontal());
            double childTopY = placementTopY - padding.top();

            if (layoutSpec.axis() == CompositeLayoutSpec.Axis.HORIZONTAL) {
                placeRowBandInFixedSlot(
                        node,
                        children,
                        layoutSpec,
                        semanticName,
                        path,
                        depth,
                        childRegionX,
                        childTopY,
                        childRegionWidth,
                        measure.height() - padding.vertical(),
                        ctx);
            } else {
                for (int i = 0; i < children.size(); i++) {
                    DocumentNode child = children.get(i);
                    PreparedNode<DocumentNode> childPrepared =
                            prepareForRegionWidth(prepareContext, child, childRegionWidth);
                    // Propagate the parent's slot kind so a STACK layer
                    // descendant (column → row → ...) keeps the relaxed
                    // validation policy all the way down.
                    double consumed = compileNodeInFixedSlot(
                            childPrepared,
                            path,
                            i,
                            depth + 1,
                            childRegionX,
                            childTopY,
                            childRegionWidth,
                            kind,
                            ctx);
                    childTopY -= consumed;
                    if (i < children.size() - 1) {
                        childTopY -= layoutSpec.spacing();
                    }
                }
            }

            // The band ends at the box's own bottom edge; the bottom margin lies under it.
            double endPageBottomY = placementY;
            List<PlacedFragment> decorationFragments = CompositeDecoration.fill(
                    prepared,
                    definition,
                    path,
                    parentPath,
                    childIndex,
                    depth,
                    placementX,
                    placementTopY,
                    endPageBottomY,
                    measure.width(),
                    pageIndex,
                    pageIndex,
                    margin,
                    padding,
                    canvas,
                    DocumentBleed.none(),
                    fragmentContext);
            if (!decorationFragments.isEmpty()) {
                fragments.addAll(decorationInsertIndex, decorationFragments);
            }

            nodes.set(nodeIndex, new PlacedNode(
                    path,
                    semanticName,
                    node.nodeKind(),
                    parentPath,
                    childIndex,
                    depth,
                    depth,
                    placementX,
                    placementY,
                    placementX,
                    placementY,
                    measure.width(),
                    measure.height(),
                    pageIndex,
                    pageIndex,
                    measure.width(),
                    measure.height(),
                    margin,
                    padding));
            return measure.height() + margin.vertical();
        }

        placeAtomicLeafFragments(
                prepared, definition, path, semanticName, parentPath, childIndex, depth,
                placementX, placementY, margin, padding, measure, ctx);
        return measure.height() + margin.vertical();
    }

    /**
     * Seats a horizontal composite's children side by side inside a fixed slot.
     *
     * <p>The fixed-slot walk is otherwise a vertical y-cursor, which is the
     * right model for a section or a container but the wrong one for a row: a
     * row's children share one band and split its width. Without this branch a
     * row nested in a fixed rectangle — a
     * {@link com.demcha.compose.document.node.LayerStackNode} layer, or a
     * {@code TableNode} cell built with
     * {@link com.demcha.compose.document.table.DocumentTableCell#node} — stacks
     * its children downwards and overflows the rectangle by the height of every
     * child after the first, because the band was measured as one row tall.</p>
     *
     * <p>Slot widths come from the same {@link RowSlots#resolveLayout} the
     * page-flow row band uses, so a fixed-slot row honours weights, fixed
     * columns, flex arrangement and vertical alignment identically. Children are
     * compiled as {@link FixedSlotKind#ROW_SLOT} so a nested horizontal row is
     * rejected here exactly as it is at page level.</p>
     *
     * @param node              the horizontal composite being seated
     * @param children          its children, in source order
     * @param layoutSpec        the composite's resolved layout spec
     * @param semanticName      name used in the slot-resolution diagnostics
     * @param path              layout path of the composite
     * @param depth             depth of the composite; children sit one below
     * @param bandStartX        left edge of the band's content area
     * @param bandTopY          top edge of the band's content area
     * @param bandWidth         width available to the children
     * @param bandContentHeight height of the band, used to seat non-TOP children
     * @param ctx               placement context the children append to
     */
    private void placeRowBandInFixedSlot(DocumentNode node,
                                         List<DocumentNode> children,
                                         CompositeLayoutSpec layoutSpec,
                                         String semanticName,
                                         String path,
                                         int depth,
                                         double bandStartX,
                                         double bandTopY,
                                         double bandWidth,
                                         double bandContentHeight,
                                         PlacementContext ctx) {
        if (children.isEmpty()) {
            return;
        }
        PrepareContext prepareContext = ctx.prepareContext();
        RowSlots.SlotLayout slotLayout = RowSlots.resolveLayout(
                node, children, layoutSpec, bandWidth, prepareContext, semanticName);
        double[] slotWidths = slotLayout.widths();
        RowVerticalAlign verticalAlign = node instanceof RowNode rowNode
                ? rowNode.verticalAlign() : RowVerticalAlign.TOP;
        double cursorX = bandStartX + slotLayout.leading();

        for (int index = 0; index < children.size(); index++) {
            DocumentNode child = children.get(index);
            Margin childMargin = toMargin(child.margin());
            double slotWidth = slotWidths[index];
            // Whole slot, one margin subtraction — see the page-level row band.
            PreparedNode<DocumentNode> childPrepared =
                    prepareForRegionWidth(prepareContext, child, slotWidth);

            // Cross-axis seating, identical to the page-level row band: TOP
            // yields offset 0.0, so a TOP row places exactly where the plain
            // vertical walk used to put its first child.
            double verticalOffset = verticalAlign == RowVerticalAlign.TOP
                    ? 0.0
                    : (bandContentHeight - childMargin.vertical() - childPrepared.measureResult().height())
                      * (verticalAlign == RowVerticalAlign.CENTER ? 0.5 : 1.0);

            compileNodeInFixedSlot(
                    childPrepared,
                    path,
                    index,
                    depth + 1,
                    cursorX,
                    bandTopY - verticalOffset,
                    slotWidth,
                    FixedSlotKind.ROW_SLOT,
                    ctx);

            cursorX += slotWidth + layoutSpec.spacing()
                       + (index < children.size() - 1 ? slotLayout.extraGap() : 0.0);
        }
    }

    /**
     * Prepares a node for the region its <em>margin box</em> occupies.
     *
     * <p>Pass the whole region — the parent's content width, or a row slot — never
     * one the node's own margin has already been taken out of: the subtraction
     * happens here, in {@link #childAvailableWidth}. Pre-subtracting takes the
     * margin off twice and prepares the node narrower than
     * {@link NodeDefinitionSupport#measureRow} measured it, which is what the row
     * band's inner-height guard then rejects.</p>
     *
     * @param prepareContext measurement context
     * @param node           the node to prepare
     * @param regionWidth    width of the region the node's margin box sits in
     * @return the node prepared at the width {@link #childAvailableWidth} resolves for it
     */
    private PreparedNode<DocumentNode> prepareForRegionWidth(PrepareContext prepareContext,
                                                             DocumentNode node,
                                                             double regionWidth) {
        return prepareContext.prepare(node, BoxConstraints.natural(childAvailableWidth(regionWidth, node)));
    }

    /**
     * The width a node is both measured at and laid out inside: the region its
     * parent offers, less the node's own margin, narrowed to the node's declared
     * horizontal size constraint.
     *
     * <p>{@code regionWidth} is the region the node's <em>margin box</em> occupies,
     * and the margin comes off here — every caller passes a whole region, never one
     * it has already inset. This caps the width a node may occupy, which is what the
     * overflow guard in {@code compileNode} compares a measurement against. It is
     * deliberately NOT the number a fixed-width box seats its children in: a box's
     * children follow its measured width instead — see the {@code fixedWidth}
     * branches in {@code compileComposite} and {@code compileNodeInFixedSlot}.</p>
     *
     * <p>A natural {@code DocumentFlowWidth}, which every node carries unless it
     * opted in, resolves to the region width and leaves this exactly as it was.</p>
     *
     * @param regionWidth width of the region the node's margin box sits in
     * @param node        the node whose margin is removed
     * @return the width available to the node itself, never negative
     */
    private double childAvailableWidth(double regionWidth, DocumentNode node) {
        Margin margin = toMargin(node.margin());
        double available = Math.max(0.0, regionWidth - margin.horizontal());
        return node.flowWidth().resolve(available);
    }

    /**
     * Best-effort height a node consumes to place its first flow line: the top
     * reservation (margin-top + padding-top) plus the leading unit of the content
     * below it &mdash; the first child's leading unit for a vertical composite, the
     * first visual line for a paragraph, for a built-in list the first line of its
     * first item with the list's bottom margin, capped at that whole item, when a box
     * asks, and its whole first item when the lookahead asks or the list stands in a
     * keepWithNext run that opens the box and introduces a later child, or the whole
     * outer height for any other leaf or an atomic (row / stack) composite that cannot
     * split.
     *
     * <p>Used by the opt-in {@link DocumentNode#keepWithNext()} lookahead to decide
     * whether a heading would strand apart from the block it introduces, and by
     * {@code compileComposite} to decide whether a box moves to the next page with its
     * first unit. Either way the value gates a {@code newPage()} decision, not any
     * geometry.</p>
     *
     * @param node           the node whose first flow line is measured
     * @param regionWidth    the content-region width the node is measured at
     * @param prepareContext measurement context
     * @param pageInnerHeight the active page's inner height, used to tell a honoured
     *                        keep-together request from one the compiler will ignore
     * @param forBox         whether the box that opens with the node asks, to decide whether
     *                        it moves to the next page, rather than a {@code keepWithNext} run;
     *                        the two read a built-in list's leading unit differently
     * @return the height consumed down to the bottom of the node's first flow line,
     *         whether that unit is a node kept whole by its own request, and the leaf
     *         the unit ends in
     */
    private LeadingUnit leadingUnit(DocumentNode node, double regionWidth, PrepareContext prepareContext,
                                    double pageInnerHeight, boolean forBox) {
        Margin margin = toMargin(node.margin());
        Padding padding = toPadding(node.padding());
        PreparedNode<DocumentNode> prepared = prepareForRegionWidth(prepareContext, node, regionWidth);
        double topReservation = margin.top() + padding.top();

        // A node that asked to be kept whole has no first line to seam after: when
        // the request will actually be honoured, its whole outer height IS its
        // leading unit, because it relocates entire rather than splitting. Mirrors
        // the keepWhole test in compileNode — a node taller than the page has its
        // keep-together ignored and flows, so the first-slice estimate stays right
        // there. Without this a heading above a boxed callout is told "one line
        // fits", stays put, and is stranded when the whole box moves.
        double outerHeight = prepared.measureResult().height() + margin.vertical();
        if (node.keepTogether() && outerHeight <= pageInnerHeight + CAPACITY_TOLERANCE) {
            return LeadingUnit.of(outerHeight, true, null);
        }

        if (prepared.isComposite()) {
            CompositeLayoutSpec layoutSpec = prepared.requireCompositeLayout();
            @SuppressWarnings("unchecked")
            NodeDefinition<DocumentNode> definition = (NodeDefinition<DocumentNode>) registry.definitionFor(node);
            List<DocumentNode> children = PreparedChildren.of(node, prepared, definition);
            // A horizontal row or layer stack is atomic (never splits) and an empty
            // vertical box has no first line — the whole box is the leading unit.
            if (layoutSpec.axis() != CompositeLayoutSpec.Axis.VERTICAL || children.isEmpty()) {
                return LeadingUnit.of(prepared.measureResult().height() + margin.vertical(), false, null);
            }
            double availableWidth = childAvailableWidth(regionWidth, node);
            double innerRegionWidth = Math.max(0.0, availableWidth - padding.horizontal());
            // A keepWithNext run that opens the box and introduces a later child can move by
            // its own lookahead, which this unit does not see. If a list in the run were read
            // down to its first line, the box would stay behind when the run moves, so inside
            // such a run the list's whole first item is read, as before. A run that ends the box introduces
            // nothing and never moves by itself, so it is read as any other child.
            int runEnd = 0;
            while (runEnd < children.size() && children.get(runEnd).keepWithNext()) {
                runEnd++;
            }
            boolean opensWithIntroducingRun = runEnd > 0 && runEnd < children.size();
            LeadingUnit first = leadingUnit(children.get(0), innerRegionWidth, prepareContext, pageInnerHeight,
                                            forBox && !opensWithIntroducingRun);
            return new LeadingUnit(topReservation + first.height(), first.keptWhole(), first.leaf(),
                    topReservation + first.smallestHeight(), first.bottomInsets(), first.groupHeight());
        }

        // The leading unit of a splittable leaf is its first slice: a paragraph's
        // first visual line, a table's repeated header rows plus first body row, a
        // list's first item. An indivisible (atomic) leaf has no smaller unit, so
        // the default seam returns the whole content height and the block is kept
        // whole. Delegating keeps each node type's split granularity in its own
        // definition instead of special-casing types here.
        @SuppressWarnings("unchecked")
        NodeDefinition<DocumentNode> definition = (NodeDefinition<DocumentNode>) registry.definitionFor(node);
        // The leaf is the prepared node, which prepare can return as a copy: compileNode
        // asks about the node prepared at the width it places the leaf at, so where that
        // is this width both read one saved answer. A page break is placed without
        // asking, so it carries none.
        DocumentNode leaf = node instanceof PageBreakNode ? null : prepared.node();
        double firstSlice = definition.firstSliceHeight(prepared);
        // A built-in list whose first item does not fit the space left is cut between that
        // item's lines, as a paragraph is, so for the box that opens with it the unit is the
        // first line, with the list's bottom margin, which the split keeps free under its
        // first piece. Measured as the whole first item, the box moved although the split
        // would have started the list where it stood, and the list in a box went whole to
        // the next page where the same list outside one is cut. The unit never exceeds the
        // whole first item it was before, so a first item shorter than its first line and
        // that margin reads as it did. The keepWithNext lookahead still reads the whole
        // first item. Only the built-in definition is read this way, so no other
        // definition's prepared layout is taken for a list's.
        if (forBox && (definition.getClass() == ListDefinition.class
                       || definition.getClass() == ListItemBlocks.RowsDefinition.class)) {
            double firstLine = TextFlowSupport.listFirstLineHeight(prepared);
            if (!Double.isNaN(firstLine)) {
                firstSlice = Math.min(firstSlice, firstLine + margin.bottom());
            }
        }
        double height = topReservation + firstSlice;
        // A built-in table that opens with a rowSpan group its split moves whole: the
        // group is the first slice, and the header rows plus the first body row are what
        // is left of it if the group is cut. Only the built-in definition is read this
        // way, so no other definition's prepared layout is taken for a table's.
        double smallestHead = definition.getClass() == TableDefinition.class
                              ? NodeDefinitionSupport.tableSmallestHeadHeight(prepared)
                              : Double.NaN;
        if (Double.isNaN(smallestHead)) {
            return LeadingUnit.of(height, false, leaf);
        }
        double bottomInsets = margin.bottom() + padding.bottom();
        return new LeadingUnit(height, false, leaf, topReservation + smallestHead, bottomInsets,
                height + bottomInsets);
    }

    /**
     * Whether a {@code keepWithNext} run with something already above it on the page
     * moves to the next one, so that it shares a page with the leading unit of the
     * block it introduces.
     *
     * <p>The run moves when it and the unit fit a fresh page together but not the space
     * left. For a table that opens with a rowSpan group its split moves whole, the unit
     * is that group, and the table's bottom insets count too, as the split counts them.
     * When the run and the group do not fit one page together, the group is cut under
     * the run, so the run needs only the table's smallest head below it (its header rows
     * and first body row, with its bottom insets), and both have to fit a fresh page:</p>
     * <ul>
     *   <li>a group the table's split would not move, because with the table's own
     *       insets it is taller than a page, is cut wherever it starts, so the run moves
     *       only when that head does not fit under it here, as in 2.5.3 but counting the
     *       table's bottom insets, as the split does;</li>
     *   <li>a group a page could hold by itself moves the run to a fresh page whenever
     *       something other than blank space (boxes' opening insets, the spacing between
     *       children) stands above it, so that as much of the group as possible stays
     *       together under it. With only blank space above, the run moves only when that
     *       head does not fit under it here: moving would gain little and leave the
     *       boxes around it behind.</li>
     * </ul>
     *
     * @param run        the run's height, with its members' margins and the spacing after each
     * @param introduced the leading unit of the block after the run
     * @param state      the current page-flow state
     * @return whether to start a new page before the run
     */
    private boolean keepWithNextMoves(double run, LeadingUnit introduced, CompilerState state) {
        double page = state.activeInnerHeight();
        double withUnit = run + introduced.height() + introduced.bottomInsets();
        // Relocate only when the run + first line genuinely fits on a fresh page (EPS,
        // not CAPACITY_TOLERANCE): a run that would still overflow the next page by a
        // hair should stay put rather than strand there and waste this page too.
        if (withUnit <= page + EPS || !introduced.opensWithSpanGroup()) {
            return withUnit > state.remainingHeight() + EPS && withUnit <= page + EPS;
        }
        double withSmallestHead = run + introduced.smallestHeight() + introduced.bottomInsets();
        if (withSmallestHead > page + EPS) {
            return false;
        }
        if (introduced.groupHeight() > page + EPS) {
            return withSmallestHead > state.remainingHeight() + EPS;
        }
        return !state.atTopOfPage() || withSmallestHead > state.remainingHeight() + EPS;
    }

    /**
     * Whether a box's leading unit fits the page that bounds it, the page
     * {@code compileComposite} compares it with. A unit kept whole is measured
     * against this page, as the keep-together rule measures it. The first slice of a
     * leaf that can split is measured against this page too; any other unit against
     * the next page, where an atomic unit lands. The leaf's pagination policy is asked
     * only when the two pages give different answers.
     *
     * @param unit  the box's leading unit, which does not fit the space left
     * @param state the current page-flow state
     * @return whether the unit fits the page that bounds it
     */
    private boolean leadingUnitFitsItsPage(LeadingUnit unit, CompilerState state) {
        boolean fitsCurrentPage = unit.height() <= state.activeInnerHeight() + CAPACITY_TOLERANCE;
        if (unit.keptWhole()) {
            return fitsCurrentPage;
        }
        boolean fitsNextPage =
                unit.height() <= state.innerHeightForPage(state.pageIndex + 1) + CAPACITY_TOLERANCE;
        if (fitsCurrentPage == fitsNextPage || unit.leaf() == null) {
            return fitsNextPage;
        }
        return canSplit(unit.leaf(), state) ? fitsCurrentPage : fitsNextPage;
    }

    /**
     * Whether a leaf's definition places it as a block that can split. The answer is
     * saved by node identity for this pass, so the box bound and {@code compileNode}
     * ask the definition once between them about the same node object.
     */
    private boolean canSplit(DocumentNode leaf, CompilerState state) {
        return state.splittableLeaves.computeIfAbsent(leaf, node -> {
            @SuppressWarnings("unchecked")
            NodeDefinition<DocumentNode> definition =
                    (NodeDefinition<DocumentNode>) registry.definitionFor(node);
            return definition.paginationPolicy(node) == PaginationPolicy.SPLITTABLE;
        });
    }

    /**
     * A node's leading unit: the height it takes to place its first flow line, whether
     * that unit is a node kept whole by its own keep-together request, which moves by
     * the keep-together rule rather than by the next page's capacity, and the leaf the
     * unit ends in, as prepared at the width the unit was measured at. The leaf is
     * {@code null} for a unit kept whole, a row, a layer stack, an empty box and a page
     * break, none of which the box asks about.
     *
     * <p>Where the unit ends in a built-in table whose split moves a rowSpan group whole
     * and that opens with one, {@code smallestHeight} is the same unit with the table's
     * header rows and first body row in place of the group, {@code bottomInsets} the
     * table's bottom margin and padding, and {@code groupHeight} the group with the
     * table's own insets, without any enclosing box's, the height the split compares with
     * a page. Otherwise {@code smallestHeight} equals {@code height}, {@code bottomInsets}
     * is zero and {@code groupHeight} is not read.</p>
     */
    private record LeadingUnit(double height, boolean keptWhole, DocumentNode leaf,
                               double smallestHeight, double bottomInsets, double groupHeight) {

        static LeadingUnit of(double height, boolean keptWhole, DocumentNode leaf) {
            return new LeadingUnit(height, keptWhole, leaf, height, 0.0, height);
        }

        /** Whether the unit is a table's rowSpan group that the table's split moves whole. */
        boolean opensWithSpanGroup() {
            return smallestHeight < height;
        }

        /**
         * Whether the unit is such a group and the table's smallest head, with the table's
         * bottom insets, fits the space left: the group can be cut here.
         */
        boolean smallestHeadFits(CompilerState state) {
            return opensWithSpanGroup() && smallestHeight + bottomInsets <= state.remainingHeight() + EPS;
        }
    }

    private void addPlacedFragments(List<LayoutFragment> emitted,
                                    FragmentPlacement placement,
                                    List<PlacedFragment> fragments) {
        fragments.addAll(CompositeDecoration.toPlacedFragments(emitted, placement));
    }


    private String pathFor(DocumentNode node, String parentPath, int childIndex) {
        String base = semanticName(node);
        if (base == null || base.isBlank()) {
            base = node.nodeKind();
        }
        String segment = base.trim()
                                 .replace('\\', '_')
                                 .replace('/', '_') + "[" + childIndex + "]";
        return parentPath == null ? segment : parentPath + "/" + segment;
    }

    private String semanticName(DocumentNode node) {
        if (node.name() == null || node.name().isBlank()) {
            return null;
        }
        return node.name().trim();
    }

    /**
     * Admits a non-splitting block — a horizontal row band, a layer stack, or an
     * atomic leaf — onto the page: picks the page it lands on, refuses a block
     * taller than that page's content height, and marks the landing page touched.
     * A deferred refusal ({@link CapacityRefusals}) does not change the page the
     * block lands on: it is placed there, past the page's bottom.
     *
     * <p>The landing page is the current one when the block fits the remaining
     * height or nothing has been placed on the page yet, otherwise the next page.
     * The capacity check reads the landing page, not the current one: with
     * per-page margins the two can differ, and a block checked against the page it
     * leaves would overflow the shorter page it moves to.</p>
     *
     * @param outerHeight the block's outer (margin-box) height
     * @param path        the block's layout path, for the too-large error message
     * @param state       the compiler cursor (mutated: may advance to a new page)
     * @throws AtomicNodeTooLargeException if the block cannot fit on the page it lands on
     *                                     and the compile's refusals are strict
     */
    void admitAtomicBlock(double outerHeight, String path, CompilerState state) {
        boolean relocate = outerHeight > state.remainingHeight() + EPS && state.usedHeight > EPS;
        double landingPageHeight = state.innerHeightForPage(relocate ? state.pageIndex + 1 : state.pageIndex);
        if (outerHeight > landingPageHeight + CAPACITY_TOLERANCE) {
            state.capacityRefusals.refuse(path, outerHeight, landingPageHeight);
        }
        if (relocate) {
            state.newPage();
        }
        state.touchPage();
    }

    /**
     * Identifies the kind of fixed slot a child is being compiled into,
     * so the validator can distinguish "child of a horizontal row band"
     * (where a nested {@code Row} would create real composition conflict)
     * from "child of a {@link com.demcha.compose.document.node.LayerStackNode}
     * layer" (where a nested {@code Row} is a normal column-row inside an
     * already-fixed layer rectangle).
     *
     * <p>{@link #compileNodeInFixedSlot} takes the kind as a parameter
     * and propagates it down recursive calls so the validator can
     * relax just for STACK layer parents.</p>
     */
    private enum FixedSlotKind {
        /**
         * Child sits inside a horizontal row band (column of a row).
         */
        ROW_SLOT,
        /**
         * Child sits inside a {@link LayerStackNode} layer rectangle.
         */
        STACK_LAYER_SLOT,
        /**
         * Child sits inside a rectangle a primitive owns within its own
         * geometry — a composed {@code TableNode} cell. Like a stack layer,
         * the surrounding rectangle is already fixed, so a horizontal row
         * inside it is a normal column-row rather than a band competing with
         * a parent row.
         */
        FIXED_BOX_SLOT
    }

}

