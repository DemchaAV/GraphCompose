package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.InvoiceMoneyCase.Asks;
import com.demcha.compose.document.templates.data.InvoiceMoneyCase.Figure;
import com.demcha.compose.document.templates.data.InvoiceMoneyCase.Taxed;
import com.demcha.compose.document.templates.data.InvoiceMoneyReading.Figured;
import com.demcha.compose.document.templates.data.InvoiceMoneyReading.State;
import com.demcha.compose.document.templates.data.PrintedInvoice.Piece;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What the reading of an invoice's figures takes for right and for wrong, and the rule of a line's tax. */
class InvoiceMoneyReadingTest {

    @ParameterizedTest(name = "\"{0}\" for {1} {2}")
    @CsvSource(delimiter = '|', value = {
            "1,234,567.89 | 1234567.89 | GBP",
            "£1,234,567.89 | 1234567.89 | GBP",
            "GBP 1,234,567.89 | 1234567.89 | GBP",
            "1234.50 | 1234.5 | GBP",
            "£-180.00 | -180 | GBP",
            "-£180.00 | -180 | GBP",
            "GBP -180.00 | -180.00 | GBP",
            "\u2212180.00 | -180.00 | GBP",
            "0.0035 | 0.0035 | GBP",
            "0.00 | 0 | GBP",
            "¥1,000.00 | 1000 | JPY",
            "KWD10.500 | 10.5 | KWD",
            "ZZZ 5.00 | 5 | ZZZ",
            "5.00 | 5 | ''"})
    void anAmountIsRight(String says, String given, String code) {
        assertThat(money(says, given, code).state()).isEqualTo(State.RIGHT);
    }

    @ParameterizedTest(name = "\"{0}\" for {1} {2}")
    @CsvSource(delimiter = '|', value = {
            "0.00 | 0.0035 | GBP | 0.00",
            "12.50 | 12.500 | GBP | 12.50",
            "12.5 | 12.5 | GBP | 12.5",
            "12.500 | 12.50 | GBP | 12.500",
            "KWD 10.50 | 10.5 | KWD | 10.50",
            "£180.00 | -180.00 | GBP | 180.00",
            "- 180.00 | -180.00 | GBP | - 180.00",
            "- GBP 180.00 | -180.00 | GBP | - GBP 180.00",
            "-GBP 180.00 | -180.00 | GBP | -GBP 180.00",
            "-£-180.00 | -180.00 | GBP | -£-180.00",
            "-£180.00 | 180.00 | GBP | -180.00",
            "GBP -180.00 | 180.00 | GBP | -180.00",
            "-£0.00 | 0 | GBP | -0.00",
            "£-0.00 | 0.00 | GBP | -0.00",
            "£1,234,567. / 89 | 1234567.89 | GBP | 1,234,567. / 89",
            "GBP / 1,234,567.89 | 1234567.89 | GBP | GBP / 1,234,567.89",
            "£1,23,456.00 | 123456.00 | GBP | 1,23,456.00",
            "$5.00 | 5.00 | GBP | $5.00",
            "£5.00 | 5.00 | '' | £5.00",
            "'' | 5.00 | GBP | ''",
            "5.00 6.00 | 5.00 | GBP | 5.00 6.00"})
    void anAmountIsWrongAndIsQuotedWithoutACurrencyThatStandsWhereItShould(String says, String given, String code, String quoted) {
        assertThat(money(says, given, code)).isEqualTo(new Figured(State.WRONG, quoted));
    }

    @Test
    void aQuantityNeedsItsValueAndMayHaveItsUnitBesideItOrUnderIt() {
        assertThat(quantity("730", "730.00", "").state()).isEqualTo(State.RIGHT);
        assertThat(quantity("730.00 hrs", "730", "hrs").state()).isEqualTo(State.RIGHT);
        assertThat(quantity("2.00 / hrs", "2", "hrs").state()).isEqualTo(State.RIGHT);
        assertThat(quantity("-1", "-1", "").state()).isEqualTo(State.RIGHT);

        assertThat(quantity("3.38 hrs", "3.377", "hrs")).isEqualTo(new Figured(State.WRONG, "3.38"));
        assertThat(quantity("12345. / 67 / hrs", "12345.67", "hrs")).isEqualTo(new Figured(State.WRONG, "12345. / 67"));
        assertThat(quantity("£2", "2", "").state()).isEqualTo(State.WRONG);
        assertThat(quantity("2 days", "2", "hrs").state()).isEqualTo(State.WRONG);
        assertThat(quantity("—", "0", "").state()).isEqualTo(State.WRONG);
        assertThat(quantity("-0", "0", "").state()).isEqualTo(State.WRONG);
    }

    @Test
    void aCurrencyIsNamedByItsCodeOrByASignThatIsItsOwn() {
        assertThat(currency("Total £5.00", "GBP").state()).isEqualTo(State.RIGHT);
        assertThat(currency("Total USD 5.00", "USD").state()).isEqualTo(State.RIGHT);
        assertThat(currency("Total $5.00 Amount (USD)", "USD").state()).isEqualTo(State.RIGHT);

        assertThat(currency("Total $5.00", "USD")).isEqualTo(new Figured(State.WRONG, "$"));
        assertThat(currency("Total ¥5.00", "JPY")).isEqualTo(new Figured(State.WRONG, "¥"));
        assertThat(currency("Total 5.00", "KWD")).isEqualTo(new Figured(State.WRONG, ""));
    }

    @Test
    void aCurrencysCodeIsAWordAndNotAPartOfOne() {
        assertThat(currency("TotalKWD5.00", "KWD").state()).isEqualTo(State.WRONG);
        assertThat(currency("KWDX 5.00", "KWD").state()).isEqualTo(State.WRONG);
        assertThat(currency("KWD5.00", "KWD").state()).isEqualTo(State.RIGHT);
        assertThat(currency("Amount (KWD)", "KWD").state()).isEqualTo(State.RIGHT);
        assertThat(currency("CAUSD $5.00", "USD")).isEqualTo(new Figured(State.WRONG, "$"));
    }

    @Test
    void aPageMayNotNameACurrencyTheAuthorDidNot() {
        assertThat(InvoiceMoneyReading.currency("CAD Account, Total 5.00", "CAD Account", "").state()).isEqualTo(State.RIGHT);
        assertThat(InvoiceMoneyReading.currency("Total GBP5.00", "Total", "")).isEqualTo(new Figured(State.WRONG, "GBP"));
        assertThat(InvoiceMoneyReading.currency("Total $5.00", "Total", "")).isEqualTo(new Figured(State.WRONG, "$"));

        assertThat(currency("Amount (GBP) 5.00 Total USD 5.00", "USD")).isEqualTo(new Figured(State.WRONG, "GBP"));
        assertThat(currency("Amount (\u20B9) 5.00 Total USD 5.00", "USD")).isEqualTo(new Figured(State.WRONG, "\u20B9"));
        assertThat(InvoiceMoneyReading.currency("GBP account, Total USD 5.00", "GBP account", "USD").state())
                .isEqualTo(State.RIGHT);
    }

    @Test
    void aRefusalIsByNameWhereItNamesTheFigureTooLargeForItsPlace() {
        assertThat(refusal("serviceLines.lines[0].amount does not fit", Figure.AMOUNT)).isEqualTo(State.REFUSED_BY_NAME);
        assertThat(refusal("serviceLines.lines[].amount does not fit", Figure.AMOUNT)).isEqualTo(State.REFUSED_BY_NAME);
        assertThat(refusal("totals.rows[0].amount does not fit", Figure.ROW)).isEqualTo(State.REFUSED_BY_NAME);
        assertThat(refusal("totals.totalAmount does not fit", Figure.TOTAL)).isEqualTo(State.REFUSED_BY_NAME);
        assertThat(refusal("serviceLines.lines[0].amount does not fit", Figure.PRICE, Figure.AMOUNT))
                .describedAs("one of two large figures").isEqualTo(State.REFUSED_BY_NAME);
    }

    @Test
    void aRefusalIsNotByNameWhereItNamesNoFieldOrOneThatIsNotTheReason() {
        assertThat(refusal("Fixed column 3 is too narrow for the amount", Figure.AMOUNT)).isEqualTo(State.REFUSED);
        assertThat(refusal("serviceLines.lines[0].unitPrice does not fit", Figure.AMOUNT)).isEqualTo(State.REFUSED);
        assertThat(refusal("serviceLines.lines[1].amount does not fit", Figure.AMOUNT))
                .describedAs("another line than the one with the large amount").isEqualTo(State.REFUSED);
        assertThat(refusal("serviceLines.lines[0].amount or totals.totalAmount does not fit", Figure.AMOUNT))
                .describedAs("two figures").isEqualTo(State.REFUSED);
        assertThat(refusal("serviceLines.lines[0].quantity and serviceLines.lines[0].unit do not fit", Figure.QUANTITY))
                .describedAs("a figure and another field").isEqualTo(State.REFUSED);
        assertThat(refusal("totals.totalAmount and payment.method do not fit", Figure.TOTAL))
                .describedAs("a figure and a field of another part").isEqualTo(State.REFUSED);
    }

    @Test
    void anInvoiceWithoutALargeFigureIsNeverRefusedByName() {
        for (Figure figure : Figure.values()) {
            assertThat(refusal(figure.field + " does not fit")).isEqualTo(State.REFUSED);
        }

        List<InvoiceMoneyCase> large = InvoiceMoneyCase.all().stream().filter(one -> !one.mayNotFit().isEmpty()).toList();
        assertThat(large).filteredOn(one -> one.asks() == Asks.FIGURES).hasSize(20).allMatch(one -> one.mayNotFit().stream()
                .allMatch(figure -> one.name().matches(Pattern.quote(figure.called) + " -?\\d{4,}\\.\\d+.*")));
        assertThat(large).filteredOn(one -> one.asks() != Asks.FIGURES).extracting(InvoiceMoneyCase::name).containsExactly(
                "12,345.67 of it at 20%", "1,234,567.89 of it at 20%", "999,999,999.99 of it at 20%");
    }

    @Test
    void aFigureIsFoundByTheLabelItStandsBeside() {
        PrintedInvoice page = new PrintedInvoice(List.of(
                piece(300, 100, "2"), piece(400, 106, "9.00"), piece(500, 100, "18.00"), piece(50, 100, "LINE1"),
                piece(50, 130, "LINE2"), piece(300, 130, "3"), piece(400, 125, "1,234."), piece(410, 135, "50"),
                piece(20, 131, "7"), piece(300, 200, "far below")));
        List<String> labels = List.of("LINE1", "LINE2");

        assertThat(page.beside("LINE1", labels)).containsExactly("2", "9.00", "18.00");
        assertThat(page.beside("LINE2", labels)).containsExactly("3", "1,234. / 50");
        assertThatThrownBy(() -> page.beside("LINE3", labels)).hasMessageContaining("LINE3 is printed 0 times");
        assertThatThrownBy(() -> page.beside("LINE", labels)).hasMessageContaining("LINE is printed 2 times");
    }

    @Test
    void theSampleSaysNothingOfItsOwnCurrencyInACase() {
        for (String preset : List.of("invoice/LumaStudioInvoice", "invoice/WorkspaceInvoice")) {
            Object sample = PresetDocument.of(preset, InvoiceProposalDecisions.SAMPLES.get(preset)).data();
            InvoiceMoneyCase kronor = InvoiceMoneyCase.all().stream().filter(one -> one.code().equals("SEK")).findFirst()
                    .orElseThrow();
            Object data = kronor.in(sample);

            assertThat(sample.toString()).containsAnyOf("value=GBP", "value=USD");
            assertThat(data.toString()).doesNotContain("GBP", "USD").contains("currencyCode=SEK");

            Object unnamed = RecordFields.with(sample, RecordFields.field(sample, "currencyCode"), "");
            assertThat(kronor.in(unnamed).toString()).describedAs("a sample without a currency keeps its entries")
                    .containsAnyOf("value=GBP", "value=USD");
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("taxed")
    void theTaxOfALineIsWhatTheAuthorsDataConfirms(String name, Taxed taxed) {
        InvoiceMoneyCase invoice = taxed.invoice();

        assertThat(LineTax.of(invoice.code(), InvoiceMoneyCase.TAX_COLUMN, invoice.lines(), invoice.rows()))
                .extracting(LineTax::toString).isEqualTo(taxed.taxes());
    }

    static List<Object[]> taxed() {
        return InvoiceMoneyCase.TAXED.stream().map(taxed -> new Object[] {taxed.invoice().name(), taxed}).toList();
    }

    @Test
    void aCurrencysSmallestUnitComesFromTheCurrency() {
        assertThat(LineTax.places("JPY")).isZero();
        assertThat(LineTax.places("GBP")).isEqualTo(2);
        assertThat(LineTax.places("KWD")).isEqualTo(3);
        assertThat(LineTax.places("")).isEqualTo(2);
        assertThat(LineTax.places(InvoiceMoneyCase.UNKNOWN_CODE)).isEqualTo(2);
        assertThat(LineTax.places("XXX")).describedAs("a code that stands for no currency").isEqualTo(2);
    }

    @Test
    void anAmountThatGoesThroughADoubleIsFoundInTheSources(@TempDir Path sources) throws IOException {
        Files.writeString(sources.resolve("Exact.java"), "double width = 2.0;\nformat.format(line.amount());\n");
        assertThat(InvoiceMoneyTest.doublesIn(sources)).isEmpty();

        Files.writeString(sources.resolve("Loose.java"), """
                double amount = line.amount().doubleValue();
                double price = Double.parseDouble(text);
                lines.stream().map(Double::valueOf);
                """);
        assertThat(InvoiceMoneyTest.doublesIn(sources)).hasSize(3).allMatch(found -> found.startsWith("Loose.java: "));
    }

    private static Figured money(String says, String given, String code) {
        return InvoiceMoneyReading.money(says, new BigDecimal(given), code);
    }

    private static Figured quantity(String says, String given, String unit) {
        return InvoiceMoneyReading.quantity(says, new BigDecimal(given), unit);
    }

    private static Figured currency(String words, String code) {
        return InvoiceMoneyReading.currency(words, "", code);
    }

    private static State refusal(String message, Figure... mayNotFit) {
        return InvoiceMoneyReading.refusal(message, Set.of(mayNotFit)).state();
    }

    private static Piece piece(double left, double baseline, String text) {
        return new Piece(1, left, left + 30, baseline, 8, text);
    }
}
