package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentPageSize;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageMarginRule;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.LayerAlign;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentRowColumn;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvIdentity;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import com.demcha.compose.document.templates.cv.data.ParagraphSection;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Measuring the name must not cost the caller what it composed first.
 *
 * <p>The presets that draw the name before their sidebar lay the name out on its own to learn
 * how tall it is, and a session has one list of roots: the measurement sets the caller's roots
 * aside and puts them back. A CV composed after a cover note has to keep the cover note.</p>
 */
class ReadingOrderColumnsTest {

    @Test
    void measuringPutsBackWhatTheCallerComposed() {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(DocumentPageSize.A4)
                .create()) {
            session.pageFlow(page -> page.addParagraph(p -> p.name("CoverNote").text("Cover note")));
            List<DocumentNode> composed = session.roots();

            Map<String, ReadingOrderColumns.Box> sizes = ReadingOrderColumns.measure(session,
                    page -> page.addParagraph(p -> p.name("Probe").text("Jane Doe")), "Probe");

            assertThat(session.roots()).isEqualTo(composed);
            assertThat(sizes.get("Probe").width()).isPositive();
            assertThat(sizes.get("Probe").height()).isPositive();
        }
    }

    @Test
    void aNameTheProbeDoesNotLayOutFailsAndStillPutsTheRootsBack() {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(DocumentPageSize.A4)
                .create()) {
            session.pageFlow(page -> page.addParagraph(p -> p.name("CoverNote").text("Cover note")));
            List<DocumentNode> composed = session.roots();

            assertThatThrownBy(() -> ReadingOrderColumns.measure(session,
                    page -> page.addParagraph(p -> p.name("Probe").text("Jane Doe")), "Missing"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Missing");
            assertThat(session.roots()).isEqualTo(composed);
        }
    }

    // A CV of a name and a body under its place, on pages 200 points wide. The first page leaves the name 60 points, and it
    // breaks into two lines there; a later page leaves it 200, and it stands on one.

    @Test
    void aCvWithNothingBeforeItIsComposedOnceWithTheMeasuredSizes() {
        try (DocumentSession session = narrowThenWide()) {
            Cv cv = new Cv(session, 100);
            ReadingOrderColumns.compose(session, cv.measured(), cv);
            assertThat(cv.given).containsExactly(cv.measured());
            assertThat(session.roots()).hasSize(1);
        }
    }

    @Test
    void aCvOnAnotherPageIsComposedAgainWithTheHeightItsNameIsDrawnAt() {
        try (DocumentSession session = narrowThenWide()) {
            Cv cv = new Cv(session, 100);
            session.pageFlow(page -> page.name("Letter").addPageBreak(pageBreak -> { }));
            ReadingOrderColumns.compose(session, cv.measured(), cv);
            assertThat(cv.heights()).containsExactly(cv.twoLines(), cv.oneLine());
            assertThat(session.roots()).extracting(DocumentNode::name).containsExactly("Letter", "Cv");
        }
    }

    @Test
    void aCvThatNoPageHoldsWithTheMeasuredPlaceIsLookedAtWithoutOne() {
        try (DocumentSession session = narrowThenWide()) {
            Cv cv = new Cv(session, 0);
            // Room for the body under a name of one line, and not under two.
            cv.body = 300 - cv.oneLine() - 1;
            session.pageFlow(page -> page.name("Letter").addPageBreak(pageBreak -> { }));
            ReadingOrderColumns.compose(session, cv.measured(), cv);
            assertThat(cv.heights()).containsExactly(cv.twoLines(), 0.0, cv.oneLine());
            assertThat(session.layoutGraph().totalPages()).isEqualTo(2);
        }
    }

    @Test
    void aCvTooTallForAnyPageThoughItsPlaceIsRightIsNotComposedAThirdTime() {
        try (DocumentSession session = GraphCompose.document().pageSize(200, 300).margin(DocumentInsets.zero()).create()) {
            Cv cv = new Cv(session, 0);
            cv.body = 300 - cv.oneLine() + 1;
            session.pageFlow(page -> page.name("Letter").addPageBreak(pageBreak -> { }));
            ReadingOrderColumns.compose(session, cv.measured(), cv);
            assertThat(cv.heights()).containsExactly(cv.oneLine(), 0.0);
            assertThat(session.roots().get(1)).describedAs("the CV in the session").isSameAs(cv.composed.get(0));
            assertThatThrownBy(session::layoutGraph).isInstanceOf(AtomicNodeTooLargeException.class);
        }
    }

    @Test
    void theFirstCvStaysWhereNoPageHoldsTheCorrectedOne() {
        try (DocumentSession session = GraphCompose.document().pageSize(200, 300).margin(DocumentInsets.zero()).create()) {
            session.pageMargins(List.of(PageMarginRule.from(2, NARROW)));
            Cv cv = new Cv(session, 0);
            // The name is measured on one line here and drawn on two.
            cv.body = 300 - cv.oneLine() - 1;
            assertThat(cv.measured().get("Name").height()).isEqualTo(cv.oneLine());
            session.pageFlow(page -> page.name("Letter").addPageBreak(pageBreak -> { }));
            ReadingOrderColumns.compose(session, cv.measured(), cv);
            assertThat(cv.heights()).containsExactly(cv.oneLine(), cv.twoLines());
            assertThat(session.roots().get(1)).describedAs("the CV in the session").isSameAs(cv.composed.get(0));
            assertThat(session.layoutGraph().totalPages()).isEqualTo(2);
        }
    }

    @Test
    void theFirstCvStaysWhereTheCorrectedOneMovesToAPageThatBreaksItsNameAnotherWay() {
        try (DocumentSession session = narrowThenWide()) {
            Cv cv = new Cv(session, 100);
            // Page 1 has room for the CV with a name of one line, and there the name has two.
            double left = 100 + cv.oneLine() + 1;
            session.pageFlow(page -> page.name("Letter").addShape(shape -> shape.size(40, 300 - left)));
            ReadingOrderColumns.compose(session, cv.measured(), cv);
            assertThat(cv.heights()).containsExactly(cv.twoLines(), cv.oneLine());
            assertThat(session.roots().get(1)).describedAs("the CV in the session").isSameAs(cv.composed.get(0));
        }
    }

    /** The same with a second node beside the name, as high as its place wherever it stands. */
    @Test
    void theFirstCvStaysWhereOneOfTwoNamesOfTheCorrectedOneIsHigherThanItsPlace() {
        try (DocumentSession session = narrowThenWide()) {
            Cv cv = new Cv(session, 100);
            cv.under = page -> page.addShape(shape -> shape.name("Other").size(40, 5));
            Map<String, ReadingOrderColumns.Box> measured =
                    Map.of("Name", cv.measured().get("Name"), "Other", new ReadingOrderColumns.Box(40, 5));
            double left = 100 + cv.oneLine() + 1;
            session.pageFlow(page -> page.name("Letter").addShape(shape -> shape.size(40, 300 - left)));
            ReadingOrderColumns.compose(session, measured, cv);
            assertThat(cv.heights()).containsExactly(cv.twoLines(), cv.oneLine());
            assertThat(session.roots().get(1)).describedAs("the CV in the session").isSameAs(cv.composed.get(0));
        }
    }

    /**
     * The first CV stands on page 2 with its name of two lines over the body. With a place of two lines it has no room there
     * and moves to page 3, where the name has one line and leaves a gap.
     */
    @Test
    void theCorrectedCvStaysWhereItLeavesAGapAndTheFirstHadItsNameOverTheBody() {
        try (DocumentSession session = wideThenNarrowThenWide()) {
            Cv cv = new Cv(session, 100);
            letterWithRoomForOneLine(session, cv);
            ReadingOrderColumns.compose(session, cv.measured(), cv);
            assertThat(cv.heights()).containsExactly(cv.oneLine(), cv.twoLines());
            assertThat(session.roots().get(1)).describedAs("the CV in the session").isSameAs(cv.composed.get(1));
            assertThat(session.layoutGraph().totalPages()).isEqualTo(3);
        }
    }

    @Test
    void theCorrectedCvStaysWhereItLeavesAGapAndTheFirstWasRefused() {
        try (DocumentSession session = wideThenNarrowThenWide()) {
            Cv cv = new Cv(session, 100);
            letterWithRoomForOneLine(session, cv);
            ReadingOrderColumns.compose(session, cv.measured(), sizes -> {
                if (sizes.get("Name").height() == cv.oneLine()) {
                    throw new AtomicNodeTooLargeException("the CV is too tall");
                }
                cv.accept(sizes);
            });
            assertThat(cv.heights()).containsExactly(0.0, cv.twoLines());
            assertThat(session.roots()).hasSize(2);
            assertThat(session.roots().get(1)).describedAs("the CV in the session").isSameAs(cv.composed.get(1));
        }
    }

    /** After a CV that was composed, and after one that was refused. */
    @Test
    void aSecondComposingThatFailsLeavesTheOutcomeOfTheFirst() {
        for (boolean refused : new boolean[] {false, true}) {
            try (DocumentSession session = narrowThenWide()) {
                Cv cv = new Cv(session, 100);
                session.pageFlow(page -> page.name("Letter").addPageBreak(pageBreak -> { }));
                List<DocumentNode> before = session.roots();
                AtomicNodeTooLargeException refusal = new AtomicNodeTooLargeException("the CV is too tall");
                List<Object> given = new ArrayList<>();
                Consumer<Map<String, ReadingOrderColumns.Box>> failing = sizes -> {
                    given.add(sizes);
                    if (given.size() == 2) {
                        throw new IllegalStateException("the second time");
                    }
                    if (refused) {
                        throw refusal;
                    }
                    cv.accept(sizes);
                };
                if (refused) {
                    assertThatThrownBy(() -> ReadingOrderColumns.compose(session, cv.measured(), failing)).isSameAs(refusal);
                    assertThat(session.roots()).isEqualTo(before);
                } else {
                    ReadingOrderColumns.compose(session, cv.measured(), failing);
                    assertThat(session.roots()).hasSize(2);
                    assertThat(session.roots().get(1)).describedAs("the CV in the session").isSameAs(cv.composed.get(0));
                }
                assertThat(given).hasSize(2);
            }
        }
    }

    /** A row wider than any page, in the letter or in the CV. */
    @Test
    void aLayoutThatFailsForAnotherReasonThanItsHeightIsNotComposedAgain() {
        for (boolean inTheCv : new boolean[] {true, false}) {
            try (DocumentSession session = narrowThenWide()) {
                Cv cv = new Cv(session, 100);
                cv.under = inTheCv ? ReadingOrderColumnsTest::tooWide : page -> { };
                session.pageFlow(page -> {
                    page.name("Letter").addPageBreak(pageBreak -> { });
                    if (!inTheCv) {
                        tooWide(page);
                    }
                });
                ReadingOrderColumns.compose(session, cv.measured(), cv);
                assertThat(cv.given).hasSize(1);
                assertThat(session.roots().get(1)).isSameAs(cv.composed.get(0));
                assertThatThrownBy(session::layoutGraph).isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("fixed and auto columns need");
            }
        }
    }

    @Test
    void aRefusalThatNoPlaceMendsIsTheOneTheCallerGets() {
        try (DocumentSession session = narrowThenWide()) {
            Cv cv = new Cv(session, 100);
            session.pageFlow(page -> page.name("Letter").addPageBreak(pageBreak -> { }));
            List<DocumentNode> before = session.roots();
            List<AtomicNodeTooLargeException> refusals = new ArrayList<>();
            assertThatThrownBy(() -> ReadingOrderColumns.compose(session, cv.measured(), sizes -> {
                refusals.add(new AtomicNodeTooLargeException("refused with " + sizes));
                throw refusals.get(refusals.size() - 1);
            })).satisfies(thrown -> assertThat(thrown).isSameAs(refusals.get(0)));
            assertThat(refusals).hasSize(2);
            assertThat(session.roots()).isEqualTo(before);
        }
    }

    @Test
    void aRefusalOfTheMeasuredPlaceIsForgottenWhereTheDrawnOneIsTaken() {
        try (DocumentSession session = narrowThenWide()) {
            Cv cv = new Cv(session, 100);
            session.pageFlow(page -> page.name("Letter").addPageBreak(pageBreak -> { }));
            ReadingOrderColumns.compose(session, cv.measured(), sizes -> {
                if (sizes.get("Name").height() == cv.twoLines()) {
                    throw new AtomicNodeTooLargeException("the CV is too tall");
                }
                cv.accept(sizes);
            });
            assertThat(cv.heights()).containsExactly(0.0, cv.oneLine());
            assertThat(session.roots()).extracting(DocumentNode::name).containsExactly("Letter", "Cv");
        }
    }

    @Test
    void anExceptionOfTheCvThatIsNoRefusalIsThrownAtOnce() {
        try (DocumentSession session = narrowThenWide()) {
            Cv cv = new Cv(session, 100);
            session.pageFlow(page -> page.name("Letter").addPageBreak(pageBreak -> { }));
            IllegalStateException wrong = new IllegalStateException("the data is wrong");
            List<Object> given = new ArrayList<>();
            assertThatThrownBy(() -> ReadingOrderColumns.compose(session, cv.measured(), sizes -> {
                given.add(sizes);
                throw wrong;
            })).isSameAs(wrong);
            assertThat(given).hasSize(1);
        }
    }

    @Test
    void theNodesOfTheSameNameBeforeTheCvAreNotRead() {
        try (DocumentSession session = narrowThenWide()) {
            Cv cv = new Cv(session, 100);
            // On page 1 this one has the two lines the name was measured at.
            session.pageFlow(page -> page.name("Letter").addParagraph(p -> p.name("Name").text(NAME))
                    .addPageBreak(pageBreak -> { }));
            ReadingOrderColumns.compose(session, cv.measured(), cv);
            assertThat(cv.heights()).containsExactly(cv.twoLines(), cv.oneLine());
        }
    }

    private static final String NAME = "Jane Featherstone";
    private static final DocumentInsets NARROW = new DocumentInsets(0, 70, 0, 70);

    /** Pages 200 points wide and 300 high, the first with side margins. */
    private static DocumentSession narrowThenWide() {
        DocumentSession session = GraphCompose.document().pageSize(200, 300).margin(DocumentInsets.zero()).create();
        session.pageMargins(List.of(PageMarginRule.page(1, NARROW)));
        return session;
    }

    /** The same pages, with side margins on the second only. */
    private static DocumentSession wideThenNarrowThenWide() {
        DocumentSession session = GraphCompose.document().pageSize(200, 300).margin(DocumentInsets.zero()).create();
        session.pageMargins(List.of(PageMarginRule.page(2, NARROW)));
        return session;
    }

    /** A letter that ends on page 2 and leaves room there for a body of 100 under a name of one line, and not of two. */
    private static void letterWithRoomForOneLine(DocumentSession session, Cv cv) {
        double left = 100 + cv.oneLine() + 1;
        session.pageFlow(page -> page.name("Letter").spacing(0).addPageBreak(pageBreak -> { })
                .addShape(shape -> shape.size(40, 300 - left)));
    }

    private static void tooWide(PageFlowBuilder page) {
        page.addRow("TooWide", row -> row.columns(DocumentRowColumn.fixed(900), DocumentRowColumn.weight(1))
                .addShape(shape -> shape.size(10, 10)).addShape(shape -> shape.size(10, 10)));
    }

    /** Adds the CV to the session, and keeps the sizes it was given and the roots it added. */
    private static final class Cv implements Consumer<Map<String, ReadingOrderColumns.Box>> {

        private final DocumentSession session;
        private final Map<String, ReadingOrderColumns.Box> measured;
        private final List<Map<String, ReadingOrderColumns.Box>> given = new ArrayList<>();
        private final List<DocumentNode> composed = new ArrayList<>();
        private double body;
        private Consumer<PageFlowBuilder> under = page -> { };

        /** Measured before the caller puts anything into the session. */
        Cv(DocumentSession session, double body) {
            this.session = session;
            this.body = body;
            this.measured = ReadingOrderColumns.measure(session, page -> page.add(name()), "Name");
        }

        @Override
        public void accept(Map<String, ReadingOrderColumns.Box> sizes) {
            given.add(sizes);
            composed.add(session.pageFlow(page -> {
                page.name("Cv").spacing(0).addLayerStack(stack -> stack
                        .layer(name(), LayerAlign.TOP_LEFT)
                        .layer(ReadingOrderColumns.column("BodyLayer", 0, 0, "Body", column -> {
                            column.spacing(0);
                            ReadingOrderColumns.holdPlace(column, "NamePlace", sizes.get("Name"), DocumentInsets.zero());
                            column.addShape(shape -> shape.size(40, body));
                        }), LayerAlign.TOP_LEFT));
                under.accept(page);
            }));
        }

        private static DocumentNode name() {
            return ReadingOrderColumns.column("NameLayer", 0, 0, "NameColumn",
                    column -> column.spacing(0).addParagraph(p -> p.name("Name").text(NAME)));
        }

        Map<String, ReadingOrderColumns.Box> measured() {
            return measured;
        }

        List<Double> heights() {
            return given.stream().map(sizes -> sizes.get("Name").height()).toList();
        }

        double oneLine() {
            return heightOn(200);
        }

        double twoLines() {
            double height = heightOn(60);
            assertThat(height).describedAs("the name on the narrow page").isGreaterThan(1.5 * oneLine());
            return height;
        }

        private static double heightOn(double width) {
            try (DocumentSession session = GraphCompose.document().pageSize(width, 300).margin(DocumentInsets.zero()).create()) {
                return ReadingOrderColumns.measure(session, page -> page.add(name()), "Name").get("Name").height();
            }
        }
    }

    @Test
    void aCvComposedAfterACoverNoteKeepsTheCoverNote() throws Exception {
        byte[] pdf;
        try (DocumentSession session = GraphCompose.document()
                .pageSize(DocumentPageSize.A4)
                .create()) {
            session.pageFlow(page -> page.addParagraph(p -> p.name("CoverNote").text("Cover note")));
            NavySidebar.create().compose(session, document());
            pdf = session.toPdfBytes();
        }

        String text;
        try (PDDocument document = Loader.loadPDF(pdf)) {
            text = new PDFTextStripper().getText(document).replaceAll("\\s+", " ");
        }
        assertThat(text).contains("Cover note");
        assertThat(text).containsIgnoringCase("JANE DOE");
    }

    private static CvDocument document() {
        return CvDocument.builder()
                .identity(CvIdentity.builder()
                        .name("Jane", "Doe")
                        .jobTitle("Backend Engineer")
                        .contact("+44 0", "j@d.com", "London")
                        .build())
                .sections(
                        new ParagraphSection("Summary", "Builds rendering services."),
                        EntriesSection.builder("Experience")
                                .entry("Senior Engineer", "Acme Rendering",
                                        "2021-2024", "Built rendering services.")
                                .build())
                .build();
    }
}
