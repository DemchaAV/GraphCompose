package com.demcha.compose.document.layout;

import com.demcha.compose.document.layout.payloads.ListItemSpec;
import com.demcha.compose.document.layout.payloads.MarkerContentItem;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.ListItem;
import com.demcha.compose.document.node.ListNode;
import com.demcha.compose.document.style.DocumentInsets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static com.demcha.compose.document.layout.DocumentNodeAdapters.toTextStyle;
import static com.demcha.compose.document.layout.NodeDefinitionSupport.measureComposite;
import static com.demcha.compose.document.layout.NodeDefinitionSupport.toPadding;

/**
 * Lays out a list whose items hold {@linkplain ListItem#blocks() blocks}.
 *
 * <p>A list without blocks is one leaf: every item is a paragraph the list
 * places, splits and emits itself. Blocks are whole nodes — paragraphs, tables,
 * images, a list of their own — with their own measurement and their own
 * pagination, so a list that holds them is prepared as a vertical composite
 * instead, whose children are the list cut into pieces at every item that holds
 * blocks:</p>
 *
 * <ul>
 *   <li><b>rows</b> ({@link Rows}) — a run of consecutive items laid out as the
 *       leaf list lays them out, ending with an item that holds blocks;</li>
 *   <li><b>blocks</b> ({@link Blocks}) — that item's blocks, in a column inset to
 *       where the item's text starts.</li>
 * </ul>
 *
 * <p>An item's lead content therefore comes first, then its blocks, then its
 * sub-items, which start the next run of rows. The compiler places the pieces as
 * it places any column's children, so the list splits across pages between them
 * and inside them — a run of rows between its items or inside one, as the leaf
 * list does, and a block as that block splits or moves on its own. The list's
 * padding and margin are the composite's: its top padding opens the first page,
 * its bottom padding closes the last.</p>
 *
 * <h2>Where a block sits</h2>
 * <p>Under {@link ListItemLayout#MARKER_CONTENT} a block starts at the item's
 * {@code contentX} — the x every line of the item's text shares, past the
 * marker column, which is the shared column of a numbered or task item — and is
 * as wide as the row less that. The geometry is resolved once for the whole
 * list, so every run of rows keeps the depth offsets and shared columns the leaf
 * list would have given it. Under {@link ListItemLayout#LEGACY_PREFIX} the marker
 * is characters at the front of the item's text, so a block starts where that
 * text starts on the item's first line: past the depth indent and the marker,
 * measured in the list's text style.</p>
 *
 * <h2>Spacing</h2>
 * <p>The list's {@code itemSpacing} separates every piece of the column: the
 * lead from the first block, one block from the next, the last block from the
 * next item. A block's own margin is added to it, as in any column.</p>
 *
 * <h2>Items whose lead draws nothing</h2>
 * <p>An item with blocks keeps its row even when its lead is empty: a visible
 * marker stands on a row of its own above the blocks, as a marker-only item
 * already does. A marker that sat on the first block's first line could not be
 * drawn for a block that is not text, such as a table or an image. The legacy
 * layout keeps no empty row, as it keeps none for an item without blocks: an
 * item there that draws nothing has its blocks follow the row above.</p>
 *
 * <h2>Blocks wider than the column</h2>
 * <p>A block is laid out in the item's column as in any column that narrow: one
 * that takes the width it is given wraps to it, and one of a fixed width that
 * does not fit, such as a table of fixed columns, is refused as it is in a
 * padded section.</p>
 *
 * <p>A {@link ListNode} among an item's blocks is a list of its own, numbered
 * from its own start; a sub-list of the same list belongs in the item's
 * {@code children}.</p>
 *
 * @author Artem Demchyshyn
 */
final class ListItemBlocks {

    private ListItemBlocks() {
    }

    /**
     * Whether any item of a list, at any depth, holds blocks — the one check a
     * list without blocks pays. A flat list has no items that could.
     *
     * @param node the list
     * @return {@code true} when the list is laid out by this class
     */
    static boolean holdsBlocks(ListNode node) {
        return holdsBlocks(node.nestedItems());
    }

    private static boolean holdsBlocks(List<ListItem> items) {
        for (ListItem item : items) {
            if (item.hasBlocks() || holdsBlocks(item.children())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Prepares a list whose items hold blocks as a vertical composite of rows and
     * blocks pieces.
     *
     * @param node        the list
     * @param ctx         prepare-phase context
     * @param constraints the list's constraints
     * @return the prepared composite, its pieces carried in its layout payload
     */
    static PreparedNode<ListNode> prepare(ListNode node, PrepareContext ctx, BoxConstraints constraints) {
        double rowWidth = Math.max(0.0, constraints.availableWidth() - node.padding().horizontal());
        List<DocumentNode> pieces = switch (ListItemLayout.of(node)) {
            case MARKER_CONTENT -> markerContentPieces(node, rowWidth, ctx);
            case LEGACY_PREFIX -> legacyPieces(node, ctx);
        };
        return PreparedNode.composite(
                node,
                measureComposite(pieces, node.itemSpacing(), toPadding(node.padding()), ctx, constraints,
                        node.flowWidth()),
                new PreparedChildren(pieces),
                new CompositeLayoutSpec(node.itemSpacing()));
    }

    private static List<DocumentNode> markerContentPieces(ListNode node, double rowWidth, PrepareContext ctx) {
        List<List<DocumentNode>> blocks = new ArrayList<>();
        List<ListItemSpec> specs = ListItemNormalizer.normalize(node, blocks);
        List<MarkerContentItem> geometry = TextFlowSupport.resolveMarkerGeometry(specs, node, rowWidth, ctx);
        ListNode rowsList = rowsList(node);
        List<DocumentNode> pieces = new ArrayList<>();
        int from = 0;
        for (int row = 0; row < geometry.size(); row++) {
            if (blocks.get(row).isEmpty()) {
                continue;
            }
            pieces.add(new Rows(rowsList, geometry.subList(from, row + 1)));
            pieces.add(new Blocks(geometry.get(row).contentX(), node.itemSpacing(), blocks.get(row)));
            from = row + 1;
        }
        if (from < geometry.size()) {
            pieces.add(new Rows(rowsList, geometry.subList(from, geometry.size())));
        }
        return List.copyOf(pieces);
    }

    private static List<DocumentNode> legacyPieces(ListNode node, PrepareContext ctx) {
        List<String> labels = new ArrayList<>();
        List<List<DocumentNode>> blocks = new ArrayList<>();
        List<String> prefixes = new ArrayList<>();
        TextFlowSupport.flattenLegacyRows(node, labels, blocks, prefixes);
        List<DocumentNode> pieces = new ArrayList<>();
        int from = 0;
        for (int row = 0; row < labels.size(); row++) {
            if (blocks.get(row).isEmpty()) {
                continue;
            }
            pieces.add(new Rows(legacyRowsList(node, labels.subList(from, row + 1)), List.of()));
            double inset = Math.max(0.0,
                    ctx.textMeasurement().textWidth(toTextStyle(node.textStyle()), prefixes.get(row)));
            pieces.add(new Blocks(inset, node.itemSpacing(), blocks.get(row)));
            from = row + 1;
        }
        if (from < labels.size()) {
            pieces.add(new Rows(legacyRowsList(node, labels.subList(from, labels.size())), List.of()));
        }
        return List.copyOf(pieces);
    }

    /**
     * The list a run of marker/content rows is laid out as: the authored list's
     * style and spacing without its insets, which the composite owns.
     */
    private static ListNode rowsList(ListNode node) {
        return new ListNode(
                "",
                List.of(),
                List.of(),
                node.marker(),
                node.textStyle(),
                node.align(),
                node.lineSpacing(),
                node.itemSpacing(),
                node.continuationIndent(),
                node.normalizeMarkers(),
                DocumentInsets.zero(),
                DocumentInsets.zero(),
                node.hangingIndent(),
                node.markerGap());
    }

    private static ListNode legacyRowsList(ListNode node, List<String> labels) {
        return TextFlowSupport.flatLegacyList(node, "", List.copyOf(labels),
                DocumentInsets.zero(), DocumentInsets.zero());
    }

    /**
     * A run of a list's items, laid out as the leaf list lays them out.
     *
     * <p>Under marker/content it carries the rows' geometry as the whole list
     * resolved it, and only the content width is taken again from the width the
     * run is prepared at. Under the legacy layout {@code list} is the flat list of
     * the run's flattened labels, and {@code rows} is empty.</p>
     *
     * @param list the list the rows are laid out as, with no insets
     * @param rows the rows' resolved geometry; empty under the legacy layout, and in
     *             a piece split off a run, which is placed as split and never
     *             prepared again
     */
    record Rows(ListNode list, List<MarkerContentItem> rows) implements DocumentNode {

        Rows {
            Objects.requireNonNull(list, "list");
            rows = List.copyOf(rows);
        }

        @Override
        public String name() {
            return "";
        }

        @Override
        public String nodeKind() {
            return "ListItemRows";
        }

        @Override
        public DocumentInsets margin() {
            return list.margin();
        }

        @Override
        public DocumentInsets padding() {
            return list.padding();
        }
    }

    /**
     * One item's blocks, in a column whose left padding is the x the item's text
     * starts at.
     *
     * @param inset   the item's content x, from the row's start
     * @param spacing the space between two blocks
     * @param blocks  the blocks, in order
     */
    record Blocks(double inset, double spacing, List<DocumentNode> blocks) implements DocumentNode {

        Blocks {
            blocks = List.copyOf(blocks);
        }

        @Override
        public String name() {
            return "";
        }

        @Override
        public String nodeKind() {
            return "ListItemBlocks";
        }

        @Override
        public DocumentInsets padding() {
            return new DocumentInsets(0.0, 0.0, 0.0, inset);
        }

        @Override
        public List<DocumentNode> children() {
            return blocks;
        }
    }

    /**
     * Places a run of rows: prepares it as a leaf list and hands its split, emit
     * and first slice to the leaf list's own.
     */
    static final class RowsDefinition implements NodeDefinition<Rows> {

        @Override
        public Class<Rows> nodeType() {
            return Rows.class;
        }

        @Override
        public PreparedNode<Rows> prepare(Rows node, PrepareContext ctx, BoxConstraints constraints) {
            PreparedNode<ListNode> leaf = node.rows().isEmpty()
                    ? TextFlowSupport.prepareList(node.list(), ctx, constraints)
                    : TextFlowSupport.prepareMarkerContentRows(
                            node.list(), atWidth(node.rows(), constraints.availableWidth()),
                            constraints.availableWidth(), ctx);
            return new PreparedNode<>(node, leaf.measureResult(), leaf.preparedLayout(), Optional.empty());
        }

        @Override
        public PaginationPolicy paginationPolicy(Rows node) {
            return PaginationPolicy.SPLITTABLE;
        }

        @Override
        public PreparedSplitResult<Rows> split(PreparedNode<Rows> prepared, SplitRequest request) {
            PreparedNode<ListNode> list = asList(prepared);
            PreparedSplitResult<ListNode> split = TextFlowSupport.splitList(list, request);
            return new PreparedSplitResult<>(asRows(split.head(), list, prepared), asRows(split.tail(), list, prepared));
        }

        @Override
        public List<LayoutFragment> emitFragments(PreparedNode<Rows> prepared,
                                                  FragmentContext ctx,
                                                  FragmentPlacement placement) {
            return TextFlowSupport.emitListFragments(asList(prepared), placement);
        }

        @Override
        public double firstSliceHeight(PreparedNode<Rows> prepared) {
            return TextFlowSupport.listFirstSliceHeight(asList(prepared));
        }

        /**
         * The rows' geometry with each content width taken from {@code width},
         * as {@link ListMarkerGeometry} takes it; the rows themselves where it is
         * the width they were resolved at.
         */
        private static List<MarkerContentItem> atWidth(List<MarkerContentItem> rows, double width) {
            List<MarkerContentItem> out = null;
            for (int index = 0; index < rows.size(); index++) {
                MarkerContentItem row = rows.get(index);
                double contentWidth = Math.max(ParagraphWrapping.MIN_TEXT_WIDTH, width - row.contentX());
                if (out == null && contentWidth == row.contentWidth()) {
                    continue;
                }
                if (out == null) {
                    out = new ArrayList<>(rows.subList(0, index));
                }
                out.add(new MarkerContentItem(row.spec(), row.markerX(), row.measuredMarkerWidth(),
                        row.markerColumnWidth(), row.markerGap(), row.contentX(), contentWidth,
                        row.markerSpans()));
            }
            return out == null ? rows : out;
        }

        private static PreparedNode<ListNode> asList(PreparedNode<Rows> prepared) {
            return new PreparedNode<>(prepared.node().list(), prepared.measureResult(),
                    prepared.preparedLayout(), Optional.empty());
        }

        private static PreparedNode<Rows> asRows(PreparedNode<ListNode> piece,
                                                 PreparedNode<ListNode> whole,
                                                 PreparedNode<Rows> prepared) {
            if (piece == null) {
                return null;
            }
            if (piece == whole) {
                return prepared;
            }
            // A piece split off a run is placed as it was split, from its prepared layout, and
            // never prepared again: it may hold part of an item, which no geometry describes.
            return new PreparedNode<>(new Rows(piece.node(), List.of()), piece.measureResult(),
                    piece.preparedLayout(), Optional.empty());
        }
    }

    /**
     * Places one item's blocks: a vertical column inset by the item's content x,
     * which draws nothing of its own.
     */
    static final class BlocksDefinition implements NodeDefinition<Blocks> {

        @Override
        public Class<Blocks> nodeType() {
            return Blocks.class;
        }

        @Override
        public PreparedNode<Blocks> prepare(Blocks node, PrepareContext ctx, BoxConstraints constraints) {
            return PreparedNode.composite(
                    node,
                    measureComposite(node.blocks(), node.spacing(), toPadding(node.padding()), ctx, constraints,
                            node.flowWidth()),
                    new CompositeLayoutSpec(node.spacing()));
        }

        @Override
        public PaginationPolicy paginationPolicy(Blocks node) {
            return PaginationPolicy.ATOMIC;
        }

        @Override
        public List<DocumentNode> children(Blocks node) {
            return node.blocks();
        }

        @Override
        public List<LayoutFragment> emitFragments(PreparedNode<Blocks> prepared,
                                                  FragmentContext ctx,
                                                  FragmentPlacement placement) {
            return List.of();
        }
    }
}
