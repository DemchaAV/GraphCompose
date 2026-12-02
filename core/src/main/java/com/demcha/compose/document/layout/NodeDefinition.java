package com.demcha.compose.document.layout;

import com.demcha.compose.document.api.Beta;
import com.demcha.compose.document.node.DocumentNode;

import java.util.List;

/**
 * Prepare, split, and fragment emission contract for a semantic node type.
 *
 * <p><b>Extension SPI seam.</b> This interface is the deliberately-public
 * extension point inside the otherwise {@link com.demcha.compose.document.api.Internal
 * &#64;Internal} {@code document.layout} package: library users implementing
 * custom node types reach for it. The implementation contract — the
 * shape of {@link PrepareContext}, {@link FragmentContext},
 * {@link BoxConstraints}, {@link MeasureResult}, and friends — may
 * evolve in a minor release, with a one-minor deprecation window where
 * possible. See the
 * <a href="https://github.com/DemchaAV/GraphCompose/blob/develop/docs/api-stability.md">API stability policy</a>
 * § 1 (<em>Extension SPI</em> row) for the full contract.</p>
 *
 * @param <E> semantic node type
 * @since 1.0.0
 */
@Beta
public interface NodeDefinition<E extends DocumentNode> {

    /**
     * Returns the semantic node type handled by this definition.
     *
     * @return supported node type
     */
    Class<E> nodeType();

    /**
     * Prepares one semantic node for later measurement, pagination, and fragment emission.
     *
     * @param node        semantic node instance being compiled
     * @param ctx         preparation context with measurement services and caches
     * @param constraints available layout space for this compilation step
     * @return prepared node carrying measured dimensions and optional prepared layout data
     */
    PreparedNode<E> prepare(E node, PrepareContext ctx, BoxConstraints constraints);

    /**
     * Declares the pagination behavior for the supplied semantic node.
     *
     * <p>The compiler asks this about a node that {@code prepare} returned as a
     * leaf, at most once per node object in one compile: it keeps the answer by
     * node identity. A compile is one layout pass over the body, and a layout
     * can take more than one pass; each page's header or footer zone is a
     * compile of its own. It can ask before the node is placed. When a box's
     * first unit ends in a leaf, is not kept whole by a keep-together request,
     * and does not fit the space left on a page that already holds content,
     * the box asks about that leaf if the unit fits only one of this page and
     * the next. It asks about the leaf it finds when it prepares that unit at
     * its own width, and never about a box or a page break.
     * Placement may then place another object, place the leaf where it is not
     * asked about, or not place it in that pass. Examples: a copy
     * {@code prepare} returns at another width, a node that is a leaf at one
     * width and a box at another, a child that a box makes anew at each call,
     * the child of a box whose {@code prepare} returns a copy with new
     * children, a leaf in a box that is a column at one width and a row at
     * another, and a pass that a later error stops. The answer must therefore
     * depend only on the node, not on when or how often it is asked.</p>
     *
     * @param node semantic node instance
     * @return pagination policy used by the compiler
     */
    PaginationPolicy paginationPolicy(E node);

    /**
     * Splits a prepared node when the current page cannot fit it whole.
     *
     * @param prepared prepared node candidate
     * @param request  split request describing remaining page space
     * @return split head/tail result, or throws when the node does not support splitting
     * @throws UnsupportedOperationException when the definition does not implement splitting
     */
    default PreparedSplitResult<E> split(PreparedNode<E> prepared, SplitRequest request) {
        throw new UnsupportedOperationException("Node type does not support splitting: " + nodeType().getSimpleName());
    }

    /**
     * Returns semantic children visible to the compiler for composite layout.
     *
     * @param node semantic node instance
     * @return child nodes in canonical layout order
     */
    default List<DocumentNode> children(E node) {
        return node.children();
    }

    /**
     * Emits renderer-facing fragments for one fully placed semantic node.
     *
     * @param prepared  prepared node being emitted
     * @param ctx       fragment emission context
     * @param placement resolved placement for the node
     * @return immutable list of emitted layout fragments
     */
    List<LayoutFragment> emitFragments(PreparedNode<E> prepared, FragmentContext ctx, FragmentPlacement placement);

    /**
     * Emits renderer-facing overlay fragments that must appear <em>after</em>
     * a composite node's children. Default is empty.
     *
     * <p>Most node types do not need this hook — opening decorations
     * (backgrounds, borders, outlines) already render before children via
     * {@link #emitFragments(PreparedNode, FragmentContext, FragmentPlacement)}.
     * The overlay hook exists for paired begin/end markers such as the
     * graphics-state save/restore pair that
     * {@code ShapeContainerNode} uses to clip its layers to the outline:
     * the clip-begin fragment is emitted via {@code emitFragments} (so it
     * sits behind the children), and the matching clip-end fragment is
     * emitted here (so it sits after the children, restoring graphics
     * state on the same page).</p>
     *
     * @param prepared  prepared node being emitted
     * @param ctx       fragment emission context
     * @param placement resolved placement for the node
     * @return immutable list of overlay fragments, possibly empty
     */
    default List<LayoutFragment> emitOverlayFragments(PreparedNode<E> prepared,
                                                      FragmentContext ctx,
                                                      FragmentPlacement placement) {
        return List.of();
    }

    /**
     * Returns the height of the node's first indivisible pagination slice, as a
     * hint for the two page-break decisions described below. An overriding splittable
     * leaf returns the inner height of its first slice measured from the top of
     * its content region &mdash; a paragraph its first visual line, a table its
     * repeated header rows plus first body row, a list its first item &mdash;
     * excluding its outer margin and top reservation (margin-top + padding-top),
     * which the caller adds. The default returns the whole measured content
     * height, so an atomic leaf, which has no smaller unit, is kept whole.
     *
     * <p>Consumed by {@code LayoutCompiler} in two places: the opt-in
     * {@link com.demcha.compose.document.node.DocumentNode#keepWithNext()}
     * lookahead, so the heading stays with the start of its body rather than
     * the whole (possibly page-spanning) block, and the rule that moves a box
     * to the next page with its first unit when that unit does not fit the
     * space left. The value gates a page-break decision, never any geometry.
     * For a block that opens a box it decides whether the box moves, so an
     * estimate that differs from the real first slice can move a box that did
     * not need to move, or keep one that did. The default's whole content box
     * already includes the leaf's own padding, so the caller's added top
     * reservation slightly over-reserves for a padded atomic leaf, which only
     * makes an already-indivisible block a touch more eager to relocate.</p>
     *
     * @param prepared prepared node whose first slice is being measured
     * @return the first slice's height in points
     * @since 2.1.0
     */
    default double firstSliceHeight(PreparedNode<E> prepared) {
        return prepared.measureResult().height();
    }
}



