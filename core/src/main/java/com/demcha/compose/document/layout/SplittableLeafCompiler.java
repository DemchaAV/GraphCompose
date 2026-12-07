package com.demcha.compose.document.layout;

import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.layout.definitions.TableDefinition;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.engine.components.style.Margin;
import com.demcha.compose.engine.components.style.Padding;

import java.util.List;

import static com.demcha.compose.document.layout.DocumentNodeAdapters.toMargin;
import static com.demcha.compose.document.layout.DocumentNodeAdapters.toPadding;

/**
 * Places a {@link com.demcha.compose.document.node.PaginationPolicy#SPLITTABLE}
 * leaf across pages. The leaf is measured, and while it does not fit in the
 * remaining page height it is split through its {@code NodeDefinition.split};
 * each piece is emitted on the page it lands on, advancing the page cursor as
 * needed, until the tail is exhausted. A single {@link PlacedNode} spanning the
 * first to the last touched page is recorded for the whole leaf.
 *
 * <p>A built-in table that a {@code keepWithNext} run standing at the top of the page introduces,
 * and whose split moves its first {@code rowSpan} group whole and so gives no head
 * there, is split a second time with that group cut after the last row that fits
 * ({@link NodeDefinitionSupport#withSpanGroupMoves}). Only the table's first piece is split
 * twice, and the rest of the table moves its later groups whole again.</p>
 *
 * <p>A piece with bottom padding whose split head an empty page would refuse is split once
 * more, asked for a little less than its units' height: the built-in list and paragraph
 * splits measure their units under the top padding only, and return the whole piece when
 * its units fit there but not together with the bottom padding. The second split ends the
 * piece one unit (item or line) earlier and sends the bottom padding on with the rest.
 * Only a piece that would otherwise be refused is split twice.</p>
 *
 * <p>A built-in table whose piece opens an empty page with a body row that does not fit
 * there ({@link NodeDefinitionSupport#splitAfterTallFirstRow}) gives that row alone as the
 * head, and the rest of the table goes on from the next page. Where the row is taller than
 * the page, the compile's refusals decide ({@link CapacityRefusals#placeTallTableRow}): a
 * document's layout places it whole, past the page's bottom, and reports it; a strict
 * compile refuses the table.</p>
 *
 * <p>Where an empty page cannot hold a piece, the leaf is refused. If the refusal is
 * deferred ({@link CapacityRefusals}), everything still unplaced goes on the page that
 * refused it in one piece, past its bottom.</p>
 *
 * <p>One empty page is an exception: the page directly after one whose end cut a box's
 * closing inset short, when the page after it is taller
 * ({@link CompilerState#followsCutShortInset}). The leaf moves on to that taller page, and
 * none of it is placed on the page it passes over. Nothing of the leaf can have been
 * placed there before: every piece that is placed sends the rest to a later page. A box
 * that opened on the page passed over, around the leaf, still starts there.</p>
 *
 * <p>The compiler cursor ({@link CompilerState}) is mutated as pages advance;
 * the caller owns the {@code nodes} / {@code fragments} lists this appends to.
 * Package-private — engine surface, not public API.</p>
 *
 * @author Artem Demchyshyn
 */
final class SplittableLeafCompiler {

    private static final double EPS = 1e-6;

    /**
     * How far short of a piece's units the second split asks: far above the splits'
     * {@code 1e-6} tolerance, so the last unit is left out, and far below any real unit.
     */
    private static final double SHORT_OF_LAST_UNIT = 1e-3;

    private SplittableLeafCompiler() {
        // Utility class, no instantiation.
    }

    /**
     * Compiles a splittable leaf, paginating it across as many pages as needed.
     *
     * @param prepared        the prepared leaf (measured at its region width)
     * @param definition      the leaf's node definition (supplies split + emit)
     * @param path            the leaf's layout path
     * @param semanticName    the leaf's semantic name
     * @param parentPath      the parent's layout path
     * @param childIndex      the leaf's index among its siblings
     * @param depth           the leaf's tree depth
     * @param regionX         the content region's left edge
     * @param availableWidth  the content width available to the leaf
     * @param introducedByHeadingRun whether the leaf follows a {@code keepWithNext} run that
     *                        stands at the top of this page, directly or as the first
     *                        block of the box the run introduces
     * @param ctx             the cursor + emission context (mutated as pages advance)
     * @throws AtomicNodeTooLargeException if a piece cannot fit on an empty page and the
     *                                     compile's refusals are strict
     */
    static void compile(PreparedNode<DocumentNode> prepared,
                        NodeDefinition<DocumentNode> definition,
                        String path,
                        String semanticName,
                        String parentPath,
                        int childIndex,
                        int depth,
                        double regionX,
                        double availableWidth,
                        boolean introducedByHeadingRun,
                        CompileContext ctx) {
        CompilerState state = ctx.state();
        PrepareContext prepareContext = ctx.prepareContext();
        FragmentContext fragmentContext = ctx.fragmentContext();
        List<PlacedNode> nodes = ctx.nodes();
        List<PlacedFragment> fragments = ctx.fragments();

        Margin originalMargin = toMargin(prepared.node().margin());
        Padding originalPadding = toPadding(prepared.node().padding());

        PreparedNode<DocumentNode> current = prepared;
        double firstPlacementX = Double.NaN;
        double firstPlacementY = Double.NaN;
        int startPage = -1;
        int endPage = -1;
        // Set by a deferred refusal: the rest is placed whole where it stands.
        boolean refused = false;

        while (current != null) {
            DocumentNode currentNode = current.node();
            Margin currentMargin = toMargin(currentNode.margin());
            Padding currentPadding = toPadding(currentNode.padding());
            MeasureResult pieceMeasure = current.measureResult();
            double pieceOuterHeight = pieceMeasure.height() + currentMargin.vertical();
            double fullPageOuterHeight = state.activeInnerHeight();

            if (refused || pieceOuterHeight <= state.remainingHeight() + EPS) {
                state.touchPage();
                if (startPage < 0) {
                    startPage = state.pageIndex;
                }
                double placementX = regionX + currentMargin.left();
                double placementY = state.pageTop() - state.usedHeight - currentMargin.top() - pieceMeasure.height();
                FragmentPlacement placement = new FragmentPlacement(
                        path,
                        parentPath,
                        childIndex,
                        depth,
                        state.pageIndex,
                        placementX,
                        placementY,
                        pieceMeasure.width(),
                        pieceMeasure.height(),
                        startPage,
                        state.pageIndex,
                        currentMargin,
                        currentPadding);
                fragments.addAll(CompositeDecoration.toPlacedFragments(
                        definition.emitFragments(current, fragmentContext, placement), placement));

                if (Double.isNaN(firstPlacementX)) {
                    firstPlacementX = placementX;
                    firstPlacementY = placementY;
                }
                endPage = state.pageIndex;
                state.usedHeight += pieceOuterHeight;
                current = null;
                continue;
            }

            double remainingBoxHeight = Math.max(0.0, state.remainingHeight() - currentMargin.vertical());
            if (remainingBoxHeight <= EPS && state.usedHeight > EPS) {
                state.newPage();
                continue;
            }

            SplitRequest splitRequest = new SplitRequest(
                    new BoxConstraints(availableWidth, remainingBoxHeight),
                    remainingBoxHeight,
                    Math.max(0.0, fullPageOuterHeight - currentMargin.vertical()),
                    prepareContext);
            PreparedSplitResult<DocumentNode> splitResult = definition.split(current, splitRequest);
            PreparedNode<DocumentNode> head = splitResult.head();
            PreparedNode<DocumentNode> tail = splitResult.tail();

            if (head == null && introducedByHeadingRun && current == prepared && state.usedHeight > EPS
                && definition.getClass() == TableDefinition.class) {
                // A built-in table whose first rowSpan group moves whole would leave the run
                // above it alone on this page. Its group is cut here instead, after the last
                // row that fits, and the rest of the table moves its later groups again.
                PreparedNode<DocumentNode> cutting = NodeDefinitionSupport.withSpanGroupMoves(current, false);
                if (cutting != null && cutting != current) {
                    PreparedSplitResult<DocumentNode> cut = definition.split(cutting, splitRequest);
                    if (cut.head() != null) {
                        head = cut.head();
                        tail = cut.tail();
                        PreparedNode<DocumentNode> moving =
                                tail == null ? null : NodeDefinitionSupport.withSpanGroupMoves(tail, true);
                        if (moving != null) {
                            tail = moving;
                        }
                    }
                }
            }

            // Set where the piece's first row is too tall for the empty page it opens and
            // is placed there whole, past the page's bottom if need be.
            boolean tallTableRow = false;
            if (head == null) {
                if (state.usedHeight > EPS || state.followsCutShortInset()) {
                    state.newPage();
                    continue;
                }
                PreparedSplitResult<DocumentNode> tallRow = definition.getClass() == TableDefinition.class
                        ? NodeDefinitionSupport.splitAfterTallFirstRow(current, splitRequest)
                        : null;
                if (tallRow == null || !placesTallRow(tallRow.head(), prepared, current, path, state)) {
                    state.capacityRefusals.refuse(path, pieceOuterHeight, fullPageOuterHeight);
                    refused = true;
                    continue;
                }
                head = tallRow.head();
                tail = tallRow.tail();
                tallTableRow = true;
            }
            if (tail != null && tail.equals(current)) {
                throw new IllegalStateException("Split did not make progress for node '" + path
                                                + "'. The node's NodeDefinition.split() returned the original input as the tail — "
                                                + "check the definition for an infinite split loop and ensure each split advances.");
            }

            if (!tallTableRow
                && outerHeight(head) > state.remainingHeight() + EPS
                && state.usedHeight <= EPS && !state.followsCutShortInset()) {
                // An empty page is about to refuse the piece. A split that measured its
                // units against the room under the piece's top padding can return them
                // all although they do not fit together with its bottom padding; asked
                // again for less than all of them, it ends the piece one unit earlier.
                PreparedSplitResult<DocumentNode> roomForBottomPadding = splitBeforeLastUnit(
                        definition, current, currentPadding, splitRequest, state.remainingHeight());
                if (roomForBottomPadding != null) {
                    head = roomForBottomPadding.head();
                    tail = roomForBottomPadding.tail();
                }
            }

            DocumentNode headNode = head.node();
            Margin headMargin = toMargin(headNode.margin());
            Padding headPadding = toPadding(headNode.padding());
            MeasureResult headMeasure = head.measureResult();
            double headOuterHeight = headMeasure.height() + headMargin.vertical();

            if (!tallTableRow && headOuterHeight > state.remainingHeight() + EPS) {
                if (state.usedHeight > EPS || state.followsCutShortInset()) {
                    state.newPage();
                    continue;
                }
                state.capacityRefusals.refuse(path, headOuterHeight, fullPageOuterHeight);
                refused = true;
                continue;
            }

            state.touchPage();
            if (startPage < 0) {
                startPage = state.pageIndex;
            }

            double placementX = regionX + headMargin.left();
            double placementY = state.pageTop() - state.usedHeight - headMargin.top() - headMeasure.height();
            FragmentPlacement placement = new FragmentPlacement(
                    path,
                    parentPath,
                    childIndex,
                    depth,
                    state.pageIndex,
                    placementX,
                    placementY,
                    headMeasure.width(),
                    headMeasure.height(),
                    startPage,
                    state.pageIndex,
                    headMargin,
                    headPadding);
            fragments.addAll(CompositeDecoration.toPlacedFragments(
                    definition.emitFragments(head, fragmentContext, placement), placement));

            if (Double.isNaN(firstPlacementX)) {
                firstPlacementX = placementX;
                firstPlacementY = placementY;
            }
            endPage = state.pageIndex;
            state.usedHeight += headOuterHeight;

            current = tail;
            if (current != null) {
                state.newPage();
            }
        }

        MeasureResult originalMeasure = prepared.measureResult();
        nodes.add(new PlacedNode(
                path,
                semanticName,
                prepared.node().nodeKind(),
                parentPath,
                childIndex,
                depth,
                depth,
                firstPlacementX,
                firstPlacementY,
                firstPlacementX,
                firstPlacementY,
                originalMeasure.width(),
                originalMeasure.height(),
                startPage,
                endPage,
                originalMeasure.width(),
                originalMeasure.height(),
                originalMargin,
                originalPadding));
    }

    /**
     * Splits a piece with bottom padding again, asking for a little less than the height
     * of everything above its bottom padding, so that a split measuring its units under the
     * top padding leaves out its last unit. The bottom padding goes with the tail, so the
     * head need not leave room for it. The smaller request no longer looks like an empty
     * page to a split that infers one from {@code remainingHeight >= pageInnerHeight}.
     *
     * @param pageRemainingHeight the page's remaining height, margins included
     * @return the new split, or {@code null} when the request would be no smaller than the
     *         first one (as for a piece without bottom padding), or when the new split gives
     *         no head, a head that still does not fit, or no progress
     */
    private static PreparedSplitResult<DocumentNode> splitBeforeLastUnit(
            NodeDefinition<DocumentNode> definition,
            PreparedNode<DocumentNode> current,
            Padding currentPadding,
            SplitRequest request,
            double pageRemainingHeight) {
        double aboveBottomPadding = current.measureResult().height() - currentPadding.bottom();
        double height = Math.max(0.0, aboveBottomPadding - SHORT_OF_LAST_UNIT);
        if (height >= request.remainingHeight()) {
            return null;
        }
        SplitRequest smaller = new SplitRequest(
                new BoxConstraints(request.constraints().availableWidth(), height),
                height,
                request.pageInnerHeight(),
                request.context());
        PreparedSplitResult<DocumentNode> split = definition.split(current, smaller);
        if (split.head() == null
            || outerHeight(split.head()) > pageRemainingHeight + EPS
            || current.equals(split.tail())) {
            return null;
        }
        return split;
    }

    /**
     * Whether the head that holds a table piece's first row alone, on the empty page
     * that cannot hold that row with the table's insets, is placed there. It is where it
     * fits: the split counted the table's bottom padding and margin, which the head of a
     * row that is not the piece's last does not carry, and the copy of the header rows,
     * which the head leaves out. Otherwise it is where the compile's refusals place a table row
     * past the page's bottom, and they report the row.
     *
     * @param head  the head holding the row
     * @param table the table as compiled, every row its own
     * @param piece the piece the head was split from
     * @param path  the table's layout path
     * @param state the compile's state on the empty page
     * @return whether the head is placed on this page
     */
    private static boolean placesTallRow(PreparedNode<DocumentNode> head,
                                         PreparedNode<DocumentNode> table,
                                         PreparedNode<DocumentNode> piece,
                                         String path,
                                         CompilerState state) {
        double headOuterHeight = outerHeight(head);
        if (headOuterHeight <= state.remainingHeight() + EPS) {
            return true;
        }
        int row = NodeDefinitionSupport.tableOwnRowCount(table) - NodeDefinitionSupport.tableOwnRowCount(piece);
        return state.capacityRefusals.placeTallTableRow(
                path, row, headOuterHeight, state.activeInnerHeight(), state.pageIndex);
    }

    private static double outerHeight(PreparedNode<DocumentNode> piece) {
        return piece.measureResult().height() + toMargin(piece.node().margin()).vertical();
    }
}
