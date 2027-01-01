package com.demcha.compose.document.templates.invoice.presets;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.templates.data.invoice.InvoiceServiceLines;
import com.demcha.compose.document.templates.data.invoice.InvoiceTotalsBlock;
import com.demcha.compose.document.templates.data.invoice.StructuredInvoiceData;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An amount of the author's keeps its decimal places, and has two at least, or those of the currency's smallest unit where
 * it has more. The tax the sheet works out has those of the currency, so the tax of a line and the tax in the totals are the
 * same figure and look the same.
 */
class ObsidianInvoiceCurrencyTest {

    @ParameterizedTest(name = "{1} {0}")
    @CsvSource(delimiter = '|', value = {
            "GBP|1234.5|£1,234.50",
            "EUR|1234.5|€1,234.50",
            "JPY|1234|¥1,234.00",
            "KWD|1234.5|KWD1,234.500",
            "BHD|0.005|BHD0.005",
            "OMR|0.030|OMR0.030",
            "ZZZ|1.5|ZZZ1.50",
            "''|1.5|1.50"})
    void anAmountHasThePlacesOfItsCurrencyAndTwoAtLeast(String code, BigDecimal amount, String printed) {
        assertThat(ObsidianText.money(code, amount)).isEqualTo(printed);
    }

    @ParameterizedTest(name = "{1} {0}")
    @CsvSource(delimiter = '|', value = {
            "GBP|0.125|£0.125",
            "GBP|0.135|£0.135",
            "GBP|0.1249|£0.1249",
            "GBP|-0.125|£-0.125",
            "KWD|0.0005|KWD0.0005",
            "KWD|0.00049|KWD0.00049"})
    void anAmountOfTheAuthorsIsNotRounded(String code, BigDecimal amount, String printed) {
        assertThat(ObsidianText.money(code, amount)).isEqualTo(printed);
    }

    /** One line of 0.025 at 20%: the tax is under one hundredth, and the totals said KWD0.00 beside it. */
    @ParameterizedTest(name = "{0}")
    @CsvSource({"KWD", "BHD", "OMR"})
    void theTaxOfTheLineAndTheTaxInTheTotalsAreOneFigure(String code) throws Exception {
        String text = textOf(code, "0.025", "0.030", "0.005");

        assertThat(text.split(code + "0\\.005", -1)).as("the tax, in the line and in the totals").hasSize(3);
        assertThat(text).contains(code + "0.025").contains(code + "0.030");
    }

    @Test
    void theYenKeepsItsTwoPlacesInEveryFigure() throws Exception {
        assertThat(textOf("JPY", "1000", "1200", "200").split("¥200\\.00", -1)).hasSize(3);
    }

    /** The third decimal has its own room: what stood on one line with two decimals does so with three. */
    @ParameterizedTest(name = "{0}")
    @CsvSource({"KWD", "BHD", "OMR"})
    void largeFiguresStayWholeWithThreePlaces(String code) throws Exception {
        assertThat(textOf(code, "888888.888", "1.000", "0.200")).as("the price").contains(code + "888,888.888");
        assertThat(textOf(code, "888888.888", "888888.888", "0.200")).as("the tax").contains(code + "177,777.778");
        assertThat(textOf(code, "1.000", "888888.888", "0.200").split(code + "888,888\\.888", -1))
                .as("the amount of the line and the total").hasSize(3);
    }

    /** A fraction of a yen is the author's figure. Only the tax the sheet works out is a whole yen. */
    @Test
    void aFractionOfAYenIsPrintedAsGiven() {
        assertThat(ObsidianText.money("JPY", new BigDecimal("0.5"))).isEqualTo("¥0.50");
    }

    /** The words of the sample with one line at 20% in this currency, and its tax and its total in the totals. */
    private static String textOf(String code, String price, String amount, String tax) throws Exception {
        StructuredInvoiceData sample = ObsidianInvoiceFixtures.invoice();
        StructuredInvoiceData data = StructuredInvoiceData.builder()
                .brand(sample.brand()).supplier(sample.supplier()).masthead(sample.masthead()).billTo(sample.billTo())
                .serviceLines(new InvoiceServiceLines(
                        new InvoiceServiceLines.Columns("#", "Description", "", "Qty", "Unit price", "Amount", "VAT"),
                        List.of(new InvoiceServiceLines.Line(1, "Setup", "", "", BigDecimal.ONE, "",
                                new BigDecimal(price), new BigDecimal(amount), "20%"))))
                .totals(new InvoiceTotalsBlock(List.of(new InvoiceTotalsBlock.Row("VAT", new BigDecimal(tax))),
                        "Total due", new BigDecimal(amount)))
                .payment(sample.payment()).notes(sample.notes()).currencyCode(code).build();
        try (DocumentSession session = GraphCompose.document().create()) {
            ObsidianInvoice.create().compose(session, data);
            try (PDDocument document = Loader.loadPDF(session.toPdfBytes())) {
                return new PDFTextStripper().getText(document);
            }
        }
    }
}
