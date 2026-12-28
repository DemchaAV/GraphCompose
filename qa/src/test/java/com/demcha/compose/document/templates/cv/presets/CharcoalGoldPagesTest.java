package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentPageSize;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageMarginRule;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.layout.payloads.ShapeFragmentPayload;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.LayerAlign;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.templates.core.identity.Link;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvEntry;
import com.demcha.compose.document.templates.cv.data.CvIdentity;
import com.demcha.compose.document.templates.cv.data.CvName;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import com.demcha.compose.document.templates.cv.data.ParagraphSection;
import com.demcha.compose.document.templates.cv.data.RowStyle;
import com.demcha.compose.document.templates.cv.data.RowsSection;
import com.demcha.compose.document.templates.cv.data.SkillGroup;
import com.demcha.compose.document.templates.cv.data.SkillsSection;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.IntStream;

import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.LATER_PAGE_TOP;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.MAIN_WEIGHT;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.PAGE_FOOT;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.PAPER;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.RULE_THICKNESS;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.SIDEBAR;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.SIDEBAR_WEIGHT;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.blocksByPage;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.called;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.drawn;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.job;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.lines;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.named;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.says;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.section;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.texts;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;

/**
 * What {@link LongerCvPagesTest} does not see of a longer {@link CharcoalGold} CV: that every gap is the sheet's, that a page
 * is filled to the last tenth of a point, the rail, the two fills, the order of the content stream, the places of the two
 * halves of the name, and what the caller put into the session.
 *
 * <p>It asks of this preset what {@link NavySidebarPagesTest} asks of the other one that is cut the same way.</p>
 */
class CharcoalGoldPagesTest {

    private static final DocumentPageSize PAGE = DocumentPageSize.A4;

    /** What a page keeps free for the rounding in the measured heights. */
    private static final double SLACK = 0.1;

    private static final String GRID = "Body";

    /** A layer stack, in which the name is drawn, breaks this family name into a line more than the page flow does. */
    private static final String HYPHENATED = "Papadopoulos Schmidt-Rottenberger";

    /** The masthead and the summary stand before the first job, and four blocks before the first degree. */
    private static final int BEFORE_THE_JOBS = 2;
    private static final int BEFORE_THE_DEGREES = 4;

    @Test
    void theLongSampleIsComposedOverPagesAndNotAsTheSheet() {
        // A mistake while the pages are composed puts the sheet back, and the render then refuses that.
        LayoutGraph layout = layout(longSample(), session -> { });
        assertThat(layout.totalPages()).isEqualTo(3);
        assertThat(layout.nodes()).filteredOn(node -> String.valueOf(node.semanticName()).matches(GRID + "(_\\d)?"))
                .extracting(PlacedNode::semanticName, PlacedNode::startPage)
                .containsExactly(tuple(GRID, 0), tuple(GRID + "_1", 1), tuple(GRID + "_2", 2));
    }

    @Test
    void theBlocksOfAColumnDrawnTogetherAreTheColumnOfTheSheet() {
        // With every set of sections: the gap above a block depends on which of the others stand before it.
        CvDocument cv = CharcoalGoldFixtures.canonicalCv();
        for (int set = 0; set < 32; set++) {
            Main main = Main.of(cv, (set & 1) > 0, (set & 2) > 0, (set & 4) > 0, (set & 8) > 0, (set & 16) > 0);
            assertThat(drawn(alone(true, main::sheet))).describedAs("the main column, set %d", set)
                    .isEqualTo(drawn(alone(true, column -> main.page(column, main.all(), true)))).isNotEmpty();
        }
        for (int set = 0; set < 16; set++) {
            Aside aside = Aside.of(cv, (set & 1) > 0, (set & 2) > 0, (set & 4) > 0, (set & 8) > 0);
            assertThat(drawn(alone(false, aside::sheet))).describedAs("the sidebar, set %d", set)
                    .isEqualTo(drawn(alone(false, column -> aside.page(column, aside.all(), true)))).hasSizeGreaterThan(5);
        }
    }

    @Test
    void everyTextOnThePagesIsTheSheetsAndStandsAsFarUnderTheOneBeforeIt() {
        CvDocument cv = longSample();
        LayoutGraph layout = layout(cv, session -> { });
        for (boolean main : List.of(true, false)) {
            List<PlacedFragment> sheet = texts(alone(main, main ? Main.of(cv)::sheet : Aside.of(cv)::sheet), "Column");
            List<PlacedFragment> pages = texts(layout, main ? "MainColumn" : "Sidebar");
            assertThat(pages).extracting(LongerCvReading::widthAndPlace)
                    .isEqualTo(sheet.stream().map(LongerCvReading::widthAndPlace).toList());
            for (int i = 1; i < pages.size(); i++) {
                if (pages.get(i).pageIndex() == pages.get(i - 1).pageIndex()) {
                    assertThat(pages.get(i - 1).y() - pages.get(i).y())
                            .describedAs("from the text before it to %s", pages.get(i).path())
                            .isCloseTo(sheet.get(i - 1).y() - sheet.get(i).y(), within(0.02));
                }
            }
        }
    }

    @Test
    void theFirstPageIsFilledToTheLastPointInBothColumns() {
        CvDocument cv = longSample();
        Main main = Main.of(cv);
        assertFilled(cv, 0, "Role_3", height(true, column -> main.page(column, upTo(BEFORE_THE_JOBS + 3), true)));
        Aside aside = Aside.of(cv);
        assertFilled(cv, 0, "Degree_1", height(false, column -> aside.page(column, upTo(BEFORE_THE_DEGREES + 1), true)));
    }

    @Test
    void aLaterPageIsFilledToTheLastPointInBothColumns() {
        // Without the credentials: every later page is planned as high as page 2, and three degrees are lower than they are.
        CvDocument sample = longSample();
        CvDocument cv = new CvDocument(sample.identity(), sample.placements().stream()
                .filter(placement -> !List.of("CERTIFICATIONS", "ACHIEVEMENTS").contains(placement.section().title())).toList());
        LayoutGraph layout = layout(cv, session -> { });
        Main main = Main.of(sample);
        int job = firstOnPageTwo(layout, "Role_");
        assertFilled(cv, 1, "Role_" + (job + 2), LATER_PAGE_TOP
                + height(true, column -> main.page(column, threeFrom(BEFORE_THE_JOBS + job), false)));
        Aside aside = Aside.of(cv);
        int degree = firstOnPageTwo(layout, "Degree_");
        assertFilled(cv, 1, "Degree_" + (degree + 2), LATER_PAGE_TOP
                + height(false, column -> aside.page(column, threeFrom(BEFORE_THE_DEGREES + degree), false)));
    }

    /** With this height, the foot and the tenth a page keeps the block is on the page; with a twentieth of a point less, on the next. */
    private static void assertFilled(CvDocument cv, int page, String block, double height) {
        for (double more : new double[] {0.05, -0.05}) {
            DocumentInsets foot = new DocumentInsets(0, 0, PAGE.height() - height - PAGE_FOOT - SLACK - more, 0);
            LayoutGraph layout = layout(cv, session -> session.pageMargins(List.of(PageMarginRule.page(page + 1, foot))));
            assertThat(named(layout, block).startPage())
                    .describedAs("the page of %s where page %d has %.2f points %s than it needs", block, page + 1, Math.abs(more),
                            more > 0 ? "more" : "less").isEqualTo(more > 0 ? page : page + 1);
        }
    }

    private static List<Integer> upTo(int last) {
        return IntStream.rangeClosed(0, last).boxed().toList();
    }

    private static List<Integer> threeFrom(int first) {
        return List.of(first, first + 1, first + 2);
    }

    private static int firstOnPageTwo(LayoutGraph layout, String block) {
        return IntStream.range(0, 12).filter(index -> named(layout, block + index).startPage() == 1).findFirst().orElseThrow();
    }

    /** On the sheet the line begins at the top of the first job and ends with the text of the last one. */
    @Test
    void theRailOfAPageRunsAlongItsJobsAsOnTheSheet() {
        LayoutGraph sheet = layout(CharcoalGoldFixtures.canonicalCv(), session -> { });
        assertRailRunsAlong(sheet, 0, 0, 2);

        LayoutGraph layout = layout(longSample(), session -> { });
        int first = 0;
        for (int page = 0; page < layout.totalPages(); page++) {
            int here = page;
            int jobs = (int) IntStream.range(0, 12).filter(index -> named(layout, "Role_" + index).startPage() == here).count();
            assertThat(jobs).describedAs("the jobs of page %d", page + 1).isPositive();
            assertRailRunsAlong(layout, page, first, first + jobs - 1);
            first += jobs;
        }
        assertThat(first).isEqualTo(12);
    }

    @Test
    void aJobAloneOnAPageHasTheRailItHasAloneOnTheSheet() {
        CvDocument sample = CharcoalGoldFixtures.canonicalCv();
        LayoutGraph sheet = layout(with(sample, new EntriesSection("EXPERIENCE", List.of(job("Clerk", 3)))), session -> { });
        assertThat(sheet.totalPages()).isEqualTo(1);
        assertRailRunsAlong(sheet, 0, 0, 0);

        LayoutGraph layout = layout(with(sample, new EntriesSection("EXPERIENCE",
                List.of(job("Clerk", 12), job("Clerk", 12), job("Clerk", 40)))), session -> { });
        assertThat(named(layout, "Role_1").startPage()).isZero();
        assertThat(named(layout, "Role_2").startPage()).isEqualTo(1);
        assertRailRunsAlong(layout, 0, 0, 1);
        assertRailRunsAlong(layout, 1, 2, 2);
    }

    private static void assertRailRunsAlong(LayoutGraph layout, int page, int first, int last) {
        PlacedNode title = named(layout, "Role_" + first);
        PlacedNode text = named(layout, "Highlights_" + last);
        assertThat(LongerCvReading.rails(layout, page, RULE_THICKNESS)).describedAs("the rail of page %d", page + 1).singleElement()
                .satisfies(rail -> {
                    assertThat(rail.y() + rail.height()).describedAs("its top")
                            .isCloseTo(title.placementY() + title.placementHeight(), within(0.05));
                    assertThat(rail.y()).describedAs("its foot").isCloseTo(text.placementY(), within(0.05));
                });
    }

    @Test
    void bothColumnsOfALaterPageBeginUnderTheSameTopMarginAndLeaveTheirGapBehind() {
        LayoutGraph layout = layout(longSample(), session -> { });
        for (String column : List.of("Sidebar", "MainColumn")) {
            double top = texts(layout, column).stream().filter(text -> text.pageIndex() == 1)
                    .mapToDouble(text -> text.y() + text.height()).max().orElseThrow();
            assertThat(PAGE.height() - top).describedAs("the top of the first text of %s on page 2", column)
                    .isCloseTo(LATER_PAGE_TOP, within(0.05));
        }
    }

    /** Two columns of three entries, a line between them. The hairline above them is left out at a page's top. */
    @Test
    void theCredentialsMoveToThePageWithTheirDividerAndWithoutTheirHairline() {
        CvDocument sample = CharcoalGoldFixtures.canonicalCv();
        LayoutGraph sheet = layout(sample, session -> { });
        assertThat(named(sheet, "CredentialsRule").startPage()).isZero();

        List<CvEntry> jobs = new ArrayList<>(section(sample, EntriesSection.class, "EXPERIENCE").entries());
        jobs.add(job("Clerk", 5));
        LayoutGraph layout = layout(with(sample, new EntriesSection("EXPERIENCE", jobs)), session -> { });
        assertThat(named(layout, "Role_3").startPage()).isZero();
        for (int entry = 0; entry < 3; entry++) {
            assertThat(named(layout, "CertificationName_" + entry).startPage()).isEqualTo(1);
            assertThat(named(layout, "AchievementName_" + entry).startPage()).isEqualTo(1);
        }
        assertThat(layout.nodes()).extracting(PlacedNode::semanticName).doesNotContain("CredentialsRule");
        PlacedFragment divided = achievements(layout);
        assertThat(divided.pageIndex()).isEqualTo(1);
        assertThat(divided.x()).isCloseTo(achievements(sheet).x(), within(0.01));
        assertThat(divided.height()).isCloseTo(achievements(sheet).height(), within(0.01));
    }

    /** The box of the right column, whose left border is the line between the two. */
    private static PlacedFragment achievements(LayoutGraph layout) {
        return layout.fragments().stream().filter(fragment -> fragment.path().matches(".*/Achievements\\[\\d+]")
                && fragment.payload() instanceof ShapeFragmentPayload shape && shape.sideBorders() != null
                && shape.sideBorders().left() != null).findFirst().orElseThrow();
    }

    @Test
    void theHairlineInTheSidebarStaysBehindWhenItsBlockOpensAPage() {
        CvDocument cv = with(CharcoalGoldFixtures.canonicalCv(), SkillsSection.of("SKILLS", SkillGroup.of("Core",
                IntStream.range(0, 26).mapToObj(index -> "Skill " + index).toArray(String[]::new))));
        LayoutGraph layout = layout(cv, session -> { });
        assertThat(named(layout, "Skills").startPage()).isEqualTo(1);
        // The one between the contact lines and the skills is gone, and the two under the skills are there.
        assertThat(layout.nodes()).filteredOn(node -> String.valueOf(node.semanticName()).startsWith("Divider_"))
                .extracting(PlacedNode::semanticName, PlacedNode::startPage)
                .containsExactly(tuple("Divider_AfterSkills", 1), tuple("Divider_AfterLanguages", 1));
    }

    @Test
    void aLongerCvWithoutAPhotographBeginsWithTheContactLinesWhereTheSheetDoes() {
        CvDocument sample = withoutPhotograph(CharcoalGoldFixtures.canonicalCv());
        CvDocument longer = withoutPhotograph(longSample());
        LayoutGraph sheet = layout(sample, session -> { });
        LayoutGraph pages = layout(longer, session -> { });
        assertThat(sheet.totalPages()).isEqualTo(1);
        assertThat(pages.totalPages()).isGreaterThan(1);
        PlacedFragment first = texts(pages, "Sidebar").get(0);
        assertThat(first.pageIndex()).isZero();
        assertThat(first.y()).isCloseTo(texts(sheet, "Sidebar").get(0).y(), within(0.01));
    }

    private static CvDocument withoutPhotograph(CvDocument cv) {
        CvIdentity who = cv.identity();
        return new CvDocument(new CvIdentity(who.name(), who.jobTitle(), who.contact(), who.links(), Optional.empty()), cv.placements());
    }

    @Test
    void theContentStreamOfALongerCvBeginsWithTheNameThenTheContactLines() throws Exception {
        try (PDDocument pdf = pdf(longSample())) {
            String first = says(pdf, 1);
            assertThat(first).startsWith("ANASTASIASMITH");
            assertThat(first).containsSubsequence("ANASTASIASMITH", "CONTACT", "+447700900123", "hello@anastasiasmith.com", "SKILLS",
                    "PROJECTMANAGER", "Results-driven", "EXPERIENCE", "Clerk0");
            for (int page = 2; page <= pdf.getNumberOfPages(); page++) {
                assertThat(says(pdf, page)).describedAs("page %d", page).doesNotContain("ANASTASIA").doesNotContain("CONTACT");
            }
            assertThat(says(pdf, 2)).containsSubsequence("Degree", "Clerk");
        }
    }

    @Test
    void bothFillsRunDownEveryPage() throws Exception {
        CvDocument sample = CharcoalGoldFixtures.canonicalCv();
        List<CvEntry> jobs = new ArrayList<>(section(sample, EntriesSection.class, "EXPERIENCE").entries());
        jobs.add(job("Clerk", 5));
        int split = (int) (PAGE.width() * SIDEBAR_WEIGHT);
        // One with both columns on page 2, and one whose sidebar ends on page 1.
        for (CvDocument cv : List.of(longSample(), with(sample, new EntriesSection("EXPERIENCE", jobs)))) {
            try (PDDocument pdf = pdf(cv)) {
                assertThat(pdf.getNumberOfPages()).isGreaterThan(1);
                for (int page = 0; page < pdf.getNumberOfPages(); page++) {
                    BufferedImage image = new PDFRenderer(pdf).renderImageWithDPI(page, 72);
                    for (int y = 1; y < image.getHeight() - 1; y += 10) {
                        assertThat(image.getRGB(split - 6, y) & 0xFFFFFF).describedAs("the sidebar of page %d at %d", page + 1, y)
                                .isEqualTo(SIDEBAR.color().getRGB() & 0xFFFFFF);
                        assertThat(image.getRGB(split + 8, y) & 0xFFFFFF).describedAs("the paper of page %d at %d", page + 1, y)
                                .isEqualTo(PAPER.color().getRGB() & 0xFFFFFF);
                    }
                }
            }
        }
    }

    @Test
    void aBlockTallerThanAPageIsRefusedByItsNameAndNoNodeOfTheCvIsLeft() {
        CvDocument sample = CharcoalGoldFixtures.canonicalCv();
        assertRefused("Experience_1", with(sample, new EntriesSection("EXPERIENCE", List.of(job("Clerk0", 2), job("Clerk1", 70)))));
        assertRefused("Summary", with(sample, new ParagraphSection("Summary", lines(80))));
        assertRefused("Credentials", with(sample, new EntriesSection("ACHIEVEMENTS",
                IntStream.range(0, 30).mapToObj(index -> CvEntry.builder("Award " + index).subtitle("Leeds").date("2020").build()).toList())));
        assertRefused("TechnicalTools", with(sample, new ParagraphSection("TECHNICAL TOOLS", lines(700))));
        assertRefused("Skills", with(sample, SkillsSection.of("SKILLS", SkillGroup.of("Core",
                IntStream.range(0, 60).mapToObj(index -> "Skill " + index).toArray(String[]::new)))));
        RowsSection.Builder languages = RowsSection.builder("LANGUAGES", RowStyle.PLAIN);
        IntStream.range(0, 60).forEach(index -> languages.row("Language " + index, "Native"));
        assertRefused("Languages", with(sample, languages.build()));
        assertRefused("Masthead", called(sample, CvName.of("Olivia", "Montgomery ".repeat(24))));
    }

    private static void assertRefused(String block, CvDocument cv) {
        try (DocumentSession session = session()) {
            session.pageFlow(page -> page.name("CallersOwn").addParagraph("A line before."));
            assertThatThrownBy(() -> CharcoalGold.create().compose(session, cv)).describedAs("the refusal of %s", block)
                    .isInstanceOf(AtomicNodeTooLargeException.class).hasMessageContaining(block + "Block");
            assertThat(session.roots()).extracting(DocumentNode::name).containsExactly("CallersOwn");
        }
    }

    @Test
    void aPageSizeSetAfterComposeDoesNotChangeWhichBlocksShareAPage() {
        try (DocumentSession session = session()) {
            CharcoalGold.create().compose(session, longSample());
            List<String> pages = blocksByPage(session.layoutGraph());
            session.pageSize(PAGE.width(), 2 * PAGE.height());
            assertThat(blocksByPage(session.layoutGraph())).describedAs("the blocks on a page twice as tall").isEqualTo(pages);
            // The columns of page 1 are too tall for this page, and a stack is not cut.
            session.pageSize(PAGE.width(), PAGE.height() - 150);
            assertThatThrownBy(session::layoutGraph).isInstanceOf(AtomicNodeTooLargeException.class).hasMessageContaining(GRID);
        }
    }

    /** The preset takes the caller's page, so a smaller one is filled by its own height and width. */
    @Test
    void aLongerCvOnTheCallersPageIsCutByThatPage() {
        for (DocumentPageSize size : List.of(DocumentPageSize.LETTER, DocumentPageSize.of(700, 640))) {
            try (DocumentSession session = GraphCompose.document().pageSize(size).margin(DocumentInsets.of(12)).create()) {
                CharcoalGold.create().compose(session, longSample());
                LayoutGraph layout = session.layoutGraph();
                assertThat(layout.totalPages()).isGreaterThan(2);
                for (String column : List.of("Sidebar", "MainColumn")) {
                    assertThat(texts(layout, column)).allSatisfy(text -> {
                        assertThat(text.y()).describedAs("the foot of %s", text.path()).isGreaterThan(12 + PAGE_FOOT - 0.01);
                        assertThat(text.x() + text.width()).isLessThan(size.width() - 12);
                    });
                }
            }
        }
    }

    // -- the name --------------------------------------------------------

    /** What the tests of this name rest on. */
    @Test
    void theHyphenatedNameHasALineMoreInAStackThanInThePageFlow() {
        Consumer<SectionBuilder> name = column -> CharcoalGoldMain.composeName(column, "Jo", HYPHENATED);
        DocumentNode layer = ReadingOrderColumns.column("Layer", PAGE.width() * SIDEBAR_WEIGHT, 0, "Column", name);
        try (DocumentSession session = session()) {
            session.pageFlow(page -> page.spacing(0).add(layer));
            assertThat(named(alone(true, name), CharcoalGoldMain.FAMILY_NAME).placementHeight())
                    .isGreaterThan(named(session.layoutGraph(), CharcoalGoldMain.FAMILY_NAME).placementHeight() + 5);
        }
    }

    @Test
    void aHyphenatedNameStandsClearOfTheJobTitleWithNoEmptyLineBetween() {
        for (CvName name : List.of(CvName.of("Jo", HYPHENATED), CvName.of("Jo", HYPHENATED + "\n"), CvName.of(HYPHENATED, "Martinez"),
                CvName.of(HYPHENATED + "\n", "Martinez"))) {
            for (Consumer<DocumentSession> before : List.<Consumer<DocumentSession>>of(session -> { }, letter(0), letter(60))) {
                assertNameHasItsPlace(layout(called(shortSample(), name), before), name);
                assertNameHasItsPlace(layout(called(longSample(), name), before), name);
            }
        }
    }

    @Test
    void aHyphenatedNameOnAFirstPageWithSideMarginsStandsClearToo() {
        for (double side : new double[] {20, 30, 40}) {
            for (CvName name : List.of(CvName.of(HYPHENATED, "Martinez"), CvName.of("Jo", HYPHENATED))) {
                assertNameHasItsPlace(layout(called(shortSample(), name),
                        session -> session.pageMargins(List.of(PageMarginRule.page(1, new DocumentInsets(0, side, 0, side))))), name);
            }
        }
    }

    /** The sheet has room for the name in as many lines as the page flow gives it, and not for one more. */
    @Test
    void aNameThatMakesTheCvTallerThanItsPageTakesItToASecondOne() {
        CvName name = CvName.of("Jo", HYPHENATED + "\n");
        for (Consumer<DocumentSession> before : List.<Consumer<DocumentSession>>of(session -> { }, letter(0))) {
            LayoutGraph layout = layout(called(CharcoalGoldFixtures.canonicalCv(), name), before);
            int first = named(layout, GRID).startPage();
            assertThat(layout.totalPages()).isEqualTo(first + 2);
            assertThat(named(layout, "TechnicalTools").startPage()).isEqualTo(first + 1);
            assertNameHasItsPlace(layout, name);
        }
    }

    /**
     * Behind this letter the name has a line more on the CV's own page than on the letter's. With a profile of so many lines
     * the sheet holds the CV with the lower place only.
     */
    @Test
    void aNameBehindALetterThatMakesTheCvTallerThanItsPageTakesItToASecondOne() {
        CvName name = CvName.of("Anna Maria Sophia", "Garcia Marquez");
        int onTwoPages = 0;
        for (int lines = 40; lines <= 56; lines++) {
            LayoutGraph layout = layout(called(ofAProfile(lines), name), session -> {
                session.pageMargins(List.of(PageMarginRule.from(2, new DocumentInsets(0, 40, 0, 40))));
                session.pageFlow(page -> page.name("Letter").addParagraph("A line before.").addPageBreak(pageBreak -> { }));
            });
            assertThat(named(layout, GRID).startPage()).isEqualTo(1);
            assertNameHasItsPlace(layout, name);
            onTwoPages += layout.totalPages() == 3 ? 1 : 0;
        }
        assertThat(onTwoPages).describedAs("CVs that need a second page").isBetween(1, 16);
    }

    /**
     * On the letter's page the name has a line more than on the CV's own, and the sheet with a place of that height is too
     * tall for any page. The next page holds the CV whole with the place it needs there, so it is not cut under the letter.
     */
    @Test
    void aCvItsOwnPageHoldsIsNotCutBehindALetterWithWideSideMargins() {
        CvName name = CvName.of("Olivia", "Hammersmith");
        for (int lines = 44; lines <= 52; lines++) {
            CvDocument cv = called(ofAProfile(lines), name);
            assertThat(layout(cv, session -> { }).totalPages()).describedAs("the premise: one page with %d lines", lines).isEqualTo(1);
            LayoutGraph layout = layout(cv, session -> {
                session.pageMargins(List.of(PageMarginRule.page(1, new DocumentInsets(0, 60, 0, 60))));
                session.pageFlow(page -> page.name("Letter").addParagraph("A line before.").spacer(10, 300));
            });
            assertThat(layout.totalPages()).describedAs("the letter's page and the CV's with %d lines", lines).isEqualTo(2);
            assertThat(named(layout, GRID).startPage()).isEqualTo(1);
            assertNameHasItsPlace(layout, name);
        }
    }

    /**
     * The CV's page breaks the name into the lines it has on the letter's, so the sheet is too tall there. Without a place for
     * the name that page holds it, and with the lower place it needs on the page after that, that one does. No sheet that was
     * only tried may stay: the session gets one root from the CV.
     */
    @Test
    void aSheetThatWasOnlyTriedBehindALetterDoesNotStayInTheSession() {
        CvName name = CvName.of("Olivia", "Hammersmith");
        for (int lines = 44; lines <= 52; lines++) {
            CvDocument cv = called(ofAProfile(lines), name);
            try (DocumentSession session = session()) {
                session.pageMargins(List.of(PageMarginRule.page(1, new DocumentInsets(0, 60, 0, 60)),
                        PageMarginRule.page(2, new DocumentInsets(0, 60, 0, 60))));
                session.pageFlow(page -> page.name("Letter").addParagraph("A line before.").addPageBreak(pageBreak -> { }));
                List<DocumentNode> before = session.roots();
                CharcoalGold.create().compose(session, cv);
                assertThat(session.roots()).describedAs("the letter and the CV with %d lines", lines).hasSize(before.size() + 1)
                        .startsWith(before.toArray(DocumentNode[]::new));
                LayoutGraph layout = session.layoutGraph();
                assertThat(named(layout, GRID).startPage()).isEqualTo(1);
                assertNameHasItsPlace(layout, name);
            }
        }
    }

    /**
     * Under this letter the name has a line less than on the next page, whose side margins are wider. The sheet stands on the
     * next page only with the places of the lower name, and with the right ones the CV begins under the letter. It keeps those
     * places there, as a gap, and the line break at the end of the last name adds no line to it.
     */
    @Test
    void aLineBreakAfterTheNameChangesNothingWhereTheSheetHasNoRoomForTheRightPlace() {
        CvName name = CvName.of("Maximilian Alexander", "Smith-Robertson");
        int withAGap = 0;
        for (int lines = 16; lines <= 44; lines += 2) {
            CvDocument cv = ofAProfile(lines);
            Consumer<DocumentSession> letter = session -> {
                session.pageMargins(List.of(PageMarginRule.page(2, new DocumentInsets(0, 60, 0, 60))));
                session.pageFlow(page -> page.name("Letter").addParagraph("A line before.").spacer(10, 103));
            };
            LayoutGraph layout = layout(called(cv, name), letter);
            for (String half : List.of(CharcoalGoldMain.GIVEN_NAME, CharcoalGoldMain.FAMILY_NAME)) {
                assertThat(named(layout, half + "Place").placementHeight()).describedAs("the place of %s with %d lines", half, lines)
                        .isGreaterThanOrEqualTo(named(layout, half).placementHeight() - 0.01);
            }
            assertThat(placed(layout(called(cv, CvName.of(name.first(), name.last() + "\n")), letter), 0))
                    .describedAs("a line break after the name with %d lines", lines).isEqualTo(placed(layout, 0));
            withAGap += named(layout, "FamilyNamePlace").placementHeight() > named(layout, "FamilyName").placementHeight() + 1 ? 1 : 0;
        }
        assertThat(withAGap).describedAs("CVs whose right place has no room on the next page").isPositive();
    }

    @Test
    void aCvBehindAPageTooLowForItsNameIsDrawnAsAlone() {
        // A stack with the two halves needs 123.3 points with the column's padding.
        for (CvDocument cv : List.of(CharcoalGoldFixtures.canonicalCv(), called(shortSample(), CvName.of("Jo", HYPHENATED)))) {
            List<String> alone = placed(layout(cv, session -> { }), 0);
            for (double room : new double[] {60, 122, 125}) {
                LayoutGraph layout = layout(cv, session -> {
                    session.pageMargins(List.of(PageMarginRule.page(1, new DocumentInsets(PAGE.height() - room, 0, 0, 0))));
                    session.pageFlow(page -> page.name("Letter").addParagraph("A line before.").addPageBreak(pageBreak -> { }));
                });
                assertThat(placed(layout, 1)).describedAs("the CV behind a page with room for %s points", room).isEqualTo(alone);
            }
        }
    }

    /** Both halves have a place as high as they are drawn, neither ends with an empty line, and what is under each begins at its foot. */
    private static void assertNameHasItsPlace(LayoutGraph layout, CvName name) {
        for (String half : List.of(CharcoalGoldMain.GIVEN_NAME, CharcoalGoldMain.FAMILY_NAME)) {
            assertThat(named(layout, half + "Place").placementHeight()).describedAs("the place of %s in %s", half, name)
                    .isCloseTo(named(layout, half).placementHeight(), within(0.01));
        }
        PlacedFragment given = half(layout, CharcoalGoldMain.GIVEN_NAME);
        PlacedFragment family = half(layout, CharcoalGoldMain.FAMILY_NAME);
        PlacedNode title = named(layout, "JobTitle");
        assertThat(title.startPage()).isEqualTo(family.pageIndex());
        assertThat(given.y()).describedAs("the foot of the first name of %s", name).isCloseTo(family.y() + family.height(), within(0.05));
        assertThat(family.y()).describedAs("the foot of the last name of %s", name)
                .isCloseTo(title.placementY() + title.placementHeight(), within(0.05));
    }

    private static PlacedFragment half(LayoutGraph layout, String half) {
        PlacedFragment drawn = layout.fragments().stream().filter(fragment -> fragment.path().contains("/" + half + "["))
                .filter(fragment -> fragment.payload() instanceof ParagraphFragmentPayload).findFirst().orElseThrow();
        // A stack can leave an empty line in the middle of a hyphenated name, but none may stand at its end.
        assertThat(((ParagraphFragmentPayload) drawn.payload()).lines()).last().satisfies(line ->
                assertThat(line.text()).describedAs("the last line of %s", half).isNotBlank());
        return drawn;
    }

    private static Consumer<DocumentSession> letter(double side) {
        return session -> {
            session.pageMargins(List.of(PageMarginRule.page(1, new DocumentInsets(20, side, 20, side))));
            session.pageFlow(page -> page.name("Letter").addParagraph("A line before.").addPageBreak(pageBreak -> { }));
        };
    }

    // -- the caller's session ---------------------------------------------

    @Test
    void aLetterBeforeALongerCvChangesNothingInIt() {
        List<String> alone = placed(layout(longSample(), session -> { }), 0);
        for (double side : new double[] {0, 60, 170}) {
            assertThat(placed(layout(longSample(), letter(side)), 1)).describedAs("the CV behind a letter with side margins of %s", side)
                    .isEqualTo(alone);
        }
        // Between margins of 200 points the name has no width. The places kept for it, which nothing is drawn in, then have none.
        Predicate<String> placeOfTheName = node -> node.matches("(Masthead|GivenNamePlace|FamilyNamePlace) .*");
        assertThat(placed(layout(longSample(), letter(200)), 1)).filteredOn(placeOfTheName.negate())
                .isEqualTo(alone.stream().filter(placeOfTheName.negate()).toList());
    }

    @Test
    void aLongerCvUnderATextBeginsThereOrOnTheNextPageAndLeavesNoneEmpty() {
        List<String> alone = placed(layout(longSample(), session -> { }), 0);
        // The masthead needs 176.2 points with the column's padding and the foot, and the photograph less than that.
        for (double left : new double[] {176, 150, 100, 20}) {
            assertThat(placed(layout(longSample(), textWithLeft(left)), 1)).describedAs("the CV where page 1 has %s points left", left)
                    .isEqualTo(alone);
        }
        LayoutGraph under = layout(longSample(), textWithLeft(178));
        assertThat(named(under, GRID).startPage()).isZero();
        assertThat(named(under, CharcoalGoldMain.FAMILY_NAME).startPage()).isZero();
        assertThat(named(under, "ProfilePhoto").startPage()).isZero();
        assertThat(named(under, "Contact").startPage()).isEqualTo(1);
    }

    /** Without a photograph the sidebar begins with the contact lines. Five of them need less room than the masthead, and seven need more. */
    @Test
    void aLongerCvUnderATextWithRoomForTheNameButNotForTheContactLinesBeginsOnTheNextPage() {
        CvDocument fiveLines = withoutPhotograph(longSample());
        assertThat(named(layout(fiveLines, textWithLeft(178)), GRID).startPage()).isZero();
        CvIdentity who = fiveLines.identity();
        List<Link> links = new ArrayList<>(who.links());
        links.add(new Link("example.com/one", "https://example.com/one"));
        links.add(new Link("example.com/two", "https://example.com/two"));
        CvDocument sevenLines = new CvDocument(new CvIdentity(who.name(), who.jobTitle(), who.contact(), links), fiveLines.placements());
        assertThat(placed(layout(sevenLines, textWithLeft(178)), 1)).isEqualTo(placed(layout(sevenLines, session -> { }), 0));
    }

    /** The skills are taller than a page between the margins of the first one, and the photograph is taller than the second. */
    @Test
    void aLongerCvUnderATextOnAPageTooNarrowOrTooLowForABlockBeginsOnTheNextPage() {
        List<String> alone = placed(layout(longSample(), session -> { }), 0);
        for (DocumentInsets margins : List.of(new DocumentInsets(0, 72, 0, 72), new DocumentInsets(PAGE.height() - 80, 0, 0, 0))) {
            LayoutGraph under = layout(longSample(), session -> {
                session.pageMargins(List.of(PageMarginRule.page(1, margins)));
                session.pageFlow(page -> page.name("Above").addParagraph("A line before."));
            });
            assertThat(placed(under, 1)).describedAs("the CV under a text on a page with margins of %s", margins).isEqualTo(alone);
        }
    }

    @Test
    void aLongerCvOnAFirstPageTooNarrowForABlockIsRefusedAndLeavesNoBlankPage() {
        try (DocumentSession session = session()) {
            session.pageMargins(List.of(PageMarginRule.page(1, new DocumentInsets(0, 72, 0, 72))));
            assertThatThrownBy(() -> CharcoalGold.create().compose(session, longSample()))
                    .isInstanceOf(AtomicNodeTooLargeException.class).hasMessageContaining("SkillsBlock");
            assertThat(session.roots()).isEmpty();
        }
    }

    private static Consumer<DocumentSession> textWithLeft(double left) {
        return session -> session.pageFlow(page -> page.name("Above")
                .addShape(shape -> shape.name("Before").size(40, PAGE.height() - left)));
    }

    @Test
    void aCvThatBeginsOnTheNextPageIsPlannedByThatPagesMargins() {
        for (DocumentInsets margins : List.of(new DocumentInsets(0, 30, 0, 30), new DocumentInsets(60, 0, 60, 0))) {
            LayoutGraph layout = layout(longSample(), session -> {
                session.pageMargins(List.of(PageMarginRule.from(2, margins)));
                textWithLeft(100).accept(session);
            });
            List<PlacedNode> pages = layout.nodes().stream()
                    .filter(node -> String.valueOf(node.semanticName()).matches(GRID + "(_\\d+)?")).toList();
            assertThat(pages).describedAs("the CV's pages with margins of %s from page 2 on", margins).hasSizeGreaterThan(2)
                    .extracting(PlacedNode::startPage).isEqualTo(IntStream.rangeClosed(1, pages.size()).boxed().toList());
            assertThat(layout.totalPages()).isEqualTo(pages.size() + 1);
        }
    }

    @Test
    void aLongerCvOnAPageWithSideMarginsIsDrawnToo() {
        LayoutGraph layout = layout(longSample(), session -> session.pageMargins(
                List.of(PageMarginRule.from(1, new DocumentInsets(0, 20, 0, 20)))));
        assertThat(layout.totalPages()).isGreaterThan(2);
        assertThat(named(layout, GRID).startPage()).isZero();
        assertThat(named(layout, GRID + "_1").startPage()).isEqualTo(1);
    }

    // -- the two columns --------------------------------------------------

    /** The main column of a CV, as the sheet draws it and as a page of a longer CV does. */
    private record Main(CvIdentity who, ReadingOrderColumns.Box given, ReadingOrderColumns.Box family, ParagraphSection summary,
                        EntriesSection jobs, EntriesSection certifications, EntriesSection achievements, ParagraphSection tools) {

        static Main of(CvDocument cv) {
            return of(cv, true, true, true, true, true);
        }

        static Main of(CvDocument cv, boolean summary, boolean jobs, boolean certifications, boolean achievements, boolean tools) {
            LayoutGraph name = alone(true, column -> CharcoalGoldMain.composeName(column, cv.identity().name().first(),
                    cv.identity().name().last()));
            return new Main(cv.identity(), box(name, CharcoalGoldMain.GIVEN_NAME), box(name, CharcoalGoldMain.FAMILY_NAME),
                    summary ? section(cv, ParagraphSection.class, "Summary") : null,
                    jobs ? section(cv, EntriesSection.class, "EXPERIENCE") : null,
                    certifications ? section(cv, EntriesSection.class, "CERTIFICATIONS") : null,
                    achievements ? section(cv, EntriesSection.class, "ACHIEVEMENTS") : null,
                    tools ? section(cv, ParagraphSection.class, "TECHNICAL TOOLS") : null);
        }

        private static ReadingOrderColumns.Box box(LayoutGraph layout, String name) {
            return new ReadingOrderColumns.Box(named(layout, name).placementWidth(), named(layout, name).placementHeight());
        }

        void sheet(SectionBuilder column) {
            CharcoalGoldMain.compose(column, who, given, family, summary, jobs);
            CharcoalGoldCredentials.compose(column, certifications, achievements, tools);
            column.name("Column");
        }

        void page(SectionBuilder column, List<Integer> blocks, boolean first) {
            CharcoalGoldMain.composePage(column, pieces(), jobs, blocks, first);
        }

        List<Integer> all() {
            return upTo(pieces().size() - 1);
        }

        private List<CharcoalGoldMain.Piece> pieces() {
            List<CharcoalGoldMain.Piece> pieces = new ArrayList<>(CharcoalGoldMain.pieces(who, given, family, summary, jobs));
            CharcoalGoldCredentials.blocks(certifications, achievements, tools)
                    .forEach(block -> pieces.add(CharcoalGoldMain.Piece.of(block)));
            return pieces;
        }
    }

    /** The same of the sidebar. */
    private record Aside(CvIdentity who, SkillsSection skills, RowsSection languages, EntriesSection education) {

        static Aside of(CvDocument cv) {
            return of(cv, true, true, true, true);
        }

        static Aside of(CvDocument cv, boolean photograph, boolean skills, boolean languages, boolean education) {
            return new Aside(photograph ? cv.identity() : withoutPhotograph(cv).identity(),
                    skills ? section(cv, SkillsSection.class, "SKILLS") : null,
                    languages ? section(cv, RowsSection.class, "LANGUAGES") : null,
                    education ? section(cv, EntriesSection.class, "EDUCATION") : null);
        }

        void sheet(SectionBuilder column) {
            CharcoalGoldAside.compose(column, who, skills, languages, education);
            column.name("Column");
        }

        void page(SectionBuilder column, List<Integer> blocks, boolean first) {
            CharcoalGoldAside.composePage(column, blocks(), blocks, first);
        }

        List<Integer> all() {
            return upTo(blocks().size() - 1);
        }

        private List<ColumnPages.Block> blocks() {
            return CharcoalGoldAside.blocks(who, skills, languages, education);
        }
    }

    /** A column drawn alone, in a stack as on the sheet, on a page that is tall enough. */
    private static LayoutGraph alone(boolean main, Consumer<SectionBuilder> column) {
        try (DocumentSession session = GraphCompose.document().pageSize(PAGE.width(), 9000).margin(DocumentInsets.zero()).create()) {
            session.pageFlow(page -> page.spacing(0).addLayerStack(stack -> stack.layer(ReadingOrderColumns.column("Layer",
                    main ? PAGE.width() * SIDEBAR_WEIGHT : 0, main ? 0 : PAGE.width() * MAIN_WEIGHT, "Column", column), LayerAlign.TOP_LEFT)));
            return session.layoutGraph();
        }
    }

    private static double height(boolean main, Consumer<SectionBuilder> column) {
        return named(alone(main, column), "Column").placementHeight();
    }

    // -- the CVs -----------------------------------------------------------

    /** The sample with twelve jobs and ten degrees: three pages, with both columns on the first two. */
    private static CvDocument longSample() {
        EntriesSection.Builder degrees = EntriesSection.builder("EDUCATION");
        IntStream.range(0, 10).forEach(index -> degrees.entry(CvEntry.builder("Degree " + index).subtitle("Leeds School")
                .date("2010").build()));
        return with(with(CharcoalGoldFixtures.canonicalCv(), degrees.build()), new EntriesSection("EXPERIENCE",
                IntStream.range(0, 12).mapToObj(index -> job("Clerk" + index, 5)).toList()));
    }

    /** The sample with one job, which leaves room for a name of more lines. */
    private static CvDocument shortSample() {
        return with(CharcoalGoldFixtures.canonicalCv(), new EntriesSection("EXPERIENCE", List.of(job("Clerk", 3))));
    }

    /** A profile of so many lines and one job. */
    private static CvDocument ofAProfile(int lines) {
        CvDocument sample = CharcoalGoldFixtures.canonicalCv();
        return CvDocument.builder().identity(sample.identity()).sections(new ParagraphSection("Profile", lines(lines)),
                new EntriesSection("Experience", List.of(job("Clerk", 1)))).build();
    }

    private static List<String> placed(LayoutGraph layout, int from) {
        return LongerCvReading.placed(layout, GRID, from);
    }

    private static PDDocument pdf(CvDocument cv) throws Exception {
        try (DocumentSession session = session()) {
            CharcoalGold.create().compose(session, cv);
            return Loader.loadPDF(session.toPdfBytes());
        }
    }

    private static LayoutGraph layout(CvDocument cv, Consumer<DocumentSession> before) {
        try (DocumentSession session = session()) {
            before.accept(session);
            CharcoalGold.create().compose(session, cv);
            return session.layoutGraph();
        }
    }

    private static DocumentSession session() {
        return GraphCompose.document().pageSize(PAGE).margin(DocumentInsets.zero()).create();
    }
}
