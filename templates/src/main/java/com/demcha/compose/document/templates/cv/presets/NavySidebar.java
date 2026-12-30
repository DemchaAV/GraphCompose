package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageBackgroundFill;
import com.demcha.compose.document.dsl.LayerStackBuilder;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.LayerAlign;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.templates.api.DocumentTemplate;
import com.demcha.compose.document.templates.cv.components.SectionLookup;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvIdentity;
import com.demcha.compose.document.templates.cv.data.CvSection;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import com.demcha.compose.document.templates.cv.data.ParagraphSection;
import com.demcha.compose.document.templates.cv.data.RowsSection;
import com.demcha.compose.document.templates.cv.data.SkillsSection;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.LATER_PAGE_TOP;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.MAIN_PAD_TOP;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.MAIN_WIDTH;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.NAVY;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.PAGE;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.PAGE_MARGIN;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.SIDEBAR_PAD_TOP;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.SIDEBAR_PAD_X;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.SIDEBAR_WEIGHT;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.SIDEBAR_WIDTH;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.TROUGH;

/**
 * Navy Sidebar — an A4 CV in two columns: a navy plate carrying a
 * ringed portrait, the contact channels, the degrees, the skills and the
 * languages, beside a white column carrying the name, the summary, the roles
 * held on a timeline rail, the achievements and the certifications.
 *
 * <p>The preset owns its page: it sets A4 with no margin and paints the navy
 * plate as a page background, so the column reaches the foot of the sheet
 * whatever the sidebar holds.</p>
 *
 * <h2>One page, and what happens past it</h2>
 *
 * <p>A CV that fits the sheet is drawn as designed. A longer one goes on to as
 * many pages as it needs: each column fills the first page and continues on the
 * next one, under a margin at its top, and the navy plate runs down every page.
 * The portrait, the contact channels, a degree, the skills, the languages, the
 * summary, a role, the achievements and the certifications each move to another
 * page whole. A heading stays with the first entry under it and is not repeated.
 * The hairline above a block is left behind when the block opens a page, and the
 * rail beside the roles runs from the first marker on a page to the last one
 * there. The portrait and the name are drawn once, on the first page, the name
 * before everything else.</p>
 *
 * <p>Any of those blocks that is taller than a page between its margins raises
 * {@link com.demcha.compose.document.exceptions.AtomicNodeTooLargeException
 * AtomicNodeTooLargeException}, whose message names it, from {@code compose} and
 * not from the render.</p>
 *
 * <p>The pages are fixed in {@code compose}, for the A4 page without margins the
 * preset sets there. A page size or a margin set on the session afterwards does
 * not change which blocks share a page: a larger page is not filled further, and
 * a block that only the larger page would hold is refused. On a smaller one the
 * columns of a page can go to the next one whole, with an empty page left behind,
 * or be refused at the render. Set {@code pageMargins}, and any header or footer
 * that takes room from the page, before it. Every page after the CV's first is
 * planned by the width of that first page and the height of the one after it.
 * Where a text above the CV sends it to a new page, the height is that of the
 * first page too. Where a {@code pageMargins} rule leaves a later page less room
 * than that, a page can stay empty, or the render refuses the CV.</p>
 *
 * <p>The columns keep their widths, so a side margin on the CV's pages takes its
 * width from the text. With about 65 points or more a side, text of the sidebar can
 * be missing from the document, without an exception.</p>
 *
 * <p>The place of the name is fixed in {@code compose} too, as high as the name is
 * drawn on the CV's own page. Behind a letter that can be a page with other side
 * margins than the session's first, so where the session holds something already,
 * the CV is laid out in {@code compose} and composed again if its name breaks into
 * another number of lines there. With a side margin set after {@code compose}, or
 * something put before the CV after it, the name can stand over the role or leave a
 * gap above it. A gap also stays where the CV with the right place would move to a
 * page that breaks its name in yet another way. Behind a letter the name can stand
 * over the role where the CV's own page has side margins of about 64 points or more,
 * and the CV with the right place fits no page. With nothing before the CV, a long
 * name can stand over the role where a {@code pageMargins} rule leaves the first
 * page too low for it and the CV begins on the second.</p>
 *
 * <h2>How a document reaches its berth</h2>
 *
 * <p>The columns are fixed, so the preset assigns each section a berth by
 * title rather than reading {@link
 * com.demcha.compose.document.templates.cv.data.Slot}: summary, experience,
 * achievements and certifications to the main column; education, skills and
 * languages to the sidebar. A section whose title matches no berth is not
 * drawn, and a berth with no section takes its leading hairline with it.</p>
 *
 * <p>Each berth wants a particular shape. The summary, the achievements and
 * the certifications are {@link ParagraphSection}s, and the two lists are
 * drawn one bullet per line of the body. Experience and education are
 * {@link EntriesSection}s. Languages are a {@link RowsSection}, because this
 * design writes the proficiency out — "Native", "Advanced" — which a
 * levelled skill could not carry back; its {@code RowStyle} is not read,
 * since the rows are drawn to this design rather than to a family style.</p>
 *
 * <p>Three things are drawn in capitals whatever the document writes: the
 * name, the role, and each degree. Headings are upper-cased too, and set
 * with the tracking this design uses throughout.</p>
 *
 * <p>Content this sheet has no place for is not drawn: the summary block's
 * own title, since it is the one block with no heading; a skill's level,
 * since there are no meters here; and a {@code SkillGroup}'s category. A
 * berth is filled by the first section that names it, so a second section
 * naming the same berth is not drawn either. An education entry is drawn as
 * four lines — the degree, the institution, the {@code place}, and the years
 * — and its body has nowhere to go on this sheet.</p>
 *
 * <h2>The portrait</h2>
 *
 * <p>The photograph comes from {@code CvIdentity.portrait()}. An identity
 * without one draws the ring around an empty navy disc rather than leaving a
 * hole in the column.</p>
 *
 * <p>The phone, the email and each link are reachable from the PDF, with the
 * {@code tel:} and {@code mailto:} targets built from the values. The
 * packaged set has one network mark, so every link the identity carries is
 * drawn behind it whatever the network is; a document that lists more than
 * one profile should say which is which in the label.</p>
 *
 * <p>A channel is one paragraph, the mark and the value sharing a line, so a
 * value wider than the sidebar's text column wraps under the mark and leaves
 * it alone on the first line. The column is about 124pt, which at this type
 * size is a little over twenty characters — long addresses want shortening
 * rather than a wider column.</p>
 *
 * <h2>Fonts</h2>
 *
 * <p>The sheet is set in Lato. The templates artifact does not carry it: add
 * {@code graph-compose-fonts}, or register the family on the session before
 * {@code compose}, which measures the text and fails without it.</p>
 *
 * <p>Usage:</p>
 * <pre>{@code
 * DocumentTemplate<CvDocument> template = NavySidebar.create();
 * template.compose(session, cv);
 * }</pre>
 */
public final class NavySidebar {

    /** Stable identifier of this preset. */
    public static final String ID = "navy-sidebar";

    /** Human-readable name of this preset. */
    public static final String DISPLAY_NAME = "Navy Sidebar";

    /**
     * The margin this preset expects: none. It sets the page margin itself,
     * because the navy plate runs to the paper edge.
     */
    public static final double RECOMMENDED_MARGIN = 0.0;

    private static final List<String> SUMMARY_KEYS =
            List.of("summary", "profile", "about");
    private static final List<String> EXPERIENCE_KEYS =
            List.of("experience", "employment", "work history", "career");
    private static final List<String> ACHIEVEMENT_KEYS =
            List.of("achievements", "achievement", "awards");
    private static final List<String> CERTIFICATION_KEYS =
            List.of("certifications", "certification", "licences", "licenses");
    private static final List<String> EDUCATION_KEYS =
            List.of("education", "qualifications");
    private static final List<String> SKILL_KEYS =
            List.of("skills", "expertise", "competencies");
    private static final List<String> LANGUAGE_KEYS =
            List.of("languages", "language");

    /** The stack that holds the columns of a page; a later page's name adds its index. */
    private static final String GRID = "PageGrid";

    // The columns of a longer CV's plan, in the order they are drawn.
    private static final int ASIDE = 0;
    private static final int MAIN = 1;

    private NavySidebar() {
    }

    /**
     * Creates the template.
     *
     * @return a template composing a {@link CvDocument} onto its own page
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

            document.pageSize(PAGE)
                    .margin(DocumentInsets.zero())
                    // The plate is a page background rather than a section
                    // fill: a section is only as tall as what it holds, and
                    // the navy column has to reach the foot of the sheet
                    // whatever the sidebar carries.
                    .pageBackgrounds(List.of(
                            PageBackgroundFill.leftColumn(SIDEBAR_WEIGHT, NAVY)));

            // The name is drawn first, the sidebar next and the rest of the main
            // column last, under a stand-in as tall as the name: a reader that
            // follows the content stream meets the name, then the contact
            // lines. See ReadingOrderColumns.
            ReadingOrderColumns.compose(document, sizeOfName(document, doc.identity()),
                    sizes -> composeCv(document, doc, sizes.get(NavySidebarMain.NAME)));
        }

        /** Adds the CV to the session, with a place of this size for the name. */
        private static void composeCv(DocumentSession document, CvDocument doc,
                                      ReadingOrderColumns.Box name) {
            List<CvSection> sections = doc.sections();
            EntriesSection education = berth(sections, EntriesSection.class, EDUCATION_KEYS);
            SkillsSection skills = berth(sections, SkillsSection.class, SKILL_KEYS);
            RowsSection languages = berth(sections, RowsSection.class, LANGUAGE_KEYS);
            ParagraphSection summary = berth(sections, ParagraphSection.class, SUMMARY_KEYS);
            EntriesSection experience = berth(sections, EntriesSection.class, EXPERIENCE_KEYS);
            ParagraphSection achievements =
                    berth(sections, ParagraphSection.class, ACHIEVEMENT_KEYS);
            ParagraphSection certifications =
                    berth(sections, ParagraphSection.class, CERTIFICATION_KEYS);

            Consumer<PageFlowBuilder> top = page -> page
                    .name("NavySidebarCv")
                    .padding(DocumentInsets.zero())
                    // spacing(0): every gap in this design is authored on the
                    // node that owns it, so a flow gap would add to all of
                    // them.
                    .spacing(0);
            Runnable sheet = () -> document.pageFlow(page -> {
                top.accept(page);
                page.addLayerStack(grid -> columns(grid.name(GRID)
                                .layer(nameLayer(doc.identity()), LayerAlign.TOP_LEFT),
                        aside -> NavySidebarAside.compose(aside, doc.identity(), education,
                                skills, languages),
                        main -> NavySidebarMain.compose(main, doc.identity(), name, summary,
                                experience, achievements, certifications)));
            });
            SheetOrPages.compose(document, sheet, top, room -> {
                List<ColumnPages.Block> asideBlocks =
                        NavySidebarAside.blocks(doc.identity(), education, skills, languages);
                List<NavySidebarMain.Piece> mainPieces = NavySidebarMain.pieces(doc.identity(),
                        name, summary, experience, achievements, certifications);
                List<ColumnPages.Block> mainBlocks =
                        mainPieces.stream().map(NavySidebarMain.Piece::block).toList();
                ColumnPages.Plan here =
                        split(document, room, room.firstPage(), 0, asideBlocks, mainBlocks);
                // Under a text the caller put above it the page can have no room for the portrait
                // or for the name: the CV then begins on the next page, as the sheet would.
                boolean onTheNextPage =
                        here.blocks(ASIDE, 0).isEmpty() || here.blocks(MAIN, 0).isEmpty();
                ColumnPages.Plan plan = onTheNextPage
                        ? split(document, room, room.nextPage(), 1, asideBlocks, mainBlocks)
                        : here;
                document.pageFlow(page -> {
                    top.accept(page);
                    if (onTheNextPage) {
                        page.addPageBreak(pageBreak -> pageBreak.name("BreakBefore" + GRID));
                    }
                    ColumnPages.addPages(page, plan, GRID, LATER_PAGE_TOP, (gridName, index) ->
                            page.addLayerStack(grid -> {
                                grid.name(gridName);
                                if (index == 0) {
                                    grid.layer(nameLayer(doc.identity()), LayerAlign.TOP_LEFT);
                                }
                                columns(grid,
                                        aside -> NavySidebarAside.composePage(aside, asideBlocks,
                                                plan.blocks(ASIDE, index), index == 0),
                                        main -> NavySidebarMain.composePage(main, mainPieces,
                                                experience, plan.blocks(MAIN, index), index == 0));
                            }));
                });
                return plan.pages() + (onTheNextPage ? 1 : 0);
            });
        }

        /**
         * The size of the name. It is measured in a stack because it is drawn in
         * one: a stack can break a long name into another number of lines than the
         * page flow does. A stack is not cut, so where the session's first page has
         * no room for it the name is measured in the page flow, which goes on to the
         * next page.
         */
        private static Map<String, ReadingOrderColumns.Box> sizeOfName(DocumentSession document,
                                                                       CvIdentity identity) {
            DocumentNode layer = nameLayer(identity);
            try {
                return ReadingOrderColumns.measure(document,
                        page -> page.addLayerStack(stack -> stack.layer(layer, LayerAlign.TOP_LEFT)),
                        NavySidebarMain.NAME);
            } catch (AtomicNodeTooLargeException noRoomForAStack) {
                return ReadingOrderColumns.measure(document, page -> page.add(layer),
                        NavySidebarMain.NAME);
            }
        }

        /**
         * Cuts both columns into pages, the first of them {@code firstPage}
         * high and {@code pagesDown} pages below the one the CV's top ends on.
         */
        private static ColumnPages.Plan split(DocumentSession document, SheetOrPages.Room room,
                                              double firstPage, int pagesDown,
                                              List<ColumnPages.Block> aside,
                                              List<ColumnPages.Block> main) {
            double laterPages = room.nextPage() - LATER_PAGE_TOP - PAGE_MARGIN;
            return ColumnPages.split(document, room.page() + pagesDown, List.of(
                    new ColumnPages.Column(0, MAIN_WIDTH, SIDEBAR_PAD_X, SIDEBAR_PAD_X,
                            firstPage - SIDEBAR_PAD_TOP - PAGE_MARGIN, laterPages, inStacks(aside)),
                    new ColumnPages.Column(SIDEBAR_WIDTH, 0, TROUGH, PAGE_MARGIN,
                            firstPage - MAIN_PAD_TOP - PAGE_MARGIN, laterPages, inStacks(main))));
        }

        /**
         * The blocks as they are measured: each in a layer stack, as it is on
         * the page. Some of the design is wider than its column — the portrait's
         * ring, and on a page with side margins the hairlines — which the layout
         * allows in a stack and refuses in a section.
         */
        private static List<ColumnPages.Block> inStacks(List<ColumnPages.Block> blocks) {
            return blocks.stream()
                    .map(block -> new ColumnPages.Block(block.name(),
                            block.lead() == null ? null : inStack(block.lead()),
                            inStack(block.content())))
                    .toList();
        }

        private static Consumer<SectionBuilder> inStack(Consumer<SectionBuilder> content) {
            return column -> {
                SectionBuilder layer = new SectionBuilder();
                layer.spacing(0);
                content.accept(layer);
                column.addLayerStack(stack -> stack.layer(layer.build(), LayerAlign.TOP_LEFT));
            };
        }

        /** The layers of the two columns, the sidebar drawn before the main column. */
        private static void columns(LayerStackBuilder grid, Consumer<SectionBuilder> aside,
                                    Consumer<SectionBuilder> main) {
            grid.layer(ReadingOrderColumns.column("SidebarLayer", 0, MAIN_WIDTH, "Sidebar", aside),
                            LayerAlign.TOP_LEFT)
                    .layer(ReadingOrderColumns.column("MainLayer", SIDEBAR_WIDTH, 0, "Main", main),
                            LayerAlign.TOP_LEFT);
        }

        /** The layer that draws the name alone, inset to the main column. */
        private static DocumentNode nameLayer(CvIdentity identity) {
            return ReadingOrderColumns.column("NameLayer", SIDEBAR_WIDTH, 0, "NameBlock",
                    block -> NavySidebarMain.composeName(block, identity));
        }

        /**
         * The first section of the wanted shape whose title names this berth,
         * or {@code null} when the document fills no such berth.
         */
        private static <T extends CvSection> T berth(List<CvSection> sections,
                                                     Class<T> type,
                                                     List<String> keys) {
            for (CvSection section : sections) {
                if (!type.isInstance(section)) {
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
    }
}
