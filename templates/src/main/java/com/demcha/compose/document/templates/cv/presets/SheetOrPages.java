package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.node.DocumentNode;

import java.util.List;
import java.util.function.Consumer;

/**
 * Composes a CV as the one sheet it was drawn as, and over several pages only when that sheet does
 * not fit.
 *
 * <p>Whether it fits is not worked out here but read from the layout: the sheet is composed as it
 * always was and laid out. A sheet that fits stays in the session together with its layout, and a
 * render takes that layout as it is unless something in the session is changed in between. A sheet
 * that does not fit is taken out again, and the CV is composed a second time, over pages.</p>
 *
 * <p>The layout is the whole session's, so what the caller already put there is laid out with the
 * sheet. What the caller changes afterwards, the page size, a margin or a footer that takes room
 * from the page, does not reach the decision.</p>
 *
 * <p>Whatever else is wrong with a document is not reported from here. A layout that fails for
 * another reason than a block too tall for its page, or fails over something the CV shares its
 * session with, leaves the sheet where it is. So do pages that fail for another reason, and pages
 * that cannot be laid out: the sheet takes their place again, and the render draws it or throws
 * what it has always thrown. A sheet that can be drawn also comes back when the pages turn out
 * another number than they were composed for. An {@link Error} is not held back, and can leave the
 * session without the CV or with a part of it.</p>
 *
 * <p>A layout that fails here leaves a {@code document.layout.failed} warning in the lifecycle log,
 * also when the document then renders: a CV composed over pages, or one whose font is registered
 * after it is composed.</p>
 */
final class SheetOrPages {

    private static final String REST_OF_THE_PAGE = "RestOfThePage";
    private static final int NOT_LAID_OUT = -1;

    private SheetOrPages() {
    }

    /** Adds a CV to the session over several pages. */
    @FunctionalInterface
    interface Pages {
        /**
         * Adds it.
         *
         * @param room what there is to compose on
         * @return the number of pages it was composed for, the one with the top among them
         */
        int compose(Room room);
    }

    /**
     * What there is to compose on, under the CV's top and on the page after it. The pages after
     * that one are not given.
     *
     * @param page      the page the top ends on, from zero, which is not the session's first when
     *                  the caller has put something before the CV
     * @param width     that page's width, between its own margins
     * @param firstPage the height that page has left under the top
     * @param nextPage  the height of the page after it, between its own margins
     */
    record Room(int page, double width, double firstPage, double nextPage) {
    }

    /**
     * Composes the CV one way or the other.
     *
     * <p>Page size and margins are set before this is called. Only what is added to the session's
     * roots is taken out again, so {@code sheet} adds nothing else.</p>
     *
     * @param document the session the preset composes into, with its page already set
     * @param sheet    adds the CV to the session as its one sheet
     * @param top      composes the page flow down to where the columns begin, its gaps included
     * @param pages    adds the CV to the session over several pages
     * @throws AtomicNodeTooLargeException from {@code pages}, when it finds a block that no page
     *                                     holds and no page holds the sheet's columns either; the
     *                                     session is then as it was before the call. A sheet that
     *                                     was laid out, over two pages, stays instead
     */
    static void compose(DocumentSession document, Runnable sheet, Consumer<PageFlowBuilder> top,
                        Pages pages) {
        List<DocumentNode> before = document.roots();
        sheet.run();
        boolean renders = false;
        try {
            if (isOnOnePage(document.layoutGraph(), before.size())) {
                return;
            }
            renders = true;
        } catch (AtomicNodeTooLargeException tooTall) {
            // The sheet's own columns, or something it shares the session with: the
            // room under its top tells which.
        } catch (RuntimeException other) {
            // Not a question of pages. The render meets it again and throws it.
            return;
        }
        List<DocumentNode> asOneSheet = document.roots();
        Room room;
        try {
            put(document, before);
            room = roomUnder(document, top);
        } catch (RuntimeException notTheColumns) {
            // Without the columns the session cannot be laid out either.
            put(document, asOneSheet);
            return;
        }
        put(document, before);
        int planned;
        try {
            planned = room.page() + pages.compose(room);
        } catch (AtomicNodeTooLargeException tooTall) {
            if (!renders) {
                put(document, before);
                throw tooTall;
            }
            // A CV can keep a margin at the top of a later page that columns moved there
            // whole do not have, and a block then be too tall for the pages only.
            put(document, asOneSheet);
            return;
        } catch (RuntimeException other) {
            put(document, asOneSheet);
            return;
        }
        // A later page can be narrower or shorter than the CV was planned for. Its columns are then
        // refused, or go on to one page more and leave their own page empty.
        int laidOut = pagesOf(document);
        if (laidOut == NOT_LAID_OUT || renders && laidOut != planned) {
            put(document, asOneSheet);
        }
    }

    /** The pages the session is laid out on. A render takes the same layout. */
    private static int pagesOf(DocumentSession document) {
        try {
            return document.layoutGraph().totalPages();
        } catch (RuntimeException notLaidOut) {
            return NOT_LAID_OUT;
        }
    }

    /** Whether everything drawn by the roots from this index on is on one page. */
    private static boolean isOnOnePage(LayoutGraph layout, int firstRoot) {
        if (layout.totalPages() <= 1) {
            return true;
        }
        List<String> roots = layout.nodes().stream()
                .filter(node -> node.parentPath() == null && node.childIndex() >= firstRoot)
                .map(PlacedNode::path)
                .toList();
        return layout.fragments().stream()
                .filter(fragment -> roots.stream().anyMatch(root -> isUnder(fragment, root)))
                .mapToInt(PlacedFragment::pageIndex)
                .distinct()
                .count() <= 1;
    }

    private static boolean isUnder(PlacedFragment fragment, String root) {
        return fragment.path().equals(root) || fragment.path().startsWith(root + "/");
    }

    /** What the page has left under the session's roots and the CV's top, and the next page's height. */
    private static Room roomUnder(DocumentSession document, Consumer<PageFlowBuilder> top) {
        // An empty box that no page holds stays under the top and is recorded down to the foot of
        // its page's content area, so its height is what the page has left, by that page's own
        // margins. One that the next page holds would move there, and a page can be without
        // margins, so the box is taller than the paper.
        float tallerThanAnyPage = (float) (2 * document.canvas().height());
        document.pageFlow(flow -> {
            top.accept(flow);
            flow.addSection(REST_OF_THE_PAGE,
                    rest -> rest.spacing(0).padding(0f, 0f, tallerThanAnyPage, 0f));
        });
        LayoutGraph layout = document.layoutGraph();
        PlacedNode rest = layout.nodes().stream()
                .filter(node -> REST_OF_THE_PAGE.equals(node.semanticName()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("The layout has no box under the top"));
        int page = rest.startPage();
        return new Room(page, layout.pageGeometry().innerWidthForPage(page), rest.placementHeight(),
                layout.pageGeometry().innerHeightForPage(page + 1));
    }

    private static void put(DocumentSession document, List<DocumentNode> roots) {
        document.clear();
        document.addAll(roots);
    }
}
