package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.RichText;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.font.FontName;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSpacing;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STLineSpacingRule;

import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A list item of one line whose marker is a picture holds it in its exact line, as a paragraph of
 * one line holds its pictures ({@code DocxSemanticBackend#holdPicturesInTheLine}).
 *
 * <p>A checkbox marker taller than its item's text grew the item's line "at least" to it, and Word
 * and LibreOffice grew it further to their own measure of the text beside the picture: a list of
 * 9pt Lato, its items 14.8pt apart on the page and in either editor with a number or a dot for
 * a marker, stood 17.0pt apart in Word and 19.0pt in LibreOffice (measured, Word 16 and
 * LibreOffice 24.2). Held, the line is the page's with the picture's reach past it taken from the
 * space above the item and from the space above the next, and the items stand 14.8pt apart in
 * both.</p>
 *
 * @author Artem Demchyshyn
 */
class DocxListPictureLineTest {

    private static final DocumentTextStyle BODY = DocumentTextStyle.builder().fontName(FontName.LATO).size(9).build();
    private static final DocumentColor INK = DocumentColor.rgb(40, 40, 40);
    /** Lato's ascent, in ems: 1974 of 2000 units. */
    private static final double LATO_ASCENT = 0.987;
    /** The gap between the items, in points. */
    private static final double GAP = 4;
    private static final long GAP_TWIPS = Math.round(GAP * 20);
    /** The words of the three items. */
    private static final List<String> ITEMS = List.of("Check the drafts", "Send the proofs", "Book the print run");

    @Test
    void aCheckboxTallerThanItsTextIsHeldInTheItemsExactLineAndKeepsTheItemsPitch() throws Exception {
        // A 9pt item's text with a number for its marker, as the page sets it: its line, and the
        // gap above each item.
        List<XWPFParagraph> numbered = items(taskList(marker -> marker.style("1.", BODY)));
        List<XWPFParagraph> ticked = items(taskList(marker -> marker.checkbox(11.5, false, INK)));
        long pageLine = line(numbered.get(0));

        assertThat(numbered).extracting(DocxListPictureLineTest::before)
                .as("the premise: the text items are the gap apart").containsOnly(GAP_TWIPS);
        assertThat(DocxListPictureLineTest.spacing(numbered.get(0)).getLineRule())
                .as("the premise: a text marker's item is not held, and keeps its rule")
                .isEqualTo(STLineSpacingRule.AT_LEAST);
        for (XWPFParagraph item : ticked) {
            assertThat(spacing(item).getLineRule()).as("held exact: " + item.getText())
                    .isEqualTo(STLineSpacingRule.EXACT);
        }
        // What each line reaches above and below the page's, for its picture's ink.
        long up = GAP_TWIPS - before(ticked.get(0));
        long down = line(ticked.get(0)) - pageLine - up;
        assertThat(up).as("the reach above, out of the gap above").isPositive().isLessThan(GAP_TWIPS);
        assertThat(down).as("the reach below").isPositive();
        for (int index = 1; index < ticked.size(); index++) {
            XWPFParagraph item = ticked.get(index);
            assertThat(line(item)).as("every item's line alike").isEqualTo(line(ticked.get(0)));
            assertThat(before(item)).as("the gap, less what the item above reaches below and this one above")
                    .isEqualTo(GAP_TWIPS - down - up);
        }
        // Word stands the exact line's baseline four fifths of the way down it; the page, the text's
        // ascent below the top of its line, which the held line starts the room above higher.
        for (int index = 0; index < ticked.size(); index++) {
            double wordsLow = 0.8 * line(ticked.get(index)) / 20.0 - (up / 20.0 + LATO_ASCENT * 9);
            assertThat(position(ticked.get(index), ITEMS.get(index))).as("the text on the page's baseline")
                    .isEqualTo(Math.round(wordsLow * 2));
        }
    }

    @Test
    void anItemWithAMarkerOfTextIsGrownToThePictureInItsTextAsBefore() throws Exception {
        // The same picture in the item's text, after a marker of text: the line is grown to it as
        // before, the gap above each item as written.
        List<XWPFParagraph> items = items(page -> page
                .addParagraph(p -> p.text("Lead").textStyle(BODY))
                .addList(list -> list.textStyle(BODY).itemSpacing(GAP).hangingIndent(true).markerGap(6)
                        .margin(DocumentInsets.top(GAP)).marker("•")
                        .addItem(text -> text.plain(ITEMS.get(0) + " ").checkbox(11.5, false, INK))
                        .addItem(text -> text.plain(ITEMS.get(1) + " ").checkbox(11.5, false, INK))));

        assertThat(items).hasSize(2);
        for (XWPFParagraph item : items) {
            assertThat(spacing(item).getLineRule()).as(item.getText()).isEqualTo(STLineSpacingRule.AT_LEAST);
            assertThat(before(item)).isEqualTo(GAP_TWIPS);
        }
    }

    @Test
    void anItemOfTwoLinesIsGrownToItsPictureAsBefore() throws Exception {
        // Word has one height for every line of a paragraph, and the page makes only the first
        // taller for its marker: an item that wraps is grown "at least" to the picture, as a
        // paragraph of several lines is.
        String wrapping = "Check the drafts against the brief and the brand book, page by page and line by line, "
                       + "before the proofs go out";
        List<XWPFParagraph> ticked = items(page -> page
                .addParagraph(p -> p.text("Lead").textStyle(BODY))
                .addList(list -> list.textStyle(BODY).itemSpacing(GAP).hangingIndent(true).markerGap(6)
                        .margin(DocumentInsets.top(GAP))
                        .marker(marker -> marker.checkbox(11.5, false, INK))
                        .addItem(wrapping).addItem(wrapping)));

        assertThat(ticked).hasSize(2);
        for (XWPFParagraph item : ticked) {
            assertThat(spacing(item).getLineRule()).isEqualTo(STLineSpacingRule.AT_LEAST);
        }
        assertThat(before(ticked.get(1))).as("the gap untouched").isEqualTo(GAP_TWIPS);
    }

    @Test
    void anItemWithNoSpaceAboveForItsPictureIsGrownAsBefore() throws Exception {
        // The picture's ink reaches above the line, and nothing above the first item gives that
        // room: held exact, its top would be cut, so the line grows to it.
        List<XWPFParagraph> ticked = items(page -> page
                .addParagraph(p -> p.text("Lead").textStyle(BODY))
                .addList(list -> list.textStyle(BODY).itemSpacing(GAP).hangingIndent(true).markerGap(6)
                        .marker(marker -> marker.checkbox(11.5, false, INK))
                        .addItem(ITEMS.get(0)).addItem(ITEMS.get(1))));

        assertThat(before(ticked.get(0))).as("the premise: no space above").isZero();
        assertThat(spacing(ticked.get(0)).getLineRule()).isEqualTo(STLineSpacingRule.AT_LEAST);
        assertThat(spacing(ticked.get(1)).getLineRule()).as("the next, the gap above it")
                .isEqualTo(STLineSpacingRule.EXACT);
    }

    /** Three one-line items under a lead paragraph, the gap above the first as between them. */
    private static Consumer<PageFlowBuilder> taskList(Consumer<RichText> marker) {
        return page -> page
                .addParagraph(p -> p.text("Lead").textStyle(BODY))
                .addList(list -> list.textStyle(BODY).itemSpacing(GAP).hangingIndent(true).markerGap(6)
                        .margin(DocumentInsets.top(GAP)).marker(marker)
                        .addItem(ITEMS.get(0)).addItem(ITEMS.get(1)).addItem(ITEMS.get(2)));
    }

    /**
     * The Word paragraphs of a document's items: every paragraph after the lead. The cases are about
     * the layout's lines, so the document must have them: one that cannot be laid out is exported
     * without its layout, and every item falls back to the line it had before.
     */
    private static List<XWPFParagraph> items(Consumer<PageFlowBuilder> content) throws Exception {
        assertThat(DocxExports.report(400, 600, 36, content).bySubject()).doesNotContainKey("measured geometry");
        try (XWPFDocument document = DocxExports.withLayout(400, 600, 36, content)) {
            List<XWPFParagraph> paragraphs = document.getParagraphs();
            assertThat(paragraphs.get(0).getText()).isEqualTo("Lead");
            return paragraphs.subList(1, paragraphs.size()).stream()
                    .filter(paragraph -> !paragraph.getText().isBlank()).toList();
        }
    }

    private static CTSpacing spacing(XWPFParagraph paragraph) {
        return paragraph.getCTP().getPPr().getSpacing();
    }

    private static long line(XWPFParagraph paragraph) {
        return DocxTwips.of(spacing(paragraph).getLine());
    }

    private static long before(XWPFParagraph paragraph) {
        CTSpacing spacing = spacing(paragraph);
        return spacing.isSetBefore() ? DocxTwips.of(spacing.getBefore()) : 0;
    }

    /** The position, in half points, of the run holding {@code text}. */
    private static long position(XWPFParagraph paragraph, String text) {
        var run = paragraph.getRuns().stream().filter(r -> text.equals(r.text())).findFirst().orElseThrow();
        var properties = run.getCTR().getRPr();
        return properties != null && properties.sizeOfPositionArray() > 0
                ? ((Number) properties.getPositionArray(0).getVal()).longValue() : 0;
    }
}
