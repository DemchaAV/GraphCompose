package com.demcha.compose.document.templates.invoice.presets;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.templates.data.invoice.InvoiceContactBlock;
import com.demcha.compose.document.templates.data.invoice.InvoiceMasthead;
import com.demcha.compose.document.templates.data.invoice.InvoiceNotesBlock;
import com.demcha.compose.document.templates.data.invoice.InvoicePaymentBlock;
import com.demcha.compose.document.templates.data.invoice.InvoiceRecipient;
import com.demcha.compose.document.templates.data.invoice.StructuredInvoiceData;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** What the author says about the parties, the payment and the notes is on the page, whole and once. */
class ObsidianInvoicePartiesTest {

    private static final StructuredInvoiceData SAMPLE = ObsidianInvoiceFixtures.invoice();

    @Test
    void theDeliveryPartyHasACardOfItsOwn() throws Exception {
        Printed page = print(with(SAMPLE.supplier(), SAMPLE.billTo(), new InvoiceRecipient("Deliver to",
                "Northline Warehouse", "Goods-in desk", List.of("Unit 4", "Dock Road", "Tilbury", "Essex", "RM18 7EH"),
                "Email", "goods@northline.example", "EORI", "GB205672212000"), SAMPLE.masthead(), SAMPLE.payment(),
                SAMPLE.notes()));

        assertThat(page.lines()).containsSubsequence("Deliver to", "Northline Warehouse", "Goods-in desk", "Unit 4",
                "Dock Road", "Tilbury", "Essex", "RM18 7EH", "goods@northline.example", "EORI GB205672212000");
        assertThat(page.links()).contains("mailto:goods@northline.example");
    }

    @Test
    void aDeliveryPartyThatHasOnlyAHeadingDrawsNoCard() throws Exception {
        InvoiceRecipient headed = new InvoiceRecipient("Deliver to", "", "", List.of(), "", "");

        assertThat(print(with(SAMPLE.supplier(), SAMPLE.billTo(), headed, SAMPLE.masthead(), SAMPLE.payment(),
                SAMPLE.notes())).lines()).isEqualTo(print(SAMPLE).lines());
    }

    @Test
    void theSuppliersContactsAndLegalFootnoteAreOnItsCard() throws Exception {
        InvoiceContactBlock supplier = new InvoiceContactBlock("Kestrel Business",
                List.of("Floor 3", "7 Harbourside Walk", "Bristol", "BS1 5TY", "United Kingdom"), "+44 117 496 0100",
                "ar@kestrel.example", "www.kestrel.example", "", "", "", "", "Part of Kestrel Group");
        Printed page = print(with(supplier, SAMPLE.billTo(), null, SAMPLE.masthead(), SAMPLE.payment(), SAMPLE.notes()));

        assertThat(page.text()).contains("Floor 3", "7 Harbourside Walk", "Bristol", "BS1 5TY", "+44 117 496 0100",
                "www.kestrel.example", "Part of Kestrel Group");
        assertThat(page.links()).contains("tel:+441174960100").anyMatch(link -> link.endsWith("www.kestrel.example"));
    }

    @Test
    void everyEntryOfTheMastheadIsPrinted() throws Exception {
        List<InvoiceMasthead.Entry> entries = new ArrayList<>(SAMPLE.masthead().entries());
        IntStream.rangeClosed(1, 5).forEach(i -> entries.add(new InvoiceMasthead.Entry("Added " + i, "Value " + i, false)));
        Printed page = print(with(SAMPLE.supplier(), SAMPLE.billTo(), null,
                new InvoiceMasthead("INVOICE", entries), SAMPLE.payment(), SAMPLE.notes()));

        IntStream.rangeClosed(1, 5).forEach(i -> assertThat(page.text()).contains("Added " + i, "Value " + i));
    }

    @Test
    void aContactOfTheNotesIsPrintedOnce() throws Exception {
        InvoiceNotesBlock silent = new InvoiceNotesBlock("Notes", List.of("Thank you."), "help@kestrel.example",
                "+44 117 496 0199");
        InvoiceNotesBlock telling = new InvoiceNotesBlock("Notes",
                List.of("Write to help@kestrel.example or call +44 117 496 0199."), "help@kestrel.example",
                "+44 117 496 0199");

        for (InvoiceNotesBlock notes : List.of(silent, telling)) {
            Printed page = print(with(SAMPLE.supplier(), SAMPLE.billTo(), null, SAMPLE.masthead(), SAMPLE.payment(), notes));
            assertThat(page.text().replaceAll("\\s+", " ")).containsOnlyOnce("help@kestrel.example")
                    .containsOnlyOnce("+44 117 496 0199");
        }
    }

    @Test
    void theAccountHolderIsPrintedUnlessAFieldNamesIt() throws Exception {
        assertThat(print(withHolder("Kestrel Collections Ltd")).lines()).contains("Kestrel Collections Ltd");
        assertThat(print(withHolder("Kestrel Business")).lines()).isEqualTo(print(SAMPLE).lines());
    }

    private static StructuredInvoiceData withHolder(String holder) {
        InvoicePaymentBlock given = SAMPLE.payment();
        return with(SAMPLE.supplier(), SAMPLE.billTo(), null, SAMPLE.masthead(), new InvoicePaymentBlock(given.heading(),
                given.fields(), given.instruction(), given.dueNotice(), given.dueNoticeEmphasis(), holder,
                given.signOff()), SAMPLE.notes());
    }

    private static StructuredInvoiceData with(InvoiceContactBlock supplier, InvoiceRecipient billTo,
                                              InvoiceRecipient shipTo, InvoiceMasthead masthead,
                                              InvoicePaymentBlock payment, InvoiceNotesBlock notes) {
        return StructuredInvoiceData.builder().brand(SAMPLE.brand()).supplier(supplier).masthead(masthead)
                .billTo(billTo).shipTo(shipTo).serviceLines(SAMPLE.serviceLines()).totals(SAMPLE.totals())
                .payment(payment).notes(notes).currencyCode(SAMPLE.currencyCode()).build();
    }

    private record Printed(String text, List<String> links) {
        List<String> lines() {
            return text.lines().map(String::strip).filter(line -> !line.isEmpty()).toList();
        }
    }

    private static Printed print(StructuredInvoiceData data) throws Exception {
        byte[] pdf;
        try (DocumentSession session = GraphCompose.document().create()) {
            ObsidianInvoice.create().compose(session, data);
            pdf = session.toPdfBytes();
        }
        try (PDDocument document = Loader.loadPDF(pdf)) {
            List<String> links = new ArrayList<>();
            for (PDPage page : document.getPages()) {
                for (PDAnnotation annotation : page.getAnnotations()) {
                    if (annotation instanceof PDAnnotationLink link && link.getAction() instanceof PDActionURI uri) {
                        links.add(uri.getURI());
                    }
                }
            }
            return new Printed(new PDFTextStripper().getText(document), links);
        }
    }
}
