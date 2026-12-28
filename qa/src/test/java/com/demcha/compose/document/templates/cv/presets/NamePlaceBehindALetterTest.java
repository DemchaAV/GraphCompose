package com.demcha.compose.document.templates.cv.presets;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentPageSize;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageMarginRule;
import com.demcha.compose.document.backend.fixed.pdf.PdfFixedLayoutBackend;
import com.demcha.compose.document.backend.semantic.docx.DocxSemanticBackend;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.layout.payloads.ParagraphLine;
import com.demcha.compose.document.node.DocumentBookmarkOptions;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentRowColumn;
import com.demcha.compose.document.templates.api.DocumentTemplate;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvEntry;
import com.demcha.compose.document.templates.cv.data.CvIdentity;
import com.demcha.compose.document.templates.cv.data.CvName;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import com.demcha.compose.document.templates.cv.data.ParagraphSection;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.slf4j.LoggerFactory;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/**
 * The place a CV keeps for its name where the CV does not stand on the session's first page: it is as high as the name is
 * drawn there, for the three presets that draw the name in a layer of its own.
 *
 * <p>A CV behind a letter is compared with the same CV alone in its session, by the picture of its page.</p>
 */
class NamePlaceBehindALetterTest {

    private static final double PAGE_HEIGHT = DocumentPageSize.A4.height();

    /** With names that break into another number of lines on a page with side margins. */
    private enum Preset {
        NAVY_SIDEBAR(NavySidebar.create(), NavySidebarFixtures.canonicalCv(), new String[][] {{"Name", "NamePlace"}},
                CvName.of("Olivia", "Hammersmith"), CvName.of("Olivia Van Der", "Smith-Robertson")),
        CHARCOAL_GOLD(CharcoalGold.create(), CharcoalGoldFixtures.canonicalCv(),
                new String[][] {{"GivenName", "GivenNamePlace"}, {"FamilyName", "FamilyNamePlace"}},
                CvName.of("Anna Maria Sophia", "Garcia Marquez"), CvName.of("Olivia", "Ramakrishnan Iyer")),
        SIDEBAR_PORTRAIT(SidebarPortrait.create(), CvPresetFixtures.canonicalDocument(),
                new String[][] {{"CvV2SidebarPortraitName", "CvV2SidebarPortraitNamePlace"},
                        {"CvV2SidebarPortraitSubtitle", "CvV2SidebarPortraitSubtitlePlace"}},
                CvName.of("Anna Maria", "Montgomery"), CvName.of("Olivia", "Smith-Robertson"));

        private final DocumentTemplate<CvDocument> template;
        private final CvDocument sample;
        private final String[][] namesAndPlaces;
        private final List<CvName> names;

        Preset(DocumentTemplate<CvDocument> template, CvDocument sample, String[][] namesAndPlaces, CvName... names) {
            this.template = template;
            this.sample = sample;
            this.namesAndPlaces = namesAndPlaces;
            this.names = List.of(names);
        }

        /** A CV of a profile and one job, which leaves room for a name of more lines. */
        CvDocument shortCv(CvName name) {
            return CvDocument.builder().identity(who(name))
                    .sections(new ParagraphSection("Profile", "Keeps the store in order and the books."),
                            new EntriesSection("Experience", List.of(new CvEntry("Clerk", "Harbour Office", "2020", "Kept the books."))))
                    .build();
        }

        CvDocument sampleOf(CvName name) {
            return new CvDocument(who(name), sample.placements());
        }

        private CvIdentity who(CvName name) {
            CvIdentity who = sample.identity();
            return new CvIdentity(name, who.jobTitle(), who.contact(), who.links(), who.portrait());
        }
    }

    @ParameterizedTest
    @EnumSource(Preset.class)
    void aCvBehindALetterWithSideMarginsIsDrawnAsAlone(Preset preset) throws Exception {
        for (CvName name : preset.names) {
            CvDocument cv = preset.shortCv(name);
            // The letter ends its page, or the CV does not fit under it and opens the next one.
            for (Consumer<DocumentSession> letter : List.of(letter(300, true, letterMargins(60)), letter(650, false, letterMargins(60)))) {
                assertDrawnAsAlone(preset, cv, letter);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Preset.class)
    void theNameHasItsPlaceInACvOnPagesWithSideMargins(Preset preset) {
        for (CvName name : preset.names) {
            for (double height : new double[] {300, 700}) {
                LayoutGraph layout = layout(preset, preset.shortCv(name),
                        letter(height, height == 300, PageMarginRule.from(2, new DocumentInsets(0, 40, 0, 40))));
                assertThat(named(layout, preset.namesAndPlaces[0][0]).startPage()).describedAs("the page of %s", name.full()).isEqualTo(1);
                assertNamesHaveTheirPlaces(preset, layout, 1, name);
            }
        }
    }

    /** What the other tests rest on: with one height on both pages the measured place would be right without another look. */
    @ParameterizedTest
    @EnumSource(Preset.class)
    void theFirstNameBreaksIntoMoreLinesOnAPageWithSideMargins(Preset preset) {
        CvDocument cv = preset.shortCv(preset.names.get(0));
        LayoutGraph wide = layout(preset, cv, session -> { });
        LayoutGraph narrow = layout(preset, cv,
                session -> session.pageMargins(List.of(PageMarginRule.page(1, new DocumentInsets(0, 40, 0, 40)))));
        String name = preset.namesAndPlaces[0][0];
        assertThat(named(narrow, name).placementHeight()).isGreaterThan(named(wide, name).placementHeight() + 5);
    }

    /**
     * The sheet of this CV has room on page 2 with the place measured on page 1, and not with one a line higher. As pages it
     * begins under the letter, where the name has a line less.
     */
    @Test
    void aNavySidebarNameLeavesAGapRatherThanStandingOverTheRole() {
        Preset preset = Preset.NAVY_SIDEBAR;
        CvName name = preset.names.get(0);
        int corrected = 0;
        for (int lines = 1; lines <= 60; lines++) {
            CvDocument cv = CvDocument.builder().identity(preset.who(name))
                    .sections(new ParagraphSection("Profile", String.join("\n", Collections.nCopies(lines, "Keeps the store in order."))),
                            new EntriesSection("Experience", List.of(new CvEntry("Clerk", "Harbour Office", "2020", "Kept the books."))))
                    .build();
            LayoutGraph layout;
            try {
                layout = layout(preset, cv, letter(100, false, PageMarginRule.from(2, new DocumentInsets(0, 40, 0, 40))));
            } catch (AtomicNodeTooLargeException noPageHoldsTheProfile) {
                continue;
            }
            double gap = named(layout, "NamePlace").placementHeight() - named(layout, "Name").placementHeight();
            assertThat(gap).describedAs("the gap under the name with a profile of %d lines", lines).isGreaterThan(-0.01);
            corrected += gap > 1 ? 1 : 0;
        }
        assertThat(corrected).describedAs("CVs with a gap").isPositive();
    }

    /** From here on the letter's page is narrower than the column of the name, or leaves it a word or two a line. */
    @Test
    void aNavySidebarCvBehindALetterWithWideSideMarginsIsDrawnAsAlone() throws Exception {
        Preset preset = Preset.NAVY_SIDEBAR;
        for (double side : new double[] {170, 180, 200}) {
            assertDrawnAsAlone(preset, preset.sample, letter(300, true, letterMargins(side)));
            for (CvName name : preset.names) {
                assertDrawnAsAlone(preset, preset.shortCv(name), letter(300, true, letterMargins(side)));
            }
        }
    }

    /** The page flow, in which the name is measured where the first page is too low for a stack, breaks this one into a line less. */
    @Test
    void aNavySidebarCvWithALongNameBehindAPageTooLowForItIsDrawnAsAlone() throws Exception {
        CvDocument cv = Preset.NAVY_SIDEBAR.shortCv(CvName.of("Anna Maria Sophia", "Schmidt-Rottenberger"));
        for (double room : new double[] {60, 110}) {
            assertDrawnAsAlone(Preset.NAVY_SIDEBAR, cv,
                    letter(1, true, PageMarginRule.page(1, new DocumentInsets(PAGE_HEIGHT - room, 0, 0, 0))));
        }
    }

    /**
     * What the letter and the CV leave in the session, against the CV composed on the page it stands on, with a letter put
     * before it afterwards. What a caller adds under both reads the anchors, the bookmarks and the margin rules.
     */
    @ParameterizedTest
    @EnumSource(Preset.class)
    void aCorrectedCvLeavesNothingOfTheFirstOne(Preset preset) throws Exception {
        CvDocument cv = preset.shortCv(preset.names.get(0));
        Consumer<DocumentSession> letter = session -> {
            session.pageMargins(List.of(letterMargins(60), PageMarginRule.from(3, new DocumentInsets(30, 50, 30, 50))));
            session.pageFlow(page -> page.name("Letter")
                    .addParagraph(text -> text.text("A line before.").anchor("letter").bookmark(new DocumentBookmarkOptions("Letter")))
                    .addPageBreak(pageBreak -> { }));
        };
        Consumer<DocumentSession> more = session -> session.pageFlow(page -> page.name("More")
                .addPageBreak(pageBreak -> { })
                .addParagraph(text -> text.text("A line after.").anchor("more").bookmark(new DocumentBookmarkOptions("More")))
                .addPageReference("letter").addPageReference("more"));
        try (DocumentSession corrected = session(); DocumentSession atOnce = session()) {
            letter.accept(corrected);
            preset.template.compose(corrected, cv);

            preset.template.compose(atOnce, cv);
            List<DocumentNode> right = atOnce.roots();
            atOnce.clear();
            letter.accept(atOnce);
            atOnce.addAll(right);

            assertThat(rootNames(corrected)).isEqualTo(rootNames(atOnce)).hasSize(2);
            assertThat(pdf(corrected)).describedAs("the PDF of the letter and the CV").isEqualTo(pdf(atOnce));
            more.accept(corrected);
            more.accept(atOnce);
            assertThat(corrected.pageIndex().all()).isEqualTo(atOnce.pageIndex().all()).containsOnlyKeys("letter", "more");
            assertThat(pdf(corrected)).describedAs("the PDF with a text under the CV").isEqualTo(pdf(atOnce));
        }
    }

    /** One block of the caller's is too tall for any page, one is too wide: the CV is composed, and the render says which. */
    @ParameterizedTest
    @EnumSource(Preset.class)
    void aSessionThatCannotBeLaidOutFailsAtTheRenderAndIsWrittenAsADocxAsBefore(Preset preset) throws Exception {
        CvDocument cv = preset.shortCv(preset.names.get(0));
        Consumer<PageFlowBuilder> tooTall = page -> page.addShape(shape -> shape.name("CallersOwn").size(40, 2 * PAGE_HEIGHT));
        Consumer<PageFlowBuilder> tooWide = page -> page.addRow("CallersOwn", row -> row
                .columns(DocumentRowColumn.fixed(900), DocumentRowColumn.weight(1))
                .addShape(shape -> shape.size(10, 10)).addShape(shape -> shape.size(10, 10)));
        for (Consumer<PageFlowBuilder> block : List.of(tooTall, tooWide)) {
            try (DocumentSession session = session(); DocumentSession expected = session()) {
                session.pageFlow(page -> block.accept(page.name("Letter")));
                preset.template.compose(session, cv);

                preset.template.compose(expected, cv);
                List<DocumentNode> asMeasured = expected.roots();
                expected.clear();
                expected.pageFlow(page -> block.accept(page.name("Letter")));
                expected.addAll(asMeasured);

                assertThat(rootNames(session)).isEqualTo(rootNames(expected)).hasSize(2);
                assertThat(docx(session)).describedAs("the DOCX").isEqualTo(docx(expected));
                RuntimeException refusal = failure(expected);
                assertThatThrownBy(session::layoutGraph).isInstanceOf(refusal.getClass()).hasMessage(refusal.getMessage())
                        .hasMessageContaining("CallersOwn");
            }
        }
    }

    @Test
    void aNavySidebarCvThatNoPageHoldsIsRefusedBehindALetterToo() {
        Preset preset = Preset.NAVY_SIDEBAR;
        CvDocument cv = CvDocument.builder().identity(preset.who(preset.names.get(0))).sections(new EntriesSection("Experience",
                List.of(CvEntry.builder("Clerk").subtitle("Harbour Office").date("2020")
                        .body(String.join("\n", Collections.nCopies(60, "Kept the books."))).build()))).build();
        for (double side : new double[] {0, 60, 170}) {
            try (DocumentSession session = session()) {
                letter(300, true, letterMargins(side)).accept(session);
                List<DocumentNode> before = session.roots();
                assertThatThrownBy(() -> preset.template.compose(session, cv)).describedAs("behind side margins of %s", side)
                        .isInstanceOf(AtomicNodeTooLargeException.class).hasMessageContaining("ExperienceBlock");
                assertThat(session.roots()).isEqualTo(before);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Preset.class)
    void whiteSpaceAtTheEndOfANameChangesNothingThatIsDrawn(Preset preset) throws Exception {
        CvName name = CvName.of("Olivia", "Martinez");
        boolean twoParagraphs = preset == Preset.CHARCOAL_GOLD;
        for (boolean alone : new boolean[] {true, false}) {
            Consumer<DocumentSession> before = alone ? session -> { } : letter(300, true);
            byte[] without = pdf(preset, preset.shortCv(name), before);
            for (String end : List.of(" ", "  ", "\u2009", "\n", " \u00AD", " \u0000")) {
                List<CvName> ends = new ArrayList<>();
                if (twoParagraphs) {
                    ends.add(CvName.of(name.first() + end, name.last()));
                }
                // With nothing before the CV that preset draws the family name as the CV has it.
                if (!twoParagraphs || !alone) {
                    ends.add(CvName.of(name.first(), name.last() + end));
                }
                for (CvName ending : ends) {
                    assertThat(Arrays.equals(pdf(preset, preset.shortCv(ending), before), without))
                            .describedAs("the PDF is the same with %s", ending.full().chars().mapToObj(c -> String.format("%04X", c)).toList())
                            .isTrue();
                }
            }
        }
    }

    /** The last line of this family name stands clear of the job title with nothing before the CV, by the empty line of the line break. */
    @Test
    void aCharcoalGoldFamilyNameWithALineBreakAtItsEndStandsClearOfTheJobTitle() {
        CvDocument cv = Preset.CHARCOAL_GOLD.shortCv(CvName.of("Olivia", "Papadopoulos Schmidt-Rottenberger\n"));
        for (Consumer<DocumentSession> before : List.<Consumer<DocumentSession>>of(session -> { }, letter(300, true))) {
            LayoutGraph layout = layout(Preset.CHARCOAL_GOLD, cv, before);
            PlacedNode title = named(layout, "JobTitle");
            PlacedFragment name = layout.fragments().stream().filter(fragment -> fragment.path().contains("/FamilyName[")).findFirst().orElseThrow();
            ParagraphFragmentPayload text = (ParagraphFragmentPayload) name.payload();
            List<ParagraphLine> lines = text.lines();
            int emptyAtTheEnd = 0;
            while (lines.get(lines.size() - 1 - emptyAtTheEnd).text().isBlank()) {
                emptyAtTheEnd++;
            }
            assertThat(name.y() + emptyAtTheEnd * (text.lineHeight() + text.lineGap())).describedAs("the foot of the last line with letters")
                    .isGreaterThanOrEqualTo(title.placementY() + title.placementHeight() - 0.1);
        }
    }

    /** The name is measured, and the session laid out for the render. A second layout of the CV would be the third. */
    @ParameterizedTest
    @EnumSource(Preset.class)
    void aCvAloneOrBehindALetterWithItsMarginsIsLaidOutOnce(Preset preset) {
        for (Consumer<DocumentSession> before : List.<Consumer<DocumentSession>>of(session -> { }, letter(300, true))) {
            assertThat(layouts(() -> layout(preset, preset.shortCv(preset.names.get(0)), before))).isEqualTo(2);
        }
        // Compose alone, without a render: only behind a letter is the session laid out there.
        assertThat(layouts(() -> composed(preset, session -> { }))).isEqualTo(preset == Preset.NAVY_SIDEBAR ? 2 : 1);
        assertThat(layouts(() -> composed(preset, letter(300, true)))).isEqualTo(2);
    }

    /** The first CV has nodes of the same names, and a name of another height. */
    @ParameterizedTest
    @EnumSource(Preset.class)
    void theSecondOfTwoCvsHasThePlaceOfItsOwnName(Preset preset) {
        for (CvName name : preset.names) {
            LayoutGraph layout = layout(preset, preset.shortCv(name), session -> {
                session.pageMargins(List.of(PageMarginRule.from(2, new DocumentInsets(0, 40, 0, 40))));
                preset.template.compose(session, preset.shortCv(CvName.of("Jo", "Li")));
                session.pageFlow(page -> page.name("Between").addPageBreak(pageBreak -> { }));
            });
            assertThat(layout.totalPages()).isEqualTo(2);
            assertNamesHaveTheirPlaces(preset, layout, 0, CvName.of("Jo", "Li"));
            assertNamesHaveTheirPlaces(preset, layout, 1, name);
        }
    }

    /** Each name on this page is as high as its place, and its text stands clear of every other. */
    private static void assertNamesHaveTheirPlaces(Preset preset, LayoutGraph layout, int page, CvName name) {
        List<PlacedFragment> texts = layout.fragments().stream()
                .filter(fragment -> fragment.pageIndex() == page && fragment.payload() instanceof ParagraphFragmentPayload).toList();
        for (String[] pair : preset.namesAndPlaces) {
            assertThat(onPage(layout, pair[1], page).placementHeight()).describedAs("%s of %s on page %d", pair[1], name.full(), page + 1)
                    .isCloseTo(onPage(layout, pair[0], page).placementHeight(), within(0.01));
            List<PlacedFragment> drawn = texts.stream().filter(text -> text.path().contains("/" + pair[0] + "[")).toList();
            assertThat(drawn).isNotEmpty();
            for (PlacedFragment one : drawn) {
                assertThat(texts).filteredOn(other -> other != one && touches(one, other))
                        .describedAs("the texts under %s of %s", pair[0], name.full()).isEmpty();
            }
        }
    }

    private static boolean touches(PlacedFragment one, PlacedFragment other) {
        return one.x() < other.x() + other.width() - 0.1 && other.x() < one.x() + one.width() - 0.1
                && one.y() < other.y() + other.height() - 0.1 && other.y() < one.y() + one.height() - 0.1;
    }

    /** The CV has the pages behind the letter that it has alone, and they look the same. */
    private static void assertDrawnAsAlone(Preset preset, CvDocument cv, Consumer<DocumentSession> letter) throws Exception {
        List<BufferedImage> alone = pictures(preset, cv, session -> { });
        List<BufferedImage> behind = pictures(preset, cv, letter);
        String name = cv.identity().name().full();
        assertThat(behind).describedAs("the letter's page and those of the CV of %s", name).hasSize(alone.size() + 1);
        for (int page = 0; page < alone.size(); page++) {
            assertThat(pixels(behind.get(page + 1))).describedAs("page %d of the CV of %s", page + 1, name)
                    .isEqualTo(pixels(alone.get(page)));
        }
    }

    private static List<BufferedImage> pictures(Preset preset, CvDocument cv, Consumer<DocumentSession> before) throws Exception {
        List<BufferedImage> pages = new ArrayList<>();
        try (PDDocument pdf = Loader.loadPDF(pdf(preset, cv, before))) {
            for (int page = 0; page < pdf.getNumberOfPages(); page++) {
                pages.add(new PDFRenderer(pdf).renderImageWithDPI(page, 72));
            }
        }
        return pages;
    }

    private static int[] pixels(BufferedImage image) {
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    /** A letter of a line and a gap of this height, on the session's first page. */
    private static Consumer<DocumentSession> letter(double height, boolean pageBreak, PageMarginRule... rules) {
        return session -> {
            session.pageMargins(List.of(rules));
            session.pageFlow(page -> {
                page.name("Letter").addParagraph("A line before.").spacer(10, height);
                if (pageBreak) {
                    page.addPageBreak(end -> { });
                }
            });
        };
    }

    private static PageMarginRule letterMargins(double side) {
        return PageMarginRule.page(1, new DocumentInsets(60, side, 60, side));
    }

    private static int layouts(Runnable work) {
        Logger lifecycle = (Logger) LoggerFactory.getLogger("com.demcha.compose.document.lifecycle");
        Level level = lifecycle.getLevel();
        ListAppender<ILoggingEvent> log = new ListAppender<>();
        log.start();
        lifecycle.setLevel(Level.DEBUG);
        lifecycle.addAppender(log);
        try {
            work.run();
        } finally {
            lifecycle.detachAppender(log);
            lifecycle.setLevel(level);
        }
        return (int) log.list.stream().filter(event -> event.getMessage().startsWith("document.layout.start")).count();
    }

    private static void composed(Preset preset, Consumer<DocumentSession> before) {
        try (DocumentSession session = session()) {
            before.accept(session);
            preset.template.compose(session, preset.shortCv(preset.names.get(0)));
        }
    }

    private static LayoutGraph layout(Preset preset, CvDocument cv, Consumer<DocumentSession> before) {
        try (DocumentSession session = session()) {
            before.accept(session);
            preset.template.compose(session, cv);
            return session.layoutGraph();
        }
    }

    private static byte[] pdf(Preset preset, CvDocument cv, Consumer<DocumentSession> before) throws Exception {
        try (DocumentSession session = session()) {
            before.accept(session);
            preset.template.compose(session, cv);
            return pdf(session);
        }
    }

    private static byte[] pdf(DocumentSession session) throws Exception {
        return session.render(PdfFixedLayoutBackend.builder().deterministic(true).build());
    }

    private static byte[] docx(DocumentSession session) throws Exception {
        return session.export(DocxSemanticBackend.builder().deterministic(true).build());
    }

    private static RuntimeException failure(DocumentSession session) {
        try {
            session.layoutGraph();
        } catch (RuntimeException refused) {
            return refused;
        }
        throw new AssertionError("the session is laid out");
    }

    private static List<String> rootNames(DocumentSession session) {
        return session.roots().stream().map(DocumentNode::name).toList();
    }

    private static PlacedNode named(LayoutGraph layout, String name) {
        return layout.nodes().stream().filter(node -> name.equals(node.semanticName())).findFirst()
                .orElseThrow(() -> new AssertionError("no node named " + name));
    }

    private static PlacedNode onPage(LayoutGraph layout, String name, int page) {
        return layout.nodes().stream().filter(node -> name.equals(node.semanticName()) && node.startPage() == page).findFirst()
                .orElseThrow(() -> new AssertionError(String.format(Locale.ROOT, "no node named %s on page %d", name, page + 1)));
    }

    private static DocumentSession session() {
        return GraphCompose.document().pageSize(DocumentPageSize.A4).margin(DocumentInsets.zero()).create();
    }
}
