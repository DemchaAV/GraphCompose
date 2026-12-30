package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageBackgroundFill;
import com.demcha.compose.document.dsl.LayerStackBuilder;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.LayerAlign;
import com.demcha.compose.document.templates.api.DocumentTemplate;
import com.demcha.compose.document.templates.cv.components.SectionLookup;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvIdentity;
import com.demcha.compose.document.templates.cv.data.CvSection;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import com.demcha.compose.document.templates.cv.data.ParagraphSection;
import com.demcha.compose.document.templates.cv.data.RowsSection;
import com.demcha.compose.document.templates.cv.data.SkillsSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.LATER_PAGE_TOP;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.MAIN_PAD_LEFT;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.MAIN_PAD_RIGHT;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.MAIN_PAD_TOP;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.MAIN_WEIGHT;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.PAGE_FOOT;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.PAPER;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.SIDEBAR;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.SIDEBAR_PAD;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.SIDEBAR_PAD_TOP;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.SIDEBAR_WEIGHT;

/**
 * Charcoal Gold — a CV in two columns: a charcoal sidebar carrying
 * a ringed photograph, the contact channels, rated skills, languages and
 * degrees, beside a paper column carrying a two-tone name, the summary, the
 * roles held on a dated rail, a pair of credential columns and a closing
 * strip of tools.
 *
 * <p>The preset paints both columns as page backgrounds, so each reaches the
 * foot of the sheet whatever it holds. It leaves the page size to the
 * caller, unlike its ported siblings: the design is drawn on A4 and the
 * geometry follows the page's own width, so a different page rescales rather
 * than breaks.</p>
 *
 * <h2>One page, and what happens past it</h2>
 *
 * <p>A CV that fits the sheet is drawn as designed. A longer one goes on to as
 * many pages as it needs: each column fills the first page and continues on the
 * next one, under a margin at its top, and the charcoal and the paper run down
 * every page. The photograph, the contact channels, the skills, the languages, a
 * degree, the name with the role, the summary, a job, the credential pair and
 * the tools each move to another page whole. A heading stays with the first entry
 * under it and is not repeated. The hairline above a block is left behind when the
 * block opens a page, and the rail beside the jobs runs on each page from the
 * first of them there to the foot of the last one's text. The photograph and the
 * name are drawn once, on the first page, the name before everything else.</p>
 *
 * <p>Any of those blocks that is taller than a page between its margins raises
 * {@link com.demcha.compose.document.exceptions.AtomicNodeTooLargeException
 * AtomicNodeTooLargeException}, whose message names it, from {@code compose} and
 * not from the render. The session then holds no node of the CV, but keeps the two
 * fills of its pages.</p>
 *
 * <p>The pages are fixed in {@code compose}, for the page the session has then. A
 * page size or a margin set on the session afterwards does not change which blocks
 * share a page: a larger page is not filled further, and a block that only the
 * larger page would hold is refused. On a smaller one the columns of a page can go
 * to the next one whole, with an empty page left behind, or be refused at the
 * render. Set the page size and {@code pageMargins}, and any header or footer that
 * takes room from the page, before it. Every page after the CV's first is planned
 * by the width of that first page and the height of the one after it. Where a text
 * above the CV sends it to a new page, the height is that of the first page too.
 * Where a {@code pageMargins} rule leaves a later page less room than that, a page
 * can stay empty, or the render refuses the CV. A longer CV begins on a new page as
 * well where one of its blocks would be taller than the page of that text, between
 * the margins of that page.</p>
 *
 * <p>The columns keep their widths, so a side margin on the CV's pages takes its
 * width from the text. With about 70 points or more a side on A4, or less on a
 * narrower page, text of the sidebar can be missing from the document, without an
 * exception.</p>
 *
 * <h2>How a document reaches its berth</h2>
 *
 * <p>The columns are fixed, so the preset assigns each section a berth by
 * title rather than reading {@link
 * com.demcha.compose.document.templates.cv.data.Slot}. It has seven:</p>
 *
 * <ul>
 *   <li>skills, a {@link SkillsSection}; languages, a {@link RowsSection};
 *       and education, an {@link EntriesSection} — in the sidebar;</li>
 *   <li>the summary, a {@link ParagraphSection} of one paragraph per line,
 *       and experience, an {@link EntriesSection} — in the main column;</li>
 *   <li>certifications and achievements, {@link EntriesSection}s, as the
 *       credential pair;</li>
 *   <li>the tools, a {@link ParagraphSection} of one tool per line, as the
 *       closing strip.</li>
 * </ul>
 *
 * <p>A section whose title matches no berth is not drawn, a berth with no
 * section takes its heading and its divider with it, and a berth is filled
 * by the first section that names it. Languages are rows rather than
 * levelled skills because this design writes the level out — "Native",
 * "B2 – Upper Intermediate" — which a number could not carry back; their
 * {@code RowStyle} is not read.</p>
 *
 * <h2>The name, the photograph and the marks</h2>
 *
 * <p>The masthead changes colour halfway through the name: the given name in
 * ink, the family name larger and in gold. It reads them from
 * {@code CvName}, which is why this preset wants a structured name — nothing
 * else could tell it where to change.</p>
 *
 * <p>The place each half keeps is fixed in {@code compose}, as high as that half
 * is drawn on the CV's own page. Behind a letter that can be a page with other
 * side margins than the session's first, so where the session holds something
 * already, the CV is laid out in {@code compose} and composed again if its name
 * breaks into another number of lines there. With a side margin set after
 * {@code compose}, or something put before the CV after it, the name can stand
 * over the role or leave a gap above it. A gap also stays where the CV with the
 * right place would move to a page that breaks its name in yet another way.
 * Behind a letter the name can stand over the role where the CV's own page has
 * side margins of more than 60 points, and the CV with the right place fits no
 * page. With nothing before the CV, a long name can stand over the role, or leave
 * a gap, where a {@code pageMargins} rule leaves the first page too low for the CV
 * and it begins on the second.</p>
 *
 * <p>The photograph comes from {@code CvIdentity.portrait()} and is drawn to
 * fill its disc, so a picture that is not square is cut rather than
 * squeezed. An identity without one simply starts at the contact block.</p>
 *
 * <p>Each credential takes the mark its entry names in
 * {@code CvEntry.icon()}, from this preset's own vocabulary —
 * {@code certificate}, {@code trophy}, {@code growth}, {@code star} — and an
 * unknown token is reported as a data error naming the set. An entry with no
 * token is drawn without a mark. Every title the preset draws — a role, a
 * credential — becomes a link when its entry carries
 * {@code CvEntry.link()}.</p>
 *
 * <p>A skill's rating is drawn as five dots, of which its level fills the
 * nearest whole number; a skill the document leaves unlevelled draws no
 * rating rather than five empty dots. The phone, the email and each link are
 * reachable from the PDF, with the {@code tel:} and {@code mailto:} targets
 * built from the values.</p>
 *
 * <h2>Fonts</h2>
 *
 * <p>The sheet is set in Lato. The templates artifact does not carry it: add
 * {@code graph-compose-fonts}, or register the family on the session before
 * {@code compose}, which measures the text and fails without it.</p>
 *
 * <p>Usage:</p>
 * <pre>{@code
 * DocumentTemplate<CvDocument> template = CharcoalGold.create();
 * template.compose(session, cv);
 * }</pre>
 */
public final class CharcoalGold {

    /** Stable identifier of this preset. */
    public static final String ID = "charcoal-gold";

    /** Human-readable name of this preset. */
    public static final String DISPLAY_NAME = "Charcoal Gold";

    /**
     * The margin this preset expects: none. Both columns run to the paper
     * edge and each carries its own padding.
     */
    public static final double RECOMMENDED_MARGIN = 0.0;

    private static final List<String> SUMMARY_KEYS =
            List.of("summary", "profile", "about");
    private static final List<String> EXPERIENCE_KEYS =
            List.of("experience", "employment", "work history", "career");
    private static final List<String> EDUCATION_KEYS =
            List.of("education", "qualifications");
    private static final List<String> TOOL_KEYS =
            List.of("tools", "stack", "software");
    private static final List<String> SKILL_KEYS =
            List.of("skills", "expertise", "competencies");
    private static final List<String> LANGUAGE_KEYS =
            List.of("languages", "language");
    private static final List<String> CERTIFICATION_KEYS =
            List.of("certifications", "certification", "licences", "licenses");
    private static final List<String> ACHIEVEMENT_KEYS =
            List.of("achievements", "achievement", "awards");

    /** The stack that holds the columns of a page; a later page's name adds its index. */
    private static final String GRID = "Body";

    // The columns of a longer CV's plan, in the order they are drawn.
    private static final int SIDE = 0;
    private static final int MAIN = 1;

    private CharcoalGold() {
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

            // Both fills are page backgrounds: a section is only as tall as
            // what it holds, and each column has to reach the foot of the
            // sheet whatever the other one carries.
            document.pageBackgrounds(List.of(
                    PageBackgroundFill.leftColumn(SIDEBAR_WEIGHT, SIDEBAR),
                    PageBackgroundFill.rightColumn(MAIN_WEIGHT, PAPER)));

            SkillsSection skills = berth(sections, SkillsSection.class, SKILL_KEYS);
            RowsSection languages = berth(sections, RowsSection.class, LANGUAGE_KEYS);
            EntriesSection education = berth(sections, EntriesSection.class, EDUCATION_KEYS);
            // Tools first: "Technical Tools" names no other berth, but the
            // summary keys are broad and a document is free to title its
            // closing strip loosely.
            ParagraphSection tools = berth(sections, ParagraphSection.class, TOOL_KEYS);
            ParagraphSection summary = berth(sections, ParagraphSection.class, SUMMARY_KEYS);
            EntriesSection experience = berth(sections, EntriesSection.class, EXPERIENCE_KEYS);
            EntriesSection certifications =
                    berth(sections, EntriesSection.class, CERTIFICATION_KEYS);
            EntriesSection achievements =
                    berth(sections, EntriesSection.class, ACHIEVEMENT_KEYS);

            // The column widths follow the page, as the row's weights did.
            double pageWidth = document.canvas().innerWidth();
            Widths widths = new Widths(pageWidth * SIDEBAR_WEIGHT, pageWidth * MAIN_WEIGHT);

            // The name is drawn first, the sidebar next and the rest of the main
            // column last, under stand-ins as tall as the two halves of the
            // name: a reader that follows the content stream meets the name,
            // then the contact lines. See ReadingOrderColumns.
            DocumentNode nameLayer = nameLayer(widths, doc.identity());
            Consumer<PageFlowBuilder> top = page -> page.name("CharcoalGoldCv").spacing(0);

            Consumer<Map<String, ReadingOrderColumns.Box>> sheet = name -> document.pageFlow(page -> {
                top.accept(page);
                page.addLayerStack(grid -> columns(
                        grid.name(GRID).layer(nameLayer, LayerAlign.TOP_LEFT), widths,
                        side -> CharcoalGoldAside.compose(side, doc.identity(), skills,
                                languages, education),
                        main -> {
                            CharcoalGoldMain.compose(main, doc.identity(),
                                    name.get(CharcoalGoldMain.GIVEN_NAME),
                                    name.get(CharcoalGoldMain.FAMILY_NAME), summary, experience);
                            CharcoalGoldCredentials.compose(main, certifications,
                                    achievements, tools);
                        }));
            });

            ReadingOrderColumns.compose(document, sizeOfName(document, nameLayer), name -> {
                ReadingOrderColumns.Box givenName = name.get(CharcoalGoldMain.GIVEN_NAME);
                ReadingOrderColumns.Box familyName = name.get(CharcoalGoldMain.FAMILY_NAME);
                SheetOrPages.compose(document, () -> sheet.accept(name), top, room -> {
                    if (isSheetWithAnotherPlace(document, name, sheet)) {
                        return document.layoutGraph().totalPages() - room.page();
                    }
                    List<ColumnPages.Block> sideBlocks = CharcoalGoldAside.blocks(doc.identity(),
                            skills, languages, education);
                    List<CharcoalGoldMain.Piece> mainPieces = new ArrayList<>(
                            CharcoalGoldMain.pieces(doc.identity(), givenName, familyName,
                                    summary, experience));
                    CharcoalGoldCredentials.blocks(certifications, achievements, tools)
                            .forEach(block -> mainPieces.add(CharcoalGoldMain.Piece.of(block)));
                    List<ColumnPages.Block> mainBlocks =
                            mainPieces.stream().map(CharcoalGoldMain.Piece::block).toList();
                    Optional<ColumnPages.Plan> here =
                            underTheTop(document, room, widths, sideBlocks, mainBlocks);
                    boolean onTheNextPage = here.isEmpty();
                    ColumnPages.Plan plan = here.orElseGet(() -> split(document, room,
                            room.nextPage(), 1, widths, sideBlocks, mainBlocks));
                    document.pageFlow(page -> {
                        top.accept(page);
                        if (onTheNextPage) {
                            page.addPageBreak(pageBreak -> pageBreak.name("BreakBefore" + GRID));
                        }
                        ColumnPages.addPages(page, plan, GRID, LATER_PAGE_TOP, (gridName, index) ->
                                page.addLayerStack(grid -> {
                                    grid.name(gridName);
                                    if (index == 0) {
                                        grid.layer(nameLayer, LayerAlign.TOP_LEFT);
                                    }
                                    columns(grid, widths,
                                            side -> CharcoalGoldAside.composePage(side, sideBlocks,
                                                    plan.blocks(SIDE, index), index == 0),
                                            main -> CharcoalGoldMain.composePage(main, mainPieces,
                                                    experience, plan.blocks(MAIN, index),
                                                    index == 0));
                                }));
                    });
                    return plan.pages() + (onTheNextPage ? 1 : 0);
                });
            });
        }

        /** The widths of the two columns. */
        private record Widths(double side, double main) {
        }

        /** The layer that draws the name alone, inset to the main column. */
        private static DocumentNode nameLayer(Widths widths, CvIdentity identity) {
            return ReadingOrderColumns.column("NameLayer", widths.side(), 0, "NameColumn",
                    column -> CharcoalGoldMain.composeName(column,
                            ReadingOrderColumns.withoutBlankEnd(identity.name().first()),
                            ReadingOrderColumns.withoutBlankEnd(identity.name().last())));
        }

        /**
         * The sizes of the two halves of the name. They are measured in a stack
         * because they are drawn in one: a stack can break a long name into another
         * number of lines than the page flow does. A stack is not cut, so where the
         * session's first page has no room for it the name is measured in the page
         * flow, which goes on to the next page.
         */
        private static Map<String, ReadingOrderColumns.Box> sizeOfName(DocumentSession document,
                                                                       DocumentNode nameLayer) {
            try {
                return ReadingOrderColumns.measure(document,
                        page -> page.addLayerStack(
                                stack -> stack.layer(nameLayer, LayerAlign.TOP_LEFT)),
                        CharcoalGoldMain.GIVEN_NAME, CharcoalGoldMain.FAMILY_NAME);
            } catch (AtomicNodeTooLargeException noRoomForAStack) {
                return ReadingOrderColumns.measure(document, page -> page.add(nameLayer),
                        CharcoalGoldMain.GIVEN_NAME, CharcoalGoldMain.FAMILY_NAME);
            }
        }

        /**
         * Whether the CV, too tall as its sheet with these places for the name, is
         * in the session as its sheet now, with others. Behind a letter with wide
         * side margins the name is measured in more lines than it has on the CV's
         * own page, and that page can hold the sheet with the place it needs there.
         *
         * @param sheet adds the CV as its sheet, with places of the sizes it is given
         */
        private static boolean isSheetWithAnotherPlace(
                DocumentSession document, Map<String, ReadingOrderColumns.Box> places,
                Consumer<Map<String, ReadingOrderColumns.Box>> sheet) {
            List<DocumentNode> before = document.roots();
            if (before.isEmpty()) {
                return false;
            }
            try {
                // Most longer CVs are too tall without any place for the name too, and one
                // layout tells.
                ReadingOrderColumns.Box none = new ReadingOrderColumns.Box(0, 0);
                sheet.accept(Map.of(CharcoalGoldMain.GIVEN_NAME, none,
                        CharcoalGoldMain.FAMILY_NAME, none));
                document.layoutGraph();
                put(document, before);
                ReadingOrderColumns.compose(document, places, sheet);
                document.layoutGraph();
                return true;
            } catch (AtomicNodeTooLargeException noPageHoldsTheSheet) {
                put(document, before);
                return false;
            }
        }

        private static void put(DocumentSession document, List<DocumentNode> roots) {
            document.clear();
            document.addAll(roots);
        }

        /** The layers of the two columns, the sidebar drawn before the main column. */
        private static void columns(LayerStackBuilder grid, Widths widths,
                                    Consumer<SectionBuilder> side, Consumer<SectionBuilder> main) {
            grid.layer(ReadingOrderColumns.column("SidebarLayer", 0, widths.main(), "Sidebar",
                            side), LayerAlign.TOP_LEFT)
                    .layer(ReadingOrderColumns.column("MainLayer", widths.side(), 0, "MainColumn",
                            main), LayerAlign.TOP_LEFT);
        }

        /**
         * The plan that begins on the page the CV's top ends on, or nothing where
         * the CV begins on the next page, as its sheet would. Under a text the caller
         * put above it the page can have no room for the photograph or for the name.
         * A block that the next page holds can also be taller than this one, which is
         * lower or, between a letter's side margins, narrower. One that the next page
         * does not hold either is refused by the plan made for that page. With nothing
         * in the session before the CV the page would stay blank, and the block is
         * refused. After a page break it does stay blank.
         */
        private static Optional<ColumnPages.Plan> underTheTop(DocumentSession document,
                                                              SheetOrPages.Room room, Widths widths,
                                                              List<ColumnPages.Block> side,
                                                              List<ColumnPages.Block> main) {
            try {
                ColumnPages.Plan plan =
                        split(document, room, room.firstPage(), 0, widths, side, main);
                boolean begins =
                        !plan.blocks(SIDE, 0).isEmpty() && !plan.blocks(MAIN, 0).isEmpty();
                return begins ? Optional.of(plan) : Optional.empty();
            } catch (AtomicNodeTooLargeException tooTallForThisPage) {
                if (document.roots().isEmpty()) {
                    throw tooTallForThisPage;
                }
                return Optional.empty();
            }
        }

        /**
         * Cuts both columns into pages, the first of them {@code firstPage}
         * high and {@code pagesDown} pages below the one the CV's top ends on.
         */
        private static ColumnPages.Plan split(DocumentSession document, SheetOrPages.Room room,
                                              double firstPage, int pagesDown, Widths widths,
                                              List<ColumnPages.Block> side,
                                              List<ColumnPages.Block> main) {
            double laterPages = room.nextPage() - LATER_PAGE_TOP - PAGE_FOOT;
            return ColumnPages.split(document, room.page() + pagesDown, List.of(
                    new ColumnPages.Column(0, widths.main(), SIDEBAR_PAD, SIDEBAR_PAD,
                            firstPage - SIDEBAR_PAD_TOP - PAGE_FOOT, laterPages, inStacks(side)),
                    new ColumnPages.Column(widths.side(), 0, MAIN_PAD_LEFT, MAIN_PAD_RIGHT,
                            firstPage - MAIN_PAD_TOP - PAGE_FOOT, laterPages, inStacks(main))));
        }

        /**
         * The blocks as they are measured: each in a layer stack, as it is on
         * the page. Text can break into other lines in a stack than in the page
         * flow, and on a page with side margins the photograph is wider than its
         * column, which the layout allows in a stack and refuses in a section.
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
