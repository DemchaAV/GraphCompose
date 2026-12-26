package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.invoice.StructuredInvoiceData;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static com.demcha.compose.document.templates.data.PresetReading.NOT_IN_THE_NOTES;
import static com.demcha.compose.document.templates.data.PresetReading.NOT_IN_THE_NOTICE;

/**
 * Every invoice and proposal shows its reader the text the author put in, but for what is listed: no letter is off the
 * page, cut, over another text, out of its cell or column, painted over, or smaller than five
 * points.
 *
 * <p>The presets come from the scan of the shipped sources. Each draws two documents, with its fields filled: one with
 * texts about as long as the sample's, one with texts of several lines and lists that run over the page
 * ({@link FilledDocument}). {@link VisibleText} asks every letter of them, the preset's own words too, whether a reader
 * sees it. What is wrong is named by the field, whose word the letters are part of, and compared with
 * {@link InvoiceProposalVisibilityDecisions} both ways: a fault that is not listed fails, and so does a listed one that
 * is mended or has become another.</p>
 *
 * <p>What is not filled is listed. A field the preset does not lay out the document with is held against the list of
 * refusals, both ways too, and an ordinary one with the number of its words that are laid out after all. One that
 * {@link InvoiceProposalDecisions} already lists as not printed, or that takes the name of an icon, is not filled
 * and keeps the sample's value. So does a value of one to four letters in the ordinary document, where a word would not
 * be about as long; if the preset refuses the long text for it as well, the field is filled in neither, and there is a
 * list of those, both ways again.</p>
 *
 * <p>Of a field that is filled every word has to be printed in every row, unless {@link InvoiceProposalDecisions} lists
 * the loss for just such a document: one with a logo, or one whose notes or due notice do not say the address or the
 * phone number. Where it lists that the rows after the third are lost, the first three have to be there, and no more.</p>
 *
 * <p>What this does not see, besides what {@link VisibleText} says of itself:</p>
 * <ul>
 *   <li>a refused text, or a list of so many rows: the document has the shorter one instead, and nothing is known of
 *       the longer;</li>
 *   <li>whether a field that is not filled is printed at all, and whose fault it is where its letters are wrong. They
 *       are the sample's, and are looked at like all others, but a fault goes under the name of a field in the same text
 *       or, where there is none, under the text itself in quotation marks;</li>
 *   <li>texts of a length between the two. A field that is right with one word and with eight may be wrong with
 *       three;</li>
 *   <li>the sample as it is: only the two filled documents are looked at;</li>
 *   <li>which row of a list a text is in, or how many of its letters are wrong: the field is listed once;</li>
 *   <li>a second fault of the same kind in a listed field;</li>
 *   <li>a document with fields left empty, or without a logo where the sample has one;</li>
 *   <li>a payment notice with a part that is set apart. The part is not filled and the notice is, so in Consulting,
 *       LumaStudio, Obsidian and Subscription the notice does not say it;</li>
 *   <li>a word that is lost in one place, where the preset prints the field in another too;</li>
 *   <li>a word of the preset's own that is no longer drawn, {@code BILL TO} for one: only what is on the page is
 *       looked at. {@link OwnContentTest} lists those words, and fails when one is gone from the sample;</li>
 *   <li>whether an ordinary document is one an author would write. A field the sample leaves empty has a word too, so
 *       ObsidianInvoice's {@code brand.monogramBottom} is cut there by a disc made for a letter or two;</li>
 *   <li>whose fault it is where the preset sets words of its own between two fields: they count to the field before
 *       them.</li>
 * </ul>
 */
class InvoiceProposalVisibilityTest {

    private static VisibilityReading reading;

    @BeforeAll
    static void readEveryDocument() throws IOException {
        InvoiceProposalFieldsTest.everyShippedPresetHasASample(InvoiceProposalDecisions.LISTS,
                preset -> preset.startsWith("invoice/") || preset.startsWith("proposal/"));
        reading = VisibilityReading.of(InvoiceProposalDecisions.SAMPLES.entrySet().stream()
                        .map(sample -> PresetDocument.of(sample.getKey(), sample.getValue())).toList(),
                InvoiceProposalVisibilityDecisions.LISTS, InvoiceProposalVisibilityTest::isTheCase,
                Runtime.getRuntime().availableProcessors());
    }

    /** Whether the case a loss is listed for is the document's. One that is not known here is not. */
    private static boolean isTheCase(String listed, String field, Object data) {
        return switch (listed) {
            case " [with a logo]" -> ((StructuredInvoiceData) data).brand().hasLogo();
            case NOT_IN_THE_NOTICE ->
                    !((StructuredInvoiceData) data).payment().dueNotice().contains(valueOf(field, data));
            case NOT_IN_THE_NOTES -> ((StructuredInvoiceData) data).notes().paragraphs().stream()
                    .noneMatch(paragraph -> paragraph.contains(valueOf(field, data)));
            default -> false;
        };
    }

    private static String valueOf(String field, Object data) {
        return RecordFields.get(data, RecordFields.field(data, field)).toString();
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
