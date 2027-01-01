package com.demcha.compose.document.templates.invoice.presets;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentPageSize;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.templates.api.DocumentTemplate;
import com.demcha.compose.document.templates.data.invoice.InvoiceData;
import com.demcha.compose.document.templates.data.invoice.InvoiceDocumentSpec;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The customer's or project's reference, in the two invoices of ready-made texts. */
class InvoiceReferenceTest {

    @Test
    void classicPrintsTheReferenceWhereThereIsOne() throws Exception {
        assertThat(text(ClassicInvoice.create(), ClassicInvoice.RECOMMENDED_MARGIN, "PO-7892")).contains("Reference PO-7892");
        assertThat(text(ClassicInvoice.create(), ClassicInvoice.RECOMMENDED_MARGIN, "")).doesNotContain("Reference");
    }

    @Test
    void modernPrintsTheReferenceWhereThereIsOne() throws Exception {
        assertThat(text(ModernInvoice.create(), ModernInvoice.RECOMMENDED_MARGIN, "PO-7892")).contains("Reference PO-7892");
        assertThat(text(ModernInvoice.create(), ModernInvoice.RECOMMENDED_MARGIN, "")).doesNotContain("Reference");
    }

    private static String text(DocumentTemplate<InvoiceDocumentSpec> template, double margin, String reference)
            throws Exception {
        InvoiceDocumentSpec spec = InvoiceDocumentSpec.from(InvoiceData.builder()
                .invoiceNumber("GC-2026-002")
                .reference(reference)
                .fromParty(from -> from.name("Kestrel Business"))
                .billToParty(to -> to.name("Northline Consulting"))
                .build());
        float m = (float) margin;
        try (DocumentSession session = GraphCompose.document().pageSize(DocumentPageSize.A4).margin(m, m, m, m).create()) {
            template.compose(session, spec);
            try (PDDocument document = Loader.loadPDF(session.toPdfBytes())) {
                return new PDFTextStripper().getText(document);
            }
        }
    }
}
