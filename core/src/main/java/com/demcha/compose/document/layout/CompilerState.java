package com.demcha.compose.document.layout;

import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.engine.components.style.Margin;

import java.util.IdentityHashMap;
import java.util.List;

import static com.demcha.compose.document.layout.NodeDefinitionSupport.EPS;

/**
 * Mutable bookkeeping for the page-flow path of {@link LayoutCompiler}: the
 * canvas the document is being placed on, the active page index, the height
 * already consumed on that page, and the highest page touched so far.
 *
 * <p>Lifted to a sibling class (Phase E.4) so {@link MutatingPlacementContext}
 * can hold and mutate the same state object that {@code LayoutCompiler} reads
 * from. Stays package-private — callers outside {@code document.layout} should
 * use {@link PlacementContext} for placement-strategy access.</p>
 *
 * <p>An optional {@link PageGeometry} lets the active margin / inner width /
 * inner height vary by page index. When it is {@code null} every accessor falls
 * back to the single canvas geometry, so a document with no per-page margins is
 * laid out exactly as before.</p>
 */
final class CompilerState {
    final LayoutCanvas canvas;
    private final PageGeometry geometry;
    /** What this compile does with a block that cannot fit its page; strict by default. */
    final CapacityRefusals capacityRefusals;
    int pageIndex;
    double usedHeight;
    int maxTouchedPage = -1;

    /**
     * Column bands published by rows during this compilation, by owner identity.
     *
     * <p>Local to one compile — a fresh state is built for every pass — so nothing survives
     * into another document, and identity is the key because two features that describe
     * their columns alike are still two features.</p>
     */
    private final IdentityHashMap<Object, List<ResolvedHorizontalBand>> bands = new IdentityHashMap<>();

    /**
     * Whether each leaf can split, as its definition's pagination policy answered, by node
     * identity: a box's bound can ask before the leaf is placed, and placing it reads the
     * same answer. Local to one compile, like the bands.
     */
    final IdentityHashMap<DocumentNode, Boolean> splittableLeaves = new IdentityHashMap<>();

    /**
     * The used height at the top of the current page that only blank space takes up:
     * boxes' opening insets (their top margin and padding) and the spacing between a
     * box's children. Nothing else has been placed above it on this page. Reset by
     * {@link #newPage()}. A {@code keepWithNext} run whose cursor is not below it stands
     * at the top of its page.
     */
    private double blankTopHeight;

    /**
     * The page a {@code keepWithNext} run that stands at the top of its page was placed
     * on, set just before the node it introduces is compiled and taken back as that node
     * starts; {@code -1} otherwise.
     */
    private int headingRunPage = -1;

    /**
     * The page whose end last cut a box's closing inset short ({@link #closeBottomSpace});
     * {@code -1} while there is none, again once negative closing insets on that page have
     * taken back all of {@link #cutShortHeight}, and after one on another page.
     */
    private int cutShortInsetPage = -1;

    /**
     * The closing insets closed on {@link #cutShortInsetPage} since the one its end cut
     * short, that one included, less what negative closing insets there took back: the
     * height those insets would take at the top of the next page if they opened it. Read
     * only while that page is set.
     */
    private double cutShortHeight;

    /** The key the next row to be compiled publishes under, set by the wrapper around it. */
    private Object expectedBandKey;

    CompilerState(LayoutCanvas canvas) {
        this(canvas, null);
    }

    CompilerState(LayoutCanvas canvas, PageGeometry geometry) {
        this(canvas, geometry, CapacityRefusals.strict());
    }

    CompilerState(LayoutCanvas canvas, PageGeometry geometry, CapacityRefusals capacityRefusals) {
        this.canvas = canvas;
        this.geometry = geometry;
        this.capacityRefusals = capacityRefusals;
    }

    /**
     * Announces that the row about to be compiled publishes its columns under this key.
     *
     * @param key the owner identity, from the wrapper
     */
    void expectBands(Object key) {
        this.expectedBandKey = key;
    }

    /**
     * The key set by a wrapper, cleared as it is read.
     *
     * @return the key, or null when this row is not published
     */
    Object takeExpectedBandKey() {
        Object key = expectedBandKey;
        expectedBandKey = null;
        return key;
    }

    /**
     * Records the columns a row resolved.
     *
     * @param key   the owner identity
     * @param slots the resolved columns, in order
     * @throws IllegalStateException if this key already published
     */
    void publishBands(Object key, List<ResolvedHorizontalBand> slots) {
        if (bands.containsKey(key)) {
            throw new IllegalStateException(
                    "Two rows publish their columns under one identity. A band identity names one row; "
                    + "give the second row an identity of its own.");
        }
        bands.put(key, List.copyOf(slots));
    }

    /**
     * The band a consumer asks for, or a refusal saying which part of the arrangement is wrong.
     *
     * @param key  the owner identity the consumer names
     * @param slot the column index
     * @param path the consumer's layout path, for the message
     * @return the resolved band
     * @throws IllegalStateException if nothing published, the slot does not exist, or it is empty
     */
    ResolvedHorizontalBand band(Object key, int slot, String path) {
        List<ResolvedHorizontalBand> published = bands.get(key);
        if (published == null) {
            throw new IllegalStateException("Node '" + path + "' lays out inside a column that was never "
                                            + "published. The row it names has to be laid out before it — an "
                                            + "earlier sibling, not a later one and not a parent.");
        }
        if (slot >= published.size()) {
            throw new IllegalStateException("Node '" + path + "' asks for column " + slot
                                            + " of a row that resolved " + published.size()
                                            + ". Columns are counted from zero.");
        }
        ResolvedHorizontalBand band = published.get(slot);
        if (band.width() <= EPS) {
            throw new IllegalStateException("Node '" + path + "' lays out inside column " + slot
                                            + ", which resolved to " + band.width()
                                            + "pt. There is nothing to lay out in — widen the column or "
                                            + "reduce what the row has to fit.");
        }
        return band;
    }

    /** Whether per-page geometry is active (a document with per-page margins). */
    boolean hasPageGeometry() {
        return geometry != null;
    }

    /** The margin of the page currently being placed on. */
    Margin activeMargin() {
        return geometry == null ? canvas.margin() : geometry.marginForPage(pageIndex);
    }

    /** The content height of the page currently being placed on. */
    double activeInnerHeight() {
        return geometry == null ? canvas.innerHeight() : geometry.innerHeightForPage(pageIndex);
    }

    /** The content height of a specific page (for fresh-page capacity checks). */
    double innerHeightForPage(int page) {
        return geometry == null ? canvas.innerHeight() : geometry.innerHeightForPage(page);
    }

    /** The content width of a specific page (for the per-page region width). */
    double innerWidthForPage(int page) {
        return geometry == null ? canvas.innerWidth() : geometry.innerWidthForPage(page);
    }

    /** The left margin of a specific page (for the per-page region x-origin). */
    double marginLeftForPage(int page) {
        return geometry == null ? canvas.margin().left() : geometry.marginForPage(page).left();
    }

    double remainingHeight() {
        return Math.max(0.0, activeInnerHeight() - usedHeight);
    }

    double pageTop() {
        return canvas.height() - activeMargin().top();
    }

    void newPage() {
        pageIndex++;
        usedHeight = 0.0;
        blankTopHeight = 0.0;
        touchPage();
    }

    /** Whether nothing but blank space stands above the cursor on this page. */
    boolean atTopOfPage() {
        return usedHeight <= blankTopHeight + EPS;
    }

    /**
     * Advances the flow by blank space, a box's opening inset or the spacing between
     * its children, as {@link #advanceSpace} does. Where nothing but blank space stood
     * above it, or where the space opens a page, the cursor still stands at the top of
     * its page afterwards.
     */
    void advanceBlankSpace(double amount) {
        boolean atTop = atTopOfPage();
        int page = pageIndex;
        advanceSpace(amount);
        if (atTop || pageIndex != page) {
            blankTopHeight = usedHeight;
        }
    }

    /**
     * Marks the node about to be compiled as introduced by a {@code keepWithNext} run on
     * {@code page} standing at the top of that page: the node after the run, or the
     * first child of a box that is.
     */
    void introducedByHeadingRun(int page) {
        headingRunPage = page;
    }

    /**
     * Whether the node now being compiled is introduced by a {@code keepWithNext} run
     * that stands at the top of this page. The mark is cleared as it is read, so it
     * reaches only the node compiled right after it was set.
     */
    boolean takeIntroducedByHeadingRun() {
        boolean introduced = headingRunPage == pageIndex;
        headingRunPage = -1;
        return introduced;
    }

    void touchPage() {
        maxTouchedPage = Math.max(maxTouchedPage, pageIndex);
    }

    /**
     * Whether the cursor stands at the top of an empty page that directly follows a page
     * whose end cut a box's closing inset short, and the page after this one is taller.
     * The rest of that inset would have gone at the top of this page. A block that can
     * split and is refused here passes this page over, leaving it empty, and moves on to
     * the taller page after it ({@link SplittableLeafCompiler}); any other block is
     * refused as before.
     */
    boolean followsCutShortInset() {
        return cutShortInsetPage >= 0
               && pageIndex == cutShortInsetPage + 1
               && usedHeight <= EPS
               && innerHeightForPage(pageIndex + 1) > activeInnerHeight() + EPS;
    }

    /**
     * Advances the flow by {@code amount}, spilling to a fresh page first when the
     * amount does not fit in the remaining height (and the page has already been
     * used). A non-positive amount is dropped. The advance never takes the used height
     * past the active page's content height. A block placed within the capacity
     * tolerance or after a deferred refusal can leave it there; the next positive
     * advance then opens a page.
     */
    void advanceSpace(double amount) {
        if (amount <= EPS) {
            return;
        }
        if (amount > remainingHeight() + EPS && usedHeight > EPS) {
            newPage();
        }
        touchPage();
        usedHeight = Math.min(activeInnerHeight(), usedHeight + amount);
    }

    /**
     * Closes out a composite's bottom edge. A positive bottom inset advances the
     * flow on the page the composite ends on and stops at that page's end: unlike
     * {@link #advanceSpace} it never opens a page of its own, because a page holding
     * nothing but the inset of a box that ended on the page before is an empty page.
     * The following sibling then starts on the next page as it would after any full
     * page. A NEGATIVE inset (a negative bottom margin) pulls the following
     * sibling up — symmetric with a negative top margin, which already offsets via
     * {@code placementTopY}. The plain {@link #advanceSpace} drops a non-positive
     * amount, so the closing edge needs this dedicated path. The top-of-node
     * reservation deliberately stays on {@link #advanceSpace} so a negative top
     * margin keeps its existing flow behaviour; only the closing edge gains the
     * pull-up. The cursor never drops below the page top. An inset the page end cuts
     * short is remembered for {@link #followsCutShortInset}, whole, and the insets of boxes
     * that close after it on that page add up with it. A pull-up on that page takes from
     * them, and one that takes all of them, or one on another page, forgets the cut.
     */
    void closeBottomSpace(double amount) {
        if (amount >= EPS) {
            touchPage();
            if (cutShortInsetPage == pageIndex) {
                cutShortHeight += amount;
            } else if (amount > remainingHeight() + EPS) {
                cutShortInsetPage = pageIndex;
                cutShortHeight = amount;
            }
            usedHeight = Math.max(usedHeight, Math.min(activeInnerHeight(), usedHeight + amount));
        } else if (amount <= -EPS) {
            touchPage();
            usedHeight = Math.max(0.0, usedHeight + amount);
            cutShortHeight += amount;
            if (cutShortInsetPage != pageIndex || cutShortHeight <= EPS) {
                cutShortInsetPage = -1;
            }
        }
    }
}
