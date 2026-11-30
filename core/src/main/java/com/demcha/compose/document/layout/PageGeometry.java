package com.demcha.compose.document.layout;

import com.demcha.compose.engine.components.style.Margin;

import java.util.List;
import java.util.Objects;

/**
 * Resolves page geometry (margin, inner width, inner height) as a function of the
 * page index, so the compiler can place content against a margin that varies from
 * page to page. Backed by the document-wide {@link LayoutCanvas} plus a list of
 * {@link PageMarginOverride}s; a page no override covers resolves to the canvas's
 * own margin.
 *
 * <p>Overrides are consulted in list order and the <em>last</em> one that covers a
 * page wins (mirroring the page-background layering rule). When the override list
 * is empty the resolver returns the canvas geometry unchanged for every page, so a
 * document with no per-page margins is laid out exactly as before.</p>
 *
 * @author Artem Demchyshyn
 * @since 1.9.0
 */
public final class PageGeometry {

    private final LayoutCanvas canvas;
    private final List<PageMarginOverride> overrides;

    private PageGeometry(LayoutCanvas canvas, List<PageMarginOverride> overrides) {
        this.canvas = Objects.requireNonNull(canvas, "canvas");
        this.overrides = List.copyOf(overrides);
    }

    /**
     * Creates a resolver for the given canvas and per-page overrides.
     *
     * @param canvas    the document-wide canvas (its margin is the fallback)
     * @param overrides per-page margin overrides; may be empty
     * @return a page-geometry resolver
     */
    public static PageGeometry of(LayoutCanvas canvas, List<PageMarginOverride> overrides) {
        return new PageGeometry(canvas, overrides == null ? List.of() : overrides);
    }

    /**
     * The margin to apply on the given page.
     *
     * @param pageIndex 0-based page index
     * @return the last covering override's margin, or the canvas margin
     */
    public Margin marginForPage(int pageIndex) {
        Margin resolved = canvas.margin();
        for (PageMarginOverride override : overrides) {
            if (override.coversPage(pageIndex)) {
                resolved = override.margin();
            }
        }
        return resolved;
    }

    /**
     * The content width on the given page (page width minus the page's horizontal margin).
     *
     * @param pageIndex 0-based page index
     * @return inner width, clamped to be non-negative
     */
    public double innerWidthForPage(int pageIndex) {
        return Math.max(0.0, canvas.width() - marginForPage(pageIndex).horizontal());
    }

    /**
     * The content height on the given page (page height minus the page's vertical margin).
     *
     * @param pageIndex 0-based page index
     * @return inner height, clamped to be non-negative
     */
    public double innerHeightForPage(int pageIndex) {
        return Math.max(0.0, canvas.height() - marginForPage(pageIndex).vertical());
    }

    /**
     * Whether every page has the same margin: each page the overrides cover, reached by
     * the document or not, and each page they leave to the canvas. It compares the
     * margins the pages end up with, not the overrides. An override that changes
     * nothing does not count, and neither does one that a later override covers
     * completely or one that gives every page the same new margin. All four sides have
     * to be equal numbers, without a tolerance; {@code -0.0} equals {@code 0.0}.
     *
     * @return {@code true} when no page's margin differs from the first page's
     */
    boolean hasUniformMargin() {
        // The margin can change only on a page where an override starts and on the page
        // after it ends. An end of Integer.MAX_VALUE is the end of the document, not a page.
        Margin first = marginForPage(0);
        for (PageMarginOverride override : overrides) {
            if (!sameSides(first, marginForPage(override.fromPageIndex()))) {
                return false;
            }
            int afterEnd = override.toPageIndexExclusive();
            if (afterEnd != Integer.MAX_VALUE && !sameSides(first, marginForPage(afterEnd))) {
                return false;
            }
        }
        return true;
    }

    /** Compares numbers: {@code Margin.equals} tells {@code -0.0} from {@code 0.0}. */
    private static boolean sameSides(Margin a, Margin b) {
        return a.top() == b.top() && a.right() == b.right()
               && a.bottom() == b.bottom() && a.left() == b.left();
    }

    /**
     * Equal to another resolver of the same canvas and overrides, as the layout graph that
     * carries it is equal to one laid out alike.
     */
    @Override
    public boolean equals(Object other) {
        return other instanceof PageGeometry geometry
               && canvas.equals(geometry.canvas) && overrides.equals(geometry.overrides);
    }

    @Override
    public int hashCode() {
        return Objects.hash(canvas, overrides);
    }

    @Override
    public String toString() {
        return "PageGeometry[canvas=" + canvas + ", overrides=" + overrides + "]";
    }
}
