package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.font.FontName;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Courier's underscores and tails stay inside the exact lines they are written on.
 *
 * <p>Word draws the page's Courier in Courier New, whose underscore ends 2.6pt below the baseline
 * at 9.5pt where the page's ends 1.2pt below, and a line written 7.45pt tall keeps 1.5pt of it.
 * Measured in Word 16, on screen and in the PDF it saves: {@code page_count} in a code block read
 * as {@code page count}, and is whole raised as here, its lines 8.40 to 8.52pt apart where the page
 * sets them 8.47pt.</p>
 */
class DocxCourierInkTest {

    private static final DocumentTextStyle CODE =
            DocumentTextStyle.builder().fontName(FontName.COURIER).size(9.5).build();

    @Test
    void anUnderscoreItsLineWouldCutIsRaisedAloneToWhereThePageDrawsIt() throws Exception {
        List<XWPFParagraph> lines = panel(1, "page_count", "UTF_8").getParagraphs();

        assertThat(texts(lines.get(0))).containsExactly("page", "_", "count");
        assertThat(texts(lines.get(1))).containsExactly("UTF", "_", "8");
        XWPFRun underscore = lines.get(0).getRuns().get(1);
        assertThat(underscore.getFontFamily()).as("the face the raise is reckoned for").isEqualTo("Courier New");
        assertThat(position(underscore)).as("half points: 1.41pt up, from 2.60pt below to the page's 1.19").isEqualTo(3);
        assertThat(lines.get(0).getRuns().get(0).getFontFamily()).isNotEqualTo("Courier New");
    }

    @Test
    void linesOfCodeAreRaisedForTheirTailsTogetherAndLoweredAsMuchInTheirPanel() throws Exception {
        XWPFTableCell cell = panel(1, "SELECT a", "jpgqy", "FROM b");
        List<XWPFParagraph> lines = cell.getParagraphs();

        assertThat(lines).allSatisfy(line -> {
            assertThat(position(line.getRuns().get(0))).as("half a point, with tails or without").isEqualTo(1);
            assertThat(line.getCTP().getPPr().getSpacing().getLine()).hasToString("149");
        });
        assertThat(lines).extracting(DocxCourierInkTest::before).as("moved down half a point, a point apart as before")
                .containsExactly(10L, 20L, 20L);
        var margins = cell.getCTTc().getTcPr().getTcMar();
        assertThat(DocxTwips.of(margins.getTop().getW()) - DocxTwips.of(margins.getBottom().getW()))
                .as("the half point comes out of the padding under them").isEqualTo(10);
    }

    @Test
    void oneLineOfCodeInAPanelIsKeptWholeAndItsPanelAsTall() throws Exception {
        XWPFTableCell cell = panel(1, "UTF_8 jpgqy");

        XWPFParagraph line = cell.getParagraphs().get(0);
        assertThat(line.getRuns()).extracting(DocxCourierInkTest::position).containsExactly(1, 3, 1);
        assertThat(before(line)).isEqualTo(10);
        assertThat(DocxTwips.of(cell.getCTTc().getTcPr().getTcMar().getBottom().getW())).isEqualTo(230);
        assertThat(cell.getTableRow().getHeight()).as("the height Word adds the margins to, half a point more")
                .isEqualTo(159);
    }

    @Test
    void linesWithNoRoomAboveThemKeepTheirPlaceAndTheirUnderscores() throws Exception {
        List<XWPFParagraph> lines = panel(0, "page_count", "jpgqy").getParagraphs();

        assertThat(lines.get(0).getRuns()).extracting(DocxCourierInkTest::position)
                .as("raised, b, d and l would lose their tops to the line above").containsExactly(0, 3, 0);
        assertThat(position(lines.get(1).getRuns().get(0))).isZero();
        assertThat(before(lines.get(0))).isZero();
    }

    @Test
    void anUnderscoreItsLineHoldsIsLeftInItsWord() throws Exception {
        XWPFDocument document = export(page -> page.addParagraph("Above").addParagraph(p -> p
                .rich(r -> r.style("Large ", CODE.withSize(20)).style("page_count", CODE))));

        XWPFParagraph paragraph = document.getParagraphs().get(1);
        assertThat(texts(paragraph)).containsExactly("Large ", "page_count");
    }

    @Test
    void anUnderscoreInAnyOtherFaceIsLeftInItsWord() throws Exception {
        XWPFDocument document = export(page -> page.addParagraph(p -> p.text("page_count jpgqy")
                .textStyle(DocumentTextStyle.builder().fontName(FontName.HELVETICA).size(9.5).build())));

        XWPFParagraph paragraph = document.getParagraphs().get(0);
        assertThat(texts(paragraph)).containsExactly("page_count jpgqy");
        assertThat(position(paragraph.getRuns().get(0))).isZero();
    }

    @Test
    void theTextReadsAsItWasWritten() throws Exception {
        XWPFTableCell cell = panel(1, "__init__(self, _a_)", "\u00a0\u00a0x_ = _");

        assertThat(cell.getParagraphs()).extracting(XWPFParagraph::getText)
                .containsExactly("__init__(self, _a_)", "\u00a0\u00a0x_ = _");
    }

    /** The cell of a panel holding lines of code, each a paragraph, {@code gap} points apart. */
    private static XWPFTableCell panel(double gap, String... lines) throws Exception {
        XWPFDocument document = export(page -> page.addSection("Code", section -> {
            section.fillColor(DocumentColor.rgb(243, 244, 246)).padding(DocumentInsets.of(12)).spacing(gap).keepTogether();
            for (String line : lines) {
                section.addParagraph(p -> p.rich(r -> r.style(line, CODE)));
            }
        }).addParagraph("Under"));
        return document.getTables().get(0).getRow(0).getCell(0);
    }

    private static XWPFDocument export(Consumer<PageFlowBuilder> content) throws Exception {
        return DocxExports.withLayout(420, 400, 30, content);
    }

    private static List<String> texts(XWPFParagraph paragraph) {
        return paragraph.getRuns().stream().map(XWPFRun::text).toList();
    }

    private static int position(XWPFRun run) {
        var properties = run.getCTR().getRPr();
        return properties == null || properties.sizeOfPositionArray() == 0 ? 0
                : Integer.parseInt(properties.getPositionArray(0).getVal().toString());
    }

    private static long before(XWPFParagraph paragraph) {
        var spacing = paragraph.getCTP().getPPr().getSpacing();
        return spacing.isSetBefore() ? DocxTwips.of(spacing.getBefore()) : 0;
    }
}
