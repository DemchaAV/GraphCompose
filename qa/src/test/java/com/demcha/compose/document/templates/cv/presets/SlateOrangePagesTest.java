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
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.templates.core.identity.Contact;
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
import com.demcha.compose.document.templates.cv.data.Slot;
import com.demcha.compose.document.templates.data.CvLetterReceiptRotaDrawnTexts;
import com.demcha.compose.document.templates.data.CvLetterReceiptRotaDrawnTexts.Drawn;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.DoubleFunction;
import java.util.function.IntFunction;
import java.util.stream.IntStream;

import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.called;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.job;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.lines;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.named;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.rails;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.section;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.texts;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.with;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.ACCENT;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.BODY_TOP;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.HAIRLINE_BOTTOM;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.HAIRLINE_TOP;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.HALF_GAP;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.MASTHEAD_FOOT;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.MASTHEAD_HEIGHT;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.PAGE_MARGIN;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.RULE_FAINT;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.RULE_THICKNESS;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.SIDEBAR_CELL;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.SIDEBAR_WIDTH;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.SLATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;

/**
 * What {@link LongerCvPagesTest} does not see of a {@link SlateOrange} CV that goes on to more pages or has a masthead higher
 * than the design's: the fills, by the pixels of the PDF, whichever way they are drawn; that every block is drawn as on the
 * sheet; that a page is filled to the last tenth of a point; and what the session holds afterwards.
 */
class SlateOrangePagesTest {

    private static final DocumentPageSize PAGE = DocumentPageSize.A4;

    /** What a page keeps free for the rounding in the measured heights. */
    private static final double SLACK = 0.1;

    private static final String CV = "SlateOrangeCv";
    private static final String GRID = "Body";
    private static final String EXPERIENCE = "PROFESSIONAL EXPERIENCE";

    /** The profile stands before the first job. */
    private static final int BEFORE_THE_JOBS = 1;

    private static final int WHITE = 0xFFFFFF;

    /** Where the pixels of the band are read: between the name and the contact lines nothing is drawn. */
    private static final int ON_THE_BAND = 375;
    private static final int ON_THE_TILE = 6;

    // -- over pages --------------------------------------------------------

    @Test
    void theLongSampleIsComposedOverPagesAndNotAsTheSheet() {
        // A mistake while the pages are composed puts the sheet back, and the render then refuses that.
        LayoutGraph layout = layout(longSample(), session -> { });
        assertThat(layout.totalPages()).isEqualTo(3);
        assertThat(layout.nodes()).filteredOn(node -> String.valueOf(node.semanticName()).matches(GRID + "(_\\d)?"))
                .extracting(PlacedNode::semanticName, PlacedNode::startPage)
                .containsExactly(tuple(GRID, 0), tuple(GRID + "_1", 1), tuple(GRID + "_2", 2));
    }

    /** With every set of sections: the gap above a block is left out where nothing stands before it, and only there. */
    @Test
    void theBlocksOfAColumnDrawnTogetherAreTheColumnOfTheSheet() {
        for (int set = 0; set < 8; set++) {
            // The sheet has its gap above a first block too, where that is not the profile or the skills.
            ParagraphSection profile = SlateOrangeFixtures.profile();
            EntriesSection jobs = (set & 1) > 0 ? SlateOrangeFixtures.experience() : null;
            EntriesSection education = (set & 2) > 0 ? SlateOrangeFixtures.education() : null;
            EntriesSection certifications = (set & 4) > 0 ? SlateOrangeFixtures.certifications() : null;
            SlateOrangeMain.Pieces pieces = SlateOrangeMain.pieces(profile, jobs, education, certifications);
            assertDrawnAlike("the main column, set " + set, alone(true, column -> {
                padded(true, column);
                SlateOrangeMain.composePage(column, pieces, upTo(pieces.blocks().size() - 1));
            }), alone(true, column -> SlateOrangeMain.compose(column, profile, jobs, education, certifications)));

            EntriesSection skills = SlateOrangeFixtures.competencies();
            EntriesSection awards = (set & 1) > 0 ? SlateOrangeFixtures.achievements() : null;
            SkillsSection languages = (set & 2) > 0 ? SlateOrangeFixtures.languages() : null;
            EntriesSection facts = (set & 4) > 0 ? SlateOrangeFixtures.facts() : null;
            List<ColumnPages.Block> blocks = SlateOrangeAside.pieces(skills, awards, languages, facts);
            assertDrawnAlike("the sidebar, set " + set, alone(false, column -> {
                padded(false, column);
                ColumnPages.compose(column, blocks, upTo(blocks.size() - 1));
            }), alone(false, column -> SlateOrangeAside.compose(column, skills, awards, languages, facts)));
        }
    }

    /** The empty cells between the credentials are left out: the pages have one more there, for the line. */
    private static void assertDrawnAlike(String what, LayoutGraph pages, LayoutGraph sheet) {
        List<PlacedFragment> ours = pages.fragments().stream().filter(fragment -> !isBlank(fragment)).toList();
        List<PlacedFragment> theirs = sheet.fragments().stream().filter(fragment -> !isBlank(fragment)).toList();
        assertThat(ours).describedAs(what).hasSameSizeAs(theirs).hasSizeGreaterThan(2);
        for (int i = 0; i < ours.size(); i++) {
            PlacedFragment one = ours.get(i);
            PlacedFragment other = theirs.get(i);
            assertThat(one.payload()).describedAs(what).hasSameClassAs(other.payload());
            assertThat(new double[] {one.x(), one.y(), one.width(), one.height()}).describedAs("%s: the place of %s", what, one.path())
                    .containsExactly(new double[] {other.x(), other.y(), other.width(), other.height()}, within(0.01));
        }
    }

    private static boolean isBlank(PlacedFragment fragment) {
        return fragment.payload() instanceof ParagraphFragmentPayload text
                && text.lines().stream().allMatch(line -> line.text().isBlank()) && !fragment.path().contains("/Marker_")
                && !fragment.path().contains("Icon") && !fragment.path().contains("Rating");
    }

    @Test
    void everyTextOnThePagesIsTheSheetsAndStandsAsFarUnderTheOneBeforeIt() {
        CvDocument cv = longSample();
        LayoutGraph layout = layout(cv, session -> { });
        for (boolean main : List.of(true, false)) {
            List<PlacedFragment> sheet = texts(alone(main, column -> column(main, cv, column)), "Column").stream()
                    .filter(text -> !isBlank(text)).toList();
            List<PlacedFragment> pages = texts(layout, main ? "MainColumn" : "Sidebar").stream()
                    .filter(text -> !isBlank(text)).toList();
            assertThat(pages).extracting(LongerCvReading::widthAndPlace)
                    .isEqualTo(sheet.stream().map(LongerCvReading::widthAndPlace).toList()).hasSizeGreaterThan(20);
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
        double top = MASTHEAD_HEIGHT + BODY_TOP;
        assertFilled(cv, 0, "Employer_3", top + mainHeight(cv, upTo(BEFORE_THE_JOBS + 3)));
        assertFilled(cv, 0, "Achievements", top + asideHeight(cv, upTo(1)));
    }

    @Test
    void aLaterPageIsFilledToTheLastPointInBothColumns() {
        CvDocument cv = longSample();
        LayoutGraph layout = layout(cv, session -> { });
        int job = IntStream.range(0, 12).filter(index -> named(layout, "Employer_" + index).startPage() == 1).findFirst().orElseThrow();
        assertFilled(cv, 1, "Employer_" + (job + 3), BODY_TOP
                + mainHeight(cv, IntStream.rangeClosed(BEFORE_THE_JOBS + job, BEFORE_THE_JOBS + job + 3).boxed().toList()));
        assertThat(named(layout, "Languages").startPage()).isEqualTo(1);
        assertFilled(cv, 1, "Additional", BODY_TOP + asideHeight(cv, List.of(2, 3)));
    }

    /** With this height, the foot and the tenth a page keeps the block is on the page; with a twentieth of a point less, on the next. */
    private static void assertFilled(CvDocument cv, int page, String block, double height) {
        for (double more : new double[] {0.05, -0.05}) {
            DocumentInsets foot = new DocumentInsets(0, 0, PAGE.height() - height - PAGE_MARGIN - SLACK - more, 0);
            LayoutGraph layout = layout(cv, session -> session.pageMargins(List.of(PageMarginRule.page(page + 1, foot))));
            assertThat(named(layout, block).startPage())
                    .describedAs("the page of %s where page %d has %.2f points %s than it needs", block, page + 1, Math.abs(more),
                            more > 0 ? "more" : "less").isEqualTo(more > 0 ? page : page + 1);
        }
    }

    /** On the sheet the rail runs from the first job's disc to the last one's. */
    @Test
    void theRailOfAPageRunsFromItsFirstDiscToItsLast() {
        LayoutGraph sheet = layout(SlateOrangeFixtures.canonicalCv(), session -> { });
        assertThat(sheet.totalPages()).isEqualTo(1);
        assertRails(sheet, 4);
        LayoutGraph pages = layout(longSample(), session -> { });
        assertRails(pages, 12);
    }

    private static void assertRails(LayoutGraph layout, int count) {
        int first = 0;
        for (int page = 0; page < layout.totalPages(); page++) {
            int here = page;
            int jobs = (int) IntStream.range(0, count).filter(index -> named(layout, "Employer_" + index).startPage() == here).count();
            assertThat(jobs).describedAs("the jobs of page %d", page + 1).isGreaterThan(1);
            PlacedNode top = named(layout, "Marker_" + first);
            PlacedNode foot = named(layout, "Marker_" + (first + jobs - 1));
            assertThat(jobsRails(layout, page)).describedAs("the rail of page %d", page + 1).singleElement()
                    .satisfies(rail -> {
                        assertThat(rail.y() + rail.height()).describedAs("its top").isCloseTo(LongerCvReading.middle(top), within(0.05));
                        assertThat(rail.y()).describedAs("its foot").isCloseTo(LongerCvReading.middle(foot), within(0.05));
                    });
            first += jobs;
        }
        assertThat(first).isEqualTo(count);
    }

    @Test
    void aJobAloneOnAPageHasNoRail() {
        LayoutGraph layout = layout(with(SlateOrangeFixtures.canonicalCv(), new EntriesSection(EXPERIENCE,
                List.of(job("Clerk", 10), job("Clerk", 10), job("Clerk", 40)))), session -> { });
        assertThat(named(layout, "Employer_1").startPage()).isZero();
        assertThat(named(layout, "Employer_2").startPage()).isEqualTo(1);
        assertThat(jobsRails(layout, 0)).hasSize(1);
        assertThat(jobsRails(layout, 1)).isEmpty();
    }

    /** Without the lines of the page backgrounds, which are as thin. */
    private static List<PlacedFragment> jobsRails(LayoutGraph layout, int page) {
        return rails(layout, page, RULE_THICKNESS).stream().filter(line -> !line.path().startsWith("@page-background")).toList();
    }

    @Test
    void bothColumnsOfALaterPageBeginUnderTheSameTopMargin() {
        LayoutGraph layout = layout(longSample(), session -> { });
        for (String column : List.of("Sidebar", "MainColumn")) {
            double top = texts(layout, column).stream().filter(text -> text.pageIndex() == 1)
                    .mapToDouble(text -> text.y() + text.height()).max().orElseThrow();
            // A job's title stands in a stack with its dates, and its box is a hair lower than the stack.
            assertThat(PAGE.height() - top).describedAs("the top of the first text of %s on page 2", column)
                    .isCloseTo(BODY_TOP, within(0.5));
        }
    }

    // -- the fills ---------------------------------------------------------

    /** What a masthead of each kind does to the band: the text it ends with, and whether the design's band is high enough. */
    private static Map<String, CvDocument> mastheads(CvDocument cv) {
        CvName two = CvName.of("Alexandrina", "Papadopoulos");
        CvName three = CvName.of("Alexandrina Wilhelmina", "Papadopoulos");
        ParagraphSection twoLines = new ParagraphSection("SPECIALISMS", "OPERATIONS\nCUSTOMER SUCCESS\nCOORDINATION\nPLANNING");
        Map<String, CvDocument> all = new LinkedHashMap<>();
        all.put("a name of two lines", called(cv, two));
        all.put("a name of three lines", called(cv, three));
        all.put("six contact lines", withLinks(cv, 3));
        all.put("nine contact lines", withLinks(cv, 6));
        all.put("a name and specialisms of two lines", with(called(cv, two), twoLines));
        return all;
    }

    private static CvDocument withLinks(CvDocument cv, int count) {
        CvIdentity who = cv.identity();
        return new CvDocument(new CvIdentity(who.name(), who.jobTitle(), who.contact(), IntStream.range(0, count)
                .mapToObj(index -> new Link("Link " + index, "https://example.com/" + index)).toList(), who.portrait()), cv.placements());
    }

    @Test
    void aMastheadThatNeedsMoreRoomHasAHigherBandAndTheCvStaysOnItsPage() throws Exception {
        for (Map.Entry<String, CvDocument> each : mastheads(shortSample()).entrySet()) {
            try (DocumentSession session = GraphCompose.document().create()) {
                SlateOrange.create().compose(session, each.getValue());
                assertThat(session.layoutGraph().totalPages()).describedAs("the pages with %s", each.getKey()).isEqualTo(1);
                assertFills(session, each.getKey(), true);
                assertThat(session.roots()).describedAs("the CV's roots").hasSize(1);
            }
        }
    }

    @Test
    void aLongerCvHasTheBandOnItsFirstPageOnly() throws Exception {
        Map<String, CvDocument> all = mastheads(longSample());
        all.put("the design's masthead", longSample());
        for (Map.Entry<String, CvDocument> each : all.entrySet()) {
            try (DocumentSession session = GraphCompose.document().create()) {
                SlateOrange.create().compose(session, each.getValue());
                assertThat(session.layoutGraph().totalPages()).describedAs("the pages with %s", each.getKey()).isGreaterThan(1);
                assertFills(session, each.getKey(), !each.getKey().startsWith("the design's"));
                assertThat(session.roots()).describedAs("the CV's roots").hasSize(1);
            }
        }
    }

    /**
     * Every letter of the masthead is seen on the band, the tile is as high as the band, the hairline keeps its distance to both
     * edges, the body begins under the band, and no page has a fill more.
     */
    private static void assertFills(DocumentSession session, String what, boolean grown) throws Exception {
        CvLetterReceiptRotaDrawnTexts read = CvLetterReceiptRotaDrawnTexts.of(session);
        assertThat(read.findings()).describedAs("the letters a reader does not see right with %s", what).isEmpty();
        LayoutGraph layout = read.layout();
        PlacedNode band = named(layout, SlateOrangeMasthead.OWN_BAND);
        PlacedNode tile = named(layout, "Monogram");
        double paper = PAGE.height();
        double bottom = paper - band.placementY();
        assertThat(band.placementY() + band.placementHeight()).describedAs("the band's top").isCloseTo(paper, within(0.01));
        assertThat(tile.placementY()).describedAs("the tile's foot").isCloseTo(band.placementY(), within(0.01));
        assertThat(band.placementWidth()).isCloseTo(PAGE.width(), within(0.01));

        double text = paper - layout.nodes().stream()
                .filter(node -> List.of("Name", "RoleLine", "Tagline", "Contact").contains(String.valueOf(node.semanticName())))
                .mapToDouble(PlacedNode::placementY).min().orElseThrow();
        assertThat(bottom).describedAs("the band's height with %s", what)
                .isCloseTo(grown ? text + MASTHEAD_FOOT : MASTHEAD_HEIGHT, within(0.01));
        assertThat(bottom).isGreaterThanOrEqualTo(MASTHEAD_HEIGHT - 0.01);
        double lowest = paper - read.texts().stream().filter(each -> each.path().contains("/Masthead["))
                .mapToDouble(each -> each.ink().getMinY()).min().orElseThrow();
        assertThat(lowest).describedAs("the lowest ink of the masthead with %s", what).isLessThan(bottom - 2);

        PlacedFragment hairline = layout.fragments().stream()
                .filter(fragment -> fragment.path().contains("/MastheadHairlineRule[")).findFirst().orElseThrow();
        assertThat(paper - hairline.y() - hairline.height()).describedAs("above the hairline").isCloseTo(HAIRLINE_TOP, within(0.02));
        assertThat(hairline.y() - band.placementY()).describedAs("under the hairline").isCloseTo(HAIRLINE_BOTTOM, within(0.02));

        double body = paper - read.texts().stream()
                .filter(each -> each.page() == 0 && each.path().contains("/" + GRID + "["))
                .mapToDouble(each -> each.ink().getMaxY()).max().orElseThrow();
        assertThat(body).describedAs("the first letters of the body with %s", what).isBetween(bottom + BODY_TOP, bottom + BODY_TOP + 8);

        try (PDDocument pdf = Loader.loadPDF(session.toPdfBytes())) {
            BufferedImage first = image(pdf, 0);
            int foot = (int) Math.floor(bottom);
            assertThat(pixel(first, ON_THE_BAND, 1)).isEqualTo(rgb(SLATE));
            assertThat(pixel(first, ON_THE_BAND, foot - 1)).describedAs("the band's last line with %s", what).isEqualTo(rgb(SLATE));
            assertThat(pixel(first, ON_THE_TILE, 1)).isEqualTo(rgb(ACCENT));
            assertThat(pixel(first, ON_THE_TILE, foot - 1)).describedAs("the tile's last line with %s", what).isEqualTo(rgb(ACCENT));
            assertThat(pixel(first, ON_THE_BAND, foot + 2)).describedAs("the paper under the band").isEqualTo(WHITE);
            assertThat(pixel(first, ON_THE_TILE, foot + 2)).describedAs("the paper under the tile").isEqualTo(WHITE);
            assertColumnLine(first, bottom + BODY_TOP, "page 1 with " + what);
            for (int page = 1; page < pdf.getNumberOfPages(); page++) {
                BufferedImage later = image(pdf, page);
                assertThat(colours(later)).describedAs("page %d with %s", page + 1, what).doesNotContain(rgb(SLATE));
                assertThat(pixel(later, ON_THE_TILE, 1)).isEqualTo(WHITE);
                assertColumnLine(later, BODY_TOP, "page " + (page + 1) + " with " + what);
            }
        }
    }

    /** The line between the columns: from here down to the page margin, at the place the sheet has it, and no further. */
    private static void assertColumnLine(BufferedImage page, double from, String where) {
        int x = (int) (PAGE_MARGIN + SIDEBAR_WIDTH + HALF_GAP + RULE_THICKNESS / 2);
        double to = PAGE.height() - PAGE_MARGIN;
        for (int y = 0; y < page.getHeight(); y++) {
            if (y > from + 1 && y < to - 1) {
                assertThat(pixel(page, x, y)).describedAs("the line between the columns of %s at %d", where, y).isNotEqualTo(WHITE);
            } else if (y > to + 1 || y < from - 1 && y > from - BODY_TOP + 1) {
                assertThat(pixel(page, x, y)).describedAs("above and under the line of %s at %d", where, y).isEqualTo(WHITE);
            }
        }
    }

    @Test
    void theLineBetweenTheColumnsStandsWhereTheSheetHasIt() throws Exception {
        List<List<Integer>> places = new ArrayList<>();
        for (CvDocument cv : List.of(SlateOrangeFixtures.canonicalCv(), longSample())) {
            try (PDDocument pdf = pdf(cv, session -> { })) {
                BufferedImage page = new PDFRenderer(pdf).renderImageWithDPI(0, 720);
                int left = (int) ((SIDEBAR_CELL - 8) * 10);
                places.add(IntStream.range(left, left + 160).filter(x -> pixel(page, x, 7600) != WHITE).boxed().toList());
            }
        }
        assertThat(places.get(0)).hasSizeBetween(5, 7);
        assertThat(places.get(1)).describedAs("in tenths of a point").isEqualTo(places.get(0));
    }

    /** The one between the credentials runs beside their text, on whichever page they stand, and is nowhere else. */
    @Test
    void theShortLineStandsBesideTheCredentialsOnTheirPage() throws Exception {
        CvDocument sample = SlateOrangeFixtures.canonicalCv();
        List<CvEntry> jobs = new ArrayList<>(SlateOrangeFixtures.experience().entries());
        jobs.add(job("Clerk", 5));
        CvDocument onPageTwo = with(sample, new EntriesSection(EXPERIENCE, jobs));
        // The sidebar goes on here, and the main column ends on page 1.
        CvDocument onPageOne = with(sample, marked("ADDITIONAL INFORMATION", 8));
        CvDocument grown = called(shortSample(), CvName.of("Alexandrina", "Papadopoulos"));
        for (Map.Entry<CvDocument, Integer> each : Map.of(onPageOne, 0, onPageTwo, 1, grown, 0).entrySet()) {
            try (DocumentSession session = GraphCompose.document().create()) {
                SlateOrange.create().compose(session, each.getKey());
                LayoutGraph layout = session.layoutGraph();
                PlacedNode table = named(layout, "CredentialTable");
                assertThat(table.startPage()).isEqualTo(each.getValue());
                double top = PAGE.height() - table.placementY() - table.placementHeight();
                double foot = PAGE.height() - table.placementY();
                try (PDDocument pdf = Loader.loadPDF(session.toPdfBytes())) {
                    for (int page = 0; page < pdf.getNumberOfPages(); page++) {
                        BufferedImage image = new PDFRenderer(pdf).renderImageWithDPI(page, 720);
                        List<Integer> faint = IntStream.range(0, image.getHeight())
                                .filter(y -> IntStream.range(3650, 3670).anyMatch(x -> pixel(image, x, y) == rgb(RULE_FAINT)))
                                .boxed().toList();
                        if (page == each.getValue()) {
                            assertThat(faint.get(0) / 10.0).describedAs("the line's top").isCloseTo(top, within(0.3));
                            assertThat(faint.get(faint.size() - 1) / 10.0).describedAs("the line's foot").isCloseTo(foot, within(0.3));
                            assertThat(faint).describedAs("one line").hasSizeGreaterThan((int) ((foot - top) * 10) - 6);
                        } else {
                            assertThat(faint).describedAs("the faint line on page %d", page + 1).isEmpty();
                        }
                    }
                }
            }
        }
    }

    /** Specialisms of three lines end 1.2 points under the design's band by their box, and every letter still stands on it. */
    @Test
    void aMastheadHigherByAHairStaysAsItIs() throws Exception {
        CvDocument hair = with(shortSample(), new ParagraphSection("SPECIALISMS", String.join("\n",
                Collections.nCopies(7, "CUSTOMER SUCCESS"))));
        CvDocument more = with(shortSample(), new ParagraphSection("SPECIALISMS", String.join("\n",
                Collections.nCopies(9, "CUSTOMER SUCCESS"))));
        LayoutGraph stays = layout(hair, session -> { });
        assertThat(PAGE.height() - named(stays, "Tagline").placementY()).isBetween(MASTHEAD_HEIGHT + 1, MASTHEAD_HEIGHT + 1.5);
        assertThat(stays.nodes()).extracting(PlacedNode::semanticName).doesNotContain(SlateOrangeMasthead.OWN_BAND);
        assertThat(findings(hair)).isEmpty();

        LayoutGraph grown = layout(more, session -> { });
        assertThat(PAGE.height() - named(grown, "Tagline").placementY()).isGreaterThan(MASTHEAD_HEIGHT + 1.5);
        assertThat(grown.nodes()).extracting(PlacedNode::semanticName).contains(SlateOrangeMasthead.OWN_BAND);
        assertThat(findings(more)).isEmpty();
    }

    /** Mastheads whose last text stands on the design's band, with an empty line under it that does not. */
    private static Map<String, CvDocument> emptyEnds(CvDocument cv) {
        Map<String, CvDocument> all = new LinkedHashMap<>();
        all.put("no job title under a name of two lines", untitled(cv, "Papadopoulos", ""));
        all.put("a job title of a hard space", untitled(cv, "Papadopoulos", "\u00a0"));
        all.put("line breaks at the end of the name", untitled(cv, "Papadopoulos \n\n", ""));
        CvIdentity who = withLinks(cv, 2).identity();
        all.put("a line break at the end of the address", new CvDocument(new CvIdentity(who.name(), who.jobTitle(),
                new Contact(who.contact().phone(), who.contact().email(), "Austin, TX\r\n"), who.links()), cv.placements()));
        return all;
    }

    /** With a first name that fills its line, and without specialisms. */
    private static CvDocument untitled(CvDocument cv, String last, String jobTitle) {
        CvIdentity who = cv.identity();
        return new CvDocument(new CvIdentity(CvName.of("Alexandrina", last), jobTitle, who.contact(), who.links()),
                cv.placements().stream().filter(placement -> !placement.section().title().equals("SPECIALISMS")).toList());
    }

    @Test
    void anEmptyLineUnderTheLastTextOfTheMastheadKeepsTheSheet() throws Exception {
        for (Map.Entry<String, CvDocument> each : emptyEnds(shortSample()).entrySet()) {
            LayoutGraph layout = layout(each.getValue(), session -> { });
            double lowest = layout.nodes().stream().filter(node -> List.of("RoleLine", "Contact").contains(String.valueOf(node.semanticName())))
                    .mapToDouble(node -> PAGE.height() - node.placementY()).max().orElseThrow();
            assertThat(lowest).describedAs("the empty line's foot with %s", each.getKey()).isGreaterThan(MASTHEAD_HEIGHT + 1.5);
            assertThat(layout.totalPages()).describedAs("the pages with %s", each.getKey()).isEqualTo(1);
            assertThat(layout.nodes()).describedAs(each.getKey()).extracting(PlacedNode::semanticName).doesNotContain(SlateOrangeMasthead.OWN_BAND);
            assertThat(findings(each.getValue())).describedAs(each.getKey()).isEmpty();
        }
    }

    @Test
    void theSameNameOverAJobTitleHasAHigherBand() throws Exception {
        for (String last : List.of("Papadopoulos", "Papadopoulos\n")) {
            try (DocumentSession session = GraphCompose.document().create()) {
                SlateOrange.create().compose(session, untitled(shortSample(), last, "Clerk"));
                assertThat(session.layoutGraph().totalPages()).isEqualTo(1);
                assertFills(session, "a job title", true);
            }
        }
    }

    /** The band of a longer CV, and one that has to grow, ends by the last text and not by the empty line. */
    @Test
    void aBandOfItsOwnIsNoHigherForAnEmptyLineUnderTheLastText() throws Exception {
        for (Map.Entry<String, CvDocument> each : emptyEnds(longSample()).entrySet()) {
            try (DocumentSession session = GraphCompose.document().create()) {
                SlateOrange.create().compose(session, each.getValue());
                assertFills(session, each.getKey(), false);
            }
        }
        try (DocumentSession session = GraphCompose.document().create()) {
            SlateOrange.create().compose(session, untitled(shortSample(), "Papadopoulos Schmidt-Rottenberger\n", ""));
            assertFills(session, "a name of more lines with a line break at its end", true);
        }
    }

    // -- the sheet put back ------------------------------------------------

    /**
     * Page 1 is narrower by ten points, so the profile is a line higher there than any page holds. The two columns move to page 2
     * whole and can be drawn, and the masthead stands on page 1. A band of the page's would be behind the columns too.
     */
    @Test
    void columnsOnThePageAfterTheMastheadHaveNoBandBehindThem() throws Exception {
        CvDocument cv = ofAProfile("Kept the store of the harbour office in order. ".repeat(105).strip());
        for (boolean behindALetter : List.of(false, true)) {
            int first = behindALetter ? 1 : 0;
            try (DocumentSession session = GraphCompose.document().create()) {
                session.pageMargins(List.of(PageMarginRule.page(first + 1, new DocumentInsets(0, 5, 0, 5))));
                if (behindALetter) {
                    letter(session);
                }
                SlateOrange.create().compose(session, cv);
                assertThat(session.layoutGraph().totalPages()).isEqualTo(first + 2);
                assertThat(named(session.layoutGraph(), GRID).startPage()).isEqualTo(first + 1);
                assertThat(session.roots()).hasSize(first + 1);
                assertColumnsBelowTheTopOfTheirPage(session.layoutGraph(), PAGE_MARGIN);
                try (PDDocument pdf = Loader.loadPDF(session.toPdfBytes())) {
                    assertBandOfTheDesign(image(pdf, first));
                    assertThat(colours(image(pdf, first + 1))).describedAs("the columns' page").doesNotContain(rgb(SLATE), rgb(ACCENT));
                }
            }
        }
    }

    /** The foot of page 2 is higher by thirty points, and the line between the columns ends that much higher with it. */
    @Test
    void theLineBesideMovedColumnsEndsAtTheMarginOfTheirPage() {
        // The first profile that page 2 holds whole and the pages, planned by the width of page 1, do not.
        LayoutGraph layout = IntStream.range(90, 110).mapToObj(count -> layout(
                        ofAProfile("Kept the store of the harbour office in order. ".repeat(count).strip()),
                        session -> session.pageMargins(List.of(PageMarginRule.page(1, new DocumentInsets(0, 5, 0, 5)),
                                PageMarginRule.page(2, new DocumentInsets(0, 0, 30, 0))))))
                .filter(SlateOrangePagesTest::haveColumnsMoved).findFirst().orElseThrow();
        assertThat(named(layout, SlateOrangeMasthead.OWN_BAND).startPage()).isZero();
        assertThat(named(layout, GRID).startPage()).isEqualTo(1);
        assertColumnsBelowTheTopOfTheirPage(layout, 30 + PAGE_MARGIN);
    }

    /**
     * The foot margin of page 2 grows by a fifth of a point at a time, past the height at which the columns only just have room
     * there: the layout lets a block of its own page be half a point too tall, and the gap above the columns must not cost them that.
     */
    @Test
    void movedColumnsStayOnTheNextPageToTheLastHalfPoint() {
        CvDocument cv = ofAProfile("Kept the store of the harbour office in order. ".repeat(105).strip());
        DoubleFunction<LayoutGraph> onAFootOf = foot -> layout(cv, session -> session.pageMargins(List.of(
                PageMarginRule.page(1, new DocumentInsets(0, 5, 0, 5)), PageMarginRule.page(2, new DocumentInsets(0, 0, foot, 0)))));
        PlacedNode text = named(onAFootOf.apply(0), "ProfileBody");
        double free = text.placementY() - PAGE_MARGIN;
        assertThat(free).isPositive();
        int moved = 0;
        int refused = 0;
        for (int step = -5; step <= 5; step++) {
            double foot = free + step / 5.0;
            try {
                LayoutGraph layout = onAFootOf.apply(foot);
                assertThat(haveColumnsMoved(layout)).describedAs("a foot of %s", foot).isTrue();
                assertThat(named(layout, GRID).startPage()).describedAs("the columns' page, a foot of %s", foot).isEqualTo(1);
                assertThat(layout.totalPages()).describedAs("the pages, a foot of %s", foot).isEqualTo(2);
                moved++;
            } catch (AtomicNodeTooLargeException tooTall) {
                refused++;
            }
        }
        // Five steps with room, the edge itself, and the two within the half point.
        assertThat(moved).describedAs("the steps with room").isEqualTo(8);
        assertThat(refused).describedAs("the steps past the half point").isEqualTo(3);
    }

    private static boolean haveColumnsMoved(LayoutGraph layout) {
        return layout.nodes().stream().anyMatch(node -> "BodyBreak".equals(node.semanticName()));
    }

    /** Behind a CV with fills of its own the one sheet is never tried on the page backgrounds, so the columns' move shows late. */
    @Test
    void movedColumnsBehindALongerCvKeepTheirGapToo() {
        CvDocument cv = ofAProfile("Kept the store of the harbour office in order. ".repeat(105).strip());
        try (DocumentSession session = GraphCompose.document().create()) {
            SlateOrange.create().compose(session, longSample());
            int pages = session.layoutGraph().totalPages();
            session.pageMargins(List.of(PageMarginRule.page(pages + 1, new DocumentInsets(0, 5, 0, 5))));
            session.pageFlow(page -> page.addPageBreak(pageBreak -> pageBreak.name("Next")));
            SlateOrange.create().compose(session, cv);
            assertColumnsBelowTheTopOfTheirPage(session.layoutGraph(), PAGE_MARGIN);
        }
    }

    /** A profile that a page holds only without the gap above the columns is refused behind another CV as it is alone. */
    @Test
    void aProfileThatNeedsTheGapsRoomIsRefusedBehindALongerCvToo() {
        IntFunction<CvDocument> profile = words -> ofAProfile("Kept the books. ".repeat(words).strip());
        int tooLong = IntStream.range(200, 400).filter(words -> refused(profile.apply(words), false)).findFirst().orElseThrow();
        assertThat(refused(profile.apply(tooLong), true)).isTrue();
        assertThat(refused(profile.apply(tooLong - 1), true)).isFalse();
    }

    private static boolean refused(CvDocument cv, boolean behindALongerOne) {
        try (DocumentSession session = GraphCompose.document().create()) {
            if (behindALongerOne) {
                SlateOrange.create().compose(session, longSample());
            }
            SlateOrange.create().compose(session, cv);
            return false;
        } catch (AtomicNodeTooLargeException tooTall) {
            assertThat(tooTall).hasMessageContaining("Profile");
            return true;
        }
    }

    /** The columns of the last CV: the text and the line start under the gap, and the line ends at {@code foot}. */
    private static void assertColumnsBelowTheTopOfTheirPage(LayoutGraph layout, double foot) {
        List<PlacedNode> rows = layout.nodes().stream().filter(node -> GRID.equals(node.semanticName())).toList();
        PlacedNode row = rows.get(rows.size() - 1);
        assertThat(row.placementY() + row.placementHeight()).describedAs("the top of the columns")
                .isCloseTo(PAGE.height() - BODY_TOP, within(0.01));
        PlacedNode line = layout.nodes().stream()
                .filter(node -> row.path().equals(node.parentPath()) && "ColumnLine".equals(node.semanticName()))
                .findFirst().orElseThrow();
        assertThat(line.placementY() + line.placementHeight()).describedAs("the top of the line")
                .isCloseTo(PAGE.height() - BODY_TOP, within(0.01));
        assertThat(line.placementY()).describedAs("the foot of the line").isCloseTo(foot, within(0.01));
    }

    /** With neither a profile nor skills each column opens with a block that has a gap above it on the sheet, and so here. */
    @Test
    void aFirstBlockKeepsTheGapOfTheSheetUnderAHigherMasthead() {
        CvDocument sample = shortSample();
        CvDocument cv = new CvDocument(sample.identity(), sample.placements().stream()
                .filter(placement -> List.of(EXPERIENCE, "SELECTED ACHIEVEMENTS").contains(placement.section().title())).toList());
        LayoutGraph sheet = layout(cv, session -> { });
        LayoutGraph grown = layout(called(cv, CvName.of("Alexandrina", "Papadopoulos")), session -> { });
        assertThat(sheet.nodes()).extracting(PlacedNode::semanticName).doesNotContain(SlateOrangeMasthead.OWN_BAND);
        double band = named(grown, SlateOrangeMasthead.OWN_BAND).placementHeight();
        assertThat(band).isGreaterThan(MASTHEAD_HEIGHT);
        for (String column : List.of("MainColumn", "Sidebar")) {
            assertThat(texts(grown, column).get(0).y()).describedAs("the first text of %s", column)
                    .isCloseTo(texts(sheet, column).get(0).y() - (band - MASTHEAD_HEIGHT), within(0.01));
        }
    }

    /**
     * The sheet fits its page to a few points, and with a band of its own height it needs a second one, which has no room for it
     * here. What was drawn before is drawn still.
     */
    @Test
    void aGrownCvThatNeedsAPageItCannotHaveStaysAsTheSheet() {
        CvDocument grown = called(shortSample(), CvName.of("Alexandrina", "Papadopoulos"));
        IntFunction<CvDocument> longer = words -> with(grown, new ParagraphSection("PROFESSIONAL PROFILE", "Kept the books. ".repeat(words)));
        int words = IntStream.range(1, 200).filter(count -> layout(longer.apply(count), session -> { }).totalPages() > 1)
                .findFirst().orElseThrow();
        assertThat(words).isGreaterThan(1);
        LayoutGraph layout = layout(longer.apply(words), session -> session.pageMargins(
                List.of(PageMarginRule.from(2, new DocumentInsets(PAGE.height() - 10, 0, 0, 0)))));
        assertThat(layout.totalPages()).isEqualTo(1);
        assertThat(layout.nodes()).extracting(PlacedNode::semanticName).contains("MainColumn").doesNotContain(SlateOrangeMasthead.OWN_BAND);
        assertThat(layout.fragments()).filteredOn(fragment -> fragment.path().startsWith("@page-background")).hasSize(4);
    }

    /** The tables of the third page are wider than it is, so neither way can be drawn there. What the caller mends is drawn whole. */
    @Test
    void aSheetPutBackBecauseThePagesAreNotLaidOutHasItsBand() throws Exception {
        try (DocumentSession session = GraphCompose.document().create()) {
            session.pageMargins(List.of(PageMarginRule.page(3, new DocumentInsets(0, 30, 0, 30))));
            SlateOrange.create().compose(session, longSample());
            assertThat(session.roots()).hasSize(1);
            assertThatThrownBy(session::layoutGraph).isInstanceOf(AtomicNodeTooLargeException.class).hasMessageContaining(GRID);

            session.pageMargins(List.of());
            session.pageSize(PAGE.width(), 3 * PAGE.height());
            assertThat(session.layoutGraph().totalPages()).isEqualTo(1);
            try (PDDocument pdf = Loader.loadPDF(session.toPdfBytes())) {
                assertThat(pixel(image(pdf, 0), ON_THE_BAND, 1)).isEqualTo(rgb(SLATE));
                assertThat(pixel(image(pdf, 0), ON_THE_TILE, 1)).isEqualTo(rgb(ACCENT));
            }
        }
    }

    private static void assertBandOfTheDesign(BufferedImage page) {
        assertThat(pixel(page, ON_THE_BAND, 1)).isEqualTo(rgb(SLATE));
        assertThat(pixel(page, ON_THE_BAND, (int) MASTHEAD_HEIGHT - 1)).isEqualTo(rgb(SLATE));
        assertThat(pixel(page, ON_THE_BAND, (int) MASTHEAD_HEIGHT + 2)).isEqualTo(WHITE);
        assertThat(pixel(page, ON_THE_TILE, (int) MASTHEAD_HEIGHT - 1)).isEqualTo(rgb(ACCENT));
    }

    @Test
    void aBlockTallerThanAPageIsRefusedByItsNameAndTheSessionIsAsItWas() throws Exception {
        CvDocument sample = SlateOrangeFixtures.canonicalCv();
        EntriesSection jobs = new EntriesSection(EXPERIENCE, List.of(job("Clerk0", 2), job("Clerk1", 70)));
        Map<String, CvDocument> refused = new LinkedHashMap<>();
        refused.put("Experience_1", with(sample, jobs));
        refused.put("Profile", with(sample, new ParagraphSection("PROFESSIONAL PROFILE", "Kept the books. ".repeat(500))));
        refused.put("Competencies", with(sample, marked("SKILLS", 40)));
        refused.put("Credentials", with(sample, new EntriesSection("CERTIFICATIONS & TRAINING",
                IntStream.range(0, 80).mapToObj(index -> CvEntry.builder("Award " + index).build()).toList())));
        for (Map.Entry<String, CvDocument> each : refused.entrySet()) {
            for (boolean colored : List.of(false, true)) {
                byte[] asIfNeverTried;
                try (DocumentSession session = GraphCompose.document().pageSize(PAGE).margin(DocumentInsets.zero()).create()) {
                    callers(session, colored);
                    asIfNeverTried = session.toPdfBytes();
                }
                try (DocumentSession session = GraphCompose.document().create()) {
                    callers(session, colored);
                    List<DocumentNode> before = session.roots();
                    assertThatThrownBy(() -> SlateOrange.create().compose(session, each.getValue()))
                            .describedAs("the refusal of %s", each.getKey()).isInstanceOf(AtomicNodeTooLargeException.class)
                            .hasMessageContaining(each.getKey());
                    assertThat(session.roots()).isEqualTo(before);
                    assertThat(pixels(session.toPdfBytes())).describedAs("the caller's page").isEqualTo(pixels(asIfNeverTried));
                }
            }
        }
    }

    /** A line of the caller's, on a page background of the caller's or on none. */
    private static void callers(DocumentSession session, boolean colored) {
        if (colored) {
            session.pageBackground(DocumentColor.rgb(240, 230, 200));
        }
        session.pageFlow(page -> page.name("CallersOwn").addParagraph("A line before."));
    }

    @Test
    void aRefusedCvAloneLeavesNoFillBehind() throws Exception {
        CvDocument tall = with(SlateOrangeFixtures.canonicalCv(), new EntriesSection(EXPERIENCE, List.of(job("Clerk", 70))));
        try (DocumentSession session = GraphCompose.document().create()) {
            assertThatThrownBy(() -> SlateOrange.create().compose(session, tall)).isInstanceOf(AtomicNodeTooLargeException.class);
            assertThat(session.roots()).isEmpty();
            session.pageFlow(page -> page.name("CallersOwn").addParagraph("A line."));
            try (PDDocument pdf = Loader.loadPDF(session.toPdfBytes())) {
                assertThat(colours(image(pdf, 0))).doesNotContain(rgb(SLATE), rgb(ACCENT));
            }
        }
    }

    /** A mark the preset does not know stops the CV before a root of it is in the session. */
    @Test
    void aCvThatCannotBeComposedLeavesNoFillBehind() throws Exception {
        CvDocument unknown = with(SlateOrangeFixtures.canonicalCv(), new EntriesSection("SKILLS",
                List.of(CvEntry.builder("Bookkeeping").icon("no-such-mark").build())));
        try (DocumentSession session = GraphCompose.document().create()) {
            assertThatThrownBy(() -> SlateOrange.create().compose(session, unknown)).hasMessageContaining("no-such-mark");
            session.pageFlow(page -> page.name("CallersOwn").addParagraph("A line."));
            try (PDDocument pdf = Loader.loadPDF(session.toPdfBytes())) {
                assertThat(colours(image(pdf, 0))).doesNotContain(rgb(SLATE), rgb(ACCENT));
            }
        }
    }

    @Test
    void aRefusedCvBehindALongerOneLeavesThatOneAsItWas() throws Exception {
        CvDocument tall = with(SlateOrangeFixtures.canonicalCv(), new EntriesSection(EXPERIENCE, List.of(job("Clerk", 70))));
        try (DocumentSession session = GraphCompose.document().create()) {
            SlateOrange.create().compose(session, longSample());
            List<DocumentNode> before = session.roots();
            assertThatThrownBy(() -> SlateOrange.create().compose(session, tall)).isInstanceOf(AtomicNodeTooLargeException.class)
                    .hasMessageContaining("Experience");
            assertThat(session.roots()).isEqualTo(before);
            assertThat(pixels(session.toPdfBytes())).isEqualTo(pages(longSample(), nothing -> { }));
        }
    }

    /** What is wrong with the caller's own content is thrown by the render, as it always was, and not by the CV behind it. */
    @Test
    void aBlockOfTheCallersThatNoPageHoldsIsLeftToTheRender() {
        for (CvDocument first : List.of(longSample(), SlateOrangeFixtures.canonicalCv())) {
            try (DocumentSession session = GraphCompose.document().create()) {
                SlateOrange.create().compose(session, first);
                session.pageFlow(page -> page.name("CallersOwn").addShape(shape -> shape.name("TooTall").size(40, 900)));
                for (CvDocument second : List.of(SlateOrangeFixtures.canonicalCv(), longSample())) {
                    SlateOrange.create().compose(session, second);
                }
                assertThat(session.roots()).hasSize(4);
                assertThatThrownBy(session::layoutGraph).isInstanceOf(AtomicNodeTooLargeException.class).hasMessageContaining("TooTall");

                // Mended by the caller: a CV composed before that has the design's band, and its tile is as high.
                session.pageSize(PAGE.width(), 3 * PAGE.height());
                LayoutGraph mended = session.layoutGraph();
                List<PlacedNode> bands = mended.nodes().stream()
                        .filter(node -> SlateOrangeMasthead.OWN_BAND.equals(node.semanticName())).toList();
                assertThat(bands).hasSize(first.equals(SlateOrangeFixtures.canonicalCv()) ? 0 : 3);
                for (PlacedNode band : bands) {
                    String root = band.path().substring(0, band.path().indexOf('/') + 1);
                    PlacedNode tile = mended.nodes().stream()
                            .filter(node -> node.path().startsWith(root) && "Monogram".equals(node.semanticName())).findFirst().orElseThrow();
                    assertThat(tile.placementY()).describedAs("the foot of the tile").isCloseTo(band.placementY(), within(0.1));
                }
            }
        }
    }

    // -- the caller's session ----------------------------------------------

    @Test
    void aLongerOrGrownCvBehindALetterIsDrawnAsAloneAndTheLetterHasNoFill() throws Exception {
        CvDocument grown = called(shortSample(), CvName.of("Alexandrina", "Papadopoulos"));
        for (CvDocument cv : List.of(longSample(), grown)) {
            List<List<Integer>> alone = pages(cv, session -> { });
            List<List<Integer>> behind = pages(cv, SlateOrangePagesTest::letter);
            assertThat(behind).hasSize(alone.size() + 1);
            assertThat(behind.subList(1, behind.size())).describedAs("the CV's pages").isEqualTo(alone);
            assertThat(behind.get(0)).doesNotContain(rgb(SLATE), rgb(ACCENT));
        }
    }

    /** An ordinary CV keeps the page backgrounds, and they are on the letter's page too, as they were. */
    @Test
    void anOrdinaryCvBehindALetterIsDrawnAsAlone() throws Exception {
        List<List<Integer>> behind = pages(SlateOrangeFixtures.canonicalCv(), SlateOrangePagesTest::letter);
        assertThat(behind).hasSize(2);
        assertThat(behind.get(1)).isEqualTo(pages(SlateOrangeFixtures.canonicalCv(), session -> { }).get(0));
    }

    private static void letter(DocumentSession session) {
        session.pageFlow(page -> page.name("Letter").addParagraph("A line before.").addPageBreak(pageBreak -> { }));
    }

    /** Behind a CV with fills of its own the second one has its own too, and looks as it does alone. */
    @Test
    void anyCvBehindALongerOrGrownOneIsDrawnAsAlone() throws Exception {
        CvDocument grown = called(shortSample(), CvName.of("Alexandrina", "Papadopoulos"));
        for (CvDocument first : List.of(longSample(), grown)) {
            int pages = pages(first, session -> { }).size();
            for (CvDocument second : List.of(SlateOrangeFixtures.canonicalCv(), shortSample(), grown)) {
                List<List<Integer>> both = pages(second, session -> {
                    SlateOrange.create().compose(session, first);
                    session.pageFlow(page -> page.name("Between").addPageBreak(pageBreak -> { }));
                });
                assertThat(both).hasSize(pages + 1);
                assertThat(both.subList(0, pages)).isEqualTo(pages(first, session -> { }));
                assertAlike(both.get(pages), pages(second, session -> { }).get(0));
            }
        }
    }

    /** The sheet draws its lines as fills of the page, and the CV with fills of its own as strokes: a pixel at an edge can differ. */
    private static void assertAlike(List<Integer> page, List<Integer> other) {
        assertThat(page).hasSameSizeAs(other);
        long different = IntStream.range(0, page.size()).filter(at -> IntStream.of(0, 8, 16).anyMatch(shift ->
                Math.abs((page.get(at) >> shift & 0xFF) - (other.get(at) >> shift & 0xFF)) > 40)).count();
        assertThat(different).describedAs("the pixels that differ, of %d", page.size()).isLessThan(60);
    }

    /** The first one needs the page backgrounds, and a longer one behind it needs them gone, so it stays the one sheet. */
    @Test
    void anOrdinaryCvIsNotChangedByAnyBehindIt() throws Exception {
        CvDocument ordinary = SlateOrangeFixtures.canonicalCv();
        List<Integer> alone = pages(ordinary, session -> { }).get(0);
        CvDocument grown = called(shortSample(), CvName.of("Alexandrina", "Papadopoulos"));
        CvDocument longer = called(ordinary, CvName.of("DANIEL", "HENDERSON"));
        for (CvDocument second : List.of(ordinary, grown, longer)) {
            try (DocumentSession session = GraphCompose.document().create()) {
                SlateOrange.create().compose(session, ordinary);
                SlateOrange.create().compose(session, second);
                assertThat(session.roots()).hasSize(2).extracting(DocumentNode::name).containsOnly(CV);
                assertThat(session.layoutGraph().nodes()).extracting(PlacedNode::semanticName)
                        .doesNotContain(SlateOrangeMasthead.OWN_BAND);
                assertThat(pixels(session.toPdfBytes()).get(0)).isEqualTo(alone);
            }
        }
        try (DocumentSession session = GraphCompose.document().create()) {
            SlateOrange.create().compose(session, ordinary);
            SlateOrange.create().compose(session, longSample());
            assertThatThrownBy(session::toPdfBytes).isInstanceOf(AtomicNodeTooLargeException.class).hasMessageContaining(GRID);
        }
    }

    @Test
    void theSessionGetsOneRootFromEveryCv() {
        CvDocument grown = called(shortSample(), CvName.of("Alexandrina", "Papadopoulos"));
        List<CvDocument> all = List.of(SlateOrangeFixtures.canonicalCv(), grown, longSample());
        for (CvDocument first : all) {
            for (CvDocument second : all) {
                try (DocumentSession session = GraphCompose.document().create()) {
                    letter(session);
                    SlateOrange.create().compose(session, first);
                    SlateOrange.create().compose(session, second);
                    assertThat(session.roots()).extracting(DocumentNode::name).containsExactly("Letter", CV, CV);
                }
            }
        }
    }

    /**
     * In {@code compose} and in the render after it. A CV alone in the session that fits is laid out once in all. A change of
     * the page backgrounds throws the layout away, so where they are settled after the CV the render makes one more.
     */
    @Test
    void howOftenACvIsLaidOut() {
        CvDocument grown = called(shortSample(), CvName.of("Alexandrina", "Papadopoulos"));
        Consumer<DocumentSession> alone = session -> { };
        assertThat(layouts(SlateOrangeFixtures.canonicalCv(), alone)).describedAs("ordinary").containsExactly(1, 0);
        assertThat(layouts(grown, alone)).describedAs("grown").containsExactly(2, 1);
        assertThat(layouts(longSample(), alone)).describedAs("longer").containsExactly(5, 1);
        assertThat(layouts(SlateOrangeFixtures.canonicalCv(), SlateOrangePagesTest::letter)).describedAs("ordinary, behind a letter")
                .containsExactly(1, 1);
        assertThat(layouts(grown, SlateOrangePagesTest::letter)).describedAs("grown, behind a letter").containsExactly(2, 1);
        assertThat(layouts(longSample(), SlateOrangePagesTest::letter)).describedAs("longer, behind a letter").containsExactly(5, 1);
    }

    private static List<Integer> layouts(CvDocument cv, Consumer<DocumentSession> before) {
        Logger lifecycle = (Logger) LoggerFactory.getLogger("com.demcha.compose.document.lifecycle");
        Level level = lifecycle.getLevel();
        ListAppender<ILoggingEvent> log = new ListAppender<>();
        log.start();
        lifecycle.setLevel(Level.DEBUG);
        lifecycle.addAppender(log);
        try (DocumentSession session = GraphCompose.document().create()) {
            before.accept(session);
            SlateOrange.create().compose(session, cv);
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

    // -- the two columns ---------------------------------------------------

    /** The column of a CV as the sheet draws it. */
    private static void column(boolean main, CvDocument cv, SectionBuilder column) {
        if (main) {
            SlateOrangeMain.compose(column, section(cv, ParagraphSection.class, "PROFESSIONAL PROFILE"), entries(cv, EXPERIENCE),
                    entries(cv, "EDUCATION"), entries(cv, "CERTIFICATIONS & TRAINING"));
        } else {
            SlateOrangeAside.compose(column, entries(cv, "SKILLS"), entries(cv, "SELECTED ACHIEVEMENTS"),
                    section(cv, SkillsSection.class, "LANGUAGES"), entries(cv, "ADDITIONAL INFORMATION"));
        }
    }

    private static double mainHeight(CvDocument cv, List<Integer> blocks) {
        SlateOrangeMain.Pieces pieces = SlateOrangeMain.pieces(section(cv, ParagraphSection.class, "PROFESSIONAL PROFILE"),
                entries(cv, EXPERIENCE), entries(cv, "EDUCATION"), entries(cv, "CERTIFICATIONS & TRAINING"));
        return height(true, column -> SlateOrangeMain.composePage(column, pieces, blocks));
    }

    private static double asideHeight(CvDocument cv, List<Integer> blocks) {
        List<ColumnPages.Block> pieces = SlateOrangeAside.pieces(entries(cv, "SKILLS"), entries(cv, "SELECTED ACHIEVEMENTS"),
                section(cv, SkillsSection.class, "LANGUAGES"), entries(cv, "ADDITIONAL INFORMATION"));
        return height(false, column -> ColumnPages.compose(column, pieces, blocks));
    }

    private static double height(boolean main, Consumer<SectionBuilder> column) {
        return named(alone(main, side -> {
            side.spacing(0).padding(insets(main, 0, 0));
            column.accept(side);
        }), "Column").placementHeight();
    }

    /** The padding the sheet gives its columns. */
    private static void padded(boolean main, SectionBuilder column) {
        column.spacing(0).padding(insets(main, BODY_TOP, PAGE_MARGIN));
    }

    private static DocumentInsets insets(boolean main, double top, double foot) {
        return main ? new DocumentInsets(top, PAGE_MARGIN, foot, HALF_GAP) : new DocumentInsets(top, HALF_GAP, foot, PAGE_MARGIN);
    }

    /** A column drawn alone, in a row as on the sheet, on a page that is tall enough. */
    private static LayoutGraph alone(boolean main, Consumer<SectionBuilder> column) {
        try (DocumentSession session = GraphCompose.document().pageSize(PAGE.width(), 9000).margin(DocumentInsets.zero()).create()) {
            session.pageFlow(page -> page.spacing(0).addRow("Row", row -> {
                row.spacing(0).weights(SIDEBAR_CELL / PAGE.width(), 1 - SIDEBAR_CELL / PAGE.width());
                row.addSection(main ? "Other" : "Column", main ? other -> { } : column);
                row.addSection(main ? "Column" : "Other", main ? column : other -> { });
            }));
            return session.layoutGraph();
        }
    }

    private static List<Integer> upTo(int last) {
        return IntStream.rangeClosed(0, last).boxed().toList();
    }

    // -- the CVs -----------------------------------------------------------

    /** Three pages, with both columns on the first two: twelve jobs, and longer lists in the sidebar. */
    private static CvDocument longSample() {
        CvDocument cv = with(with(SlateOrangeFixtures.canonicalCv(), marked("SKILLS", 14)), marked("ADDITIONAL INFORMATION", 8));
        IntFunction<CvEntry> award = index -> CvEntry.builder("Award " + index).body(lines(3).replace('\n', ' ')).build();
        cv = with(cv, new EntriesSection("SELECTED ACHIEVEMENTS", IntStream.range(0, 6).mapToObj(award).toList()));
        cv = with(cv, new SkillsSection("LANGUAGES", List.of(new SkillGroup("LANGUAGES",
                IntStream.range(0, 8).mapToObj(index -> CvSkill.of("Dutch", 0.6, "Basic")).toList()))));
        return with(cv, new EntriesSection(EXPERIENCE, IntStream.range(0, 12).mapToObj(index -> job("Clerk" + index, 5)).toList()));
    }

    /** The sample with two jobs and without its last list: a page with room for a masthead of any height here. */
    private static CvDocument shortSample() {
        CvDocument sample = SlateOrangeFixtures.canonicalCv();
        CvDocument cv = with(sample, new EntriesSection(EXPERIENCE, SlateOrangeFixtures.experience().entries().subList(0, 2)));
        return new CvDocument(cv.identity(), cv.placements().stream()
                .filter(placement -> !placement.section().title().equals("ADDITIONAL INFORMATION")).toList());
    }

    private static CvDocument ofAProfile(String text) {
        return new CvDocument(SlateOrangeFixtures.identity(), List.of(
                new CvDocument.Placement(Slot.MAIN, new ParagraphSection("PROFILE", text))));
    }

    private static EntriesSection marked(String title, int count) {
        String mark = title.equals("SKILLS") ? "crm" : "availability";
        return new EntriesSection(title, IntStream.range(0, count)
                .mapToObj(index -> CvEntry.builder("Entry " + index).icon(mark).build()).toList());
    }

    private static EntriesSection entries(CvDocument cv, String title) {
        return section(cv, EntriesSection.class, title);
    }

    // -- the pages ---------------------------------------------------------

    private static LayoutGraph layout(CvDocument cv, Consumer<DocumentSession> before) {
        try (DocumentSession session = GraphCompose.document().create()) {
            before.accept(session);
            SlateOrange.create().compose(session, cv);
            return session.layoutGraph();
        }
    }

    private static PDDocument pdf(CvDocument cv, Consumer<DocumentSession> before) throws Exception {
        try (DocumentSession session = GraphCompose.document().create()) {
            before.accept(session);
            SlateOrange.create().compose(session, cv);
            return Loader.loadPDF(session.toPdfBytes());
        }
    }

    private static List<String> findings(CvDocument cv) throws Exception {
        try (DocumentSession session = GraphCompose.document().create()) {
            SlateOrange.create().compose(session, cv);
            CvLetterReceiptRotaDrawnTexts read = CvLetterReceiptRotaDrawnTexts.of(session);
            assertThat(read.texts()).extracting(Drawn::says).isNotEmpty();
            return read.findings();
        }
    }

    /** The pixels of every page, one to a point. */
    private static List<List<Integer>> pages(CvDocument cv, Consumer<DocumentSession> before) throws Exception {
        try (DocumentSession session = GraphCompose.document().create()) {
            before.accept(session);
            SlateOrange.create().compose(session, cv);
            return pixels(session.toPdfBytes());
        }
    }

    private static List<List<Integer>> pixels(byte[] bytes) throws Exception {
        try (PDDocument pdf = Loader.loadPDF(bytes)) {
            List<List<Integer>> pages = new ArrayList<>();
            for (int page = 0; page < pdf.getNumberOfPages(); page++) {
                pages.add(colours(image(pdf, page)));
            }
            return pages;
        }
    }

    private static BufferedImage image(PDDocument pdf, int page) throws Exception {
        return new PDFRenderer(pdf).renderImageWithDPI(page, 72);
    }

    private static List<Integer> colours(BufferedImage image) {
        return IntStream.range(0, image.getWidth() * image.getHeight())
                .map(at -> pixel(image, at % image.getWidth(), at / image.getWidth())).boxed().toList();
    }

    private static int pixel(BufferedImage image, int x, int y) {
        return image.getRGB(x, y) & 0xFFFFFF;
    }

    private static int rgb(DocumentColor color) {
        return color.color().getRGB() & 0xFFFFFF;
    }
}
