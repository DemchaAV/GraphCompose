package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.RowBuilder;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.templates.cv.data.CvIdentity;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import com.demcha.compose.document.templates.cv.data.ParagraphSection;
import com.demcha.compose.document.templates.cv.data.SkillsSection;

import java.util.IntSummaryStatistics;
import java.util.List;
import java.util.function.Consumer;

import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.BODY_TOP;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.HALF_GAP;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.MAIN_CELL_WEIGHT;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.PAGE_HEIGHT;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.PAGE_MARGIN;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.PAGE_WIDTH;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.RULE;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.RULE_THICKNESS;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.SIDEBAR_CELL;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.SIDEBAR_CELL_WEIGHT;

/**
 * Puts the CV on the page as the one sheet it was drawn as, whose fills are
 * page backgrounds, or with fills of its own.
 *
 * <p>The page backgrounds belong to the session: they are drawn on every page
 * of it, and always at the same height. So they serve a CV that fits its page
 * under a masthead of the design's height. A CV that goes on to more pages,
 * and one whose masthead needs more room for its text, draws the four fills
 * with its blocks and takes the page backgrounds away.</p>
 *
 * <p>Which of the two stands in the session is read from its roots once the CV
 * is composed, and the page backgrounds are settled by that. {@link
 * SheetOrPages} can put the one sheet back after the pages were tried, and
 * without the page backgrounds that sheet is a white name on white paper.</p>
 */
final class SlateOrangePages {

    private static final String CV = "SlateOrangeCv";

    /** The middle of the line between the columns. */
    private static final double LINE_X = SIDEBAR_CELL + RULE_THICKNESS / 2;

    /** The width of the cell whose left edge is that line. */
    private static final double LINE_CELL = 10.0;

    /**
     * How much taller than its page the layout lets a block be that has the page
     * to itself. Behind a spacer it does not, and columns that were let onto the
     * page would go on to the next one.
     */
    private static final double PAGE_OVERRUN = 0.5;

    private final DocumentSession document;
    private final Content cv;
    private SlateOrangeMasthead.Size masthead;
    /** The height of the page the columns moved to whole, zero while none is known. */
    private double columnsPage;
    /** The root of the one sheet with fills of its own, once it is composed. */
    private DocumentNode onePage;

    private SlateOrangePages(DocumentSession document, Content cv) {
        this.document = document;
        this.cv = cv;
    }

    /** What the CV has, by berth. A berth with nothing in it is {@code null}. */
    record Content(CvIdentity identity, ParagraphSection specialisms,
                   EntriesSection competencies, EntriesSection achievements,
                   SkillsSection languages, EntriesSection facts,
                   ParagraphSection profile, EntriesSection experience,
                   EntriesSection education, EntriesSection certifications) {
    }

    /**
     * Composes the CV one way or the other, as one root of the session.
     *
     * <p>Behind a CV of this preset that stands on the page backgrounds it is
     * always the one sheet: without them that CV would lose its fills, and with
     * them this one cannot go on to a page of its own. Behind one with fills of
     * its own it has its own too.</p>
     *
     * @param document the session, with its page size and margins already set
     * @param cv       what the CV has
     * @throws AtomicNodeTooLargeException if a block of a longer CV is taller
     *                                     than a page. The session then has the
     *                                     roots it had. With none it has no
     *                                     page background either, not even one
     *                                     of the caller's, which cannot be
     *                                     read to be put back
     */
    static void compose(DocumentSession document, Content cv) {
        SlateOrangePages pages = new SlateOrangePages(document, cv);
        List<DocumentNode> before = document.roots();
        if (before.stream().anyMatch(SlateOrangePages::standsOnPageBackgrounds)) {
            SlateOrangeMasthead.renderChrome(document);
            pages.composeSheet();
            return;
        }
        boolean alone = before.isEmpty();
        if (alone) {
            // Set before the sheet is laid out: the render then takes that layout.
            SlateOrangeMasthead.renderChrome(document);
        }
        try {
            pages.composeSheetOrOwnFills(before);
        } catch (RuntimeException notComposed) {
            if (alone) {
                document.pageBackgrounds(List.of());
            }
            throw notComposed;
        }
        if (document.roots().stream().noneMatch(SlateOrangePages::standsOnPageBackgrounds)) {
            document.pageBackgrounds(List.of());
        } else if (!alone) {
            SlateOrangeMasthead.renderChrome(document);
        }
    }

    private static boolean standsOnPageBackgrounds(DocumentNode root) {
        return CV.equals(root.name()) && !hasOwnFills(root);
    }

    private static boolean hasOwnFills(DocumentNode root) {
        return CV.equals(root.name()) && root.children().stream()
                .anyMatch(node -> SlateOrangeMasthead.OWN_BAND.equals(node.name()));
    }

    private void composeSheetOrOwnFills(List<DocumentNode> before) {
        if (before.stream().noneMatch(SlateOrangePages::hasOwnFills)) {
            SheetOrPages.compose(document, this::composeSheet, this::top, this::composePages);
            if (document.roots().stream().noneMatch(SlateOrangePages::standsOnPageBackgrounds)
                    || !needsOwnFills(before.size())) {
                return;
            }
            List<DocumentNode> sheet = document.roots();
            put(before);
            try {
                composeWithOwnFills(before);
                document.layoutGraph();
            } catch (RuntimeException notWithItsOwn) {
                put(sheet);
            }
            return;
        }
        composeWithOwnFills(before);
    }

    /**
     * Whether the page backgrounds do not suit the sheet that stands in the
     * session: a text of its masthead is under the foot of the band, or its
     * columns stand on the page after the masthead's, where the band would be
     * behind them. They do where the pages were tried and the sheet was put
     * back.
     */
    private boolean needsOwnFills(int firstRoot) {
        try {
            LayoutGraph layout = document.layoutGraph();
            masthead = SlateOrangeMasthead.sizeIn(layout, firstRoot, cv.identity(),
                    cv.specialisms());
            columnsPage = pageOfMovedColumns(layout, firstRoot);
            return masthead.grown() || columnsPage > 0;
        } catch (RuntimeException notLaidOut) {
            // The render meets it again and throws it.
            return false;
        }
    }

    /**
     * The height, between its margins, of the page the columns of a CV composed
     * as one sheet moved to, or zero where they stand under the masthead.
     */
    private static double pageOfMovedColumns(LayoutGraph layout, int firstRoot) {
        // By the masthead and the columns: the root can begin on a page that both have left.
        for (PlacedNode root : layout.nodes()) {
            if (root.parentPath() == null && root.childIndex() >= firstRoot) {
                IntSummaryStatistics pages = layout.nodes().stream()
                        .filter(node -> root.path().equals(node.parentPath()))
                        .mapToInt(PlacedNode::startPage).summaryStatistics();
                if (pages.getMax() > pages.getMin()) {
                    return layout.pageGeometry().innerHeightForPage(pages.getMax());
                }
            }
        }
        return 0;
    }

    // -- the one sheet -----------------------------------------------------

    /** The sheet as it was drawn: the page backgrounds are its fills. */
    private void composeSheet() {
        document.pageFlow(page -> {
            page.name(CV);
            page.spacing(0);
            SlateOrangeMasthead.render(page, cv.identity(), cv.specialisms());
            page.addRow("Body", row -> {
                row.spacing(0);
                row.weights(SIDEBAR_CELL_WEIGHT, MAIN_CELL_WEIGHT);
                row.addSection("Sidebar", side -> SlateOrangeAside.compose(side,
                        cv.competencies(), cv.achievements(), cv.languages(), cv.facts()));
                row.addSection("MainColumn", main -> SlateOrangeMain.compose(main,
                        cv.profile(), cv.experience(), cv.education(), cv.certifications()));
            });
        });
    }

    // -- with fills of its own ---------------------------------------------

    private void composeWithOwnFills(List<DocumentNode> before) {
        SheetOrPages.compose(document, this::composeOnePageWithOwnFills, this::top,
                this::composePages);
        List<DocumentNode> composed = document.roots();
        if (columnsPage > 0 || composed.get(composed.size() - 1) != onePage) {
            return;
        }
        try {
            columnsPage = pageOfMovedColumns(document.layoutGraph(), before.size());
        } catch (RuntimeException notLaidOut) {
            // The render meets it again and throws it.
            return;
        }
        if (columnsPage > 0) {
            put(before);
            composeOnePageWithOwnFills();
        }
    }

    /** The masthead and the gap under it. */
    private void top(PageFlowBuilder page) {
        band(page);
        gapAboveTheColumns(page);
    }

    private void band(PageFlowBuilder page) {
        page.name(CV);
        page.spacing(0);
        SlateOrangeMasthead.renderWithOwnFills(page, cv.identity(), cv.specialisms(), masthead());
    }

    private static void gapAboveTheColumns(PageFlowBuilder page) {
        page.addSpacer(gap -> gap.name("BodyTop").height(BODY_TOP));
    }

    /** The masthead's size, measured under what stands before the CV when it is first needed. */
    private SlateOrangeMasthead.Size masthead() {
        if (masthead == null) {
            try {
                masthead = SlateOrangeMasthead.measure(document, cv.identity(), cv.specialisms());
            } catch (RuntimeException notLaidOut) {
                // Nor can the CV be: the render throws it, unless the caller mends it before.
                masthead = SlateOrangeMasthead.DESIGN;
            }
        }
        return masthead;
    }

    /**
     * The one sheet with fills of its own. The gap under the masthead is the
     * margin of the columns, so they have to have room for it on another page
     * too. Once they are known to move there it is a spacer behind a page break:
     * Word leaves out a margin at the top of a page.
     */
    private void composeOnePageWithOwnFills() {
        double room = columnsPage > 0 ? columnsPage : PAGE_HEIGHT - masthead().height();
        double body = room - BODY_TOP - PAGE_MARGIN;
        double foot = columnsPage > 0 ? PAGE_MARGIN - PAGE_OVERRUN : PAGE_MARGIN;
        document.pageFlow(page -> {
            band(page);
            if (columnsPage > 0) {
                page.addPageBreak(pageBreak -> pageBreak.name("BodyBreak"));
                gapAboveTheColumns(page);
            }
            page.addRow("Body", row -> {
                row.margin(new DocumentInsets(columnsPage > 0 ? 0 : BODY_TOP, 0, 0, 0));
                body(row, body, foot,
                        side -> SlateOrangeAside.composeWhole(side, cv.competencies(),
                                cv.achievements(), cv.languages(), cv.facts()),
                        main -> SlateOrangeMain.composeWhole(main, cv.profile(), cv.experience(),
                                cv.education(), cv.certifications(), true));
            });
        });
        List<DocumentNode> composed = document.roots();
        onePage = composed.get(composed.size() - 1);
    }

    /** The CV over as many pages as its blocks need. */
    private int composePages(SheetOrPages.Room room) {
        List<ColumnPages.Block> side = SlateOrangeAside.pieces(cv.competencies(),
                cv.achievements(), cv.languages(), cv.facts());
        SlateOrangeMain.Pieces main = SlateOrangeMain.pieces(cv.profile(), cv.experience(),
                cv.education(), cv.certifications());
        double firstPage = room.firstPage() - PAGE_MARGIN;
        double laterPages = room.nextPage() - BODY_TOP - PAGE_MARGIN;
        ColumnPages.Plan plan = ColumnPages.split(document, room.page(), List.of(
                new ColumnPages.Column(0, room.width() * MAIN_CELL_WEIGHT,
                        PAGE_MARGIN, HALF_GAP, firstPage, laterPages, side),
                new ColumnPages.Column(room.width() * SIDEBAR_CELL_WEIGHT, 0,
                        HALF_GAP, PAGE_MARGIN, firstPage, laterPages, main.blocks())));
        document.pageFlow(page -> {
            top(page);
            ColumnPages.addRows(page, plan, "Body", BODY_TOP, (row, index) -> body(row,
                    index == 0 ? firstPage : laterPages, 0,
                    column -> ColumnPages.compose(column, side, plan.blocks(0, index)),
                    column -> SlateOrangeMain.composePage(column, main, plan.blocks(1, index))));
        });
        return plan.pages();
    }

    /**
     * The two columns of one page with the line between them. The line is the
     * left edge of a narrow column of its own, which takes its width from the
     * padding beside it, and stands where the page background is on the one
     * sheet.
     *
     * @param height the length of the line: down to the page margin at the foot,
     *               however far the text reaches. Under a text of the caller's
     *               there can be less room than that margin, and then no line
     * @param foot  what the columns keep free under their text
     */
    private static void body(RowBuilder row, double height, double foot,
                             Consumer<SectionBuilder> side, Consumer<SectionBuilder> main) {
        row.spacing(0);
        row.weights(LINE_X / PAGE_WIDTH, LINE_CELL / PAGE_WIDTH,
                (PAGE_WIDTH - LINE_X - LINE_CELL) / PAGE_WIDTH);
        row.addSection("Sidebar", column -> {
            column.spacing(0);
            column.padding(new DocumentInsets(0, HALF_GAP + RULE_THICKNESS / 2, foot,
                    PAGE_MARGIN));
            side.accept(column);
        });
        row.addSection("ColumnLine", line -> line
                .spacing(0)
                .accentLeft(RULE, RULE_THICKNESS)
                .spacer(LINE_CELL, Math.max(0, height)));
        row.addSection("MainColumn", column -> {
            column.spacing(0);
            column.padding(new DocumentInsets(0, PAGE_MARGIN, foot,
                    HALF_GAP - RULE_THICKNESS / 2 - LINE_CELL));
            main.accept(column);
        });
    }

    private void put(List<DocumentNode> roots) {
        document.clear();
        document.addAll(roots);
    }
}
