package com.demcha.compose.document.layout.definitions;

import com.demcha.compose.document.layout.*;
import com.demcha.compose.document.node.ListNode;

import java.util.List;

import static com.demcha.compose.document.layout.TextFlowSupport.*;

/**
 * Layout definition for {@link ListNode}: lays out list items as a column of
 * paragraph fragments and emits a per-item fragment so individual items can
 * paginate independently. Delegates the heavy lifting to
 * {@link com.demcha.compose.document.layout.TextFlowSupport}.
 *
 * <p>A list whose items hold blocks prepares as a composite instead: its rows
 * and its items' blocks are laid out as children, and the list itself emits
 * no fragment.</p>
 *
 * @author Artem Demchyshyn
 */
public final class ListDefinition implements NodeDefinition<ListNode> {

    /**
     * Creates the list layout definition.
     */
    public ListDefinition() {
    }

    @Override
    public Class<ListNode> nodeType() {
        return ListNode.class;
    }

    @Override
    public PreparedNode<ListNode> prepare(ListNode node, PrepareContext ctx, BoxConstraints constraints) {
        return prepareList(node, ctx, constraints);
    }

    @Override
    public PaginationPolicy paginationPolicy(ListNode node) {
        return PaginationPolicy.SPLITTABLE;
    }

    @Override
    public PreparedSplitResult<ListNode> split(PreparedNode<ListNode> prepared, SplitRequest request) {
        return splitList(prepared, request);
    }

    @Override
    public List<LayoutFragment> emitFragments(PreparedNode<ListNode> prepared,
                                              FragmentContext ctx,
                                              FragmentPlacement placement) {
        // A list whose items hold blocks is a composite: its pieces emit the
        // rows and the blocks, and the list itself draws nothing.
        if (prepared.isComposite()) {
            return List.of();
        }
        return emitListFragments(prepared, placement);
    }

    @Override
    public double firstSliceHeight(PreparedNode<ListNode> prepared) {
        return listFirstSliceHeight(prepared);
    }
}
