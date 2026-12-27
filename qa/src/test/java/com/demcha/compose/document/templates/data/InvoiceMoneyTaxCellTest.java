package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.InvoiceMoneyCase.Asks;
import com.demcha.compose.document.templates.data.PrintedLetters.Letter;
import com.demcha.compose.document.templates.data.VisibleText.Placed;
import com.demcha.compose.document.templates.data.VisibleText.Reading;
import com.demcha.compose.document.templates.data.invoice.InvoiceServiceLines.Line;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The tax cell of ObsidianInvoice where it has no figure: the author's words are read in it, short and long ones, and
 * an empty cell leaves the price and the amount beside it where they are.
 *
 * <p>The column is found by what stands round it on the page. It begins where the price ends and ends where its own
 * heading does, for both are set to the right. Whether a letter is seen is asked by {@link VisibleText}.</p>
 */
class InvoiceMoneyTaxCellTest {

    private static final String PRESET = "invoice/ObsidianInvoice";

    /** The figures of the one line, two of 61.50. */
    private static final String PRICE = "£61.50";
    private static final String AMOUNT = "£123.00";

    /** How far two places may be apart that are one, in points. */
    private static final double SAME = 0.01;

    @ParameterizedTest
    @ValueSource(strings = {"Exempt", "Zero-rated", "Reverse charge", "0% (export)",
            "Outside the scope of VAT, Article 44 of the VAT Directive",
            "Steuerschuldnerschaft des Leistungsempfängers"})
    void theAuthorsWordsAreReadInTheTaxColumn(String words) throws Exception {
        String said = TextPlaces.letters(words);
        Reading page = drawn(words);
        List<Letter> letters = lettersOf(page, said);

        assertThat(letters.stream().map(Letter::text).collect(Collectors.joining())).isEqualTo(said);
        assertThat(page.findings()).filteredOn(finding -> finding.text().says().equals(said))
                .describedAs("the letters a reader does not see right").isEmpty();
        double left = endOf(page, PRICE);
        double right = endOf(page, InvoiceMoneyCase.TAX_COLUMN);
        assertThat(left).isLessThan(right);
        assertThat(letters).describedAs("the letters, between %s and %s", left, right)
                .allMatch(letter -> letter.pen() >= left && letter.next() <= right + SAME);
    }

    @Test
    void anEmptyTaxCellMovesNeitherThePriceNorTheAmount() throws Exception {
        Reading empty = drawn("");
        Reading filled = drawn("Exempt");

        for (String figure : List.of(PRICE, AMOUNT)) {
            assertThat(Math.abs(endOf(empty, figure) - endOf(filled, figure)))
                    .describedAs("how far %s has moved sideways", figure).isLessThan(SAME);
            assertThat(Math.abs(footOf(empty, figure) - footOf(filled, figure)))
                    .describedAs("how far %s has moved up or down", figure).isLessThan(SAME);
        }
    }

    /** The preset's sample with one line, whose rate says this. No row of the totals is a tax. */
    private static Reading drawn(String rate) throws Exception {
        PresetDocument preset = PresetDocument.of(PRESET, InvoiceProposalDecisions.SAMPLES.get(PRESET));
        InvoiceMoneyCase invoice = new InvoiceMoneyCase("a line at \"" + rate + "\"", Asks.TAXES, InvoiceMoneyCase.POUNDS,
                List.of(new Line(1, "", "", "", new BigDecimal("2"), "", new BigDecimal("61.50"), new BigDecimal("123.00"),
                        rate)), List.of(), BigDecimal.ZERO);
        return VisibleText.of(preset.drawn(invoice.in(preset.data())));
    }

    /** The letters of the one text that says this. */
    private static List<Letter> lettersOf(Reading page, String says) {
        assertThat(page.letters().stream().map(letter -> letter.line().text()).filter(text -> text.says().equals(says))
                .distinct()).describedAs("the texts that say %s", says).hasSize(1);
        return page.letters().stream().filter(letter -> letter.line().text().says().equals(says)).map(Placed::letter).toList();
    }

    /** Where the text that says this ends on its right. */
    private static double endOf(Reading page, String says) {
        return lettersOf(page, says).stream().mapToDouble(Letter::next).max().orElseThrow();
    }

    /** Where the ink of the text that says this begins, from the foot of the page. */
    private static double footOf(Reading page, String says) {
        return lettersOf(page, says).stream().filter(letter -> letter.ink() != null)
                .mapToDouble(letter -> letter.ink().getBounds2D().getMinY()).min().orElseThrow();
    }
}
