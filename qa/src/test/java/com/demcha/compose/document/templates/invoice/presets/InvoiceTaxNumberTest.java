package com.demcha.compose.document.templates.invoice.presets;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.templates.data.invoice.InvoiceContactBlock;
import com.demcha.compose.document.templates.data.invoice.InvoiceRecipient;
import com.demcha.compose.document.templates.data.invoice.StructuredInvoiceData;
import com.demcha.compose.document.templates.data.invoice.StructuredInvoiceDocumentSpec;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The invoices that used to leave out a party's tax or company number print it with its label, and
 * print nothing in its place when the author gives none.
 */
class InvoiceTaxNumberTest {

    private static final Path RENDERS = Path.of("target", "visual-tests", "invoice-tax-numbers");

    static Stream<Arguments> presets() {
        return Stream.of(
                Arguments.of("consulting", (Preset) (session, data) -> ConsultingInvoice.create()
                        .compose(session, StructuredInvoiceDocumentSpec.from(data)),
                        ConsultingInvoiceFixtures.canonicalInvoice().invoice()),
                Arguments.of("luma-studio", (Preset) (session, data) -> LumaStudioInvoice.create()
                        .compose(session, StructuredInvoiceDocumentSpec.from(data)),
                        LumaStudioInvoiceFixtures.canonicalInvoice().invoice()),
                Arguments.of("merchant", (Preset) (session, data) -> MerchantInvoice.create().compose(session, data),
                        MerchantInvoiceFixtures.invoice()),
                Arguments.of("metered", (Preset) (session, data) -> MeteredInvoice.create().compose(session, data),
                        MeteredInvoiceFixtures.invoice()),
                Arguments.of("platform", (Preset) (session, data) -> PlatformInvoice.create().compose(session, data),
                        PlatformInvoiceFixtures.invoice()),
                Arguments.of("subscription", (Preset) (session, data) -> SubscriptionInvoice.create().compose(session, data),
                        SubscriptionInvoiceFixtures.invoice()),
                Arguments.of("workspace", (Preset) (session, data) -> WorkspaceInvoice.create().compose(session, data),
                        WorkspaceInvoiceFixtures.canonicalInvoice()),
                Arguments.of("obsidian", (Preset) (session, data) -> ObsidianInvoice.create().compose(session, data),
                        ObsidianInvoiceFixtures.invoice()),
                Arguments.of("payments", (Preset) (session, data) -> PaymentsInvoice.create().compose(session, data),
                        PaymentsInvoiceFixtures.canonicalInvoice()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("presets")
    void bothPartiesNumbersArePrintedWithTheirLabels(String name, Preset preset, StructuredInvoiceData sample)
            throws Exception {
        String text = text(name, preset, with(sample, "Company No.", "12578934", "VAT", "GB 412 8830 27",
                "VAT ID", "GB 987 6543 21"));

        assertThat(text).contains("Company No. 12578934", "VAT GB 412 8830 27", "VAT ID GB 987 6543 21");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("presets")
    void aNumberWithoutALabelIsPrintedAlone(String name, Preset preset, StructuredInvoiceData sample) throws Exception {
        String text = text(name + "-no-labels", preset, with(sample, "", "", "", "GB 412 8830 27", "", "GB 987 6543 21"));

        assertThat(text.lines().map(String::strip)).anyMatch(line -> line.contains("GB 412 8830 27"))
                .anyMatch(line -> line.contains("GB 987 6543 21"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("presets")
    void aLabelWithoutANumberIsNotPrinted(String name, Preset preset, StructuredInvoiceData sample) throws Exception {
        String text = text(name + "-no-numbers", preset, with(sample, "", "", "", "", "Customer VAT", ""));

        assertThat(text).doesNotContain("Customer VAT");
    }

    @Test
    void theClassicInvoicePrintsBothTaxIds() throws Exception {
        try (DocumentSession session = GraphCompose.document()
                .margin(DocumentInsets.of(ClassicInvoice.RECOMMENDED_MARGIN)).create()) {
            ClassicInvoice.create().compose(session, InvoicePresetFixtures.canonicalInvoice());

            assertThat(textOf("classic", session)).contains("Tax ID GB-99887766", "Tax ID NW-2026-01");
        }
    }

    private static String text(String name, Preset preset, StructuredInvoiceData data) throws Exception {
        try (DocumentSession session = GraphCompose.document().create()) {
            preset.compose(session, data);
            return textOf(name, session);
        }
    }

    private static String textOf(String name, DocumentSession session) throws Exception {
        byte[] pdf = session.toPdfBytes();
        Files.createDirectories(RENDERS);
        Files.write(RENDERS.resolve(name + ".pdf"), pdf);
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            return stripper.getText(document).replaceAll("[ \\u00a0]+", " ");
        }
    }

    private static StructuredInvoiceData with(StructuredInvoiceData data, String label, String number,
                                              String taxLabel, String taxNumber,
                                              String customerLabel, String customerNumber) {
        InvoiceContactBlock supplier = data.supplier();
        return new StructuredInvoiceData(data.brand(),
                new InvoiceContactBlock(supplier.legalName(), supplier.addressLines(), supplier.phone(),
                        supplier.email(), supplier.website(), label, number, taxLabel, taxNumber,
                        supplier.legalFootnote()),
                data.masthead(), registered(data.billTo(), customerLabel, customerNumber), data.shipTo(),
                data.summary(), data.serviceLines(), data.totals(), data.payment(), data.notes(), data.currencyCode());
    }

    private static InvoiceRecipient registered(InvoiceRecipient party, String label, String number) {
        return new InvoiceRecipient(party.heading(), party.name(), party.subline(), party.addressLines(),
                party.emailLabel(), party.email(), label, number);
    }

    private interface Preset {
        void compose(DocumentSession session, StructuredInvoiceData data) throws Exception;
    }
}
