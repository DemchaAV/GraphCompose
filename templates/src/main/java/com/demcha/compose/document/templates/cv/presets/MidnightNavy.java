package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageBackgroundFill;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.RowBuilder;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.templates.api.DocumentTemplate;
import com.demcha.compose.document.templates.cv.components.SectionLookup;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvSection;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import com.demcha.compose.document.templates.cv.data.ParagraphSection;
import com.demcha.compose.document.templates.cv.data.SkillsSection;

import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static com.demcha.compose.document.templates.cv.presets.MidnightNavyStyles.ASIDE_PAD_TOP;
import static com.demcha.compose.document.templates.cv.presets.MidnightNavyStyles.ASIDE_RATIO;
import static com.demcha.compose.document.templates.cv.presets.MidnightNavyStyles.LATER_PAGE_TOP;
import static com.demcha.compose.document.templates.cv.presets.MidnightNavyStyles.MAIN_PAD_LEFT;
import static com.demcha.compose.document.templates.cv.presets.MidnightNavyStyles.MAIN_PAD_RIGHT;
import static com.demcha.compose.document.templates.cv.presets.MidnightNavyStyles.MAIN_PAD_TOP;
import static com.demcha.compose.document.templates.cv.presets.MidnightNavyStyles.MAIN_RATIO;
import static com.demcha.compose.document.templates.cv.presets.MidnightNavyStyles.NAVY;
import static com.demcha.compose.document.templates.cv.presets.MidnightNavyStyles.PAGE;
import static com.demcha.compose.document.templates.cv.presets.MidnightNavyStyles.PAGE_FOOT;

/**
 * Midnight Navy — a CV on a full-height navy plate: an outlined
 * monogram over the name and a tracked role, then contact, education, metered
 * skills and dotted languages down the plate, beside a paper column carrying
 * the summary, the roles held on a rail, three achievement discs and the
 * certifications in divided columns.
 *
 * <h2>The plate is page chrome, not a fill</h2>
 *
 * <p>The navy reaches the top, left and bottom paper edges, and a section's
 * fill stops at its own box — so the plate is a page background sized by the
 * same ratio the body row splits on. On a page without side margins the two
 * meet.</p>
 *
 * <h2>Every horizontal pair goes through one wrapper</h2>
 *
 * <p>A row nested directly in a row cell is refused, and both columns are row
 * cells. Each of the sheet's horizontal pairs — a skill and its meter, a
 * language and its dots, a title and its dates, a disc and its line, the
 * certification columns — is therefore a row wrapped in a single layer of a
 * stack.</p>
 *
 * <h2>One page, and what happens past it</h2>
 *
 * <p>A CV that fits the sheet is drawn as designed. A longer one goes on to as
 * many pages as it needs: each column fills the first page and continues on the
 * next one, under a margin at its top, and the plate runs down every page. The
 * monogram with the name, the contact lines, a degree, the skills, the languages,
 * the summary, a job, the achievements and the certifications each move to another
 * page whole. A heading stays with the first entry under it and is not repeated,
 * and the rail beside the jobs runs on each page from the first of them there to
 * the foot of the last one's text. The monogram and the name are drawn once, on
 * the CV's first page.</p>
 *
 * <p>Any of those blocks that is taller than a page between its margins raises
 * {@link com.demcha.compose.document.exceptions.AtomicNodeTooLargeException
 * AtomicNodeTooLargeException}, whose message names it, from {@code compose} and
 * not from the render. The session then holds no node of the CV, but keeps the
 * page size, the margin and the plate that the preset set.</p>
 *
 * <p>The pages are fixed in {@code compose}, for A4 without margins and for the
 * {@code pageMargins} rules the session has then. A page size or a margin set on
 * the session afterwards does not change which blocks share a page: a larger page
 * is not filled further, and a block that only the larger page would hold is
 * refused. On a smaller one the columns of a page can go to the next one whole,
 * with an empty page left behind, or be refused at the render. Set
 * {@code pageMargins}, and any header or footer that takes room from the page,
 * before it. Every page after the CV's first is planned by the width of that first
 * page and the height of the one after it. Where a text above the CV sends it to a
 * new page, the height is that of the first page too. Where a {@code pageMargins}
 * rule leaves a later page less room than that, a page can stay empty, or the
 * render refuses the CV. A longer CV begins on a new page where the page of the
 * text above it has no room for the monogram with the name or for the first block
 * of the main column, or where a block is taller than that page between its
 * margins. With nothing above it, it does so where a rule leaves the first page too
 * low for the monogram with the name or for the first block of the main column, and
 * that page stays empty. A first page that is lower than the monogram with the name
 * is high, about 140 points where the name takes one line, refuses the CV.</p>
 *
 * <p>The text above can be another longer CV: this one then begins under its end, if
 * there is room, and the page holds two people. Add a page break between them, or use
 * a session for each.</p>
 *
 * <p>The columns are shares of the page's width between its margins, so a side
 * margin on the CV's pages narrows them both. It also moves the dark column's text to
 * the right, and the plate stays where it is: the end of a long name or job title, and
 * with a wider margin other text of that column, can stand white on the white paper,
 * without an exception. A long name can pass the plate's edge from a few points on, a
 * long job title from about 30. The certifications stand side by side, and text that has
 * no width left there is missing from the document without an exception. On A4, from
 * fourteen certifications on, all but the first can lose the issuer and the year,
 * and with many more, twenty-five for example, the name too. From about thirty on the
 * first one loses its issuer and year as well. Side margins bring that on earlier:
 * between margins of 40 points, from eleven.</p>
 *
 * <h2>How a document reaches its berth</h2>
 *
 * <p>The columns are fixed, so the preset assigns each section a berth by title
 * rather than reading {@link
 * com.demcha.compose.document.templates.cv.data.Slot}. It has seven:</p>
 *
 * <ul>
 *   <li>education, an {@link EntriesSection} of a qualification, its
 *       institution and its years;</li>
 *   <li>skills and languages, {@link SkillsSection}s whose groups are
 *       flattened — the design draws no group names. A skill's level fills its
 *       meter; a language's fills the nearest of five dots;</li>
 *   <li>the summary, a {@link ParagraphSection};</li>
 *   <li>experience, an {@link EntriesSection} whose bodies are bullets;</li>
 *   <li>achievements, an {@link EntriesSection} whose entries carry a mark and
 *       one line of text — the design gives a card no heading over its line, so
 *       the entry's title <em>is</em> that line;</li>
 *   <li>certifications, an {@link EntriesSection} of a title, its issuer and
 *       its year, one to a column.</li>
 * </ul>
 *
 * <p>A section whose title matches no berth is not drawn, and a berth with no
 * section takes its heading and its rule with it. The contact block's heading
 * is the preset's own, because a document has no section to carry it — the
 * channels come from {@code CvIdentity}.</p>
 *
 * <h2>The marks and the links</h2>
 *
 * <p>An achievement takes the mark its entry names in {@code CvEntry.icon()},
 * from this preset's own vocabulary, and an unknown token is reported as a data
 * error naming the set.</p>
 *
 * <p>The email, the phone and each link are reachable from the PDF, with the
 * {@code mailto:} and {@code tel:} targets built from the values. A link is
 * drawn as its own label with the address behind it, so the plate's width does
 * not depend on how long an address happens to be, and it takes the mark of the
 * network it points at or the globe. A degree, a job title and a certification
 * become links when their entry carries {@code CvEntry.link()}.</p>
 *
 * <h2>Fonts</h2>
 *
 * <p>The sheet is set in Barlow throughout. The templates artifact does not carry
 * it: add {@code graph-compose-fonts}, or register the family on the session
 * before {@code compose}, which measures the text of a longer CV.</p>
 *
 * <p>Usage:</p>
 * <pre>{@code
 * DocumentTemplate<CvDocument> template = MidnightNavy.create();
 * template.compose(session, cv);
 * }</pre>
 *
 * @since 2.4.0
 */
public final class MidnightNavy {

    /** Stable identifier of this preset. */
    public static final String ID = "midnight-navy";

    /** Human-readable name of this preset. */
    public static final String DISPLAY_NAME = "Midnight Navy";

    private static final List<String> SUMMARY_KEYS =
            List.of("summary", "profile", "about");
    private static final List<String> EDUCATION_KEYS =
            List.of("education", "qualifications");
    private static final List<String> SKILL_KEYS =
            List.of("skills", "expertise", "competencies");
    private static final List<String> LANGUAGE_KEYS =
            List.of("languages", "language");
    private static final List<String> EXPERIENCE_KEYS =
            List.of("experience", "employment", "work history", "career");
    private static final List<String> ACHIEVEMENT_KEYS =
            List.of("achievements", "awards", "highlights");
    private static final List<String> CERTIFICATION_KEYS =
            List.of("certifications", "certificates", "licences", "licenses");

    /** The row that holds the columns of a page; a later page's name adds its index. */
    private static final String GRID = "PageGrid";

    // The columns of a longer CV's plan, in the order they are drawn.
    private static final int ASIDE = 0;
    private static final int MAIN = 1;

    private MidnightNavy() {
    }

    /**
     * Creates the template.
     *
     * @return a template composing a {@link CvDocument}
     */
    public static DocumentTemplate<CvDocument> create() {
        return new Template();
    }

    private record Template() implements DocumentTemplate<CvDocument> {

        @Override
        public String id() {
            return ID;
        }

        @Override
        public String displayName() {
            return DISPLAY_NAME;
        }

        @Override
        public void compose(DocumentSession document, CvDocument doc) {
            Objects.requireNonNull(document, "document");
            Objects.requireNonNull(doc, "doc");
            List<CvSection> sections = doc.sections();

            ParagraphSection summary = berth(sections, ParagraphSection.class, SUMMARY_KEYS);
            SkillsSection skills = berth(sections, SkillsSection.class, SKILL_KEYS);
            SkillsSection languages =
                    berth(sections, SkillsSection.class, LANGUAGE_KEYS, skills);
            EntriesSection education = berth(sections, EntriesSection.class, EDUCATION_KEYS);
            EntriesSection experience =
                    berth(sections, EntriesSection.class, EXPERIENCE_KEYS, education);
            EntriesSection achievements = berth(sections, EntriesSection.class,
                    ACHIEVEMENT_KEYS, education, experience);
            EntriesSection certifications = berth(sections, EntriesSection.class,
                    CERTIFICATION_KEYS, education, experience, achievements);

            // Every length on the sheet is a share of the design's own grid, so
            // the preset sets the page and its margins rather than following
            // what the caller configured.
            document.pageSize(PAGE);
            document.margin(DocumentInsets.zero());
            document.pageBackgrounds(List.of(PageBackgroundFill.leftColumn(ASIDE_RATIO, NAVY)));

            Consumer<PageFlowBuilder> top = page -> page
                    .name("MidnightNavyCv")
                    .padding(DocumentInsets.zero())
                    .spacing(0);
            Runnable sheet = () -> document.pageFlow(page -> {
                top.accept(page);
                page.addRow(GRID, row -> columns(row,
                        aside -> MidnightNavyAside.compose(aside, doc.identity(), education,
                                skills, languages),
                        main -> MidnightNavyMain.compose(main, summary, experience, achievements,
                                certifications)));
            });
            SheetOrPages.compose(document, sheet, top, room -> {
                List<ColumnPages.Block> asideBlocks = MidnightNavyAside.blocks(doc.identity(),
                        education, skills, languages);
                List<MidnightNavyMain.Piece> mainPieces = MidnightNavyMain.pieces(summary,
                        experience, achievements, certifications);
                Start start = start(document, room, asideBlocks,
                        mainPieces.stream().map(MidnightNavyMain.Piece::block).toList());
                ColumnPages.Plan plan = start.plan();
                document.pageFlow(page -> {
                    top.accept(page);
                    if (start.onTheNextPage()) {
                        page.addPageBreak(pageBreak -> pageBreak.name("BreakBefore" + GRID));
                    }
                    ColumnPages.addRows(page, plan, GRID, LATER_PAGE_TOP, (row, index) -> columns(row,
                            aside -> MidnightNavyAside.composePage(aside, asideBlocks,
                                    plan.blocks(ASIDE, index), index == 0),
                            main -> MidnightNavyMain.composePage(main, mainPieces, experience,
                                    plan.blocks(MAIN, index), index == 0)));
                });
                return plan.pages() + (start.onTheNextPage() ? 1 : 0);
            });
        }

        /** The two columns of a page, side by side. */
        private static void columns(RowBuilder row, Consumer<SectionBuilder> aside,
                                    Consumer<SectionBuilder> main) {
            row.spacing(0);
            row.weights(ASIDE_RATIO, MAIN_RATIO);
            row.addSection("Aside", aside);
            row.addSection("Main", main);
        }

        /**
         * How a longer CV is cut, and where it begins.
         *
         * @param plan          the blocks of each page
         * @param onTheNextPage whether it begins on the page after the one its top ends on
         */
        private record Start(ColumnPages.Plan plan, boolean onTheNextPage) {
        }

        /**
         * The CV begins on the page its top ends on, unless more of its columns can begin on the
         * next page. Under a text the caller put above it, that page can have no room for the
         * monogram or for the first block of the main column, and a block can be taller than it: it
         * is lower, or narrower between a letter's side margins. A column without blocks does not
         * count. With nothing in the session before the CV, a block taller than every page of the first
         * page's width is refused, also where a wider page after it would hold the block. A first page
         * that holds the monogram with the name, but not under the column's top and over the foot, or
         * not the main column's first block, stays blank. One lower than the monogram with the name is
         * refused: the blocks are measured on it.
         */
        private static Start start(DocumentSession document, SheetOrPages.Room room,
                                   List<ColumnPages.Block> aside, List<ColumnPages.Block> main) {
            int columns = main.isEmpty() ? 1 : 2;
            ColumnPages.Plan here = null;
            try {
                here = split(document, room, room.firstPage(), 0, aside, main);
                if (columnsOnFirstPage(here) == columns) {
                    return new Start(here, false);
                }
            } catch (AtomicNodeTooLargeException tooTallForThisPage) {
                if (document.roots().isEmpty()) {
                    throw tooTallForThisPage;
                }
            }
            ColumnPages.Plan next = split(document, room, room.nextPage(), 1, aside, main);
            return here == null || columnsOnFirstPage(next) > columnsOnFirstPage(here)
                    ? new Start(next, true)
                    : new Start(here, false);
        }

        private static int columnsOnFirstPage(ColumnPages.Plan plan) {
            return (plan.blocks(ASIDE, 0).isEmpty() ? 0 : 1) + (plan.blocks(MAIN, 0).isEmpty() ? 0 : 1);
        }

        /**
         * Cuts both columns into pages, the first of them {@code firstPage} high and
         * {@code pagesDown} pages below the one the CV's top ends on.
         */
        private static ColumnPages.Plan split(DocumentSession document, SheetOrPages.Room room,
                                              double firstPage, int pagesDown,
                                              List<ColumnPages.Block> aside,
                                              List<ColumnPages.Block> main) {
            double laterPages = room.nextPage() - LATER_PAGE_TOP - PAGE_FOOT;
            return ColumnPages.split(document, room.page() + pagesDown, List.of(
                    new ColumnPages.Column(0, 0, 0, 0,
                            firstPage - ASIDE_PAD_TOP - PAGE_FOOT, laterPages,
                            inARow(aside, Template::asideCell)),
                    new ColumnPages.Column(0, 0, 0, 0,
                            firstPage - MAIN_PAD_TOP - PAGE_FOOT, laterPages,
                            inARow(main, Template::mainCell))));
        }

        /**
         * The blocks as they are measured: each in its cell of a row as wide as the page, as it is
         * drawn. The columns are shares of that width, and the page can be narrower than the one
         * before it. The rules of the design have fixed lengths, too: between side margins they
         * are longer than their column is wide, which the layout allows in a cell and refuses in a
         * section of the page flow.
         */
        private static List<ColumnPages.Block> inARow(
                List<ColumnPages.Block> blocks,
                BiConsumer<RowBuilder, Consumer<SectionBuilder>> cell) {
            return blocks.stream()
                    .map(block -> new ColumnPages.Block(block.name(),
                            block.lead() == null ? null : inARow(block.lead(), cell),
                            inARow(block.content(), cell)))
                    .toList();
        }

        private static Consumer<SectionBuilder> inARow(
                Consumer<SectionBuilder> content,
                BiConsumer<RowBuilder, Consumer<SectionBuilder>> cell) {
            return column -> column.addRow(row -> cell.accept(row, content));
        }

        private static void asideCell(RowBuilder row, Consumer<SectionBuilder> content) {
            columns(row, aside -> {
                aside.spacing(0);
                content.accept(aside);
            }, main -> {
            });
        }

        private static void mainCell(RowBuilder row, Consumer<SectionBuilder> content) {
            columns(row, aside -> {
            }, main -> {
                main.spacing(0).padding(new DocumentInsets(0, MAIN_PAD_RIGHT, 0, MAIN_PAD_LEFT));
                content.accept(main);
            });
        }

        /**
         * The first section of the wanted shape whose title names this berth,
         * skipping any another berth has already claimed, or {@code null} when
         * the document fills no such berth.
         */
        @SafeVarargs
        private static <T extends CvSection> T berth(List<CvSection> sections, Class<T> type,
                                                     List<String> keys, T... taken) {
            for (CvSection section : sections) {
                if (!type.isInstance(section) || isTaken(section, taken)) {
                    continue;
                }
                for (String key : keys) {
                    if (SectionLookup.titleContains(section.title(), key)) {
                        return type.cast(section);
                    }
                }
            }
            return null;
        }

        private static boolean isTaken(CvSection section, CvSection[] taken) {
            for (CvSection claimed : taken) {
                if (section == claimed) {
                    return true;
                }
            }
            return false;
        }
    }
}
