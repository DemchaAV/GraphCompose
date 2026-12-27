package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.backend.semantic.docx.DocxSemanticBackend;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvEntry;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageMar;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcBorders;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STBorder;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STBrType;

import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** A longer {@link Panel} CV as a DOCX: every page opens under its top margin, and a cut card has a whole frame on both. */
class PanelPagesDocxTest {

    @Test
    void aCutCardHasAWholeFrameOnEachPageAndThePageItsTopMargin() throws Exception {
        try (DocumentSession session = PanelFixtures.session()) {
            Panel.create().compose(session, longCv());
            int pages = session.layoutGraph().totalPages();
            assertThat(pages).describedAs("the premise: more than two pages").isEqualTo(3);

            try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(session.export(new DocxSemanticBackend())))) {
                CTPageMar margins = document.getDocument().getBody().getSectPr().getPgMar();
                assertThat(((BigInteger) margins.getTop()).intValue()).describedAs("the page's own top margin, in twentieths of a point")
                        .isEqualTo((int) (Panel.RECOMMENDED_MARGIN * 20));

                List<IBodyElement> body = document.getBodyElements();
                List<Integer> breaks = IntStream.range(0, body.size())
                        .filter(index -> body.get(index) instanceof XWPFParagraph paragraph && breaksThePage(paragraph)).boxed().toList();
                assertThat(breaks).describedAs("a page break for every page after the first").hasSize(pages - 1);
                CTTcBorders whole = borders(cards((XWPFTable) body.get(breaks.get(0) - 1)).get(0));
                for (int at : breaks) {
                    // Nothing stands between the break and the row, so no gap adds to the page's margin.
                    assertThat(body.get(at + 1)).describedAs("what opens the page").isInstanceOf(XWPFTable.class);
                    List<XWPFTableCell> cards = cards((XWPFTable) body.get(at + 1));
                    assertThat(cards).describedAs("the cards of the page").isNotEmpty();
                    XWPFTableCell continued = cards.get(cards.size() - 1);
                    assertThat(continued.getText()).contains("Clerk").doesNotContain("EXPERIENCE");
                    CTTcBorders frame = borders(continued);
                    assertThat(List.of(frame.getTop().getVal(), frame.getLeft().getVal(), frame.getBottom().getVal(), frame.getRight().getVal()))
                            .containsOnly(STBorder.SINGLE);
                    assertThat(frame.xmlText()).describedAs("the frame of the cut card, against a card of page 1").isEqualTo(whole.xmlText());
                }
            }
        }
    }

    /** The cells of the cards in a page's row, column by column. */
    private static List<XWPFTableCell> cards(XWPFTable row) {
        List<XWPFTableCell> cards = new ArrayList<>();
        for (XWPFTableCell column : row.getRow(0).getTableCells()) {
            column.getTables().forEach(card -> cards.add(card.getRow(0).getCell(0)));
        }
        return cards;
    }

    private static CTTcBorders borders(XWPFTableCell cell) {
        return cell.getCTTc().getTcPr().getTcBorders();
    }

    private static CvDocument longCv() {
        CvEntry job = new CvEntry("Clerk", "Harbour Office", "2020",
                String.join(" ", Collections.nCopies(9, "Kept the store of the harbour office in good order.")));
        CvDocument sample = PanelFixtures.canonicalCv();
        return new CvDocument(sample.identity(), sample.placements().stream()
                .filter(placement -> !"Projects".equals(placement.section().title()))
                .map(placement -> "Experience".equals(placement.section().title())
                        ? new CvDocument.Placement(placement.slot(), new EntriesSection("Experience", Collections.nCopies(12, job)))
                        : placement).toList());
    }

    private static boolean breaksThePage(XWPFParagraph paragraph) {
        return paragraph.getCTP().getRList().stream().flatMap(run -> run.getBrList().stream())
                .anyMatch(each -> each.getType() == STBrType.PAGE);
    }
}
