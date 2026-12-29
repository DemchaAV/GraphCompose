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
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Which row of the totals confirms the taxes of lines without a rate: one labelled as the tax column is, where neither
 * label goes on after the other with a word that may make it something else. And what a rate and a currency code come
 * to where they are written oddly.
 *
 * <p>Every invoice drawn here has the same two lines, 100.00 charged at 120.00 and 50.00 at 60.00, and nothing else on
 * the page is 20.00 or 10.00. What the taxes have to be, whatever the labels, is asked by {@code InvoiceMoneyTest}. The
 * labels there carry marks, so they cannot be shorter than the column's, nor empty, and no word may follow the tax.</p>
 */
class ObsidianInvoiceTaxTest {

    private static final String FIRST_TAX = "£20.00";
    private static final String SECOND_TAX = "£10.00";

    @ParameterizedTest(name = "column \"{0}\", row \"{1}\"")
    @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, value = {
            "VAT|VAT",
            "VAT (20%)|VAT",
            "VAT|VAT (20%)",
            "Vat|VAT 20%",
            "MWST. 20 %|MwSt.",
            "VAT |  VAT (20%)"})
    void aRowWhoseLabelOpensWithTheColumnsOrTheOtherWayRoundConfirmsTheTaxes(String column, String row) throws Exception {
        assertThat(textOf(column, row(row, "30.00"))).contains(FIRST_TAX).contains(SECOND_TAX);
    }

    @ParameterizedTest(name = "column \"{0}\", row \"{1}\"")
    @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, value = {
            "''|VAT",
            "VAT|''",
            "''|''",
            "' '|VAT",
            "VAT|' '",
            "VAT rate|VAT (20%)",
            "VAT|Sales tax",
            "VAT|Total VAT"})
    void anEmptyLabelAndAnotherOneConfirmNothing(String column, String row) throws Exception {
        assertThat(textOf(column, row(row, "30.00"))).contains("£120.00").contains("£60.00")
                .doesNotContain(FIRST_TAX).doesNotContain(SECOND_TAX);
    }

    /** The rate may be worded, and the currency or a reference may stand beside it. The row is the tax all the same. */
    @ParameterizedTest(name = "column \"{0}\", row \"{1}\"")
    @CsvSource(delimiter = '|', value = {
            "VAT|VAT at 20%",
            "VAT|VAT @ 20 %",
            "VAT|VAT #7",
            "VAT|VAT amount",
            "VAT|VAT total (GBP)",
            "VAT amount|VAT",
            "VAT rate|VAT",
            "MwSt.|MwSt. zu 20 %",
            "VAT|VAT standard rate 20%",
            "VAT|VAT payable",
            "MwSt.|MwSt.-Betrag",
            "TVA|TVA à 20 %",
            "TVA|TVA au taux de 20 %",
            "IVA|IVA al 20%",
            "IVA|IVA del 20%",
            "НДС|НДС по ставке 20%",
            "ПДВ|ПДВ за ставкою 20%"})
    void aRowThatSaysNoMoreThanTheTaxAndItsRateConfirmsTheTaxes(String column, String row) throws Exception {
        assertThat(textOf(column, row(row, "30.00"))).contains(FIRST_TAX).contains(SECOND_TAX);
    }

    /** These open with the word for the tax and are what is taxed, or is not. Their amount is no tax. */
    @ParameterizedTest(name = "column \"{0}\", row \"{1}\"")
    @CsvSource(delimiter = '|', value = {
            "VAT|VAT exempt subtotal",
            "VAT|VAT-exempt supplies",
            "VAT|VAT (exempt)",
            "VAT|VAT 0% exempt",
            "VAT|VAT taxable amount at 20%",
            "VAT|VATable amount",
            "Tax|Taxable amount",
            "Tax|Tax-free delivery",
            "Total tax|Total"})
    void aRowThatOnlyOpensWithTheWordForTheTaxConfirmsNothing(String column, String row) throws Exception {
        assertThat(textOf(column, row(row, "30.00"))).contains("£120.00").contains("£60.00")
                .doesNotContain(FIRST_TAX).doesNotContain(SECOND_TAX);
    }

    /** Whether such a row is a tax is not known, so it is not known either what the taxes come to. */
    @ParameterizedTest(name = "\"{0}\" of {1}")
    @CsvSource(delimiter = '|', value = {
            "VAT exempt subtotal|500.00",
            "VAT on delivery 5%|5.00",
            "VAT on delivery|5.00"})
    void besideARowThatMayBeATaxOrNotTheTaxConfirmsNothing(String label, String amount) throws Exception {
        for (List<InvoiceTotalsBlock.Row> rows : List.of(
                List.of(row("VAT 20%", "30.00"), row(label, amount)),
                List.of(row(label, amount), row("VAT 20%", "30.00")))) {
            assertThat(textOf("VAT", rows.toArray(InvoiceTotalsBlock.Row[]::new))).contains("£120.00")
                    .doesNotContain(FIRST_TAX).doesNotContain(SECOND_TAX);
        }
    }

    /** The heading of the column may say more than the name of the tax. The rows are held to the name. */
    @ParameterizedTest(name = "column \"{0}\"")
    @ValueSource(strings = {"VAT amount", "VAT rate", "VAT (GBP)", "VAT (20%)"})
    void aRowThatMayBeATaxOrNotIsSeenUnderALongerHeadingToo(String column) throws Exception {
        assertThat(textOf(column, row("VAT", "30.00"))).contains(FIRST_TAX).contains(SECOND_TAX);
        assertThat(textOf(column, row("VAT", "30.00"), row("VAT on delivery", "5.00"))).contains("£120.00")
                .doesNotContain(FIRST_TAX).doesNotContain(SECOND_TAX);
    }

    @ParameterizedTest(name = "\"{0}\"")
    @ValueSource(strings = {"TVA 0\u00A0%", "TVA à 0\u202F%", "TVA\u00A00,0 %"})
    void aNoBreakSpaceBeforeThePercentSignChangesNothing(String label) {
        List<InvoiceServiceLines.Line> lines = List.of(line("100.00", "110.00", ""));

        assertThat(ObsidianTax.cells("EUR", "TVA", lines, List.of(row(label, "10.00")))).containsExactly("");
        assertThat(ObsidianTax.cells("EUR", "TVA", lines, List.of(row(label.replaceFirst("0", "10"), "10.00"))))
                .singleElement().asString().contains("10.00");
    }

    @Test
    void anAmountAtZeroPercentIsNoTax() throws Exception {
        assertThat(textOf("VAT", row("VAT 0%", "30.00"))).contains("£120.00")
                .doesNotContain(FIRST_TAX).doesNotContain(SECOND_TAX);
        assertThat(textOf("VAT", row("VAT 0%", "500.00"), row("VAT 20%", "30.00")))
                .contains(FIRST_TAX).contains(SECOND_TAX);
        assertThat(ObsidianTax.cells("GBP", "VAT", List.of(line("100.00", "100.00", "")),
                List.of(row("VAT 0%", "0.00")))).containsExactly("£0.00");
    }

    @Test
    void anEmptyRowBesideTheTaxIsNotAddedToIt() throws Exception {
        assertThat(textOf("VAT", row("VAT", "30.00"), row("", "7.00"))).contains(FIRST_TAX).contains(SECOND_TAX);
    }

    @ParameterizedTest(name = "rate \"{0}\"")
    @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, value = {
            " 20% |£20.00",
            "\u00A020%\u00A0|£20.00",
            "'  '|''",
            "\u00A0|''"})
    void theSpacesRoundARateSayNothing(String rate, String cell) {
        assertThat(ObsidianTax.cells("GBP", "VAT", List.of(line("100.00", "120.00", rate)), List.of()))
                .containsExactly(cell);
    }

    /** Many write a dash where there is no tax. It has no digit, so it is no number that could pass for an amount. */
    @ParameterizedTest(name = "rate \"{0}\"")
    @ValueSource(strings = {"-", "\u2014"})
    void aDashAloneIsPrintedAsItStands(String dash) {
        assertThat(ObsidianTax.cells("GBP", "VAT", List.of(line("100.00", "100.00", dash)), List.of()))
                .containsExactly(dash);
    }

    /** Alone in a column of money a number would read as an amount. */
    @ParameterizedTest(name = "rate \"{0}\"")
    @ValueSource(strings = {"20", "20.00", "0", "0.2", ".2", "30.", "1,234.50", "1 234,50", "1\u2009234,50",
            "1\u2019234.50", "-20", "+20", "\u221220", "\u201320"})
    void aNumberWithoutItsPercentSignIsNotPrinted(String number) {
        assertThat(ObsidianTax.cells("GBP", "VAT", List.of(line("100.00", "120.00", number)), List.of()))
                .containsExactly("");
    }

    /** The code XXX is for no currency, and its number of decimal places is below zero. */
    @Test
    void aCurrencyWithoutASmallestUnitIsCountedInHundredths() {
        assertThat(ObsidianTax.cells("XXX", "VAT", List.of(line("10.00", "10.50", "5%")), List.of()))
                .singleElement().asString().endsWith("0.50");
    }

    private static InvoiceServiceLines.Line line(String price, String amount, String rate) {
        return new InvoiceServiceLines.Line(1, "Setup", "", "", BigDecimal.ONE, "", new BigDecimal(price),
                new BigDecimal(amount), rate);
    }

    private static InvoiceTotalsBlock.Row row(String label, String amount) {
        return new InvoiceTotalsBlock.Row(label, new BigDecimal(amount));
    }

    private static InvoiceServiceLines.Line line(int number, String title, String price, String amount) {
        return new InvoiceServiceLines.Line(number, title, "", "", BigDecimal.ONE, "", new BigDecimal(price),
                new BigDecimal(amount));
    }

    /** The words of the sample with the two lines, this label over their taxes and these rows in its totals. */
    private static String textOf(String column, InvoiceTotalsBlock.Row... rows) throws Exception {
        StructuredInvoiceData sample = ObsidianInvoiceFixtures.invoice();
        StructuredInvoiceData data = StructuredInvoiceData.builder()
                .brand(sample.brand()).supplier(sample.supplier()).masthead(sample.masthead()).billTo(sample.billTo())
                .serviceLines(new InvoiceServiceLines(
                        new InvoiceServiceLines.Columns("#", "Description", "", "Qty", "Unit price", "Amount", column),
                        List.of(line(1, "Setup", "100.00", "120.00"), line(2, "Support", "50.00", "60.00"))))
                .totals(new InvoiceTotalsBlock(List.of(rows), "Total due", new BigDecimal("180.00")))
                .payment(sample.payment()).notes(sample.notes()).currencyCode(sample.currencyCode()).build();
        try (DocumentSession session = GraphCompose.document().create()) {
            ObsidianInvoice.create().compose(session, data);
            try (PDDocument document = Loader.loadPDF(session.toPdfBytes())) {
                return new PDFTextStripper().getText(document);
            }
        }
    }
}
