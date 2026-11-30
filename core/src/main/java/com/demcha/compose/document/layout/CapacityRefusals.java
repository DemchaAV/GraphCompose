package com.demcha.compose.document.layout;

import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;

/**
 * Decides what one compile does when a block cannot fit the page it is placed on.
 *
 * <p>A strict instance throws at once. A deferring instance keeps the first refusal of
 * the compile and returns, and the caller then places the block on that page, past its
 * bottom. {@link DocumentLayoutResolver} uses a deferring instance for each pass of a
 * document laid out in several passes: the start pages and page numbers a pass works
 * with may not be settled yet, so a block can meet a page there that it does not meet
 * in the settled layout. Only the refusal of the last pass is thrown.</p>
 *
 * <p>Package-private — engine surface, not public API. One instance serves one compile.</p>
 *
 * @author Artem Demchyshyn
 */
final class CapacityRefusals {

    private final boolean deferring;
    private AtomicNodeTooLargeException first;

    private CapacityRefusals(boolean deferring) {
        this.deferring = deferring;
    }

    /** Refusals that are thrown where they happen. */
    static CapacityRefusals strict() {
        return new CapacityRefusals(false);
    }

    /** Refusals that are kept until {@link #throwIfRefused()}. */
    static CapacityRefusals deferring() {
        return new CapacityRefusals(true);
    }

    /**
     * Refuses a block that cannot fit the page it is placed on. Returns only when this
     * instance is deferring; the caller then places the block, or the rest of one that
     * was split, on that page in one piece.
     *
     * @param path        the block's layout path
     * @param outerHeight the outer (margin-box) height of the block or piece that does not fit
     * @param pageHeight  the content height of the page it is placed on
     * @throws AtomicNodeTooLargeException if this instance is strict
     */
    void refuse(String path, double outerHeight, double pageHeight) {
        if (first != null) {
            return;
        }
        // Built here even when it is thrown later, so its stack trace shows where the
        // block was placed.
        AtomicNodeTooLargeException refusal =
                AtomicNodeTooLargeException.forNode(path, outerHeight, pageHeight);
        if (!deferring) {
            throw refusal;
        }
        first = refusal;
    }

    /**
     * Throws the compile's first refusal, in layout order, if it kept one.
     *
     * @throws AtomicNodeTooLargeException the first refusal
     */
    void throwIfRefused() {
        if (first != null) {
            throw first;
        }
    }

    /**
     * The exception to throw when the compile itself failed: its first refusal, with the
     * failure added as suppressed, or the failure when it kept none. The refusal came
     * first, and a strict compile would have stopped there.
     *
     * @param failure what stopped the compile
     * @return the exception to throw
     */
    RuntimeException refusalOr(RuntimeException failure) {
        if (first == null) {
            return failure;
        }
        first.addSuppressed(failure);
        return first;
    }
}
