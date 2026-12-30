package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.document.api.DocumentPageSize;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageMarginRule;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.layout.payloads.ShapeFragmentPayload;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.templates.core.theme.BrandTheme;
import com.demcha.compose.document.templates.core.theme.Spacing;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvEntry;
import com.demcha.compose.document.templates.cv.data.CvRow;
import com.demcha.compose.document.templates.cv.data.CvSection;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import com.demcha.compose.document.templates.cv.data.ParagraphSection;
import com.demcha.compose.document.templates.cv.data.RowStyle;
import com.demcha.compose.document.templates.cv.data.RowsSection;
import com.demcha.compose.document.templates.cv.data.SkillGroup;
import com.demcha.compose.document.templates.cv.data.SkillsSection;
import com.demcha.compose.document.templates.cv.data.Slot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/**
 * How {@link Panel} carries its cards over a page: where a card is cut, what its two parts look like, and what happens at
 * the limits.
 *
 * <p>The pages are held against the sheet: the same CV on a page so tall that all of it fits, which is drawn as one row.
 * What only the longer CV has is a cut card, so everything else has to stand where the sheet has it.</p>
 */
class PanelPagesTest {

    private static final double MARGIN = Panel.RECOMMENDED_MARGIN;
    private static final List<String> COLUMNS = List.of("CvV2PanelStackedLeft", "CvV2PanelStackedRight");

    /** The theme of the preset, and one with no two distances alike, so that none can stand in for another. */
    private enum Theme {
        PANEL(Spacing.panel()),
        AIRY(new Spacing(17, 7, DocumentInsets.zero(), DocumentInsets.zero(), DocumentInsets.zero(), 5, 13, DocumentInsets.zero(),
                2.2, 3, 8, 1, 0.45, 9));

        private final Spacing spacing;

        Theme(Spacing spacing) {
            this.spacing = spacing;
        }

        BrandTheme theme() {
            BrandTheme panel = BrandTheme.panel();
            return new BrandTheme(panel.palette(), panel.typography(), spacing, panel.decoration());
        }

        /** From the top edge of a card to the first thing in it: the width anchor has no height, but its spacing counts. */
        double head() {
            return spacing.bannerInnerPadding() + spacing.sectionBodySpacing();
        }

        double foot() {
            return spacing.bannerInnerPadding();
        }
    }

    @Test
    void theSampleWithMoreJobsIsComposedOverPagesAndNotAsTheSheet() {
        // A failure while the pages are composed brings the sheet back, which a page holds here, and nothing is thrown.
        CvDocument sample = PanelFixtures.canonicalCv();
        CvDocument longer = new CvDocument(sample.identity(), sample.placements().stream()
                .map(placement -> "Experience".equals(placement.section().title())
                        ? new CvDocument.Placement(placement.slot(), jobs("Experience", 4, 4, 4, 4, 4))
                        : placement).toList());

        LayoutGraph layout = layout(longer, session -> { });

        assertThat(layout.totalPages()).isEqualTo(2);
        assertThat(named(layout, "CvV2PanelStacked").startPage()).isZero();
        assertThat(named(layout, "CvV2PanelStacked_1").startPage()).isEqualTo(1);
    }

    @ParameterizedTest
    @EnumSource(Theme.class)
    void everythingOnThePagesStandsAsOnTheSheet(Theme theme) {
        for (CvDocument cv : List.of(longCv(RowStyle.PLAIN, RowStyle.BULLETED_STACKED), longCv(RowStyle.BULLETED, RowStyle.PLAIN),
                longCv(RowStyle.BULLETED_STACKED, RowStyle.BULLETED),
                cv(profile(3), skills(16), paragraph("Education", 60), paragraph("Additional", 60), jobs("Experience", 5, 7, 3, 8, 4, 6),
                        paragraph("Projects", 40)))) {
            LayoutGraph sheet = layout(theme, cv, session -> session.pageSize(DocumentPageSize.A4.width(), 5000));
            LayoutGraph pages = layout(theme, cv, session -> { });
            assertThat(sheet.totalPages()).isEqualTo(1);
            assertThat(pages.totalPages()).isGreaterThan(2);

            for (String column : COLUMNS) {
                List<PlacedFragment> asOne = inside(sheet, column);
                List<PlacedFragment> cut = inside(pages, column);
                assertThat(sizes(cut)).describedAs("what %s draws, in order", column).isEqualTo(sizes(asOne)).isNotEmpty();
                double lower = 0;
                for (int index = 0; index < cut.size(); index++) {
                    PlacedFragment here = cut.get(index);
                    boolean opensAPage = index > 0 && here.pageIndex() > cut.get(index - 1).pageIndex();
                    double moved = fromTop(sheet, asOne.get(index)) - fromTop(pages, here);
                    if (opensAPage) {
                        lower = moved;
                    }
                    assertThat(moved).describedAs("how much higher than on the sheet %s of %s stands on page %s", index, column,
                            here.pageIndex() + 1).isCloseTo(lower, within(0.01));
                }
            }
            assertThat(above(pages)).describedAs("the header and the profile").isEqualTo(above(sheet)).isNotEmpty();
        }
    }

    @ParameterizedTest
    @EnumSource(Theme.class)
    void aCardThatGoesOnHasAWholeFrameOnEachPage(Theme theme) {
        LayoutGraph pages = layout(theme, longCv(RowStyle.PLAIN, RowStyle.BULLETED_STACKED), session -> { });
        ShapeFragmentPayload profile = frame(pages, named(pages, "CvV2PanelProfileCard"));
        List<String> withHeading = new ArrayList<>();
        int continued = 0;
        for (String column : COLUMNS) {
            for (int page = 0; page < pages.totalPages(); page++) {
                List<PlacedNode> cards = cards(pages, column, page);
                double top = pages.canvas().height() - MARGIN;
                for (int index = 0; index < cards.size(); index++) {
                    PlacedNode card = cards.get(index);
                    assertThat(card.endPage()).isEqualTo(page);
                    assertThat(frame(pages, card)).describedAs("the frame of %s", card.semanticName()).isEqualTo(profile);
                    assertThat(card.placementWidth()).describedAs("the width of %s", card.semanticName())
                            .isCloseTo((pages.canvas().innerWidth() - theme.spacing.pageFlowSpacing()) / 2, within(0.01));
                    if (index > 0) {
                        top -= theme.spacing.pageFlowSpacing();
                    } else if (page == 0) {
                        top = topOf(card);
                    }
                    assertThat(topOf(card)).describedAs("the top of %s on page %s", card.semanticName(), page + 1)
                            .isCloseTo(top, within(0.01));

                    List<PlacedNode> held = children(pages, card);
                    PlacedNode first = held.get(1);
                    PlacedNode last = held.get(held.size() - 1);
                    assertThat(topOf(card) - topOf(first) - first.margin().top()).describedAs("above the text of %s", card.semanticName())
                            .isCloseTo(theme.head(), within(0.01));
                    assertThat(last.placementY() - last.margin().bottom() - card.placementY())
                            .describedAs("under the text of %s", card.semanticName()).isCloseTo(theme.foot(), within(0.01));
                    top = card.placementY();

                    if (held.stream().anyMatch(node -> "Header".equals(node.semanticName()))) {
                        withHeading.add(card.semanticName());
                    } else {
                        continued++;
                    }
                }
            }
        }
        assertThat(continued).describedAs("cards that go on from the page before").isGreaterThan(2);
        assertThat(withHeading).containsExactly("CvV2PanelSkillsCard", "CvV2PanelEducationCard", "CvV2PanelAdditionalCard",
                "CvV2PanelExperienceCard", "CvV2PanelProjectsCard");
    }

    @Test
    void aColumnThatFillsThePageToTheLastPointStaysOnItAndOneATwentiethOverGoesOn() {
        CvDocument rightIsLonger = cv(profile(3), skills(2), jobs("Experience", 2, 3, 2, 4));
        CvDocument leftIsLonger = cv(profile(3), skills(4), jobs("Education", 2, 3, 2), jobs("Experience", 2));
        for (int side = 0; side < 2; side++) {
            CvDocument cv = side == 0 ? leftIsLonger : rightIsLonger;
            String column = COLUMNS.get(side);
            double needed = heightFor(layout(cv, session -> session.pageSize(DocumentPageSize.A4.width(), 5000)), column);

            LayoutGraph fits = layout(cv, session -> session.pageSize(DocumentPageSize.A4.width(), needed + 0.01));
            assertThat(fits.totalPages()).describedAs("a page as tall as %s", column).isEqualTo(1);

            LayoutGraph over = layout(cv, session -> session.pageSize(DocumentPageSize.A4.width(), needed - 0.05));
            assertThat(over.totalPages()).describedAs("a page a little lower than %s", column).isEqualTo(2);
            assertThat(cards(over, column, 1)).singleElement()
                    .satisfies(card -> assertThat(children(over, card)).describedAs("the last entry alone, behind the anchor").hasSize(4));
            assertThat(cards(over, COLUMNS.get(1 - side), 1)).isEmpty();
        }
    }

    @Test
    void theFirstPageOfALongerCvIsFilledToTheLastPoint() {
        Consumer<DocumentSession> usual = session -> { };
        assertTheFirstPageIsFilled("Experience", usual, sizes -> jobs("Experience", sizes));
        for (RowStyle style : RowStyle.values()) {
            assertTheFirstPageIsFilled("Projects", usual, sizes -> rows("Projects", style, sizes));
        }
        assertTheFirstPageIsFilled("Skills", usual, sizes -> new SkillsSection("Skills", Arrays.stream(sizes)
                .mapToObj(size -> SkillGroup.ofNames("Group", Collections.nCopies(4 * size, "Typing"))).toList()));
    }

    @Test
    void aParagraphUnderAnotherCardFillsTheFirstPageToTheLastPointOrGoesOnWhole() {
        CvDocument filling = cv(profile(3), skills(4), paragraph("Education", 30));
        CvDocument longer = cv(profile(3), skills(4), paragraph("Education", 30), paragraph("Additional", 30));
        double needed = heightFor(layout(filling, session -> session.pageSize(DocumentPageSize.A4.width(), 5000)), "CvV2PanelStackedLeft");
        for (double height : List.of(needed + 0.15, needed - 0.05)) {
            LayoutGraph layout = layout(longer, session -> session.pageSize(DocumentPageSize.A4.width(), height));
            assertThat(named(layout, "CvV2PanelSkillsCard").startPage()).describedAs("the card above it stays on page 1").isZero();
            assertThat(named(layout, "CvV2PanelEducationCard").startPage()).describedAs("the paragraph's page, on pages %s high", height)
                    .isEqualTo(height > needed ? 0 : 1);
            assertThat(named(layout, "CvV2PanelAdditionalCard").startPage()).isPositive();
        }
    }

    @Test
    void aCvWhoseFirstPageAloneHasSideMarginsOfItsOwnIsMeasuredByThatPage() {
        // The jobs take more lines at the width of the pages after it, so measured there one job fewer would fit.
        assertTheFirstPageIsFilled("Experience", session -> session.pageMargins(
                List.of(PageMarginRule.page(1, new DocumentInsets(MARGIN, 6, MARGIN, 6)))), sizes -> jobs("Experience", sizes));
    }

    /**
     * A page as high as a CV with three entries needs takes three of a CV with four, and a page a little lower takes two.
     *
     * @param entries makes the CV's one card, of entries of these sizes
     */
    private static void assertTheFirstPageIsFilled(String card, Consumer<DocumentSession> margins, Function<int[], CvSection> entries) {
        CvDocument three = cv(profile(3), entries.apply(new int[]{9, 11, 13}));
        CvDocument cv = cv(profile(3), entries.apply(new int[]{9, 11, 13, 15}));
        LayoutGraph tall = layout(three, margins.andThen(session -> session.pageSize(DocumentPageSize.A4.width(), 5000)));
        double needed = tall.canvas().height() - named(tall, "CvV2Panel" + card + "Card").placementY() + MARGIN;
        // A tenth of a point is left unspent at the foot of a page, for the rounding of the measured heights.
        for (int fit : List.of(3, 2)) {
            double height = fit == 3 ? needed + 0.15 : needed - 0.05;
            LayoutGraph layout = layout(cv, margins.andThen(session -> session.pageSize(DocumentPageSize.A4.width(), height)));
            assertThat(layout.totalPages()).isEqualTo(2);
            assertThat(layout.nodes()).filteredOn(node -> isCard(node) && node.startPage() == 1)
                    .describedAs("the card that goes on, on a page %s high", height)
                    .extracting(PlacedNode::semanticName).containsExactly("CvV2Panel" + card + "_" + fit + "Card");
        }
    }

    @Test
    void aLaterPageIsFilledToTheLastPointToo() {
        CvDocument cv = cv(profile(3), skills(2), jobs("Experience", 14, 14, 14, 14, 3, 3));
        LayoutGraph usual = layout(cv, session -> { });
        assertThat(usual.totalPages()).isEqualTo(2);
        PlacedNode last = cards(usual, "CvV2PanelStackedRight", 1).get(0);
        // A tenth of a point is left unspent at the foot of a page, for the rounding of the measured heights.
        assertThat(layout(cv, laterFoot(last.placementY() - 0.15)).totalPages()).isEqualTo(2);
        LayoutGraph lower = layout(cv, laterFoot(last.placementY() + 0.05));
        assertThat(lower.totalPages()).isEqualTo(3);
        assertThat(cards(lower, "CvV2PanelStackedRight", 2)).extracting(PlacedNode::semanticName)
                .containsExactly("CvV2PanelExperience_5Card");
    }

    private static Consumer<DocumentSession> laterFoot(double foot) {
        return session -> session.pageMargins(List.of(PageMarginRule.from(2, new DocumentInsets(MARGIN, MARGIN, foot, MARGIN))));
    }

    @Test
    void aHeadingGoesOnWithTheFirstEntryThoughItWouldFitTheFootOfThePage() {
        CvDocument cv = cv(profile(3), skills(2), jobs("Experience", 6), jobs("Projects", 20));
        LayoutGraph tall = layout(cv, session -> session.pageSize(DocumentPageSize.A4.width(), 5000));
        // Enough for the frame, the heading, the job's title and half of its text.
        double height = heightFor(tall, "CvV2PanelStackedRight") - named(tall, "CvV2PanelProjectsCard").placementHeight() / 2;

        LayoutGraph layout = layout(cv, session -> session.pageSize(DocumentPageSize.A4.width(), height));

        assertThat(layout.totalPages()).isEqualTo(2);
        assertThat(named(layout, "CvV2PanelExperienceCard").startPage()).isZero();
        assertThat(layout.nodes()).filteredOn(node -> node.path().contains("CvV2PanelProjectsCard")).extracting(PlacedNode::startPage)
                .containsOnly(1);
    }

    @Test
    void aProfileOverThePageWithColumnsThatFitUnderItIsStillTheOneSheet() {
        assertTheOneSheet(layout(cv(profile(170), skills(2), jobs("Experience", 4, 4)), session -> { }), 1);
    }

    @Test
    void columnsThatFitThePageAfterAProfileWithNoRoomUnderItAreStillTheOneSheet() {
        CvDocument cv = cv(profile(60), skills(2), jobs("Experience", 4, 4));
        assertTheOneSheet(layout(cv, noRoomUnderTheProfile(cv)), 1);
    }

    /** One row on this page, in the flow with the sheet's own spacing, and the profile on the page before. */
    private static void assertTheOneSheet(LayoutGraph layout, int page) {
        assertThat(layout.totalPages()).isEqualTo(page + 1);
        assertThat(named(layout, "CvV2PanelProfileCard").startPage()).isZero();
        assertThat(layout.nodes()).filteredOn(node -> "CvV2PanelRoot[0]".equals(node.parentPath())).extracting(PlacedNode::semanticName)
                .containsExactly("CvV2PanelHeader", "CvV2PanelProfileCard", "CvV2PanelStacked");
        assertThat(named(layout, "CvV2PanelStacked").startPage()).isEqualTo(page);
    }

    @Test
    void longColumnsAfterAProfileWithNoRoomUnderItBeginOnTheNextPageAndLeaveNoneEmpty() {
        CvDocument cv = cv(profile(60), skills(2), jobs("Experience", 4, 4, 8, 8, 8, 8));
        LayoutGraph layout = layout(cv, noRoomUnderTheProfile(cv));
        assertThat(layout.totalPages()).isEqualTo(3);
        assertThat(named(layout, "CvV2PanelStacked").startPage()).isEqualTo(1);
        assertThat(cards(layout, "CvV2PanelStackedLeft", 1)).isNotEmpty();
        assertThat(topOf(cards(layout, "CvV2PanelStackedRight", 1).get(0)))
                .isCloseTo(layout.canvas().height() - MARGIN, within(0.01));
        assertThat(cards(layout, "CvV2PanelStackedRight", 2)).isNotEmpty();
    }

    /** A page that ends 30 points under the profile: more than the gap and a frame, and less than any entry with its heading. */
    private static Consumer<DocumentSession> noRoomUnderTheProfile(CvDocument cv) {
        LayoutGraph tall = layout(cv, session -> session.pageSize(DocumentPageSize.A4.width(), 5000));
        double height = tall.canvas().height() - named(tall, "CvV2PanelProfileCard").placementY() + 30 + MARGIN;
        return session -> session.pageSize(DocumentPageSize.A4.width(), height);
    }

    @Test
    void aProfileOverThePageWithLongColumnsHasThemUnderIt() {
        LayoutGraph layout = layout(cv(profile(170), skills(2), jobs("Experience", 12, 12, 12, 12, 12, 12)), session -> { });
        PlacedNode profile = named(layout, "CvV2PanelProfileCard");
        assertThat(profile.startPage()).isZero();
        assertThat(profile.endPage()).isEqualTo(1);
        assertThat(named(layout, "CvV2PanelStacked").startPage()).isEqualTo(1);
        assertThat(named(layout, "CvV2PanelStacked_1").startPage()).isEqualTo(2);
        assertThat(layout.totalPages()).isEqualTo(3);
    }

    @Test
    void aCvWithoutColumnsIsAHeaderAndAProfile() {
        LayoutGraph layout = layout(cv(profile(170)), session -> { });
        assertThat(layout.totalPages()).isEqualTo(2);
        assertThat(layout.nodes()).extracting(PlacedNode::semanticName).contains("CvV2PanelProfileCard").doesNotContain("CvV2PanelStacked");
    }

    @Test
    void aCvWithoutAProfileHasItsColumnsUnderTheHeader() {
        CvDocument cv = cv(jobs("Experience", 14, 14, 14, 14, 14));
        LayoutGraph sheet = layout(cv, session -> session.pageSize(DocumentPageSize.A4.width(), 5000));
        LayoutGraph pages = layout(cv, session -> { });
        assertThat(pages.totalPages()).isEqualTo(2);
        assertThat(pages.canvas().height() - topOf(named(pages, "CvV2PanelExperienceCard")))
                .isCloseTo(sheet.canvas().height() - topOf(named(sheet, "CvV2PanelExperienceCard")), within(0.01));
        assertThat(cards(pages, "CvV2PanelStackedLeft", 0)).isEmpty();
    }

    @Test
    void anEntryTallerThanAPageIsRefusedByItsName() {
        assertRefused("Experience", cv(profile(3), skills(2), jobs("Experience", 90, 2)));
        assertRefused("Experience_1", cv(profile(3), skills(2), jobs("Experience", 2, 90)));
        assertRefused("Skills_1", cv(skills(1, 700), jobs("Experience", 2)));
        assertRefused("Additional", cv(skills(2), paragraph("Additional", 130), jobs("Experience", 2)));
        assertRefused("Projects_2", cv(jobs("Experience", 2), rows("Projects", RowStyle.PLAIN, 2, 2, 130)));
    }

    /** Refused by compose, which leaves nothing of the CV behind. */
    private static void assertRefused(String block, CvDocument cv) {
        try (DocumentSession session = PanelFixtures.session()) {
            session.pageFlow(page -> page.name("CallersOwn").addParagraph("A line before."));
            assertThatThrownBy(() -> Panel.create().compose(session, cv)).isInstanceOf(AtomicNodeTooLargeException.class)
                    .hasMessageContaining("'" + block + "'").hasMessageContaining("a page of its column holds");
            assertThat(session.roots()).extracting(DocumentNode::name).containsExactly("CallersOwn");
        }
    }

    @Test
    void aLetterWithSideMarginsBeforeALongerCvChangesNothingInIt() {
        CvDocument cv = longCv(RowStyle.PLAIN, RowStyle.BULLETED_STACKED);
        List<String> narrow = placed(layout(cv, behindALetter(new DocumentInsets(20, 90, 20, 90))));
        assertThat(narrow).isEqualTo(placed(layout(cv, behindALetter(DocumentInsets.of(MARGIN))))).isNotEmpty();
    }

    @Test
    void theCardsFillTheColumnsOfAPageWithSideMarginsOfItsOwn() {
        CvDocument cv = longCv(RowStyle.PLAIN, RowStyle.BULLETED_STACKED);
        DocumentInsets own = new DocumentInsets(10, 8, 10, 8);
        LayoutGraph layout = layout(cv, behindALetter(DocumentInsets.of(MARGIN), PageMarginRule.from(2, own)));
        assertThat(layout.totalPages()).isGreaterThan(3);
        for (int page = 1; page < layout.totalPages(); page++) {
            assertThat(cards(layout, "CvV2PanelStackedRight", page)).isNotEmpty().allSatisfy(card -> {
                assertThat(card.placementX() + card.placementWidth()).isCloseTo(layout.canvas().width() - 8, within(0.01));
                assertThat(card.placementY()).isGreaterThanOrEqualTo(10);
            });
        }
    }

    @Test
    void laterPagesWithMarginsOfTheirOwnAreFilledByThem() {
        CvDocument cv = longCv(RowStyle.PLAIN, RowStyle.BULLETED_STACKED);
        for (DocumentInsets later : List.of(new DocumentInsets(70, MARGIN, 60, MARGIN), new DocumentInsets(2, MARGIN, 2, MARGIN))) {
            LayoutGraph layout = layout(cv, session -> session.pageMargins(List.of(PageMarginRule.from(2, later))));
            assertThat(layout.nodes()).filteredOn(node -> String.valueOf(node.semanticName()).matches("CvV2PanelStacked(_\\d+)?"))
                    .describedAs("one row of cards on each page").extracting(PlacedNode::startPage)
                    .containsExactlyElementsOf(IntStream.range(0, layout.totalPages()).boxed().toList());
            for (int page = 1; page < layout.totalPages(); page++) {
                assertThat(topOf(cards(layout, "CvV2PanelStackedRight", page).get(0)))
                        .isCloseTo(layout.canvas().height() - later.top(), within(0.01));
            }
        }
    }

    private static Consumer<DocumentSession> behindALetter(DocumentInsets letter, PageMarginRule... others) {
        return session -> {
            List<PageMarginRule> rules = new ArrayList<>(List.of(PageMarginRule.page(1, letter)));
            rules.addAll(Arrays.asList(others));
            session.pageMargins(rules);
            session.pageFlow(page -> page.name("Letter").addParagraph("A line before.").addPageBreak(pageBreak -> { }));
        };
    }

    /** Where every node of the CV stands. */
    private static List<String> placed(LayoutGraph layout) {
        return layout.nodes().stream().filter(node -> node.path().contains("CvV2PanelRoot"))
                .map(node -> String.format(Locale.ROOT, "%s %d %.2f %.2f %.2f %.2f", node.semanticName(), node.startPage(),
                        node.placementX(), node.placementY(), node.placementWidth(), node.placementHeight())).toList();
    }

    /** What a column draws but the frames of its cards, in order. */
    private static List<PlacedFragment> inside(LayoutGraph layout, String column) {
        return layout.fragments().stream().filter(fragment -> fragment.path().contains("/" + column + "["))
                .filter(fragment -> layout.nodes().stream().noneMatch(node -> isCard(node) && node.path().equals(fragment.path())))
                .toList();
    }

    private static List<String> sizes(List<PlacedFragment> fragments) {
        return fragments.stream().map(fragment -> String.format(Locale.ROOT, "%s %.2f %.2f %.2f",
                fragment.payload().getClass().getSimpleName(), fragment.x(), fragment.width(), fragment.height())).toList();
    }

    /** What is drawn above the columns, and how far from the top of the page. */
    private static List<String> above(LayoutGraph layout) {
        return layout.fragments().stream().filter(fragment -> !fragment.path().contains("/CvV2PanelStacked"))
                .map(fragment -> String.format(Locale.ROOT, "%.2f %.2f %.2f %.2f", fragment.x(), fromTop(layout, fragment),
                        fragment.width(), fragment.height())).toList();
    }

    private static double fromTop(LayoutGraph layout, PlacedFragment fragment) {
        return layout.canvas().height() - fragment.y() - fragment.height();
    }

    /** The height of a page that holds all of this column and no more. */
    private static double heightFor(LayoutGraph tall, String column) {
        double lowest = cards(tall, column, 0).stream().mapToDouble(PlacedNode::placementY).min().orElseThrow();
        return tall.canvas().height() - lowest + MARGIN;
    }

    private static ShapeFragmentPayload frame(LayoutGraph layout, PlacedNode card) {
        List<PlacedFragment> own = layout.fragments().stream().filter(fragment -> fragment.path().equals(card.path())).toList();
        assertThat(own).describedAs("what %s draws itself", card.semanticName()).singleElement().satisfies(frame -> {
            assertThat(frame.pageIndex()).isEqualTo(card.startPage());
            assertThat(frame.x()).isCloseTo(card.placementX(), within(0.01));
            assertThat(frame.y()).isCloseTo(card.placementY(), within(0.01));
            assertThat(frame.width()).isCloseTo(card.placementWidth(), within(0.01));
            assertThat(frame.height()).isCloseTo(card.placementHeight(), within(0.01));
        });
        ShapeFragmentPayload frame = (ShapeFragmentPayload) own.get(0).payload();
        assertThat(frame.stroke()).isNotNull();
        assertThat(frame.sideBorders()).isNull();
        return frame;
    }

    private static boolean isCard(PlacedNode node) {
        return node.semanticName() != null && node.semanticName().startsWith("CvV2Panel") && node.semanticName().endsWith("Card");
    }

    /** The cards a column has on a page, from the top. */
    private static List<PlacedNode> cards(LayoutGraph layout, String column, int page) {
        return layout.nodes().stream().filter(node -> isCard(node) && node.startPage() == page && node.path().contains("/" + column + "["))
                .sorted(Comparator.comparingInt(PlacedNode::childIndex)).toList();
    }

    private static List<PlacedNode> children(LayoutGraph layout, PlacedNode parent) {
        return layout.nodes().stream().filter(node -> parent.path().equals(node.parentPath()))
                .sorted(Comparator.comparingInt(PlacedNode::childIndex)).toList();
    }

    private static double topOf(PlacedNode node) {
        return node.placementY() + node.placementHeight();
    }

    /** A CV of more than two pages, with every kind of entry in its cards. */
    private static CvDocument longCv(RowStyle additional, RowStyle projects) {
        return cv(profile(5), skills(16), jobs("Education", 3, 1, 4, 2, 5, 3, 2, 4, 3, 6),
                rows("Additional", additional, 1, 2, 3, 1, 4, 2, 3, 2, 1, 5, 3, 2, 4, 3, 2, 3, 4, 2, 3),
                jobs("Experience", 5, 7, 3, 8, 4, 6, 5, 7, 4), rows("Projects", projects, 3, 2, 4, 1, 3, 5, 2, 3, 4, 2, 6, 3, 2, 4, 3, 3));
    }

    private static ParagraphSection profile(int sentences) {
        return paragraph("Profile", sentences);
    }

    private static ParagraphSection paragraph(String title, int sentences) {
        return new ParagraphSection(title, sentences(sentences));
    }

    private static SkillsSection skills(int... entries) {
        int groups = entries[0];
        int last = entries.length > 1 ? entries[1] : 4;
        List<SkillGroup> all = new ArrayList<>();
        for (int group = 0; group < groups; group++) {
            all.add(SkillGroup.ofNames("Group " + group, Collections.nCopies(3 + group % 7, "Typing")));
        }
        if (entries.length > 1) {
            all.add(SkillGroup.ofNames("Last", Collections.nCopies(last, "Typing")));
        }
        return new SkillsSection("Skills", all);
    }

    /** Jobs, or degrees, with this many sentences each. */
    private static EntriesSection jobs(String title, int... sentences) {
        return new EntriesSection(title, Arrays.stream(sentences)
                .mapToObj(count -> new CvEntry("Clerk", "Harbour Office", "2020", sentences(count))).toList());
    }

    private static RowsSection rows(String title, RowStyle style, int... sentences) {
        return new RowsSection(title, Arrays.stream(sentences).mapToObj(count -> new CvRow("Store", sentences(count))).toList(), style);
    }

    private static String sentences(int count) {
        return String.join(" ", Collections.nCopies(count, "Kept the store of the harbour office in good order."));
    }

    private static CvDocument cv(CvSection... sections) {
        return new CvDocument(PanelFixtures.canonicalCv().identity(),
                Arrays.stream(sections).map(section -> new CvDocument.Placement(Slot.MAIN, section)).toList());
    }

    private static LayoutGraph layout(CvDocument cv, Consumer<DocumentSession> before) {
        return layout(Theme.PANEL, cv, before);
    }

    private static LayoutGraph layout(Theme theme, CvDocument cv, Consumer<DocumentSession> before) {
        try (DocumentSession session = PanelFixtures.session()) {
            before.accept(session);
            Panel.create(theme.theme()).compose(session, cv);
            return session.layoutGraph();
        }
    }

    private static PlacedNode named(LayoutGraph layout, String name) {
        return layout.nodes().stream().filter(node -> name.equals(node.semanticName())).findFirst()
                .orElseThrow(() -> new AssertionError("no node named " + name));
    }
}
