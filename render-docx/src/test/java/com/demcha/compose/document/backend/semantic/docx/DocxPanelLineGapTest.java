package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.style.DocumentBorders;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentStroke;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.font.FontName;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * The first text of a panel takes the gap above its first line from the panel's padding, so its
 * lines stand the page's distance apart.
 *
 * <p>Measured in Word 16: a quote's first paragraph, its lines 14.6pt apart on the page, had them
 * 12.35pt apart, and the paragraph under it in the same quote the page's 14.6pt.</p>
 */
class DocxPanelLineGapTest {

    private static final DocumentTextStyle BODY =
            DocumentTextStyle.builder().fontName(FontName.HELVETICA).size(10.5).build();
    private static final double GAP = 4.2;
    private static final String WRAPPED = "The quality of a document is judged long before its words are read, "
                                          + "so the distance between its wrapped lines has to stay as set.";

    @Test
    void theFirstParagraphOfAPanelStepsItsLinesAsTheOneUnderItDoes() throws Exception {
        XWPFTableCell cell = quote(10, s -> s.spacing(6).addParagraph(DocxPanelLineGapTest::wrapped)
                .addParagraph(DocxPanelLineGapTest::wrapped));

        List<XWPFParagraph> texts = texts(cell);
        assertThat(line(texts.get(1))).as("a gap more than a line of its own").isEqualTo(oneLine() + gapTwips());
        assertThat(line(texts.get(0))).isEqualTo(line(texts.get(1)));
    }

    @Test
    void theGapComesOffTheTopPaddingAlone() throws Exception {
        XWPFTableCell one = quote(10, s -> s.addParagraph(p -> p.text("One line").textStyle(BODY).lineSpacing(GAP)));
        XWPFTableCell wrapped = quote(10, s -> s.addParagraph(DocxPanelLineGapTest::wrapped));

        assertThat(margin(one, true) - margin(wrapped, true)).as("less what the one line rose to the page's baseline")
                .isCloseTo(gapTwips(), within(5L));
        assertThat(margin(wrapped, false)).isEqualTo(margin(one, false));
    }

    @Test
    void theFirstItemOfAListOpeningAPanelStepsItsLinesTheSame() throws Exception {
        List<XWPFParagraph> items = texts(quote(10, s -> s.addList(
                l -> l.items(WRAPPED, WRAPPED).itemSpacing(6).textStyle(BODY).lineSpacing(GAP))));

        assertThat(line(items.get(0))).isEqualTo(oneLine() + gapTwips());
        assertThat(line(items.get(1))).isEqualTo(line(items.get(0)));
    }

    @Test
    void aPanelWithLessPaddingThanTheGapGivesWhatItHas() throws Exception {
        XWPFTableCell cell = quote(2, s -> s.addParagraph(DocxPanelLineGapTest::wrapped));

        assertThat(margin(cell, true)).isZero();
        assertThat(line(texts(cell).get(0))).as("the rest shared over the lines, as before")
                .isBetween(oneLine() + gapTwips() / 2, oneLine() + gapTwips() - 1);
    }

    @Test
    void aPanelsRowIsHeldAsMuchTallerAsItsPaddingGave() throws Exception {
        XWPFTableCell cell = quote(10, s -> s.addParagraph(DocxPanelLineGapTest::wrapped));

        long lines = 2 * line(texts(cell).get(0));
        assertThat((long) cell.getTableRow().getHeight()).as("the lines, and under them no more than the page has")
                .isCloseTo(lines, within(2L));
    }

    private static void wrapped(com.demcha.compose.document.dsl.ParagraphBuilder paragraph) {
        paragraph.text(WRAPPED).textStyle(BODY).lineSpacing(GAP);
    }

    private static long gapTwips() {
        return Math.round(GAP * 20);
    }

    private static long oneLine() throws Exception {
        return line(texts(quote(10, s -> s.addParagraph(p -> p.text("One").textStyle(BODY).lineSpacing(GAP)))).get(0));
    }

    private static XWPFTableCell quote(double padding, Consumer<SectionBuilder> content) throws Exception {
        try (DocumentSession session = GraphCompose.document().pageSize(420, 500).margin(DocumentInsets.of(40)).create()) {
            session.pageFlow(page -> page.addParagraph(p -> p.text("Above").textStyle(BODY)).addSection("quote", s -> {
                s.fillColor(DocumentColor.rgb(243, 244, 246)).padding(DocumentInsets.of(padding))
                        .borders(new DocumentBorders(null, null, null, DocumentStroke.of(DocumentColor.rgb(80, 90, 200), 3)));
                content.accept(s);
            }));
            XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(session.export(new DocxSemanticBackend())));
            return document.getTables().get(0).getRow(0).getCell(0);
        }
    }

    private static List<XWPFParagraph> texts(XWPFTableCell cell) {
        return cell.getParagraphs().stream().filter(paragraph -> !paragraph.getText().isBlank()).toList();
    }

    private static long line(XWPFParagraph paragraph) {
        return DocxTwips.of(paragraph.getCTP().getPPr().getSpacing().getLine());
    }

    private static long margin(XWPFTableCell cell, boolean top) {
        var margins = cell.getCTTc().getTcPr().getTcMar();
        return DocxTwips.of(top ? margins.getTop().getW() : margins.getBottom().getW());
    }
}
