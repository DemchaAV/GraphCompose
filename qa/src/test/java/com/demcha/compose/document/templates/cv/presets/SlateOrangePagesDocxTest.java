package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvName;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSpacing;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STLineSpacingRule;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.breaksThePage;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.called;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.docx;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.job;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.letters;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.pptx;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.says;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.text;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.twips;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.with;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.ACCENT;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.BODY_TOP;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.RULE;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.SLATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** The DOCX and the PPTX of a {@link SlateOrange} CV that goes on to more pages or has a masthead of its own height. */
class SlateOrangePagesDocxTest {

    @Test
    void aLaterPageKeepsItsTopMarginItsTwoColumnsAndTheLineBetweenThem() throws Exception {
        try (DocumentSession session = GraphCompose.document().create()) {
            SlateOrange.create().compose(session, longCv());
            int pages = session.layoutGraph().totalPages();
            assertThat(pages).describedAs("the premise: more than two pages").isEqualTo(3);

            try (XWPFDocument document = docx(session)) {
                List<IBodyElement> body = document.getBodyElements();
                List<Integer> breaks = IntStream.range(0, body.size())
                        .filter(index -> body.get(index) instanceof XWPFParagraph paragraph && breaksThePage(paragraph)).boxed().toList();
                assertThat(breaks).describedAs("a page break for every page after the first").hasSize(pages - 1);
                for (int at : breaks) {
                    assertThat(body.get(at + 1)).describedAs("what opens the page").isInstanceOf(XWPFParagraph.class);
                    XWPFParagraph first = (XWPFParagraph) body.get(at + 1);
                    CTSpacing spacing = first.getCTP().getPPr().getSpacing();
                    assertThat(first.getText()).isEmpty();
                    assertThat(twips(spacing.isSetBefore() ? spacing.getBefore() : null)).describedAs("the space before it").isZero();
                    assertThat(spacing.getLineRule()).isEqualTo(STLineSpacingRule.EXACT);
                    assertThat(twips(spacing.getLine()) + twips(spacing.isSetAfter() ? spacing.getAfter() : null))
                            .describedAs("the line and the space after it, in twentieths of a point")
                            .isCloseTo(Math.round(BODY_TOP * 20), within(2L));
                    assertThat(body.get(at + 2)).describedAs("what stands under the margin").isInstanceOf(XWPFTable.class);
                    List<XWPFTableCell> cells = ((XWPFTable) body.get(at + 2)).getRow(0).getTableCells();
                    // The line's cell stands between the columns. The sidebar ends on page 1 or 2, and its column stays.
                    assertThat(cells).describedAs("the two columns and the line").hasSize(3);
                    assertThat(text(cells.get(1))).describedAs("the line's cell").isEmpty();
                    assertThat(cells.get(1).getCTTc().xmlText()).describedAs("the line").contains("w:val=\"single\"").contains(hex(RULE));
                    assertThat(text(cells.get(2))).describedAs("the main column").contains("harbouroffice");
                }
                assertThat(document.getHeaderList()).describedAs("a header, which would draw a band on every page").isEmpty();
            }
        }
    }

    /** White text on white paper is lost, and Word has no page background here to put it on. */
    @Test
    void theWhiteTextStandsInACellOfTheBandsColour() throws Exception {
        CvDocument grown = called(SlateOrangeFixtures.canonicalCv(), CvName.of("Alexandrina Wilhelmina", "Papadopoulos"));
        for (CvDocument cv : List.of(longCv(), grown)) {
            try (DocumentSession session = GraphCompose.document().create()) {
                SlateOrange.create().compose(session, cv);
                double height = LongerCvReading.named(session.layoutGraph(), SlateOrangeMasthead.OWN_BAND).placementHeight();
                try (XWPFDocument document = docx(session)) {
                    assertThat(document.getBodyElements().get(0)).isInstanceOf(XWPFTable.class);
                    XWPFTable band = (XWPFTable) document.getBodyElements().get(0);
                    assertThat(band.getRows()).hasSize(1);
                    assertThat(band.getRow(0).getHeight()).describedAs("the band's height, in twentieths of a point")
                            .isCloseTo((int) Math.round(height * 20), within(2));
                    assertThat(band.getRow(0).getTableCells()).singleElement().satisfies(cell -> {
                        assertThat(cell.getColor()).describedAs("the band").isEqualTo(hex(SLATE));
                        assertThat(cell.getCTTc().xmlText()).describedAs("the tile").contains("w:fill=\"" + hex(ACCENT) + "\"");
                        assertThat(text(cell)).contains(letters(cv.identity().name().last()))
                                .contains(letters(cv.identity().contact().email()));
                    });
                    String rest = document.getBodyElements().stream().skip(1).map(element -> element instanceof XWPFTable table
                            ? table.getCTTbl().xmlText() : ((XWPFParagraph) element).getCTP().xmlText()).reduce("", String::concat);
                    assertThat(rest).describedAs("what stands under the band").doesNotContain("w:color w:val=\"FFFFFF\"");
                }
            }
        }
    }

    @Test
    void theDocxAndThePptxHoldAllTheTextOfThePdfOnce() throws Exception {
        try (DocumentSession session = GraphCompose.document().create()) {
            SlateOrange.create().compose(session, longCv());
            StringBuilder said = new StringBuilder();
            try (PDDocument document = Loader.loadPDF(session.toPdfBytes())) {
                for (int page = 1; page <= document.getNumberOfPages(); page++) {
                    said.append(says(document, page));
                }
            }
            String pdf = letters(said.toString());
            assertThat(pdf).startsWith("danielharperversatileprofessional").containsSubsequence("dh", "skills", "professionalprofile", "clerk");
            assertThat(pptx(session)).describedAs("the PPTX").isEqualTo(pdf);
            try (XWPFDocument document = docx(session)) {
                // Word has no layers: the tile stands before the name there, as it is seen.
                String identity = pdf.substring(0, pdf.indexOf("dh"));
                assertThat(text(document)).describedAs("the DOCX").isEqualTo("dh" + identity + pdf.substring(identity.length() + 2));
            }
        }
    }

    private static String hex(DocumentColor color) {
        return String.format(Locale.ROOT, "%06X", color.color().getRGB() & 0xFFFFFF);
    }

    /** Three pages: seven jobs of twelve lines in place of the sample's four. */
    private static CvDocument longCv() {
        return with(SlateOrangeFixtures.canonicalCv(), new EntriesSection("PROFESSIONAL EXPERIENCE",
                Collections.nCopies(7, job("Clerk", 12))));
    }
}
