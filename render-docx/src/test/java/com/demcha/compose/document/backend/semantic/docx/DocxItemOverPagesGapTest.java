package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.ListBuilder;
import com.demcha.compose.document.node.ListMarker;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.font.FontName;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A list keeps its lineSpacing between a wrapped item's lines where one of its items runs onto the
 * next page.
 *
 * <p>The layout sets such an item as a piece a page, so the list has more pieces than items, and
 * none could be told to be which item's: every item was written with no gap between its lines.
 * Measured in Word 16, the lines of an item cited over a page break stood 10.15pt apart where the
 * page sets them 14.6pt.</p>
 */
class DocxItemOverPagesGapTest {

    private static final DocumentTextStyle BODY =
            DocumentTextStyle.builder().fontName(FontName.HELVETICA).size(10.5).build();
    private static final double GAP = 4.2;
    private static final String WRAPPED = "The quality of a document is judged long before its words are read, "
                                          + "so the distance between its wrapped lines has to stay as set. ";
    private static final String TALL = WRAPPED.repeat(9).trim();

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void everyItemOfAListWithOneOverAPageKeepsItsGap(boolean hangingIndent) throws Exception {
        Exported whole = export(600, list -> list.items("Short", TALL, WRAPPED.trim(), "Last").hangingIndent(hangingIndent));
        Exported split = export(200, list -> list.items("Short", TALL, WRAPPED.trim(), "Last").hangingIndent(hangingIndent));

        assertThat(whole.pages()).isEqualTo(1);
        assertThat(split.pages()).as("the premise: an item taller than its page").isGreaterThan(1);
        assertThat(split.lineTwips()).as("the line and the gap, as with every item on one page")
                .isEqualTo(whole.lineTwips());
        assertThat(split.lineTwips().get(1)).as("a gap more than an item of one line")
                .isEqualTo(split.lineTwips().get(0) + Math.round(GAP * 20));
    }

    @Test
    void anItemStartingAPageIsNotTakenForTheRestOfTheOneAbove() throws Exception {
        // The tall item ends inside a page and the short ones under it run onto the next, which one starts.
        String[] items = {"Short", TALL, WRAPPED.trim(), WRAPPED.trim(), WRAPPED.trim(), WRAPPED.trim(), "Last"};
        Exported whole = export(1200, list -> list.items(items));
        Exported split = export(200, list -> list.items(items));

        assertThat(split.pages()).isGreaterThan(2);
        assertThat(split.lineTwips()).isEqualTo(whole.lineTwips());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void anItemUnderAnotherThatStartsAPageIsToldByItsOwnMarker(boolean hangingIndent) throws Exception {
        Consumer<ListBuilder> tree = list -> list.hangingIndent(hangingIndent)
                .addItem("Short", child -> { })
                .addItem(TALL, under -> under.addItem(WRAPPED.trim()).addItem(WRAPPED.trim())
                        .addItem(WRAPPED.trim()).addItem(WRAPPED.trim()).addItem(WRAPPED.trim()));
        Exported whole = export(1200, tree);
        Exported split = export(200, tree);

        assertThat(split.pages()).isGreaterThan(3);
        assertThat(split.lineTwips()).hasSize(7).isEqualTo(whole.lineTwips());
        assertThat(split.lineTwips().get(1)).isEqualTo(split.lineTwips().get(0) + Math.round(GAP * 20));
    }

    @Test
    void aListWithNoMarkerKeepsItsGapWhereNoItemStartsAPage() throws Exception {
        Exported whole = export(600, list -> list.items(TALL, "Last").marker(ListMarker.none()));
        Exported split = export(200, list -> list.items(TALL, "Last").marker(ListMarker.none()));

        assertThat(split.pages()).isGreaterThan(1);
        assertThat(split.lineTwips()).isEqualTo(whole.lineTwips());
    }

    @Test
    void piecesThatCannotBeToldApartLeaveTheListWithNoGapAndSaySo() throws Exception {
        // With no marker to tell them by, the item starting page 2 reads as the rest of the one above.
        Exported split = export(200, list -> list.items("Short", TALL, "Last").marker(ListMarker.none()));

        assertThat(split.lineTwips()).containsOnly(split.lineTwips().get(0));
        assertThat(split.notes()).anyMatch(note -> note.contains("its lineSpacing is not written"));
    }

    private static Exported export(double height, Consumer<ListBuilder> content) throws Exception {
        try (DocumentSession session = GraphCompose.document().pageSize(420, height).margin(DocumentInsets.of(30)).create()) {
            session.pageFlow(page -> page
                    .addParagraph(p -> p.text("Above").textStyle(BODY))
                    .addList(list -> {
                        list.textStyle(BODY).lineSpacing(GAP).itemSpacing(6);
                        content.accept(list);
                    }));
            int pages = session.layoutGraph().totalPages();
            AtomicReference<DocxExportReport> report = new AtomicReference<>();
            byte[] written = session.export(new DocxSemanticBackend(report::set));
            try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(written))) {
                List<Long> lines = document.getParagraphs().stream()
                        .filter(paragraph -> !paragraph.getText().isBlank() && !paragraph.getText().equals("Above"))
                        .map(DocxItemOverPagesGapTest::line).toList();
                return new Exported(pages, lines, report.get().notes().stream().map(Object::toString).toList());
            }
        }
    }

    private static long line(XWPFParagraph paragraph) {
        return DocxTwips.of(paragraph.getCTP().getPPr().getSpacing().getLine());
    }

    private record Exported(int pages, List<Long> lineTwips, List<String> notes) {
    }
}
