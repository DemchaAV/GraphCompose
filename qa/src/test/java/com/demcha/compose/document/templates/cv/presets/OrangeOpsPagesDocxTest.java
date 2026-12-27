package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.backend.semantic.docx.DocxSemanticBackend;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvEntry;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSpacing;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STBrType;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STLineSpacingRule;

import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;

import static com.demcha.compose.document.templates.cv.presets.OrangeOpsStyles.LATER_PAGE_TOP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * A later page of a longer {@link OrangeOps} CV keeps its top margin in the DOCX too.
 *
 * <p>Word leaves out the space before the first paragraph of a page it was sent to by a page break. So the margin has to
 * stand there as something else: here it is a line, as thin as a line can be, and the space after it.</p>
 */
class OrangeOpsPagesDocxTest {

    @Test
    void theTopMarginOfALaterPageIsNotSpaceBeforeItsFirstParagraph() throws Exception {
        try (DocumentSession session = GraphCompose.document().create()) {
            OrangeOpsTestFont.register(session);
            OrangeOps.create().compose(session, longCv());
            int pages = session.layoutGraph().totalPages();
            assertThat(pages).describedAs("the premise: more than two pages").isEqualTo(3);

            try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(session.export(new DocxSemanticBackend())))) {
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
                }
            }
        }
    }

    private static CvDocument longCv() {
        CvEntry job = CvEntry.builder("Clerk").subtitle("Harbour Office").date("2020")
                .body(String.join("\n", Collections.nCopies(12, "Kept the books."))).build();
        CvDocument sample = OrangeOpsFixtures.canonicalCv();
        return new CvDocument(sample.identity(), sample.placements().stream()
                .map(placement -> "WORK EXPERIENCE".equals(placement.section().title())
                        ? new CvDocument.Placement(placement.slot(), new EntriesSection("WORK EXPERIENCE", Collections.nCopies(8, job)))
                        : placement).toList());
    }

    private static boolean breaksThePage(XWPFParagraph paragraph) {
        return paragraph.getCTP().getRList().stream().flatMap(run -> run.getBrList().stream())
                .anyMatch(each -> each.getType() == STBrType.PAGE);
    }

    private static long twips(Object value) {
        return value == null ? 0 : ((BigInteger) value).longValue();
    }
}
