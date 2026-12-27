package com.demcha.compose.document.templates.cv.presets;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageMarginRule;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.LayerAlign;
import com.demcha.compose.document.node.ParagraphNode;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.templates.core.identity.Link;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvEntry;
import com.demcha.compose.document.templates.cv.data.CvIdentity;
import com.demcha.compose.document.templates.cv.data.CvName;
import com.demcha.compose.document.templates.cv.data.CvSection;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import com.demcha.compose.document.templates.cv.data.ParagraphSection;
import com.demcha.compose.document.templates.cv.data.RowsSection;
import com.demcha.compose.document.templates.cv.data.SkillGroup;
import com.demcha.compose.document.templates.cv.data.SkillsSection;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.LATER_PAGE_TOP;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.MAIN_WIDTH;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.PAGE;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.PAGE_MARGIN;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.RAIL_WIDTH;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.SIDEBAR_WIDTH;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/**
 * What {@link LongerCvPagesTest} does not see of a longer {@link NavySidebar} CV: that every gap is the sheet's, that a page
 * is filled to the last tenth of a point, the rail, the navy plate, the order of the content stream, and what the caller put
 * into the session.
 *
 * <p>The sheet to compare with is the preset's own column, drawn alone on a page that is tall enough for it. A limit is
 * found by the foot of the page: a margin rule leaves the page a twentieth of a point more than its blocks need, or a
 * twentieth less than they need with the tenth that a page keeps free.</p>
 */
class NavySidebarPagesTest {

    /** What a page keeps free for the rounding in the measured heights. */
    private static final double SLACK = 0.1;

    private static final String GRID = "PageGrid";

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
        CvDocument cv = NavySidebarFixtures.canonicalCv();
        for (int set = 0; set < 16; set++) {
            Main main = Main.of(cv, (set & 1) > 0, (set & 2) > 0, (set & 4) > 0, (set & 8) > 0);
            assertThat(drawn(alone(true, main::sheet))).describedAs("the main column, set %d", set)
                    .isEqualTo(drawn(alone(true, column -> main.page(column, main.all(), true)))).isNotEmpty();
        }
        for (int set = 0; set < 8; set++) {
            Aside aside = Aside.of(cv, (set & 1) > 0, (set & 2) > 0, (set & 4) > 0);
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
            List<PlacedFragment> pages = texts(layout, main ? "Main" : "Sidebar");
            assertThat(pages).extracting(NavySidebarPagesTest::widthAndPlace)
                    .isEqualTo(sheet.stream().map(NavySidebarPagesTest::widthAndPlace).toList());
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
        // The identity, the summary and three jobs, with two gaps between jobs and the rule above the first.
        assertFilled(cv, 0, "JobTitle_Clerk2", height(true, column -> main.page(column, List.of(0, 1, 2, 3, 4), true)));
        Aside aside = Aside.of(cv);
        // The portrait, the contact lines and three degrees.
        assertFilled(cv, 0, "Degree_Degree2", height(false, column -> aside.page(column, List.of(0, 1, 2, 3, 4), true)));
    }

    @Test
    void aLaterPageIsFilledToTheLastPointInBothColumns() {
        CvDocument cv = longSample();
        LayoutGraph layout = layout(cv, session -> { });
        Main main = Main.of(cv);
        int job = firstOnPageTwo(layout, "JobTitle_Clerk");
        // A piece's index is the job's, and two for the identity and the summary.
        assertFilled(cv, 1, "JobTitle_Clerk" + (job + 2), LATER_PAGE_TOP
                + height(true, column -> main.page(column, List.of(job + 2, job + 3, job + 4), false)));
        Aside aside = Aside.of(cv);
        int degree = firstOnPageTwo(layout, "Degree_Degree");
        assertFilled(cv, 1, "Degree_Degree" + (degree + 2), LATER_PAGE_TOP
                + height(false, column -> aside.page(column, List.of(degree + 2, degree + 3, degree + 4), false)));
    }

    /** With this height and the tenth a page keeps the block is on the page; with a twentieth of a point less, on the next. */
    private static void assertFilled(CvDocument cv, int page, String block, double height) {
        for (double more : new double[] {0.05, -0.05}) {
            DocumentInsets foot = new DocumentInsets(0, 0, PAGE.height() - height - SLACK - more, 0);
            LayoutGraph layout = layout(cv, session -> session.pageMargins(List.of(PageMarginRule.page(page + 1, foot))));
            assertThat(named(layout, block).startPage())
                    .describedAs("the page of %s where page %d has %.2f points %s than it needs", block, page + 1, Math.abs(more),
                            more > 0 ? "more" : "less").isEqualTo(more > 0 ? page : page + 1);
        }
    }

    private static int firstOnPageTwo(LayoutGraph layout, String block) {
        return IntStream.range(0, 20).filter(index -> named(layout, block + index).startPage() == 1).findFirst().orElseThrow();
    }

    @Test
    void theRailOfAPageRunsFromItsFirstMarkerToItsLast() {
        LayoutGraph layout = layout(longSample(), session -> { });
        int rails = 0;
        for (int page = 0; page < layout.totalPages(); page++) {
            int here = page;
            List<PlacedNode> markers = layout.nodes().stream().filter(node -> node.startPage() == here
                    && String.valueOf(node.semanticName()).startsWith("Marker_")).toList();
            assertThat(markers).describedAs("the markers of page %d", page + 1).hasSizeGreaterThan(1);
            assertThat(rails(layout, page)).singleElement().satisfies(rail -> {
                assertThat(rail.y() + rail.height()).describedAs("its top").isCloseTo(middle(markers.get(0)), within(0.05));
                assertThat(rail.y()).describedAs("its foot").isCloseTo(middle(markers.get(markers.size() - 1)), within(0.05));
            });
            rails++;
        }
        assertThat(rails).isEqualTo(3);
    }

    @Test
    void aJobAloneOnAPageHasItsMarkerAndNoRail() {
        CvDocument cv = with(NavySidebarFixtures.canonicalCv(),
                new EntriesSection("Experience", List.of(job("Clerk0", 14), job("Clerk1", 14), job("Clerk2", 30))));
        LayoutGraph layout = layout(cv, session -> { });
        assertThat(named(layout, "Marker_Clerk1").startPage()).isZero();
        assertThat(named(layout, "Marker_Clerk2").startPage()).isEqualTo(1);
        assertThat(rails(layout, 0)).hasSize(1);
        assertThat(rails(layout, 1)).isEmpty();
    }

    @Test
    void bothColumnsOfALaterPageBeginUnderTheSameTopMarginAndLeaveTheirGapBehind() {
        LayoutGraph layout = layout(longSample(), session -> { });
        for (String column : List.of("Sidebar", "Main")) {
            PlacedFragment first = texts(layout, column).stream().filter(text -> text.pageIndex() == 1).findFirst().orElseThrow();
            // A job's title stands over its marker's band, and the title is what begins at the margin.
            assertThat(PAGE.height() - first.y() - first.height()).describedAs("the top of the first text of %s on page 2", column)
                    .isCloseTo(LATER_PAGE_TOP, within(0.05));
        }
    }

    @Test
    void theHairlineAboveABlockStaysBehindWhenTheBlockOpensAPage() {
        CvDocument sample = NavySidebarFixtures.canonicalCv();
        List<CvEntry> jobs = new ArrayList<>(section(sample, EntriesSection.class, "Experience").entries());
        jobs.add(job("Clerk", 6));
        LayoutGraph layout = layout(with(sample, new EntriesSection("Experience", jobs)), session -> { });
        assertThat(named(layout, "Achievements").startPage()).isEqualTo(1);
        // The one above the jobs, and on page 2 the one between the achievements and the certifications.
        assertThat(layout.nodes()).filteredOn(node -> "SectionRule".equals(node.semanticName()))
                .extracting(PlacedNode::startPage).containsExactly(0, 1);
    }

    @Test
    void theContentStreamOfALongerCvBeginsWithTheNameThenTheContactLines() throws Exception {
        try (PDDocument pdf = pdf(longSample())) {
            String first = says(pdf, 1);
            assertThat(first).startsWith("OLIVIAMARTINEZ");
            assertThat(first).containsSubsequence("OLIVIAMARTINEZ", "CONTACT", "+1(555)123-4567", "your.email@gmail.com", "EDUCATION",
                    "MARKETINGMANAGER", "Results-driven", "EXPERIENCE", "CLERK0");
            for (int page = 2; page <= pdf.getNumberOfPages(); page++) {
                assertThat(says(pdf, page)).describedAs("page %d", page).doesNotContain("OLIVIA").doesNotContain("CONTACT");
            }
            assertThat(says(pdf, 2)).containsSubsequence("DEGREE", "CLERK");
        }
    }

    @Test
    void theNavyPlateRunsDownEveryPageBesideAWhiteColumn() throws Exception {
        CvDocument sample = NavySidebarFixtures.canonicalCv();
        List<CvEntry> jobs = new ArrayList<>(section(sample, EntriesSection.class, "Experience").entries());
        jobs.add(job("Clerk", 3));
        // One with both columns on every page, and one whose sidebar ends on page 1.
        for (CvDocument cv : List.of(longSample(), with(sample, new EntriesSection("Experience", jobs)))) {
            try (PDDocument pdf = pdf(cv)) {
                assertThat(pdf.getNumberOfPages()).isGreaterThan(1);
                for (int page = 0; page < pdf.getNumberOfPages(); page++) {
                    BufferedImage image = new PDFRenderer(pdf).renderImageWithDPI(page, 72);
                    for (int y = 4; y < image.getHeight() - 1; y += 10) {
                        assertThat(image.getRGB(10, y) & 0xFFFFFF).describedAs("the plate of page %d at %d", page + 1, y)
                                .isEqualTo(NavySidebarStyles.NAVY.color().getRGB() & 0xFFFFFF);
                        assertThat(image.getRGB((int) SIDEBAR_WIDTH + 6, y) & 0xFFFFFF)
                                .describedAs("the paper of page %d at %d", page + 1, y).isEqualTo(0xFFFFFF);
                    }
                }
            }
        }
    }

    @Test
    void aBlockTallerThanAPageIsRefusedByItsNameAndNothingOfTheCvIsLeft() {
        CvDocument sample = NavySidebarFixtures.canonicalCv();
        assertRefused("Experience_1", with(sample, new EntriesSection("Experience", List.of(job("Clerk0", 2), job("Clerk1", 60)))));
        assertRefused("Summary", with(sample, new ParagraphSection("SUMMARY", "Kept the store in order. ".repeat(300))));
        assertRefused("Achievements", with(sample, new ParagraphSection("Achievements", lines(70))));
        assertRefused("Skills", with(sample, SkillsSection.of("Skills", SkillGroup.of("Core",
                IntStream.range(0, 80).mapToObj(index -> "Skill " + index).toArray(String[]::new)))));
        assertRefused("Identity", called(sample, CvName.of("Olivia", "Montgomery ".repeat(24))));
    }

    @Test
    void aBlockAsTallAsAPageWithoutItsMarginsIsRefusedByItsName() {
        // 773.8 points: less than the page, and more than it holds between its margins.
        CvDocument cv = with(NavySidebarFixtures.canonicalCv(), new EntriesSection("Experience", List.of(job("Clerk0", 2), job("Clerk1", 44))));
        try (DocumentSession session = GraphCompose.document().create()) {
            assertThatThrownBy(() -> NavySidebar.create().compose(session, cv)).isInstanceOf(AtomicNodeTooLargeException.class)
                    .hasMessageContaining("Block 'Experience_1'");
        }
    }

    private static void assertRefused(String block, CvDocument cv) {
        try (DocumentSession session = GraphCompose.document().create()) {
            session.pageFlow(page -> page.name("CallersOwn").addParagraph("A line before."));
            assertThatThrownBy(() -> NavySidebar.create().compose(session, cv)).describedAs("the refusal of %s", block)
                    .isInstanceOf(AtomicNodeTooLargeException.class).hasMessageContaining(block + "Block");
            assertThat(session.roots()).extracting(DocumentNode::name).containsExactly("CallersOwn");
        }
    }

    @Test
    void aPageSizeSetAfterComposeDoesNotChangeWhichBlocksShareAPage() {
        try (DocumentSession session = GraphCompose.document().create()) {
            NavySidebar.create().compose(session, longSample());
            List<String> pages = blocksByPage(session.layoutGraph());
            session.pageSize(PAGE.width(), 2 * PAGE.height());
            assertThat(blocksByPage(session.layoutGraph())).describedAs("the blocks on a page twice as tall").isEqualTo(pages);
            // The columns of page 1 are too tall for this page, and a stack is not cut.
            session.pageSize(PAGE.width(), PAGE.height() - 150);
            assertThatThrownBy(session::layoutGraph).isInstanceOf(AtomicNodeTooLargeException.class).hasMessageContaining(GRID);
        }
    }

    private static List<String> blocksByPage(LayoutGraph layout) {
        return layout.nodes().stream().filter(node -> node.semanticName() != null)
                .map(node -> node.semanticName() + " on " + node.startPage()).toList();
    }

    @Test
    void whiteSpaceAtTheEndOfTheNameChangesNothingThatIsDrawn() {
        CvDocument sample = NavySidebarFixtures.canonicalCv();
        CvName name = sample.identity().name();
        List<String> sheet = drawn(layout(sample, session -> { }));
        // The last ones end in a character that is not drawn: a soft hyphen, a zero-width space, a control character.
        for (String end : List.of(" ", "  ", "\u2009", "\n", " \u00AD", " \u200B", " \u0000")) {
            LayoutGraph layout = layout(called(sample, CvName.of(name.first(), name.last() + end)), session -> { });
            assertThat(layout.totalPages()).describedAs("the pages with %s after the name", codes(end)).isEqualTo(1);
            assertThat(drawn(layout)).describedAs("the CV with %s after the name", codes(end)).isEqualTo(sheet);
        }
    }

    /**
     * A soft hyphen, and the mark that says which way a Hebrew name runs, with no white space before them. And two spaces
     * before the first name.
     */
    @Test
    void aMarkRightAfterTheLastLetterAndWhiteSpaceBeforeTheNameStay() {
        CvDocument sample = NavySidebarFixtures.canonicalCv();
        for (CvName name : List.of(CvName.of("Olivia", "Martinez\u00AD"), CvName.of("\u05D3\u05D5\u05D3", "\u05DB\u05D4\u05DF\u200F"),
                CvName.of("  Olivia", "Martinez"))) {
            CvDocument cv = called(sample, name);
            SectionBuilder column = new SectionBuilder();
            NavySidebarMain.composeName(column, cv.identity());
            assertThat(column.build().children().get(0).children()).singleElement().isInstanceOfSatisfying(ParagraphNode.class,
                    paragraph -> assertThat(paragraph.text()).isEqualTo(name.full().toUpperCase(Locale.ROOT)));
            LayoutGraph layout = layout(cv, session -> { });
            assertThat(layout.totalPages()).describedAs("the pages with %s", codes(name.full())).isEqualTo(1);
            assertThat(named(layout, "NamePlace").placementHeight()).describedAs("the place kept for %s", codes(name.full()))
                    .isCloseTo(named(layout, "Name").placementHeight(), within(0.01));
        }
    }

    private static List<String> codes(String text) {
        return text.chars().mapToObj(character -> String.format("U+%04X", character)).toList();
    }

    @Test
    void aCvBehindAPageTooLowForItsNameIsDrawnAsAlone() {
        // A stack with the name needs 108.5 points with the column's padding.
        CvDocument sample = NavySidebarFixtures.canonicalCv();
        List<String> alone = placed(layout(sample, session -> { }), 0);
        for (double room : new double[] {60, 107, 110}) {
            LayoutGraph layout = layout(sample, session -> {
                session.pageMargins(List.of(PageMarginRule.page(1, new DocumentInsets(PAGE.height() - room, 0, 0, 0))));
                session.pageFlow(page -> page.name("Letter").addParagraph("A line before.").addPageBreak(pageBreak -> { }));
            });
            assertThat(placed(layout, 1)).describedAs("the CV behind a page with room for %s points", room).isEqualTo(alone);
        }
    }

    /**
     * A layer stack, in which the name is drawn, breaks these two into a line more than the page flow does, as it does some
     * other last names that are wider than the column.
     */
    @Test
    void aLongNameWithAHyphenHasThePlaceItIsDrawnInAndDoesNotStandOverTheRole() {
        CvDocument sample = NavySidebarFixtures.canonicalCv();
        CvDocument shorter = new CvDocument(sample.identity(), sample.placements().stream()
                .filter(placement -> !placement.section().title().equals("Achievements")).toList());
        for (CvName name : List.of(CvName.of("Anna Maria Sophia", "Schmidt-Rottenberger"), CvName.of("Olivia Van Der", "Montgomery-Feather"))) {
            assertNameHasItsPlace(layout(called(shorter, name), session -> { }), 1, name);
            assertNameHasItsPlace(layout(called(longSample(), name), session -> { }), 3, name);
        }
    }

    private static void assertNameHasItsPlace(LayoutGraph layout, int pages, CvName name) {
        assertThat(layout.totalPages()).isEqualTo(pages);
        PlacedFragment drawn = texts(layout, "Name").get(0);
        assertThat(((ParagraphFragmentPayload) drawn.payload()).lines()).describedAs("the lines of %s", name.full())
                .filteredOn(line -> !line.text().isBlank()).hasSizeGreaterThan(1);
        assertThat(((ParagraphFragmentPayload) drawn.payload()).lines())
                .describedAs("%s has the empty line only a stack adds, or this test no longer tells a stack from the page flow", name.full())
                .anyMatch(line -> line.text().isBlank());
        assertThat(named(layout, "NamePlace").placementHeight()).describedAs("the place kept for %s, on %d pages", name.full(), pages)
                .isCloseTo(named(layout, "Name").placementHeight(), within(0.01));
        PlacedFragment role = texts(layout, "Role").get(0);
        assertThat(drawn.y()).describedAs("the foot of %s over the top of the role, on %d pages", name.full(), pages)
                .isGreaterThan(role.y() + role.height());
    }

    private static CvDocument called(CvDocument cv, CvName name) {
        CvIdentity who = cv.identity();
        return new CvDocument(new CvIdentity(name, who.jobTitle(), who.contact(), who.links(), who.portrait()), cv.placements());
    }

    /** From side margins of about 50.5 points on the sample's name breaks into two lines on the letter's page, where it is measured. */
    @Test
    void aLetterBeforeALongerCvWhoseMarginsLeaveTheNameOnOneLineChangesNothingInIt() {
        List<String> alone = placed(layout(longSample(), session -> { }), 0);
        for (double side : new double[] {0, 30}) {
            LayoutGraph layout = layout(longSample(), session -> {
                session.pageMargins(List.of(PageMarginRule.page(1, new DocumentInsets(20, side, 20, side))));
                session.pageFlow(page -> page.name("Letter").addParagraph("A line before.").addPageBreak(pageBreak -> { }));
            });
            assertThat(placed(layout, 1)).describedAs("the CV behind a letter with side margins of %s", side).isEqualTo(alone);
        }
    }

    @Test
    void aLongerCvUnderATextBeginsThereOrOnTheNextPageAndLeavesNoneEmpty() {
        List<String> alone = placed(layout(longSample(), session -> { }), 0);
        // The portrait needs 188.5 points with the column's padding, and the name with the role less than that.
        for (double left : new double[] {188, 150, 100, 20}) {
            LayoutGraph layout = layout(longSample(), session -> session.pageFlow(page -> page.name("Above")
                    .addShape(shape -> shape.name("Before").size(40, PAGE.height() - left))));
            assertThat(placed(layout, 1)).describedAs("the CV where page 1 has %s points left", left).isEqualTo(alone);
        }
        LayoutGraph under = layout(longSample(), session -> session.pageFlow(page -> page.name("Above")
                .addShape(shape -> shape.name("Before").size(40, PAGE.height() - 190))));
        assertThat(named(under, GRID).startPage()).isZero();
        assertThat(named(under, "Name").startPage()).isZero();
        assertThat(named(under, "AvatarRing").startPage()).isZero();
        assertThat(named(under, "Contact").startPage()).isEqualTo(1);
    }

    @Test
    void aCvThatBeginsOnTheNextPageIsPlannedByThatPagesMargins() {
        for (DocumentInsets margins : List.of(new DocumentInsets(0, 30, 0, 30), new DocumentInsets(60, 0, 60, 0))) {
            LayoutGraph layout = layout(longSample(), session -> {
                session.pageMargins(List.of(PageMarginRule.from(2, margins)));
                session.pageFlow(page -> page.name("Above").addShape(shape -> shape.name("Before").size(40, PAGE.height() - 100)));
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
        // The hairlines are as wide as the column is without them.
        LayoutGraph layout = layout(longSample(), session -> session.pageMargins(
                List.of(PageMarginRule.from(1, new DocumentInsets(0, 20, 0, 20)))));
        assertThat(layout.totalPages()).isGreaterThan(2);
        assertThat(named(layout, GRID).startPage()).isZero();
        assertThat(named(layout, GRID + "_1").startPage()).isEqualTo(1);
    }

    @Test
    void contactLinesTooTallForTheFirstPageOpenTheSecond() {
        CvDocument sample = NavySidebarFixtures.canonicalCv();
        CvIdentity who = sample.identity();
        CvDocument cv = new CvDocument(new CvIdentity(who.name(), who.jobTitle(), who.contact(), IntStream.range(0, 30)
                .mapToObj(index -> new Link("Portfolio " + index, "https://example.com/" + index)).toList(), who.portrait()),
                sample.placements());
        LayoutGraph layout = layout(cv, session -> { });
        assertThat(named(layout, "AvatarRing").startPage()).isZero();
        assertThat(named(layout, "Experience").startPage()).isZero();
        assertThat(named(layout, "Contact").startPage()).isEqualTo(1);
    }

    @Test
    void aCvOfOnePageIsLaidOutOnceAfterItsNameIsMeasured() {
        Logger lifecycle = (Logger) LoggerFactory.getLogger("com.demcha.compose.document.lifecycle");
        Level level = lifecycle.getLevel();
        ListAppender<ILoggingEvent> log = new ListAppender<>();
        log.start();
        lifecycle.setLevel(Level.DEBUG);
        lifecycle.addAppender(log);
        try {
            assertThat(layout(NavySidebarFixtures.canonicalCv(), session -> { }).totalPages()).isEqualTo(1);
        } finally {
            lifecycle.detachAppender(log);
            lifecycle.setLevel(level);
        }
        // The layout that says the CV fits is the one the render takes.
        assertThat(log.list).filteredOn(event -> event.getMessage().startsWith("document.layout.start")).hasSize(2);
    }

    /** The main column of a CV, as the sheet draws it and as a page of a longer CV does. */
    private record Main(CvIdentity who, ReadingOrderColumns.Box name, ParagraphSection summary, EntriesSection jobs,
                        ParagraphSection achievements, ParagraphSection certifications) {

        static Main of(CvDocument cv) {
            return of(cv, true, true, true, true);
        }

        static Main of(CvDocument cv, boolean summary, boolean jobs, boolean achievements, boolean certifications) {
            // As tall as the name of the sample is.
            return new Main(cv.identity(), new ReadingOrderColumns.Box(256, 36),
                    summary ? section(cv, ParagraphSection.class, "SUMMARY") : null,
                    jobs ? section(cv, EntriesSection.class, "Experience") : null,
                    achievements ? section(cv, ParagraphSection.class, "Achievements") : null,
                    certifications ? section(cv, ParagraphSection.class, "Certifications") : null);
        }

        void sheet(SectionBuilder column) {
            NavySidebarMain.compose(column, who, name, summary, jobs, achievements, certifications);
        }

        void page(SectionBuilder column, List<Integer> blocks, boolean first) {
            NavySidebarMain.composePage(column, pieces(), jobs, blocks, first);
        }

        List<Integer> all() {
            return IntStream.range(0, pieces().size()).boxed().toList();
        }

        private List<NavySidebarMain.Piece> pieces() {
            return NavySidebarMain.pieces(who, name, summary, jobs, achievements, certifications);
        }
    }

    /** The same of the sidebar. */
    private record Aside(CvIdentity who, EntriesSection education, SkillsSection skills, RowsSection languages) {

        static Aside of(CvDocument cv) {
            return of(cv, true, true, true);
        }

        static Aside of(CvDocument cv, boolean education, boolean skills, boolean languages) {
            return new Aside(cv.identity(), education ? section(cv, EntriesSection.class, "Education") : null,
                    skills ? section(cv, SkillsSection.class, "Skills") : null,
                    languages ? section(cv, RowsSection.class, "Languages") : null);
        }

        void sheet(SectionBuilder column) {
            NavySidebarAside.compose(column, who, education, skills, languages);
        }

        void page(SectionBuilder column, List<Integer> blocks, boolean first) {
            NavySidebarAside.composePage(column, blocks(), blocks, first);
        }

        List<Integer> all() {
            return IntStream.range(0, blocks().size()).boxed().toList();
        }

        private List<ColumnPages.Block> blocks() {
            return NavySidebarAside.blocks(who, education, skills, languages);
        }
    }

    /** A column drawn alone, in a stack as on the sheet, on a page that is tall enough. */
    private static LayoutGraph alone(boolean main, Consumer<SectionBuilder> column) {
        try (DocumentSession session = GraphCompose.document().create()) {
            session.pageSize(PAGE.width(), 9000).margin(DocumentInsets.zero());
            session.pageFlow(page -> page.spacing(0).addLayerStack(stack -> stack.layer(ReadingOrderColumns.column("Layer",
                    main ? SIDEBAR_WIDTH : 0, main ? 0 : MAIN_WIDTH, "Column", column), LayerAlign.TOP_LEFT)));
            return session.layoutGraph();
        }
    }

    private static double height(boolean main, Consumer<SectionBuilder> column) {
        return named(alone(main, column), "Column").placementHeight();
    }

    /** What is drawn and where, to a hundredth of a point; not the boxes the layout keeps for itself. */
    private static List<String> drawn(LayoutGraph layout) {
        return layout.fragments().stream().filter(fragment -> !fragment.payload().getClass().getSimpleName().equals("LayoutAnchorPayload"))
                .map(fragment -> String.format(Locale.ROOT, "%s %.2f %.2f %.2f %.2f", fragment.payload().getClass().getSimpleName(),
                        fragment.x(), fragment.y(), fragment.width(), fragment.height())).toList();
    }

    private static List<PlacedFragment> texts(LayoutGraph layout, String column) {
        return layout.fragments().stream().filter(fragment -> fragment.payload() instanceof ParagraphFragmentPayload
                && fragment.path().contains("/" + column + "[")).toList();
    }

    private static String widthAndPlace(PlacedFragment fragment) {
        return String.format(Locale.ROOT, "%s %.2f %.2f %.2f", fragment.path().replaceAll(".*/|\\[\\d+]$", ""), fragment.x(),
                fragment.width(), fragment.height());
    }

    private static List<PlacedFragment> rails(LayoutGraph layout, int page) {
        return layout.fragments().stream().filter(fragment -> fragment.pageIndex() == page
                && Math.abs(fragment.width() - RAIL_WIDTH) < 0.001 && fragment.height() > 1).toList();
    }

    private static double middle(PlacedNode node) {
        return node.placementY() + node.placementHeight() / 2;
    }

    /** Where every node of the CV stands, on pages counted from this one. */
    private static List<String> placed(LayoutGraph layout, int from) {
        return layout.nodes().stream().filter(node -> node.path().contains("/" + GRID))
                .map(node -> String.format(Locale.ROOT, "%s %d %.2f %.2f %.2f %.2f", node.semanticName(), node.startPage() - from,
                        node.placementX(), node.placementY(), node.placementWidth(), node.placementHeight())).toList();
    }

    private static PDDocument pdf(CvDocument cv) throws Exception {
        try (DocumentSession session = GraphCompose.document().create()) {
            NavySidebar.create().compose(session, cv);
            return Loader.loadPDF(session.toPdfBytes());
        }
    }

    /** A page's text in the order of its content stream, without spaces. */
    private static String says(PDDocument pdf, int page) throws Exception {
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setSortByPosition(false);
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        return stripper.getText(pdf).replaceAll("\\s+", "");
    }

    /** The sample with twelve jobs and ten degrees: three pages, with both columns on the first two. */
    private static CvDocument longSample() {
        CvDocument sample = NavySidebarFixtures.canonicalCv();
        EntriesSection.Builder degrees = EntriesSection.builder("Education");
        IntStream.range(0, 10).forEach(index -> degrees.entry(CvEntry.builder("Degree " + index).subtitle("Leeds School")
                .date("2010").place("Leeds").build()));
        return with(with(sample, degrees.build()), new EntriesSection("Experience",
                IntStream.range(0, 12).mapToObj(index -> job("Clerk" + index, 5)).toList()));
    }

    private static CvEntry job(String title, int bullets) {
        return CvEntry.builder(title).subtitle("Harbour Office").date("2020").body(lines(bullets)).build();
    }

    private static String lines(int count) {
        return String.join("\n", Collections.nCopies(count, "Kept the books."));
    }

    /** The CV with this section in place of the one with its title. */
    private static CvDocument with(CvDocument cv, CvSection section) {
        assertThat(cv.sections()).extracting(CvSection::title).contains(section.title());
        return new CvDocument(cv.identity(), cv.placements().stream()
                .map(placement -> placement.section().title().equals(section.title())
                        ? new CvDocument.Placement(placement.slot(), section) : placement).toList());
    }

    private static <T extends CvSection> T section(CvDocument cv, Class<T> type, String title) {
        return cv.sections().stream().filter(section -> section.title().equals(title)).map(type::cast).findFirst().orElseThrow();
    }

    private static LayoutGraph layout(CvDocument cv, Consumer<DocumentSession> before) {
        try (DocumentSession session = GraphCompose.document().create()) {
            before.accept(session);
            NavySidebar.create().compose(session, cv);
            return session.layoutGraph();
        }
    }

    private static PlacedNode named(LayoutGraph layout, String name) {
        return layout.nodes().stream().filter(node -> name.equals(node.semanticName())).findFirst()
                .orElseThrow(() -> new AssertionError("no node named " + name));
    }

    private static org.assertj.core.groups.Tuple tuple(Object... values) {
        return org.assertj.core.groups.Tuple.tuple(values);
    }
}
