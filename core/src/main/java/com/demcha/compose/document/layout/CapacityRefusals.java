package com.demcha.compose.document.layout;

import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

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
 * <p>A table row taller than the page it opens is not refused by a document's layout
 * ({@link #forDocument()}, {@link #deferring()}): a table splits only between rows, and
 * the row is placed whole on that page, past its bottom, where a renderer cuts it at the
 * page edge. The compile reports each such row on the
 * {@code com.demcha.compose.engine.pagination} logger at WARN — the table's path, the
 * row's index, the outer height of the piece that holds it (its table's top insets
 * included) and the page, counted from 1 — a deferring one only for the pass whose
 * layout is returned, and only when that pass refuses nothing else
 * ({@link #reportTallTableRows()}). A strict instance
 * refuses the row's table as any other block: a page zone's band, which cannot run past
 * its bottom, compiles with one.</p>
 *
 * <p>Package-private — engine surface, not public API. One instance serves one compile.</p>
 *
 * @author Artem Demchyshyn
 */
final class CapacityRefusals {

    private static final Logger PAGINATION_LOG = LoggerFactory.getLogger("com.demcha.compose.engine.pagination");

    private final boolean deferring;
    private final boolean placesTallTableRows;
    private final List<TallTableRow> tallTableRows = new ArrayList<>();
    private AtomicNodeTooLargeException first;

    private CapacityRefusals(boolean deferring, boolean placesTallTableRows) {
        this.deferring = deferring;
        this.placesTallTableRows = placesTallTableRows;
    }

    /** Refusals that are thrown where they happen, a table row taller than its page included. */
    static CapacityRefusals strict() {
        return new CapacityRefusals(false, false);
    }

    /**
     * Refusals that are thrown where they happen, for a document laid out in one pass: a
     * table row taller than its page is placed and reported at once.
     */
    static CapacityRefusals forDocument() {
        return new CapacityRefusals(false, true);
    }

    /**
     * Refusals that are kept until {@link #throwIfRefused()}; a table row taller than its
     * page is placed, and reported by {@link #reportTallTableRows()}.
     */
    static CapacityRefusals deferring() {
        return new CapacityRefusals(true, true);
    }

    /**
     * Asks whether a table row taller than the empty page it opens is placed there whole,
     * past the page's bottom, instead of its table being refused. When it is, the row is
     * reported: at once, or by {@link #reportTallTableRows()} when this instance is
     * deferring.
     *
     * @param path        the table's layout path
     * @param row         the row's index in the table as authored, header rows included
     * @param outerHeight the outer height of the piece that holds the row alone
     * @param pageHeight  the content height of the page it opens
     * @param pageIndex   the zero-based index of that page
     * @return whether the caller places the row; {@code false} when this instance is strict,
     *         and the caller then refuses the table
     */
    boolean placeTallTableRow(String path, int row, double outerHeight, double pageHeight, int pageIndex) {
        if (!placesTallTableRows) {
            return false;
        }
        TallTableRow tallRow = new TallTableRow(path, row, outerHeight, pageHeight, pageIndex);
        if (deferring) {
            tallTableRows.add(tallRow);
        } else {
            tallRow.report();
        }
        return true;
    }

    /**
     * Reports the table rows taller than their page that this compile placed, when this
     * instance is deferring; called for the pass whose layout is returned, once
     * {@link #throwIfRefused()} has passed. An instance that is not deferring has reported
     * them already.
     */
    void reportTallTableRows() {
        tallTableRows.forEach(TallTableRow::report);
        tallTableRows.clear();
    }

    private record TallTableRow(String path, int row, double outerHeight, double pageHeight, int pageIndex) {
        void report() {
            PAGINATION_LOG.warn("pagination.table.rowTallerThanPage path={} row={} outerHeight={} pageCapacity={}"
                                + " page={}: a table splits only between rows, so the row is placed whole on"
                                + " that page and runs past its bottom margin; what runs past the page edge"
                                + " is cut off.",
                    path, row, outerHeight, pageHeight, pageIndex + 1);
        }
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
