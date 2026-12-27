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
 * session with, leaves the sheet where it is, and the render that lays it out again throws.</p>
 *
 * <p>A layout that is refused leaves a {@code document.layout.failed} warning in the lifecycle log,
 * also when the CV is then composed over pages and renders.</p>
 */
final class SheetOrPages {

    private static final String REST_OF_THE_PAGE = "RestOfThePage";

    private SheetOrPages() {
    }

    /** Adds a CV to the session over several pages. */
    @FunctionalInterface
    interface Pages {
        /**
         * Adds it.
         *
         * @param firstPage the height the first page has left under the CV's top
         * @param nextPage  the height of the page after it, between its own margins; the heights
         *                  of the pages after that one are not given
         */
        void compose(double firstPage, double nextPage);
    }

    /** What there is to compose on, under the top and on the page after it. */
    private record Room(double firstPage, double nextPage) {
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
     *                                     holds and no page holds the sheet's row either; the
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
        try {
            pages.compose(room.firstPage(), room.nextPage());
        } catch (AtomicNodeTooLargeException tooTall) {
            if (!renders) {
                put(document, before);
                throw tooTall;
            }
            // A CV can keep a margin at the top of a later page that a row moved there
            // whole does not have, and a block then be too tall for the pages only.
            put(document, asOneSheet);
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

    /** The height left on the page under the session's roots and the CV's top, and the next page's. */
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
        return new Room(rest.placementHeight(),
                layout.pageGeometry().innerHeightForPage(rest.startPage() + 1));
    }

    private static void put(DocumentSession document, List<DocumentNode> roots) {
        document.clear();
        document.addAll(roots);
    }
}
