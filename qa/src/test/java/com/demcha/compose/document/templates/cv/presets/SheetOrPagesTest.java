package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageMarginRule;
import com.demcha.compose.document.backend.fixed.pdf.PdfFixedLayoutBackend;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.output.DocumentHeaderFooter;
import com.demcha.compose.document.output.DocumentHeaderFooterZone;
import com.demcha.compose.document.output.DocumentMetadata;
import com.demcha.compose.document.output.DocumentPageZone;
import com.demcha.compose.document.output.DocumentWatermark;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentRowColumn;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/**
 * What {@link SheetOrPages} leaves in the session, on a page of 300 points with a margin of 10: a top of 60 and a block
 * under it, which fits the 220 points left there, or only a page without the top (up to 280), or none.
 */
class SheetOrPagesTest {

    private static final double FITS = 220;
    private static final double TOO_LONG = 221;
    private static final double REFUSED = 281;

    /** What a caller may have put into the session before the CV. */
    private enum Held {
        NOTHING(session -> { }),
        PAGE_BACKGROUND(session -> session.pageBackground(DocumentColor.rgb(240, 230, 200))),
        FOOTER(session -> session.footer(DocumentHeaderFooter.builder().zone(DocumentHeaderFooterZone.FOOTER)
                .centerText("Page {page} of {pages}").build())),
        PAGE_ZONE(session -> session.chrome().zone(DocumentPageZone.footer(14,
                page -> new ParagraphBuilder().text("Z").build()))),
        METADATA(session -> session.metadata(DocumentMetadata.builder().title("A title").author("An author").build())),
        WATERMARK(session -> session.watermark(DocumentWatermark.builder().text("DRAFT").build())),
        CONTENT(session -> session.pageFlow(flow -> flow.addShape(shape -> shape.name("Before").size(40, 5))));

        private final Consumer<DocumentSession> put;

        Held(Consumer<DocumentSession> put) {
            this.put = put;
        }
    }

    @Test
    void aSheetThatFitsStaysWithItsLayout() {
        try (DocumentSession session = session()) {
            SheetOrPages.compose(session, () -> sheet(session, FITS), SheetOrPagesTest::top, room -> {
                throw new AssertionError("the sheet fits, and nobody asks for pages");
            });

            assertThat(session.layoutGraph().totalPages()).isEqualTo(1);
            assertThat(names(session)).containsExactly("Sheet");
        }
    }

    @Test
    void theRoomIsWhatTheFirstPageHasUnderTheTop() {
        assertThat(roomGiven(session -> { }, TOO_LONG)).isCloseTo(220, within(1e-6));
        assertThat(roomGiven(session -> { }, REFUSED)).isCloseTo(220, within(1e-6));
    }

    @Test
    void theRoomIsLessWhenTheSessionHasContentAlready() {
        assertThat(roomGiven(Held.CONTENT.put, FITS)).describedAs("5 points stand above the top").isCloseTo(215, within(1e-6));
    }

    @Test
    void contentOnAPageOfItsOwnTakesNothingFromTheSheet() {
        try (DocumentSession session = session()) {
            session.pageFlow(flow -> flow.addShape(shape -> shape.name("Cover").size(40, 280)));
            SheetOrPages.compose(session, () -> sheet(session, FITS), SheetOrPagesTest::top, room -> {
                throw new AssertionError("the sheet fits the page after the cover");
            });

            assertThat(session.layoutGraph().totalPages()).isEqualTo(2);
        }
    }

    @ParameterizedTest
    @EnumSource(Held.class)
    void aSheetThatDidNotFitLeavesNothingBehind(Held held) throws Exception {
        byte[] asIfNeverTried;
        try (DocumentSession session = session()) {
            held.put.accept(session);
            pages(session, 150);
            asIfNeverTried = pdf(session);
        }
        for (double height : List.of(TOO_LONG, REFUSED)) {
            try (DocumentSession session = session()) {
                held.put.accept(session);
                List<DocumentNode> before = session.roots();
                List<List<DocumentNode>> given = new ArrayList<>();
                SheetOrPages.compose(session, () -> sheet(session, height), SheetOrPagesTest::top, room -> {
                    given.add(session.roots());
                    return pages(session, 150);
                });

                assertThat(given).describedAs("the roots the pages were added to").containsExactly(before);
                assertThat(pdf(session)).describedAs("the PDF, after a sheet of " + height).isEqualTo(asIfNeverTried);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Held.class)
    void aRefusalOfThePagesLeavesTheSessionAsItWas(Held held) throws Exception {
        byte[] asIfNeverTried;
        try (DocumentSession session = session()) {
            held.put.accept(session);
            pages(session, 150);
            asIfNeverTried = pdf(session);
        }
        try (DocumentSession session = session()) {
            held.put.accept(session);
            List<DocumentNode> before = session.roots();
            assertThatThrownBy(() -> SheetOrPages.compose(session, () -> sheet(session, REFUSED), SheetOrPagesTest::top,
                    room -> refuse(session)))
                    .isInstanceOf(AtomicNodeTooLargeException.class).hasMessageContaining("Role_1");

            assertThat(session.roots()).isEqualTo(before);
            pages(session, 150);
            assertThat(pdf(session)).isEqualTo(asIfNeverTried);
        }
    }

    @ParameterizedTest
    @EnumSource(Held.class)
    void aSheetThatWasLaidOutStaysWhenThePagesRefuse(Held held) throws Exception {
        byte[] sheetAlone;
        try (DocumentSession session = session()) {
            held.put.accept(session);
            sheet(session, TOO_LONG);
            sheetAlone = pdf(session);
        }
        try (DocumentSession session = session()) {
            held.put.accept(session);
            SheetOrPages.compose(session, () -> sheet(session, TOO_LONG), SheetOrPagesTest::top, room -> refuse(session));

            assertThat(names(session)).endsWith("Sheet");
            assertThat(pdf(session)).isEqualTo(sheetAlone);
        }
    }

    /** Pages that find the block no page holds when some of the CV is in the session already. */
    private static int refuse(DocumentSession session) {
        sheet(session, 10);
        throw new AtomicNodeTooLargeException("Block 'Role_1' is too tall");
    }

    @Test
    void thePagesAreGivenTheHeightOfTheNextPageToo() {
        assertThat(roomsGiven(session -> { }, TOO_LONG)).containsExactly(220, 280);
        // A page's own margins: 10 above and 40 below on page 1, 30 and 20 on page 2.
        assertThat(roomsGiven(session -> session.pageMargins(List.of(
                PageMarginRule.page(1, new DocumentInsets(10, 10, 40, 10)),
                PageMarginRule.page(2, new DocumentInsets(30, 10, 20, 10)))), TOO_LONG)).containsExactly(190, 250);
    }

    @Test
    void theRoomUnderTheTopIsThatOfItsOwnPageWhenPagesHaveNoMargins() {
        // A page without margins is as tall as the paper, 300.
        assertThat(roomsGiven(session -> session.pageMargins(List.of(
                PageMarginRule.from(1, DocumentInsets.zero()))), 241)).containsExactly(240, 300);
        assertThat(roomsGiven(session -> session.pageMargins(List.of(
                PageMarginRule.page(2, DocumentInsets.zero()))), TOO_LONG)).containsExactly(220, 300);
    }

    @Test
    void theNextPageIsTheOneAfterTheTop() {
        assertThat(roomsGiven(session -> {
            session.pageMargins(List.of(PageMarginRule.page(2, new DocumentInsets(10, 10, 40, 10)),
                    PageMarginRule.page(3, new DocumentInsets(30, 10, 30, 10))));
            session.pageFlow(flow -> flow.addShape(shape -> shape.name("Cover").size(40, 280)));
        }, TOO_LONG)).containsExactly(190, 240);
    }

    @Test
    void thePagesAreGivenThePageTheTopEndsOnAndItsWidth() {
        assertThat(given(session -> { }, TOO_LONG)).satisfies(room -> {
            assertThat(room.page()).isZero();
            assertThat(room.width()).isEqualTo(180);
        });
        assertThat(given(session -> {
            // 20 at the left and 30 at the right of page 1, none on page 2 and 50 on page 3.
            session.pageMargins(List.of(PageMarginRule.page(1, new DocumentInsets(10, 30, 10, 20)),
                    PageMarginRule.page(2, new DocumentInsets(10, 0, 10, 0)),
                    PageMarginRule.page(3, new DocumentInsets(10, 50, 10, 50))));
            session.pageFlow(flow -> flow.addShape(shape -> shape.name("Cover").size(40, 280)));
        }, TOO_LONG)).satisfies(room -> {
            assertThat(room.page()).isEqualTo(1);
            assertThat(room.width()).isEqualTo(200);
        });
    }

    @ParameterizedTest
    @EnumSource(Held.class)
    void pagesThatFailForAnotherReasonLeaveTheSheet(Held held) throws Exception {
        byte[] sheetAlone;
        try (DocumentSession session = session()) {
            held.put.accept(session);
            sheet(session, TOO_LONG);
            sheetAlone = pdf(session);
        }
        ToIntFunction<DocumentSession> fail = session -> {
            pages(session, 10);
            throw new IllegalStateException("a table is wider than its column");
        };
        // These fail only when they are laid out.
        ToIntFunction<DocumentSession> tooWide = session -> {
            session.pageFlow(SheetOrPagesTest::tooWide);
            return pages(session, 10);
        };
        ToIntFunction<DocumentSession> tooTall = session -> pages(session, REFUSED);
        for (ToIntFunction<DocumentSession> failing : List.of(fail, tooWide, tooTall)) {
            try (DocumentSession session = session()) {
                held.put.accept(session);
                List<DocumentNode> before = session.roots();
                SheetOrPages.compose(session, () -> sheet(session, TOO_LONG), SheetOrPagesTest::top,
                        room -> failing.applyAsInt(session));

                assertOnlyTheSheetIsAdded(session, before);
                assertThat(pdf(session)).isEqualTo(sheetAlone);
            }
            try (DocumentSession session = session()) {
                held.put.accept(session);
                List<DocumentNode> before = session.roots();
                SheetOrPages.compose(session, () -> sheet(session, REFUSED), SheetOrPagesTest::top,
                        room -> failing.applyAsInt(session));

                assertOnlyTheSheetIsAdded(session, before);
                assertThatThrownBy(session::layoutGraph).describedAs("the sheet's own refusal")
                        .isInstanceOf(AtomicNodeTooLargeException.class).hasMessageContaining("Sheet");
            }
        }
    }

    private static void assertOnlyTheSheetIsAdded(DocumentSession session, List<DocumentNode> before) {
        assertThat(session.roots()).hasSize(before.size() + 1);
        assertThat(session.roots().subList(0, before.size())).isEqualTo(before);
        assertThat(names(session)).endsWith("Sheet");
    }

    @Test
    void pagesThatComeOutAsAnotherNumberGiveWayToASheetThatCanBeDrawn() {
        // 230 points do not fit under the top: the block goes on to page 2, and page 1 has nothing under its top.
        try (DocumentSession session = session()) {
            SheetOrPages.compose(session, () -> sheet(session, TOO_LONG), SheetOrPagesTest::top, room -> pages(session, 230));
            assertThat(names(session)).containsExactly("Sheet");
            assertThat(session.layoutGraph().totalPages()).isEqualTo(2);
        }
        try (DocumentSession session = session()) {
            SheetOrPages.compose(session, () -> sheet(session, REFUSED), SheetOrPagesTest::top, room -> pages(session, 230));
            assertThat(names(session)).describedAs("no page holds the sheet").containsExactly("Pages");
            assertThat(session.layoutGraph().totalPages()).isEqualTo(3);
        }
        // The pages before the CV's own count too.
        try (DocumentSession session = session()) {
            session.pageFlow(flow -> flow.name("Cover").addShape(shape -> shape.size(40, 280)));
            SheetOrPages.compose(session, () -> sheet(session, TOO_LONG), SheetOrPagesTest::top, room -> pages(session, 150));
            assertThat(names(session)).containsExactly("Cover", "Pages");
        }
    }

    @Test
    void aFailureThatIsNotAboutPagesWaitsForTheRender() {
        for (double height : List.of(FITS, REFUSED)) {
            try (DocumentSession session = session()) {
                SheetOrPages.compose(session, () -> session.pageFlow(flow -> {
                    top(flow);
                    tooWide(flow);
                    flow.addShape(shape -> shape.name("Body").size(40, height));
                }), SheetOrPagesTest::top, room -> {
                    throw new AssertionError("no number of pages mends a row that is too wide");
                });

                assertThat(session.roots()).hasSize(1);
                assertThatThrownBy(session::layoutGraph).isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("fixed and auto columns need");
            }
        }
    }

    @Test
    void aBlockOfTheCallersThatNoPageHoldsIsNotTheSheets() {
        Consumer<DocumentSession> tallContent =
                session -> session.pageFlow(flow -> flow.addShape(shape -> shape.name("CallersOwn").size(40, 500)));
        Consumer<DocumentSession> tallFooter = session -> session.chrome().zone(DocumentPageZone.footer(10,
                page -> new ParagraphBuilder().text("one\ntwo\nthree\nfour").build()));
        for (Consumer<DocumentSession> callers : List.of(tallContent, tallFooter)) {
            try (DocumentSession session = session()) {
                callers.accept(session);
                int before = session.roots().size();
                SheetOrPages.compose(session, () -> sheet(session, FITS), SheetOrPagesTest::top, room -> {
                    throw new AssertionError("pages do not help the caller's own block");
                });

                assertThat(names(session)).hasSize(before + 1).endsWith("Sheet");
                assertThatThrownBy(session::layoutGraph).isInstanceOf(AtomicNodeTooLargeException.class);
            }
        }
    }

    private static double roomGiven(Consumer<DocumentSession> before, double height) {
        return roomsGiven(before, height)[0];
    }

    /** The height left on the page with the top, and the next page's. */
    private static double[] roomsGiven(Consumer<DocumentSession> before, double height) {
        SheetOrPages.Room room = given(before, height);
        return new double[] {room.firstPage(), room.nextPage()};
    }

    private static SheetOrPages.Room given(Consumer<DocumentSession> before, double height) {
        try (DocumentSession session = session()) {
            before.accept(session);
            List<SheetOrPages.Room> given = new ArrayList<>();
            SheetOrPages.compose(session, () -> sheet(session, height), SheetOrPagesTest::top, room -> {
                given.add(room);
                return pages(session, 150);
            });
            assertThat(given).hasSize(1);
            return given.get(0);
        }
    }

    private static void sheet(DocumentSession session, double height) {
        session.pageFlow(flow -> {
            flow.name("Sheet");
            top(flow);
            flow.addShape(shape -> shape.name("Body").size(40, height));
        });
    }

    /** Two pages, when the height fits under the top: the number they are composed for. */
    private static int pages(DocumentSession session, double height) {
        session.pageFlow(flow -> {
            flow.name("Pages");
            top(flow);
            flow.addShape(shape -> shape.name("Body").size(40, height));
            flow.addPageBreak(pageBreak -> pageBreak.name("Break"));
            flow.addShape(shape -> shape.name("Body_1").size(40, height));
        });
        return 2;
    }

    private static void top(PageFlowBuilder flow) {
        flow.spacing(0);
        flow.addShape(shape -> shape.name("Top").size(40, 60));
    }

    /** A row whose fixed column is wider than the page. */
    private static void tooWide(PageFlowBuilder flow) {
        flow.addRow("TooWide", row -> row.columns(DocumentRowColumn.fixed(900), DocumentRowColumn.weight(1))
                .addShape(shape -> shape.size(10, 10)).addShape(shape -> shape.size(10, 10)));
    }

    private static List<String> names(DocumentSession session) {
        return session.roots().stream().map(DocumentNode::name).toList();
    }

    private static DocumentSession session() {
        return GraphCompose.document().pageSize(200, 300).margin(DocumentInsets.of(10)).create();
    }

    private static byte[] pdf(DocumentSession session) throws Exception {
        return session.render(PdfFixedLayoutBackend.builder().deterministic(true).build());
    }
}
