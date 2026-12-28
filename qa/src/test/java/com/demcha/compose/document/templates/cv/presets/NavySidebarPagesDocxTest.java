package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvEntry;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSpacing;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STLineSpacingRule;

import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;

import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.breaksThePage;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.docx;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.letters;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.pptx;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.text;
import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.twips;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.LATER_PAGE_TOP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** A longer {@link NavySidebar} CV as a DOCX and as a PPTX: the pages of the PDF, with all of its text once. */
class NavySidebarPagesDocxTest {

    /**
     * Word leaves out the space before the first paragraph of a page it was sent to by a page break, so the margin of a
     * later page has to stand there as something else: a line as thin as a line can be, and the space after it.
     */
    @Test
    void aLaterPageKeepsItsTopMarginAndItsTwoColumns() throws Exception {
        try (DocumentSession session = GraphCompose.document().create()) {
            NavySidebar.create().compose(session, longCv());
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
                            .isCloseTo(Math.round(LATER_PAGE_TOP * 20), within(2L));
                    assertThat(body.get(at + 2)).describedAs("what stands under the margin").isInstanceOf(XWPFTable.class);
                    XWPFTable columns = (XWPFTable) body.get(at + 2);
                    // The sidebar ends on page 1. Its column stays on the later pages, so the jobs keep their place.
                    assertThat(columns.getRow(0).getTableCells()).describedAs("the two columns").hasSize(2);
                    assertThat(text(columns.getRow(0).getCell(0))).describedAs("the sidebar").isEmpty();
                    assertThat(text(columns.getRow(0).getCell(1))).describedAs("the main column").contains("harbouroffice");
                }
                assertThat(document.getHeaderList()).describedAs("the header that draws the navy plate behind every page")
                        .singleElement().satisfies(header -> assertThat(header._getHdrFtr().xmlText()).contains("Page background"));
            }
        }
    }

    @Test
    void theDocxAndThePptxHoldAllTheTextOfThePdfOnce() throws Exception {
        try (DocumentSession session = GraphCompose.document().create()) {
            NavySidebar.create().compose(session, longCv());
            String pdf;
            try (PDDocument document = Loader.loadPDF(session.toPdfBytes())) {
                PDFTextStripper stripper = new PDFTextStripper();
                stripper.setSortByPosition(false);
                pdf = letters(stripper.getText(document));
            }
            String name = "oliviamartinez";
            assertThat(pdf).startsWith(name + "contact");

            assertThat(pptx(session)).describedAs("the PPTX").isEqualTo(pdf);

            // Word has no layers: the name stands in its own column there, over the role, and the sidebar comes first.
            try (XWPFDocument document = docx(session)) {
                String role = "marketingmanagerresultsdriven";
                assertThat(text(document)).describedAs("the DOCX")
                        .isEqualTo(pdf.substring(name.length()).replace(role, name + role));
            }
        }
    }

    /** Three pages: seven jobs of twelve lines in place of the sample's three. */
    private static CvDocument longCv() {
        CvEntry job = CvEntry.builder("Clerk").subtitle("Harbour Office").date("2020")
                .body(String.join("\n", Collections.nCopies(12, "Kept the books."))).build();
        CvDocument sample = NavySidebarFixtures.canonicalCv();
        return new CvDocument(sample.identity(), sample.placements().stream()
                .map(placement -> placement.section().title().equalsIgnoreCase("Experience")
                        ? new CvDocument.Placement(placement.slot(), new EntriesSection("Experience", Collections.nCopies(7, job)))
                        : placement).toList());
    }

}
