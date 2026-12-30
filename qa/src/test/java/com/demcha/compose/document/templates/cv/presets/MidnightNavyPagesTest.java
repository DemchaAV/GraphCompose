package com.demcha.compose.document.templates.cv.presets;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentPageSize;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageMarginRule;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.templates.core.identity.Link;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvEntry;
import com.demcha.compose.document.templates.cv.data.CvIdentity;
import com.demcha.compose.document.templates.cv.data.CvName;
import com.demcha.compose.document.templates.cv.data.CvSkill;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import com.demcha.compose.document.templates.cv.data.ParagraphSection;
import com.demcha.compose.document.templates.cv.data.SkillGroup;
import com.demcha.compose.document.templates.cv.data.SkillsSection;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.stream.IntStream;
import java.util.stream.Stream;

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
import static com.demcha.compose.document.templates.cv.presets.MidnightNavyStyles.ASIDE_RATIO;
import static com.demcha.compose.document.templates.cv.presets.MidnightNavyStyles.LATER_PAGE_TOP;
import static com.demcha.compose.document.templates.cv.presets.MidnightNavyStyles.MAIN_PAD_TOP;
import static com.demcha.compose.document.templates.cv.presets.MidnightNavyStyles.MAIN_RATIO;
import static com.demcha.compose.document.templates.cv.presets.MidnightNavyStyles.NAVY;
import static com.demcha.compose.document.templates.cv.presets.MidnightNavyStyles.PAGE_FOOT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;

/**
 * What {@link LongerCvPagesTest} does not see of a longer {@link MidnightNavy} CV: that every block is drawn as on the sheet
 * and stands as far under the one before it, that a page is filled to the last tenth of a point, the rail, the plate, the order
 * of the content stream, and where a CV begins under what the caller put into the session.
 */
class MidnightNavyPagesTest {

    private static final DocumentPageSize PAGE = DocumentPageSize.A4;

    /** What a page keeps free for the rounding in the measured heights. */
    private static final double SLACK = 0.1;

    private static final String GRID = "PageGrid";
    private static final String JOB = "EntryTitle";
    private static final String DEGREE = "EducationEntry";

    /** The summary stands before the first job, and two blocks before the first degree. */
    private static final int BEFORE_THE_JOBS = 1;
    private static final int BEFORE_THE_DEGREES = 2;

    @Test
    void theLongSampleIsComposedOverPagesAndNotAsTheSheet() {
        // A mistake while the pages are composed puts the sheet back, and the render then refuses that.
        LayoutGraph layout = layout(longSample(), session -> { });
        assertThat(layout.totalPages()).isEqualTo(3);
        assertThat(layout.nodes()).filteredOn(node -> String.valueOf(node.semanticName()).matches(GRID + "(_\\d)?"))
                .extracting(PlacedNode::semanticName, PlacedNode::startPage)
                .containsExactly(tuple(GRID, 0), tuple(GRID + "_1", 1), tuple(GRID + "_2", 2));
    }

    // -- the blocks --------------------------------------------------------

    @Test
    void theBlocksOfAColumnDrawnTogetherAreTheColumnOfTheSheet() {
        // With every set of sections: the gap above a block depends on which of the others stand before it.
        for (int set = 1; set < 16; set++) {
            if (set == 8) {
                // The certifications alone: the sheet lifts them into the margin above the column, and a page does not.
                continue;
            }
            CvDocument cv = some(longSample(), (set & 1) > 0 ? "PROFESSIONAL SUMMARY" : "", (set & 2) > 0 ? "EXPERIENCE" : "",
                    (set & 4) > 0 ? "ACHIEVEMENTS" : "", (set & 8) > 0 ? "CERTIFICATIONS" : "");
            assertThat(drawn(alone("Main", column -> mainOfTheSheet(column, cv)))).describedAs("the main column, set %d", set)
                    .isEqualTo(drawn(alone("Main", column -> mainOfAPage(column, cv, upTo(mainPieces(cv).size() - 1), true))))
                    .hasSizeGreaterThan(2);
        }
        // Three rows of certifications: the gap between two of them is a block's lead in one, and stands in the block in the other.
        CvDocument rows = with(some(longSample(), "PROFESSIONAL SUMMARY", "CERTIFICATIONS"), certifications(9));
        assertThat(mainPieces(rows)).hasSize(4);
        assertThat(drawn(alone("Main", column -> mainOfTheSheet(column, rows)))).describedAs("the main column, three rows")
                .isEqualTo(drawn(alone("Main", column -> mainOfAPage(column, rows, upTo(3), true)))).hasSizeGreaterThan(27);
        for (int set = 0; set < 8; set++) {
            CvDocument cv = some(longSample(), (set & 1) > 0 ? "EDUCATION" : "", (set & 2) > 0 ? "SKILLS" : "",
                    (set & 4) > 0 ? "LANGUAGES" : "");
            assertThat(drawn(alone("Aside", column -> asideOfTheSheet(column, cv)))).describedAs("the sidebar, set %d", set)
                    .isEqualTo(drawn(alone("Aside", column -> asideOfAPage(column, cv, upTo(asideBlocks(cv).size() - 1), true))))
                    .hasSizeGreaterThan(5);
        }
    }

    @Test
    void everyTextOnThePagesIsTheSheetsAndStandsAsFarUnderTheOneBeforeIt() {
        CvDocument cv = longSample();
        LayoutGraph layout = layout(cv, session -> { });
        for (String column : List.of("Aside", "Main")) {
            List<PlacedFragment> sheet = texts(alone(column, column.equals("Main") ? cell -> mainOfTheSheet(cell, cv)
                    : cell -> asideOfTheSheet(cell, cv)), column);
            List<PlacedFragment> pages = texts(layout, column);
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

    /** Its texts, the meters, the dots, the discs and the rules, each in its place; and the gap above it stays behind. */
    @Test
    void aBlockThatOpensAPageStandsAtItsTopAndIsDrawnAsOnTheSheet() {
        CvDocument sample = MidnightNavyFixtures.canonicalCv();
        LayoutGraph sheet = layout(sample, session -> { });
        EntriesSection jobs = section(sample, EntriesSection.class, "EXPERIENCE");
        Map<String, IntFunction<CvDocument>> longer = new LinkedHashMap<>();
        longer.put("Education", count -> withLinks(sample, count));
        longer.put("Skills", count -> with(sample, degrees(count)));
        longer.put("Languages", count -> with(sample, degrees(count)));
        longer.put("Experience", count -> with(sample, new ParagraphSection("PROFESSIONAL SUMMARY", lines(5 * count))));
        longer.put("Achievements", count -> with(sample, more(jobs, count)));
        longer.put("Certifications", count -> with(sample, more(jobs, count)));
        longer.forEach((block, cv) -> {
            LayoutGraph pages = IntStream.rangeClosed(1, 40).mapToObj(count -> layout(cv.apply(count), session -> { }))
                    .filter(layout -> opensPageTwo(layout, block)).findFirst()
                    .orElseThrow(() -> new AssertionError("no CV in which " + block + " opens page 2"));
            assertThat(PAGE.height() - topOf(named(pages, block))).describedAs("the top of %s on page 2", block)
                    .isCloseTo(LATER_PAGE_TOP, within(0.01));
            // The first jobs and degrees here are not all of the sheet's: a block holds one of them.
            if (!block.equals("Experience") && !block.equals("Education")) {
                assertThat(inside(pages, block)).describedAs("what is drawn in %s", block).isEqualTo(inside(sheet, block)).isNotEmpty();
            }
        });
        // A degree and a job that are not the first of their kind.
        LayoutGraph layout = layout(longSample(), session -> { });
        for (String entry : List.of(DEGREE, JOB)) {
            PlacedNode first = all(layout, entry).stream().filter(node -> node.startPage() == 1).findFirst().orElseThrow();
            assertThat(PAGE.height() - topOf(first)).describedAs("the top of the first %s on page 2", entry)
                    .isCloseTo(LATER_PAGE_TOP, within(0.01));
        }
    }

    private static boolean opensPageTwo(LayoutGraph layout, String block) {
        PlacedNode node = named(layout, block);
        return node.startPage() == 1 && node.path().contains("/" + GRID + "_1[") && node.childIndex() == 0;
    }

    /** What is drawn in this block, measured from its top; not the boxes the layout keeps for itself. */
    private static List<String> inside(LayoutGraph layout, String block) {
        PlacedNode node = named(layout, block);
        return layout.fragments().stream().filter(fragment -> fragment.path().startsWith(node.path() + "/")
                        && !fragment.payload().getClass().getSimpleName().equals("LayoutAnchorPayload"))
                .map(fragment -> String.format(Locale.ROOT, "%s %.1f %.1f %.1f %.1f", fragment.payload().getClass().getSimpleName(),
                        fragment.x(), topOf(node) - fragment.y() + 0.001, fragment.width(), fragment.height())).toList();
    }

    private static double topOf(PlacedNode node) {
        return node.placementY() + node.placementHeight();
    }

    // -- a full page -------------------------------------------------------

    @Test
    void theFirstPageIsFilledToTheLastPointInBothColumns() {
        CvDocument cv = longSample();
        assertFilled(cv, 0, JOB, 3, height("Main", column -> mainOfAPage(column, cv, upTo(BEFORE_THE_JOBS + 3), true)));
        assertFilled(cv, 0, DEGREE, 2, height("Aside", column -> asideOfAPage(column, cv, upTo(BEFORE_THE_DEGREES + 2), true)));
    }

    @Test
    void aLaterPageIsFilledToTheLastPointInBothColumns() {
        // Without the blocks that are taller than three degrees: every later page is planned as high as page 2.
        CvDocument cv = with(some(longSample(), "PROFESSIONAL SUMMARY", "EXPERIENCE", "EDUCATION"), degrees(14));
        LayoutGraph layout = layout(cv, session -> { });
        int job = firstOnPageTwo(layout, JOB);
        assertFilled(cv, 1, JOB, job + 2, LATER_PAGE_TOP
                + height("Main", column -> mainOfAPage(column, cv, threeFrom(BEFORE_THE_JOBS + job), false)));
        int degree = firstOnPageTwo(layout, DEGREE);
        assertFilled(cv, 1, DEGREE, degree + 2, LATER_PAGE_TOP
                + height("Aside", column -> asideOfAPage(column, cv, threeFrom(BEFORE_THE_DEGREES + degree), false)));
    }

    /** With this height, the foot and the tenth a page keeps the entry is on the page; with a twentieth of a point less, on the next. */
    private static void assertFilled(CvDocument cv, int page, String entry, int index, double height) {
        for (double more : new double[] {0.05, -0.05}) {
            DocumentInsets foot = new DocumentInsets(0, 0, PAGE.height() - height - PAGE_FOOT - SLACK - more, 0);
            LayoutGraph layout = layout(cv, session -> session.pageMargins(List.of(PageMarginRule.page(page + 1, foot))));
            assertThat(all(layout, entry).get(index).startPage())
                    .describedAs("the page of %s %d where page %d has %.2f points %s than it needs", entry, index, page + 1,
                            Math.abs(more), more > 0 ? "more" : "less").isEqualTo(more > 0 ? page : page + 1);
        }
    }

    private static int firstOnPageTwo(LayoutGraph layout, String entry) {
        List<PlacedNode> entries = all(layout, entry);
        return IntStream.range(0, entries.size()).filter(index -> entries.get(index).startPage() == 1).findFirst().orElseThrow();
    }

    // -- the rail ----------------------------------------------------------

    /** On the sheet the line begins at the top of the first job and ends with the text of the last one. */
    @Test
    void theRailOfAPageRunsAlongItsJobsAsOnTheSheet() {
        assertRailRunsAlongTheJobs(layout(MidnightNavyFixtures.canonicalCv(), session -> { }), 3);
        LayoutGraph layout = layout(longSample(), session -> { });
        assertRailRunsAlongTheJobs(layout, 12);

        CvDocument alone = with(MidnightNavyFixtures.canonicalCv(), new EntriesSection("EXPERIENCE",
                List.of(job("Clerk", 12), job("Clerk", 12), job("Clerk", 40))));
        LayoutGraph oneOnPageTwo = layout(alone, session -> { });
        assertThat(all(oneOnPageTwo, JOB)).extracting(PlacedNode::startPage).containsExactly(0, 0, 1);
        assertRailRunsAlongTheJobs(oneOnPageTwo, 3);
    }

    private static void assertRailRunsAlongTheJobs(LayoutGraph layout, int count) {
        List<PlacedNode> titles = all(layout, JOB);
        List<PlacedNode> texts = all(layout, "EntryBullets");
        assertThat(titles).hasSize(count);
        assertThat(texts).hasSize(count);
        for (int page = 0; page < layout.totalPages(); page++) {
            int here = page;
            List<Integer> jobs = IntStream.range(0, count).filter(index -> titles.get(index).startPage() == here).boxed().toList();
            List<PlacedFragment> rails = layout.fragments().stream()
                    .filter(fragment -> fragment.pageIndex() == here && fragment.path().contains("@timeline-rail")).toList();
            assertThat(rails).describedAs("the rails of page %d", page + 1).hasSize(jobs.isEmpty() ? 0 : 1);
            if (!jobs.isEmpty()) {
                PlacedFragment rail = rails.get(0);
                assertThat(rail.y() + rail.height()).describedAs("the top of the rail of page %d", page + 1)
                        .isCloseTo(topOf(titles.get(jobs.get(0))), within(0.05));
                assertThat(rail.y()).describedAs("the foot of the rail of page %d", page + 1)
                        .isCloseTo(texts.get(jobs.get(jobs.size() - 1)).placementY(), within(0.05));
            }
        }
    }

    // -- the file ----------------------------------------------------------

    @Test
    void theContentStreamOfALongerCvHasTheSidebarOfAPageBeforeItsMainColumn() throws Exception {
        try (PDDocument pdf = pdf(longSample())) {
            assertThat(says(pdf, 1)).startsWith("AMALEXMORGANMARKETINGMANAGERCONTACT+1(555)123-4567alex.morgan@email.com")
                    .containsSubsequence("Portfolio", "EDUCATION", "Degree0", "PROFESSIONALSUMMARY", "Results-driven", "EXPERIENCE", "Clerk0");
            for (int page = 2; page <= pdf.getNumberOfPages(); page++) {
                assertThat(says(pdf, page)).describedAs("page %d", page).doesNotContain("MORGAN").doesNotContain("CONTACT");
            }
            assertThat(says(pdf, 2)).containsSubsequence("Degree", "Clerk");
        }
    }

    @Test
    void thePlateRunsDownEveryPage() throws Exception {
        CvDocument sample = MidnightNavyFixtures.canonicalCv();
        CvDocument oneJobMore = with(sample, more(section(sample, EntriesSection.class, "EXPERIENCE"), 1));
        assertThat(texts(layout(oneJobMore, session -> { }), "Aside")).describedAs("the premise: its sidebar ends on page 1")
                .allMatch(text -> text.pageIndex() == 0);
        int split = (int) (PAGE.width() * ASIDE_RATIO);
        for (CvDocument cv : List.of(longSample(), oneJobMore)) {
            try (PDDocument pdf = pdf(cv)) {
                assertThat(pdf.getNumberOfPages()).isGreaterThan(1);
                for (int page = 0; page < pdf.getNumberOfPages(); page++) {
                    BufferedImage image = new PDFRenderer(pdf).renderImageWithDPI(page, 72);
                    for (int y = 1; y < image.getHeight() - 1; y += 10) {
                        assertThat(image.getRGB(split - 4, y) & 0xFFFFFF).describedAs("the plate of page %d at %d", page + 1, y)
                                .isEqualTo(NAVY.color().getRGB() & 0xFFFFFF);
                        assertThat(image.getRGB(split + 6, y) & 0xFFFFFF).describedAs("the paper of page %d at %d", page + 1, y)
                                .isEqualTo(0xFFFFFF);
                    }
                }
            }
        }
    }

    // -- the certifications --------------------------------------------------

    @Test
    void everyCertificationIsPrintedWholeHoweverManyThereAre() throws Exception {
        CvDocument sample = some(MidnightNavyFixtures.canonicalCv(), "PROFESSIONAL SUMMARY", "CERTIFICATIONS");
        for (double side : new double[] {0, 40, 150}) {
            for (int count : new int[] {1, 4, 5, 13, 14, 25, 40, 100}) {
                try (DocumentSession session = GraphCompose.document().create()) {
                    session.pageMargins(List.of(PageMarginRule.from(1, new DocumentInsets(0, side, 0, side))));
                    MidnightNavy.create().compose(session, with(sample, certifications(count)));
                    try (PDDocument pdf = Loader.loadPDF(session.toPdfBytes())) {
                        StringBuilder pages = new StringBuilder();
                        for (int page = 1; page <= pdf.getNumberOfPages(); page++) {
                            pages.append(says(pdf, page));
                        }
                        String text = pages.toString();
                        assertThat(IntStream.range(0, count).boxed().flatMap(i -> Stream.of("T" + (100 + i), "I" + (100 + i), "Y" + (100 + i))))
                                .describedAs("of %d certifications between side margins of %.0f", count, side)
                                .allSatisfy(word -> assertThat(text).containsOnlyOnce(word));
                    }
                }
            }
        }
    }

    @Test
    void certificationsStandFourToARowAndUnderEachOther() {
        CvDocument sample = MidnightNavyFixtures.canonicalCv();
        for (int count : new int[] {1, 2, 3, 4, 5, 6, 7, 8, 9}) {
            LayoutGraph layout = layout(with(sample, certifications(count)), session -> { });
            List<PlacedNode> titles = all(layout, "CertificationTitle");
            assertThat(titles).hasSize(count);
            assertThat(all(layout, "CertificationColumns")).describedAs("rows of %d", count).hasSize((count + 3) / 4);
            for (int i = 4; i < count; i++) {
                assertThat(titles.get(i).placementX()).describedAs("the left edge of %d of %d", i, count)
                        .isCloseTo(titles.get(i - 4).placementX(), within(0.01));
            }
        }
    }

    @Test
    void aRowOfCertificationsMovesToAnotherPageWhole() {
        CvDocument sample = some(MidnightNavyFixtures.canonicalCv(), "PROFESSIONAL SUMMARY", "CERTIFICATIONS");
        LayoutGraph layout = layout(with(sample, certifications(60)), session -> { });
        List<PlacedNode> titles = all(layout, "CertificationTitle");
        List<PlacedNode> years = all(layout, "CertificationYear");
        assertThat(titles).hasSize(60).extracting(PlacedNode::startPage).contains(0, 1).isSorted();
        for (int i = 0; i < titles.size(); i++) {
            assertThat(List.of(titles.get(i).startPage(), years.get(i).startPage())).describedAs("the pages of %d", i)
                    .containsOnly(titles.get(i - i % 4).startPage());
        }
    }

    // -- a block that fits no page -------------------------------------------

    @Test
    void aBlockTallerThanAPageIsRefusedByItsNameAndNoNodeOfTheCvIsLeft() {
        CvDocument sample = MidnightNavyFixtures.canonicalCv();
        assertRefused("Experience_1", with(sample, new EntriesSection("EXPERIENCE", List.of(job("Clerk0", 2), job("Clerk1", 70)))));
        assertRefused("Summary", with(sample, new ParagraphSection("PROFESSIONAL SUMMARY", lines(260))));
        assertRefused("Achievements", with(sample, new EntriesSection("ACHIEVEMENTS",
                List.of(CvEntry.builder(lines(80)).icon("award").build()))));
        assertRefused("Certifications", with(sample, new EntriesSection("CERTIFICATIONS",
                List.of(CvEntry.builder(lines(200)).subtitle("Leeds").date("2020").build()))));
        assertRefused("Education_1", with(sample, new EntriesSection("EDUCATION", List.of(CvEntry.builder("Degree").build(),
                CvEntry.builder(lines(130)).build()))));
        assertRefused("Skills", with(sample, skills("SKILLS", 60)));
        assertRefused("Languages", with(sample, skills("LANGUAGES", 60)));
        assertRefused("Contact", withLinks(sample, 60));
        assertRefused("Identity", called(sample, CvName.of("Olivia", "Montgomery ".repeat(40))));
    }

    private static void assertRefused(String block, CvDocument cv) {
        for (boolean first : List.of(true, false)) {
            try (DocumentSession session = GraphCompose.document().create()) {
                if (!first) {
                    session.pageFlow(page -> page.name("CallersOwn").addParagraph("A line before."));
                }
                List<DocumentNode> before = session.roots();
                assertThatThrownBy(() -> MidnightNavy.create().compose(session, cv)).describedAs("the refusal of %s", block)
                        .isInstanceOf(AtomicNodeTooLargeException.class).hasMessageContaining(block)
                        .hasMessageNotContaining(GRID);
                assertThat(session.roots()).isEqualTo(before);
            }
        }
    }

    // -- the caller's session ----------------------------------------------

    @Test
    void aLetterBeforeALongerCvChangesNothingInIt() {
        List<String> alone = placed(layout(longSample(), session -> { }), 0);
        for (double side : new double[] {0, 60, 200}) {
            assertThat(placed(layout(longSample(), session -> {
                session.pageMargins(List.of(PageMarginRule.page(1, new DocumentInsets(20, side, 20, side))));
                session.pageFlow(page -> page.name("Letter").addParagraph("A line before.").addPageBreak(pageBreak -> { }));
            }), 1)).describedAs("the CV behind a letter with side margins of %s", side).isEqualTo(alone);
        }
    }

    @Test
    void aLongerCvUnderATextBeginsThereOrOnTheNextPageAndLeavesNoneEmpty() {
        CvDocument cv = longSample();
        List<String> alone = placed(layout(cv, session -> { }), 0);
        double identity = height("Aside", column -> asideOfAPage(column, cv, List.of(0), true)) + PAGE_FOOT + SLACK;
        double summary = height("Main", column -> mainOfAPage(column, cv, List.of(0), true)) + PAGE_FOOT + SLACK;
        assertThat(identity).describedAs("the premise: the sidebar's first block needs more room").isGreaterThan(summary + 1);
        for (double left : new double[] {identity - 0.05, summary, 20}) {
            assertThat(placed(layout(cv, textWithLeft(left)), 1)).describedAs("the CV where page 1 has %s points left", left)
                    .isEqualTo(alone);
        }
        LayoutGraph under = layout(cv, textWithLeft(identity + 0.05));
        assertThat(named(under, GRID).startPage()).isZero();
        assertThat(named(under, "Monogram").startPage()).isZero();
        assertThat(named(under, "Summary").startPage()).isZero();
        assertThat(named(under, "Contact").startPage()).isEqualTo(1);

        // With a longer summary it is the main column that decides.
        CvDocument other = with(cv, new ParagraphSection("PROFESSIONAL SUMMARY", lines(30)));
        double needs = height("Main", column -> mainOfAPage(column, other, List.of(0), true)) + PAGE_FOOT + SLACK;
        assertThat(needs).isGreaterThan(identity + 1);
        assertThat(named(layout(other, textWithLeft(needs + 0.05)), GRID).startPage()).isZero();
        assertThat(placed(layout(other, textWithLeft(needs - 0.05)), 1)).isEqualTo(placed(layout(other, session -> { }), 0));
    }

    /** The skills are taller than a page between the margins of the first one, and the monogram is taller than the second. */
    @Test
    void aLongerCvUnderATextOnAPageTooNarrowOrTooLowForABlockBeginsOnTheNextPage() {
        List<String> alone = placed(layout(longSample(), session -> { }), 0);
        for (DocumentInsets margins : List.of(new DocumentInsets(0, 105, 0, 105), new DocumentInsets(PAGE.height() - 80, 0, 0, 0))) {
            LayoutGraph under = layout(longSample(), session -> {
                session.pageMargins(List.of(PageMarginRule.page(1, margins)));
                session.pageFlow(page -> page.name("Above").addParagraph("A line before."));
            });
            assertThat(placed(under, 1)).describedAs("the CV under a text on a page with margins of %s", margins).isEqualTo(alone);
        }
    }

    @Test
    void aLongerCvWithNothingInTheMainColumnBeginsWhereItsSidebarCan() {
        CvDocument cv = some(longSample(), "EDUCATION", "SKILLS", "LANGUAGES");
        LayoutGraph alone = layout(cv, session -> { });
        assertThat(alone.totalPages()).isEqualTo(2);
        assertThat(named(alone, GRID).startPage()).isZero();
        assertThat(texts(alone, "Main")).isEmpty();
        double identity = height("Aside", column -> asideOfAPage(column, cv, List.of(0), true)) + PAGE_FOOT + SLACK;
        assertThat(named(layout(cv, textWithLeft(identity + 0.05)), GRID).startPage()).isZero();
        assertThat(placed(layout(cv, textWithLeft(identity - 0.05)), 1)).isEqualTo(placed(alone, 0));
    }

    /** Page 1 begins the main column lower than a later page does, so a summary of this height has room on page 2 only. */
    @Test
    void aSummaryOnlyALaterPageHasRoomForLeavesTheMainColumnOfPageOneEmpty() {
        CvDocument cv = with(MidnightNavyFixtures.canonicalCv(), new ParagraphSection("PROFESSIONAL SUMMARY", lines(50)));
        double summary = height("Main", column -> mainOfAPage(column, cv, List.of(0), false));
        double inBetween = (MAIN_PAD_TOP - LATER_PAGE_TOP) / 2;
        LayoutGraph layout = layout(cv, session -> session.pageMargins(List.of(PageMarginRule.from(1, new DocumentInsets(0, 0,
                PAGE.height() - LATER_PAGE_TOP - PAGE_FOOT - SLACK - summary - inBetween, 0)))));
        assertThat(named(layout, "Monogram").startPage()).isZero();
        assertThat(texts(layout, "Main")).filteredOn(text -> text.pageIndex() == 0).isEmpty();
        assertThat(named(layout, "Summary").startPage()).isEqualTo(1);
    }

    @Test
    void contactLinesTooTallForTheFirstPageOpenTheSecond() {
        LayoutGraph layout = layout(withLinks(MidnightNavyFixtures.canonicalCv(), 36), session -> { });
        assertThat(named(layout, "Monogram").startPage()).isZero();
        assertThat(named(layout, "Contact").startPage()).isEqualTo(1);
        assertThat(PAGE.height() - topOf(named(layout, "Contact"))).isCloseTo(LATER_PAGE_TOP, within(0.01));
        assertThat(named(layout, "Summary").startPage()).isZero();
    }

    @Test
    void aPageSizeSetAfterComposeDoesNotChangeWhichBlocksShareAPage() {
        try (DocumentSession session = GraphCompose.document().create()) {
            MidnightNavy.create().compose(session, longSample());
            List<String> pages = blocksByPage(session.layoutGraph());
            session.pageSize(PAGE.width(), 2 * PAGE.height());
            assertThat(blocksByPage(session.layoutGraph())).describedAs("the blocks on a page twice as tall").isEqualTo(pages);
            // The columns of page 1 are too tall for this page, and a row is not cut.
            session.pageSize(PAGE.width(), PAGE.height() - 150);
            assertThatThrownBy(session::layoutGraph).isInstanceOf(AtomicNodeTooLargeException.class).hasMessageContaining(GRID);
        }
    }

    /** The preset draws on A4 without margins whatever the session has, and keeps the caller's rules for single pages. */
    @Test
    void theSessionsPageIsReplacedAndItsMarginRulesAreKept() {
        List<String> alone = placed(layout(longSample(), session -> { }), 0);
        assertThat(placed(layout(longSample(), session -> {
            session.pageSize(DocumentPageSize.LETTER);
            session.margin(DocumentInsets.of(36));
        }), 0)).isEqualTo(alone);

        LayoutGraph narrow = layout(longSample(), session -> session.pageMargins(
                List.of(PageMarginRule.from(1, new DocumentInsets(0, 20, 0, 20)))));
        assertThat(narrow.totalPages()).isGreaterThan(2);
        assertThat(named(narrow, GRID).placementX()).isCloseTo(20, within(0.01));
        assertThat(named(narrow, GRID + "_1").startPage()).isEqualTo(1);
    }

    /** One for the sheet. A CV that goes on needs the room, the heights of its blocks and its pages as well, and a page more to begin on. */
    @Test
    void aCvThatFitsIsLaidOutOnceAndALongerOneFourTimes() {
        Consumer<DocumentSession> letter = session -> session.pageFlow(page -> page.name("Letter").addParagraph("A line before.")
                .addPageBreak(pageBreak -> { }));
        for (Consumer<DocumentSession> before : List.<Consumer<DocumentSession>>of(session -> { }, letter)) {
            assertThat(layouts(MidnightNavyFixtures.canonicalCv(), before)).containsExactly(1, 0);
            assertThat(layouts(longSample(), before)).containsExactly(4, 0);
        }
        assertThat(layouts(longSample(), textWithLeft(20))).containsExactly(5, 0);
    }

    /** How often the session is laid out in {@code compose} and how often for the layout after it. */
    private static List<Integer> layouts(CvDocument cv, Consumer<DocumentSession> before) {
        Logger lifecycle = (Logger) LoggerFactory.getLogger("com.demcha.compose.document.lifecycle");
        Level level = lifecycle.getLevel();
        ListAppender<ILoggingEvent> log = new ListAppender<>();
        log.start();
        lifecycle.setLevel(Level.DEBUG);
        lifecycle.addAppender(log);
        try (DocumentSession session = GraphCompose.document().create()) {
            before.accept(session);
            MidnightNavy.create().compose(session, cv);
            int inCompose = starts(log);
            session.layoutGraph();
            return List.of(inCompose, starts(log) - inCompose);
        } finally {
            lifecycle.detachAppender(log);
            lifecycle.setLevel(level);
        }
    }

    private static int starts(ListAppender<ILoggingEvent> log) {
        return (int) log.list.stream().filter(event -> event.getMessage().startsWith("document.layout.start")).count();
    }

    private static Consumer<DocumentSession> textWithLeft(double left) {
        return session -> {
            session.pageSize(PAGE);
            session.margin(DocumentInsets.zero());
            session.pageFlow(page -> page.name("Above").addShape(shape -> shape.name("Before").size(40, PAGE.height() - left)));
        };
    }

    // -- the two columns ---------------------------------------------------

    private static void mainOfTheSheet(SectionBuilder column, CvDocument cv) {
        MidnightNavyMain.compose(column, find(cv, "PROFESSIONAL SUMMARY"), find(cv, "EXPERIENCE"), find(cv, "ACHIEVEMENTS"),
                find(cv, "CERTIFICATIONS"));
    }

    private static List<MidnightNavyMain.Piece> mainPieces(CvDocument cv) {
        return MidnightNavyMain.pieces(find(cv, "PROFESSIONAL SUMMARY"), find(cv, "EXPERIENCE"), find(cv, "ACHIEVEMENTS"),
                find(cv, "CERTIFICATIONS"));
    }

    private static void mainOfAPage(SectionBuilder column, CvDocument cv, List<Integer> blocks, boolean first) {
        MidnightNavyMain.composePage(column, mainPieces(cv), find(cv, "EXPERIENCE"), blocks, first);
    }

    private static void asideOfTheSheet(SectionBuilder column, CvDocument cv) {
        MidnightNavyAside.compose(column, cv.identity(), find(cv, "EDUCATION"), find(cv, "SKILLS"), find(cv, "LANGUAGES"));
    }

    private static List<ColumnPages.Block> asideBlocks(CvDocument cv) {
        return MidnightNavyAside.blocks(cv.identity(), find(cv, "EDUCATION"), find(cv, "SKILLS"), find(cv, "LANGUAGES"));
    }

    private static void asideOfAPage(SectionBuilder column, CvDocument cv, List<Integer> blocks, boolean first) {
        MidnightNavyAside.composePage(column, asideBlocks(cv), blocks, first);
    }

    /** The section with this title, or null where the CV has none. */
    @SuppressWarnings("unchecked")
    private static <T> T find(CvDocument cv, String title) {
        return (T) cv.sections().stream().filter(section -> section.title().equals(title)).findFirst().orElse(null);
    }

    /** A column drawn alone, in a cell of a row as on the sheet, on a page that is tall enough. */
    private static LayoutGraph alone(String name, Consumer<SectionBuilder> column) {
        try (DocumentSession session = GraphCompose.document().pageSize(PAGE.width(), 9000).margin(DocumentInsets.zero()).create()) {
            session.pageFlow(page -> page.spacing(0).addRow("Columns", row -> row.spacing(0).weights(ASIDE_RATIO, MAIN_RATIO)
                    .addSection("Aside", name.equals("Aside") ? column : cell -> { })
                    .addSection("Main", name.equals("Main") ? column : cell -> { })));
            return session.layoutGraph();
        }
    }

    private static double height(String name, Consumer<SectionBuilder> column) {
        return named(alone(name, column), "Columns").placementHeight();
    }

    private static List<Integer> upTo(int last) {
        return IntStream.rangeClosed(0, last).boxed().toList();
    }

    private static List<Integer> threeFrom(int first) {
        return List.of(first, first + 1, first + 2);
    }

    // -- the CVs -----------------------------------------------------------

    /** The sample with twelve jobs and ten degrees: three pages, with both columns on the first two. */
    private static CvDocument longSample() {
        return with(with(MidnightNavyFixtures.canonicalCv(), degrees(10)), new EntriesSection("EXPERIENCE",
                IntStream.range(0, 12).mapToObj(index -> job("Clerk" + index, 5)).toList()));
    }

    private static EntriesSection degrees(int count) {
        return new EntriesSection("EDUCATION", IntStream.range(0, count).mapToObj(index ->
                CvEntry.builder("Degree " + index).subtitle("Leeds School").date("2010").build()).toList());
    }

    /** Certifications whose texts are one short word each: the title, the issuer and the year. */
    private static EntriesSection certifications(int count) {
        return new EntriesSection("CERTIFICATIONS", IntStream.range(100, 100 + count).mapToObj(index ->
                CvEntry.builder("T" + index).subtitle("I" + index).date("Y" + index).build()).toList());
    }

    /** These jobs and one more, of so many lines. */
    private static EntriesSection more(EntriesSection jobs, int lines) {
        List<CvEntry> all = new ArrayList<>(jobs.entries());
        all.add(job("Clerk", lines));
        return new EntriesSection(jobs.title(), all);
    }

    private static SkillsSection skills(String title, int count) {
        return SkillsSection.of(title, new SkillGroup(title, IntStream.range(0, count)
                .mapToObj(index -> CvSkill.of("Skill " + index, 0.5)).toList()));
    }

    private static CvDocument withLinks(CvDocument cv, int count) {
        CvIdentity who = cv.identity();
        return new CvDocument(new CvIdentity(who.name(), who.jobTitle(), who.contact(), IntStream.range(0, count)
                .mapToObj(index -> new Link("Portfolio " + index, "https://example.com/" + index)).toList(), who.portrait()),
                cv.placements());
    }

    /** The CV with the sections of these titles only. */
    private static CvDocument some(CvDocument cv, String... titles) {
        return new CvDocument(cv.identity(), cv.placements().stream()
                .filter(placement -> List.of(titles).contains(placement.section().title())).toList());
    }

    private static List<PlacedNode> all(LayoutGraph layout, String name) {
        return layout.nodes().stream().filter(node -> name.equals(node.semanticName())).toList();
    }

    private static List<String> placed(LayoutGraph layout, int from) {
        return LongerCvReading.placed(layout, GRID, from);
    }

    private static PDDocument pdf(CvDocument cv) throws Exception {
        try (DocumentSession session = GraphCompose.document().create()) {
            MidnightNavy.create().compose(session, cv);
            return Loader.loadPDF(session.toPdfBytes());
        }
    }

    /** The layout of a session with the CV in it, which adds one root to those the caller put there. */
    private static LayoutGraph layout(CvDocument cv, Consumer<DocumentSession> before) {
        try (DocumentSession session = GraphCompose.document().create()) {
            before.accept(session);
            List<DocumentNode> roots = session.roots();
            MidnightNavy.create().compose(session, cv);
            assertThat(session.roots()).describedAs("the caller's roots and the CV").hasSize(roots.size() + 1);
            assertThat(session.roots().subList(0, roots.size())).isEqualTo(roots);
            return session.layoutGraph();
        }
    }
}
