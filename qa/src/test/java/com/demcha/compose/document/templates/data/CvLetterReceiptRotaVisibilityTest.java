package com.demcha.compose.document.templates.data;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;

/**
 * Every CV, cover letter, the receipt and the rota show their reader the text the author put in, but for what is listed: no
 * letter is off the page, cut, over another text, out of its cell or column, painted over, or smaller than
 * five points.
 *
 * <p>The check is that of the invoices and proposals, with its limits: {@link InvoiceProposalVisibilityTest} says what the
 * two documents of each preset are, what is asked of them and what is not seen. What is wrong is compared with
 * {@link CvLetterReceiptRotaVisibilityDecisions} both ways, and what is not printed at all with
 * {@link CvLetterReceiptRotaDecisions}. A field in a section of a CV is asked for in each section by itself.</p>
 *
 * <p>What this does not see, beside that:</p>
 * <ul>
 *   <li>a CV with more sections than its sample has, or with others;</li>
 *   <li>the days of a person in a long rota beyond those of the sample, and a third shift in one of them;</li>
 *   <li>a long group of a long rota that is not the first or the last: the ones between have as many people as the
 *       sample's;</li>
 *   <li>the address a link opens: it has to be there, and nothing is asked of the place on the page that opens it. A link
 *       whose words take two lines is two there, so in a long list it makes up for one that is lost;</li>
 *   <li>a CV with a photograph where its sample has none;</li>
 *   <li>a text in the author's bold or italic: the filled ones have no such marks, so no letter is drawn that way for them.
 *       A bracket at a text's end is kept, with what a preset draws in it, as {@link FilledDocument} says;</li>
 *   <li>the languages that SidebarPortrait takes from between the commas of a row called Languages, as its sample has them.
 *       Here each of its rows is one language, for the bracket at its end, drawn in the same two styles;</li>
 *   <li>the highlights that MintEditorial makes of the lines of an entry that begin with a dash or a star: the sample has
 *       none.</li>
 * </ul>
 */
class CvLetterReceiptRotaVisibilityTest {

    private static VisibilityReading reading;

    @BeforeAll
    static void readEveryDocument() throws IOException {
        InvoiceProposalFieldsTest.everyShippedPresetHasASample(CvLetterReceiptRotaDecisions.LISTS,
                preset -> !preset.startsWith("invoice/") && !preset.startsWith("proposal/"));
        // No loss is listed here for a case that lies in the document's other fields.
        reading = VisibilityReading.of(CvLetterReceiptRotaFieldsTest.documents().values(),
                CvLetterReceiptRotaVisibilityDecisions.LISTS, (listed, field, data) -> false,
                Runtime.getRuntime().availableProcessors());
    }

    @Test
    void theLongTextsRunOverThePage() {
        reading.theLongTextsRunOverThePage();
    }

    @Test
    void everyWordOfEveryFieldIsPrinted() {
        reading.everyWordOfEveryFieldIsPrinted();
    }

    @Test
    void theTextsAReaderDoesNotSeeRightAreTheListedOnes() {
        reading.theTextsAReaderDoesNotSeeRightAreTheListedOnes();
    }

    @Test
    void theTextsAPresetDoesNotLayOutAreTheListedOnes() {
        reading.theTextsAPresetDoesNotLayOutAreTheListedOnes();
    }

    @Test
    void theFieldsFilledInNeitherDocumentAreTheListedOnes() {
        reading.theFieldsFilledInNeitherDocumentAreTheListedOnes();
    }
}
