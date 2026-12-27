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
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.layout.payloads.ShapeFragmentPayload;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.snapshot.LayoutSnapshot;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.templates.core.identity.Link;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvEntry;
import com.demcha.compose.document.templates.cv.data.CvIdentity;
import com.demcha.compose.document.templates.cv.data.CvSection;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import com.demcha.compose.document.templates.cv.data.ParagraphSection;
import com.demcha.compose.document.templates.cv.data.SkillGroup;
import com.demcha.compose.document.templates.cv.data.SkillsSection;
import com.demcha.compose.document.templates.cv.data.Slot;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import static com.demcha.compose.document.templates.cv.presets.OrangeOpsStyles.ASIDE_CELL_WEIGHT;
import static com.demcha.compose.document.templates.cv.presets.OrangeOpsStyles.COLUMN_RULE_THICKNESS;
import static com.demcha.compose.document.templates.cv.presets.OrangeOpsStyles.GUTTER;
import static com.demcha.compose.document.templates.cv.presets.OrangeOpsStyles.LATER_PAGE_TOP;
import static com.demcha.compose.document.templates.cv.presets.OrangeOpsStyles.MAIN_CELL_WEIGHT;
import static com.demcha.compose.document.templates.cv.presets.OrangeOpsStyles.MARGIN_TOP;
import static com.demcha.compose.document.templates.cv.presets.OrangeOpsStyles.MARGIN_X;
import static com.demcha.compose.document.templates.cv.presets.OrangeOpsStyles.PAGE_WIDTH;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/**
 * Where {@link OrangeOps} stops being one page, and what it does with a block that no page can hold.
 *
 * <p>The numbers of lines below were chosen so that a column ends less than a point above the foot of the page, and less
 * than a point under it. How tall the column is comes from drawing it alone on a page that is tall enough, and how much
 * room the page has under the masthead from the CV on one page; so a limit that moves by a point fails here.</p>
 */
class OrangeOpsPagesTest {

    @Test
    void aMainColumnThatFillsThePageToTheLastPointStaysOnIt() {
        CvDocument cv = mainOf(20, 11, 5);
        LayoutGraph layout = layout(cv);
        assertThat(room(layout) - mainHeight(cv)).describedAs("what the page has left under the column").isBetween(0.0, 1.0);
        assertOnePage(layout);
    }

    @Test
    void aMainColumnThatIsLessThanAPointTallerGoesOn() {
        CvDocument cv = mainOf(15, 17, 3);
        LayoutGraph layout = layout(cv);
        // Less than half a point: a row alone on its page would still be placed there, and one under a masthead is not.
        assertThat(mainHeight(cv) - room(layout)).describedAs("how far the column is over the page").isBetween(0.0, 0.4);
        assertGoesOnWith(layout, "Main", "Additional");
    }

    @Test
    void anAsideThatFillsThePageToTheLastPointStaysOnIt() {
        CvDocument cv = asideOf(17, 14, 6);
        LayoutGraph layout = layout(cv);
        assertThat(room(layout) - asideHeight(cv)).describedAs("what the page has left under the column").isBetween(0.0, 1.0);
        assertOnePage(layout);
    }

    @Test
    void anAsideThatIsLessThanAPointTallerGoesOn() {
        CvDocument cv = asideOf(18, 14, 5);
        LayoutGraph layout = layout(cv);
        assertThat(asideHeight(cv) - room(layout)).describedAs("how far the column is over the page").isBetween(0.0, 1.0);
        assertGoesOnWith(layout, "Aside", "Certifications");
    }

    @Test
    void aColumnThatFillsThePageToTheLastPointStaysOnItAlsoWhenTheOtherGoesOn() {
        CvDocument cv = asideOf(16, 14, 7);
        List<CvSection> sections = new ArrayList<>(cv.sections());
        sections.add(profile(2));
        sections.add(new EntriesSection("WORK EXPERIENCE", List.of(job(20), job(40))));
        LayoutGraph layout = layout(cv(sections.toArray(CvSection[]::new)));
        assertThat(room(layout) - asideHeight(cv)).describedAs("what the page has left under the column").isBetween(0.1, 1.0);
        assertThat(named(layout, "Certifications").endPage()).isZero();
        assertGoesOnWith(layout, "Main", "Experience_1");
    }

    @Test
    void aLaterPageIsFilledToTheLastPointToo() {
        CvDocument fits = laterPageOf(36, 4);
        LayoutGraph layout = layout(fits);
        assertThat(roomOfALaterPage(layout) - laterPageHeight(fits)).describedAs("what page 2 has left").isBetween(0.1, 1.0);
        assertThat(layout.totalPages()).isEqualTo(2);
        assertGoesOnWith(layout, "Main", "Experience");
        assertThat(named(layout, "Additional").endPage()).isEqualTo(1);
    }

    @Test
    void aColumnLessThanAPointTallerThanALaterPageOpensAnother() {
        CvDocument over = laterPageOf(33, 8);
        LayoutGraph layout = layout(over);
        assertThat(laterPageHeight(over) - roomOfALaterPage(layout)).describedAs("how far it is over page 2").isBetween(0.0, 1.0);
        assertThat(layout.totalPages()).isEqualTo(3);
        assertThat(named(layout, "Metrics").startPage()).isEqualTo(1);
        assertThat(named(layout, "Additional").startPage()).isEqualTo(2);
    }

    @Test
    void aBlockThatOnlyTheTopMarginOfALaterPageMakesTooTallKeepsTheCvAsOneSheet() {
        // The old sheet drew these on two pages, page 1 empty under the masthead, and it still does.
        for (CvDocument cv : List.of(cv(OrangeOpsFixtures.skills(), profile(69)), cv(skills(64), profile(2), OrangeOpsFixtures.experience()))) {
            LayoutGraph layout = layout(cv);
            assertThat(layout.totalPages()).isEqualTo(2);
            assertThat(named(layout, "Body").startPage()).isEqualTo(1);
        }
    }

    @Test
    void pagesWithMarginsOfTheirOwnAreFilledByThem() {
        for (int lines : List.of(12, 14)) {
            CvDocument cv = cv(OrangeOpsFixtures.skills(), profile(2),
                    new EntriesSection("WORK EXPERIENCE", Collections.nCopies(8, job(lines))));
            for (List<PageMarginRule> rules : List.of(
                    List.of(PageMarginRule.page(1, new DocumentInsets(MARGIN_TOP, 0, 50, 0))),
                    List.of(PageMarginRule.from(1, new DocumentInsets(MARGIN_TOP, 0, 40, 0))),
                    List.of(PageMarginRule.from(2, DocumentInsets.zero())),
                    List.of(PageMarginRule.from(2, new DocumentInsets(36, 0, 36, 0))))) {
                assertTheFirstTwoRowsAreOnTheFirstTwoPages(cv, rules, lines);
            }
        }
    }

    private static void assertTheFirstTwoRowsAreOnTheFirstTwoPages(CvDocument cv, List<PageMarginRule> rules, int lines) {
        try (DocumentSession session = session()) {
            session.pageMargins(rules);
            OrangeOps.create().compose(session, cv);
            LayoutGraph layout = session.layoutGraph();
            assertThat(named(layout, "Body").startPage())
                    .describedAs("the page of the first row, with jobs of %s lines and %s", lines, rules).isZero();
            assertThat(layout.nodes()).filteredOn(node -> "Body_1".equals(node.semanticName())).extracting(PlacedNode::startPage)
                    .describedAs("the page of the second row, with jobs of %s lines and %s", lines, rules).containsExactly(1);
        }
    }

    @Test
    void aLetterWithSideMarginsBeforeALongerCvChangesNothingInIt() {
        // As one sheet the first of these leaves its page 1 empty under the masthead, and no page holds the second.
        for (int[] bullets : List.of(new int[] {9, 7, 6}, new int[] {12, 10, 8})) {
            CvDocument cv = cv(OrangeOpsFixtures.skills(), OrangeOpsFixtures.profile(), new EntriesSection("WORK EXPERIENCE",
                            Arrays.stream(bullets).mapToObj(OrangeOpsPagesTest::job).toList()), OrangeOpsFixtures.metrics(),
                    OrangeOpsFixtures.additional());
            LayoutGraph narrow = behindALetter(cv, new DocumentInsets(20, 20, 20, 20));
            assertThat(narrow.totalPages()).isEqualTo(3);
            assertThat(named(narrow, "Body").startPage()).describedAs("the page of the first row").isEqualTo(1);
            assertThat(cvNodes(narrow)).isEqualTo(cvNodes(behindALetter(cv, new DocumentInsets(20, 0, 20, 0))));
        }
    }

    @Test
    void aCvOnAPageWithSideMarginsBehindOneWithoutIsMeasuredByItsOwnPage() {
        // The fixed columns of a job are too wide for these margins, on one page too, so this CV has none.
        CvDocument cv = cv(OrangeOpsFixtures.skills(), prose(95), OrangeOpsFixtures.additional());
        for (double side : List.of(30.0, 40.0)) {
            DocumentInsets own = new DocumentInsets(MARGIN_TOP, side, 20, side);
            LayoutGraph layout = behindALetter(cv, new DocumentInsets(20, 0, 20, 0), PageMarginRule.from(2, own));
            assertThat(layout.totalPages()).isEqualTo(3);
            assertThat(named(layout, "Body").startPage()).describedAs("the page of the first row").isEqualTo(1);
            assertThat(cvNodes(layout)).isEqualTo(cvNodes(behindALetter(cv, own, PageMarginRule.from(2, own))));
        }
    }

    @Test
    void aCvWhoseFirstPageAloneHasSideMarginsIsMeasuredByThatPage() {
        // The profile fits page 1 at the width of page 2, and not at the width of page 1.
        for (Map.Entry<Double, Integer> each : Map.of(40.0, 100, 30.0, 105).entrySet()) {
            double side = each.getKey();
            CvDocument cv = cv(OrangeOpsFixtures.skills(), prose(each.getValue()), OrangeOpsFixtures.additional());
            DocumentInsets own = new DocumentInsets(MARGIN_TOP, side, 20, side);
            LayoutGraph layout = withRule(cv, PageMarginRule.page(1, own));
            assertThat(layout.nodes()).filteredOn(node -> List.of("Body", "Body_1", "Body_2").contains(String.valueOf(node.semanticName())))
                    .describedAs("the pages of the rows, with side margins of %s on page 1", side)
                    .extracting(PlacedNode::startPage).containsExactly(0, 1, 2);
            assertThat(named(layout, "Profile").startPage()).isEqualTo(1);
            assertThat(cvNodes(layout, "/Body[")).describedAs("the first row, as with these margins on every page")
                    .isEqualTo(cvNodes(withRule(cv, PageMarginRule.from(1, own)), "/Body[")).isNotEmpty();
        }
    }

    private static LayoutGraph withRule(CvDocument cv, PageMarginRule rule) {
        try (DocumentSession session = session()) {
            session.pageMargins(List.of(rule));
            OrangeOps.create().compose(session, cv);
            return session.layoutGraph();
        }
    }

    @Test
    void aCvWhoseLaterPagesAreNarrowerThanItsFirstLeavesNoPageEmpty() {
        // The profile fits page 2 with its top margin at the width of page 1, and not at its own: the sheet is drawn instead.
        CvDocument cv = cv(OrangeOpsFixtures.skills(), prose(125));
        try (DocumentSession session = session()) {
            session.pageMargins(List.of(PageMarginRule.from(2, new DocumentInsets(MARGIN_TOP, 20, 20, 20))));
            OrangeOps.create().compose(session, cv);
            LayoutGraph layout = session.layoutGraph();
            assertThat(layout.totalPages()).isEqualTo(2);
            assertThat(named(layout, "Profile").startPage()).isEqualTo(1);
            assertThat(layout.nodes()).extracting(PlacedNode::semanticName).contains("Body").doesNotContain("Body_1");
        }
    }

    /** A profile of this many sentences, in lines as long as its column is wide. */
    private static ParagraphSection prose(int sentences) {
        return new ParagraphSection("PROFILE", "Kept the store of the harbour office in order. ".repeat(sentences).strip());
    }

    /** The CV behind a page with one line on it and these margins. */
    private static LayoutGraph behindALetter(CvDocument cv, DocumentInsets letter, PageMarginRule... others) {
        try (DocumentSession session = session()) {
            List<PageMarginRule> rules = new ArrayList<>(List.of(PageMarginRule.page(1, letter)));
            rules.addAll(Arrays.asList(others));
            session.pageMargins(rules);
            session.pageFlow(page -> page.name("Letter").addParagraph("A line before.").addPageBreak(pageBreak -> { }));
            OrangeOps.create().compose(session, cv);
            return session.layoutGraph();
        }
    }

    /** Where every node of the CV stands. */
    private static List<String> cvNodes(LayoutGraph layout) {
        return cvNodes(layout, "OrangeOpsCv");
    }

    /** The same for the nodes with this in their path. */
    private static List<String> cvNodes(LayoutGraph layout, String part) {
        return layout.nodes().stream().filter(node -> node.path().contains(part))
                .map(node -> String.format(Locale.ROOT, "%s %d %.2f %.2f %.2f %.2f", node.semanticName(), node.startPage(),
                        node.placementX(), node.placementY(), node.placementWidth(), node.placementHeight())).toList();
    }

    @Test
    void theDividerStandsBesideTheMainColumnOnEveryPage() {
        LayoutGraph layout = layout(longCv());
        assertThat(layout.totalPages()).isEqualTo(2);
        for (int page = 0; page < layout.totalPages(); page++) {
            int here = page;
            PlacedNode main = layout.nodes().stream().filter(node -> "Main".equals(node.semanticName()) && node.startPage() == here)
                    .findFirst().orElseThrow();
            assertThat(layout.fragments()).describedAs("the divider of page %s, from the top of the column to its foot", page + 1)
                    .filteredOn(fragment -> fragment.pageIndex() == here && fragment.path().equals(main.path())
                            && fragment.payload() instanceof ShapeFragmentPayload shape && shape.sideBorders() != null
                            && shape.sideBorders().left() != null)
                    .singleElement().satisfies(divider -> {
                        assertThat(((ShapeFragmentPayload) divider.payload()).sideBorders().left().width())
                                .isEqualTo(COLUMN_RULE_THICKNESS);
                        assertThat(divider.x()).isEqualTo(main.placementX());
                        assertThat(divider.y()).isEqualTo(main.placementY());
                        assertThat(divider.height()).isEqualTo(main.placementHeight()).isGreaterThan(50);
                    });
        }
        PlacedNode second = layout.nodes().stream().filter(node -> "Main".equals(node.semanticName()) && node.startPage() == 1)
                .findFirst().orElseThrow();
        assertThat(layout.canvas().height() - second.placementY() - second.placementHeight())
                .describedAs("how far under the top edge of page 2 the divider begins")
                .isCloseTo(layout.canvas().margin().top() + LATER_PAGE_TOP, within(0.01));
    }

    @Test
    void aHeadingGoesToTheNextPageWithTheFirstJobThoughItWouldFitTheFootOfThisOne() {
        LayoutGraph layout = layout(cv(OrangeOpsFixtures.skills(), profile(45), new EntriesSection("WORK EXPERIENCE", List.of(job(20)))));
        PlacedNode profile = named(layout, "Profile");
        assertThat(profile.placementY() - layout.canvas().margin().bottom()).describedAs("what the page has left").isGreaterThan(60);
        assertGoesOnWith(layout, "Main", "Experience");
        assertThat(layout.nodes()).filteredOn(node -> node.path().contains("Experience")).extracting(PlacedNode::startPage)
                .containsOnly(1);
    }

    @Test
    void aFirstBlockTallerThanAPageIsRefusedByItsName() {
        assertRefused(cv(skills(70), OrangeOpsFixtures.certifications(), OrangeOpsFixtures.experience()), "Skills");
        assertRefused(cv(OrangeOpsFixtures.skills(), profile(80), OrangeOpsFixtures.experience()), "Profile");
        // This one would fit a page without its top margin, but its column does not.
        assertRefused(cv(OrangeOpsFixtures.skills(), profile(68), OrangeOpsFixtures.experience()), "Profile");
    }

    @Test
    void aLaterBlockTallerThanAPageIsRefusedByItsName() {
        EntriesSection cards = new EntriesSection("ACHIEVEMENTS", List.of(card(2), card(79)));
        EntriesSection jobs = new EntriesSection("WORK EXPERIENCE", List.of(job(2), job(70)));
        assertRefused(cv(OrangeOpsFixtures.skills(), cards, OrangeOpsFixtures.experience()), "Achievement_1");
        assertRefused(cv(OrangeOpsFixtures.skills(), profile(2), jobs), "Role_1");
    }

    @Test
    void aCardTallerThanTheSheetIsRefusedByItsNameToo() {
        // A card is one row, and one that no sheet holds is refused before the columns are planned.
        EntriesSection cards = new EntriesSection("ACHIEVEMENTS", List.of(card(2), card(90)));
        assertThatThrownBy(() -> layout(cv(OrangeOpsFixtures.skills(), cards, OrangeOpsFixtures.experience())))
                .isInstanceOf(AtomicNodeTooLargeException.class).hasMessageContaining("AchievementCard1");
    }

    @Test
    void aFirstBlockTooTallUnderTheMastheadGoesToAPageWithoutOne() {
        LayoutGraph layout = layout(cv(skills(60), profile(2), OrangeOpsFixtures.experience()));
        assertThat(named(layout, "Skills").startPage()).isEqualTo(1);
        assertThat(named(layout, "Profile").startPage()).isZero();
        assertThat(layout.totalPages()).isEqualTo(2);
    }

    @Test
    void theBlocksOfAColumnDrawnTogetherAreTheColumnOfTheSheet() {
        // So a page of a longer CV has the gaps and the hairlines of the sheet.
        ParagraphSection profile = OrangeOpsFixtures.profile();
        EntriesSection jobs = OrangeOpsFixtures.experience();
        EntriesSection metrics = OrangeOpsFixtures.metrics();
        EntriesSection additional = OrangeOpsFixtures.additional();
        SkillsSection skills = OrangeOpsFixtures.skills();
        EntriesSection cards = OrangeOpsFixtures.achievements();
        EntriesSection education = OrangeOpsFixtures.education();
        EntriesSection certifications = OrangeOpsFixtures.certifications();
        assertThat(jobs.entries()).hasSizeGreaterThan(1);
        assertThat(cards.entries()).hasSizeGreaterThan(1);

        assertDrawnAlike(MARGIN_X, column -> OrangeOpsMain.compose(column, profile, jobs, metrics, additional),
                OrangeOpsMain.pieces(profile, jobs, metrics, additional));
        assertDrawnAlike(PAGE_WIDTH * MAIN_CELL_WEIGHT, column -> OrangeOpsAside.compose(column, skills, cards, education, certifications),
                OrangeOpsAside.pieces(skills, cards, education, certifications));
    }

    private static void assertDrawnAlike(double right, Consumer<SectionBuilder> sheet, List<ColumnPages.Block> blocks) {
        List<Integer> all = IntStream.range(0, blocks.size()).boxed().toList();
        assertThat(placed(right, column -> ColumnPages.compose(column, blocks, all))).isEqualTo(placed(right, sheet)).isNotEmpty();
    }

    /** Where everything of a column is drawn, to a hundredth of a point, alone on a page that is tall enough. */
    private static List<String> placed(double right, Consumer<SectionBuilder> column) {
        return columnAlone(0, right, column).fragments().stream()
                .map(fragment -> String.format(Locale.ROOT, "%.2f %.2f %.2f %.2f", fragment.x(), fragment.y(), fragment.width(),
                        fragment.height()))
                .toList();
    }

    @Test
    void theHairlineAboveABlockHasTheSpacingOfItsPlaceInTheColumn() {
        // The metric strip goes to the second page and takes the closing lines with it. The hairline between them is the
        // column's third, and stands as the third does on one page, though it is the first of its page.
        LayoutGraph onePage = layout(OrangeOpsFixtures.canonicalCv());
        LayoutGraph twoPages = layout(cv(OrangeOpsFixtures.skills(), OrangeOpsFixtures.profile(),
                new EntriesSection("WORK EXPERIENCE", List.of(job(12), job(12), job(9))),
                OrangeOpsFixtures.metrics(), OrangeOpsFixtures.additional()));
        assertThat(named(twoPages, "AfterMetricsRule").startPage()).isEqualTo(1);
        assertThat(named(twoPages, "AfterMetricsRule").margin()).isEqualTo(named(onePage, "AfterMetricsRule").margin());
        assertThat(twoPages.nodes()).noneMatch(node -> "AfterExperienceRule".equals(node.semanticName()));
    }

    @Test
    void aCvOfOnePageIsLaidOutOnce() {
        Logger lifecycle = (Logger) LoggerFactory.getLogger("com.demcha.compose.document.lifecycle");
        Level level = lifecycle.getLevel();
        ListAppender<ILoggingEvent> log = new ListAppender<>();
        log.start();
        lifecycle.setLevel(Level.DEBUG);
        lifecycle.addAppender(log);
        try {
            layout(OrangeOpsFixtures.canonicalCv());
        } finally {
            lifecycle.detachAppender(log);
            lifecycle.setLevel(level);
        }
        // The layout that says the CV fits is the one the render takes.
        assertThat(log.list).filteredOn(event -> event.getMessage().startsWith("document.layout.start")).hasSize(1);
    }

    @Test
    void aLongCvComposedBeforeItsFontIsRegisteredIsTheOneSheet() {
        try (DocumentSession session = GraphCompose.document().create()) {
            OrangeOps.create().compose(session, longCv());
            OrangeOpsTestFont.register(session);
            // Nobody could measure the columns when the CV was composed, so they are one row, and no page holds it.
            assertThatThrownBy(session::layoutGraph).isInstanceOf(AtomicNodeTooLargeException.class)
                    .hasMessageContaining("Body");
        }
    }

    @Test
    void theFontMayBeRegisteredAfterACvOfOnePageIsComposed() {
        LayoutSnapshot before;
        try (DocumentSession session = GraphCompose.document().create()) {
            OrangeOpsTestFont.register(session);
            OrangeOps.create().compose(session, OrangeOpsFixtures.canonicalCv());
            before = session.layoutSnapshot();
        }
        try (DocumentSession session = GraphCompose.document().create()) {
            OrangeOps.create().compose(session, OrangeOpsFixtures.canonicalCv());
            OrangeOpsTestFont.register(session);
            assertThat(session.layoutSnapshot()).isEqualTo(before);
        }
    }

    @Test
    void aMissingFontIsReportedByTheLayoutAndNotByCompose() {
        for (CvDocument cv : List.of(OrangeOpsFixtures.canonicalCv(), longCv())) {
            try (DocumentSession session = GraphCompose.document().create()) {
                OrangeOps.create().compose(session, cv);
                assertThat(session.roots()).hasSize(1);
                assertThatThrownBy(session::layoutGraph).hasMessageContaining("Font not found").hasMessageContaining("Oswald");
            }
        }
    }

    @Test
    void contactLinesTooWideForThePageAreReportedByTheLayoutAndNotByCompose() {
        for (CvDocument cv : List.of(OrangeOpsFixtures.canonicalCv(), longCv())) {
            CvIdentity who = cv.identity();
            CvDocument tooWide = new CvDocument(new CvIdentity(who.name(), who.jobTitle(), who.contact(),
                    IntStream.range(0, 12).mapToObj(index -> new Link("Portfolio, part " + index, "https://example.com/" + index))
                            .toList(), who.portrait()), cv.placements());
            try (DocumentSession session = session()) {
                OrangeOps.create().compose(session, tooWide);
                assertThat(session.roots()).hasSize(1);
                assertThatThrownBy(session::layoutGraph).isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("fixed and auto columns need");
            }
        }
    }

    @Test
    void aBlockTallerThanAPageIsRefusedByComposeAndNothingOfTheCvIsLeft() {
        try (DocumentSession session = session()) {
            session.pageFlow(page -> page.name("CallersOwn").addParagraph("A line before."));
            assertThatThrownBy(() -> OrangeOps.create().compose(session, cv(profile(80), OrangeOpsFixtures.experience())))
                    .isInstanceOf(AtomicNodeTooLargeException.class).hasMessageContaining("'Profile'");
            assertThat(session.roots()).extracting(DocumentNode::name).containsExactly("CallersOwn");
        }
    }

    @Test
    void aCvThatFitsUnderAndOverTheCallersContentIsDrawnAsOnePage() {
        try (DocumentSession session = session()) {
            session.pageFlow(page -> page.name("Above").addParagraph("A line before."));
            OrangeOps.create().compose(session, cv(OrangeOpsFixtures.skills(), profile(3), OrangeOpsFixtures.experience()));
            session.pageFlow(page -> page.name("Under").addParagraph("A line after."));

            LayoutGraph layout = session.layoutGraph();
            assertOnePage(layout);
            assertThat(layout.nodes()).filteredOn(node -> node.parentPath() == null).extracting(PlacedNode::semanticName)
                    .containsExactly("Above", "OrangeOpsCv", "Under");
        }
    }

    @Test
    void aCvThatFitsOnlyWithoutTheCallersContentFillsWhatThatLeaves() {
        try (DocumentSession session = session()) {
            session.pageFlow(page -> page.name("Above").addParagraph("A line before."));
            OrangeOps.create().compose(session, OrangeOpsFixtures.canonicalCv());
            session.pageFlow(page -> page.name("Under").addParagraph("A line after."));

            LayoutGraph layout = session.layoutGraph();
            assertGoesOnWith(layout, "Main", "Additional");
            assertThat(named(layout, "Under").startPage()).isEqualTo(1);
        }
    }

    private static CvDocument longCv() {
        return cv(OrangeOpsFixtures.skills(), OrangeOpsFixtures.profile(),
                new EntriesSection("WORK EXPERIENCE", List.of(job(12), job(12), job(12), job(12))));
    }

    private static void assertOnePage(LayoutGraph layout) {
        assertThat(layout.totalPages()).isEqualTo(1);
        assertThat(named(layout, "Body").startPage()).describedAs("the page of the body").isZero();
    }

    /** Page 1 has the masthead and the start of both columns, page 2 opens the column with this block. */
    private static void assertGoesOnWith(LayoutGraph layout, String column, String block) {
        assertThat(layout.totalPages()).isEqualTo(2);
        assertThat(named(layout, "Body").startPage()).describedAs("the page of the first row").isZero();
        assertThat(named(layout, block).startPage()).describedAs("the page of %s", block).isEqualTo(1);
        assertThat(named(layout, block)).satisfies(node -> {
            assertThat(node.childIndex()).isZero();
            assertThat(node.parentPath()).contains("/" + column + "[");
        });
    }

    private static void assertRefused(CvDocument cv, String block) {
        assertThatThrownBy(() -> layout(cv)).isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("'" + block + "'").hasMessageContaining("a page of its column holds");
    }

    /** The room under the masthead: from the top of the first row to the foot of the page. */
    private static double room(LayoutGraph layout) {
        PlacedNode body = named(layout, "Body");
        return body.placementY() + body.placementHeight() - layout.canvas().margin().bottom();
    }

    private static double mainHeight(CvDocument cv) {
        return heightOf(PAGE_WIDTH * ASIDE_CELL_WEIGHT + GUTTER / 2, MARGIN_X,
                column -> OrangeOpsMain.compose(column, section(cv, ParagraphSection.class, "PROFILE"),
                        section(cv, EntriesSection.class, "WORK EXPERIENCE"), section(cv, EntriesSection.class, "KPI"),
                        section(cv, EntriesSection.class, "ADDITIONAL INFORMATION")));
    }

    /** A profile that leaves no room for a job on page 1, and on page 2 two jobs, a metric and the closing lines. */
    private static CvDocument laterPageOf(int bullets, int caption) {
        return cv(profile(45), new EntriesSection("WORK EXPERIENCE", List.of(job(bullets), job(2))),
                new EntriesSection("KPI", List.of(CvEntry.builder("9%").icon("kpi-accuracy").body(lines("Fewer", caption)).build())),
                OrangeOpsFixtures.additional());
    }

    /** The height of all of that CV's main column but the profile. */
    private static double laterPageHeight(CvDocument cv) {
        List<ColumnPages.Block> pieces = OrangeOpsMain.pieces(section(cv, ParagraphSection.class, "PROFILE"),
                section(cv, EntriesSection.class, "WORK EXPERIENCE"), section(cv, EntriesSection.class, "KPI"),
                section(cv, EntriesSection.class, "ADDITIONAL INFORMATION"));
        return heightOf(PAGE_WIDTH * ASIDE_CELL_WEIGHT + GUTTER / 2, MARGIN_X,
                column -> ColumnPages.compose(column, pieces, List.of(1, 2, 3, 4)));
    }

    private static double roomOfALaterPage(LayoutGraph layout) {
        return layout.canvas().innerHeight() - LATER_PAGE_TOP;
    }

    private static double asideHeight(CvDocument cv) {
        return heightOf(MARGIN_X, PAGE_WIDTH * MAIN_CELL_WEIGHT + GUTTER / 2,
                column -> OrangeOpsAside.compose(column, section(cv, SkillsSection.class, "SKILLS"),
                        section(cv, EntriesSection.class, "ACHIEVEMENTS"), section(cv, EntriesSection.class, "EDUCATION"),
                        section(cv, EntriesSection.class, "CERTIFICATIONS")));
    }

    /** A column's height, drawn alone on a page that is tall enough, between the edges it has in the CV. */
    private static double heightOf(double left, double right, Consumer<SectionBuilder> column) {
        return named(columnAlone(left, right, column), "Column").placementHeight();
    }

    private static LayoutGraph columnAlone(double left, double right, Consumer<SectionBuilder> column) {
        try (DocumentSession session = session()) {
            session.pageSize(PAGE_WIDTH, 5000).margin(DocumentInsets.zero());
            session.pageFlow(page -> page.spacing(0).addSection("Column", section -> {
                section.spacing(0).padding(new DocumentInsets(0, right, 0, left));
                column.accept(section);
            }));
            return session.layoutGraph();
        }
    }

    /** A CV with this many lines in the profile, this many bullets and this many lines under a metric. */
    private static CvDocument mainOf(int profile, int bullets, int caption) {
        return cv(profile(profile), new EntriesSection("WORK EXPERIENCE", List.of(job(bullets))),
                new EntriesSection("KPI", List.of(CvEntry.builder("9%").icon("kpi-accuracy").body(lines("Fewer", caption)).build())),
                OrangeOpsFixtures.additional());
    }

    /** A CV with this many skills, this many lines in an achievement and this many under the degree. */
    private static CvDocument asideOf(int skills, int card, int degree) {
        return cv(skills(skills), new EntriesSection("ACHIEVEMENTS", List.of(card(card))),
                new EntriesSection("EDUCATION", List.of(CvEntry.builder("BSc").icon("graduation").body(lines("Leeds", degree)).build())),
                OrangeOpsFixtures.certifications());
    }

    private static SkillsSection skills(int count) {
        return new SkillsSection("SKILLS", List.of(SkillGroup.ofNames("SKILLS",
                IntStream.range(0, count).mapToObj(index -> "Skill " + index).toList())));
    }

    private static ParagraphSection profile(int lines) {
        return new ParagraphSection("PROFILE", lines("Kept the store.", lines));
    }

    private static CvEntry card(int lines) {
        return CvEntry.builder("AWARD").icon("achievement-safety").body(lines("Kept the store.", lines)).build();
    }

    private static CvEntry job(int bullets) {
        return CvEntry.builder("Clerk").subtitle("Harbour Office").date("2020").body(lines("Kept the books.", bullets)).build();
    }

    private static String lines(String line, int count) {
        return String.join("\n", Collections.nCopies(count, line));
    }

    /** A CV of the sample's person. The preset finds the column of a section by its title. */
    private static CvDocument cv(CvSection... sections) {
        return new CvDocument(OrangeOpsFixtures.identity(),
                Arrays.stream(sections).map(section -> new CvDocument.Placement(Slot.MAIN, section)).toList());
    }

    private static <T extends CvSection> T section(CvDocument cv, Class<T> type, String title) {
        return cv.sections().stream().filter(section -> section.title().equals(title)).map(type::cast).findFirst().orElseThrow();
    }

    private static LayoutGraph layout(CvDocument cv) {
        try (DocumentSession session = session()) {
            OrangeOps.create().compose(session, cv);
            return session.layoutGraph();
        }
    }

    private static DocumentSession session() {
        DocumentSession session = GraphCompose.document().create();
        OrangeOpsTestFont.register(session);
        return session;
    }

    private static PlacedNode named(LayoutGraph layout, String name) {
        return layout.nodes().stream().filter(node -> name.equals(node.semanticName())).findFirst()
                .orElseThrow(() -> new AssertionError("no node named " + name));
    }
}
