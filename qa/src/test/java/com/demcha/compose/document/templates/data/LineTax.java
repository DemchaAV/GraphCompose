package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.invoice.InvoiceServiceLines.Line;
import com.demcha.compose.document.templates.data.invoice.InvoiceTotalsBlock.Row;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The tax an invoice may print against each of its service lines, by the rule and not by a preset.
 *
 * <p>A line's amount may carry tax, or a discount, a delivery or a rounding, so what it has over the
 * quantity times the price is tax only where the author's own data says so:</p>
 * <ul>
 *   <li>the line has a rate, and its amount is the net one: the net at that rate;</li>
 *   <li>the line has a rate, and its amount is the net with that tax: the difference;</li>
 *   <li>the line has a rate, and its amount is neither: nothing, for there is something else in it;</li>
 *   <li>the line has words for a rate: those words;</li>
 *   <li>the line has a number for a rate and no percent sign: nothing, for it would read as an amount;</li>
 *   <li>the line has no rate, and the taxes of all lines come to the tax in the totals: the difference;</li>
 *   <li>the line has no rate, and nothing confirms the difference: nothing.</li>
 * </ul>
 * <p>The totals confirm all the lines without a rate or none: one line with a rate and something else in
 * its amount takes the confirmation from every line without one, whatever the taxes come to. So do two
 * lines without a rate whose differences go opposite ways, by more than the currency's smallest unit each:
 * a delivery and a discount of the same size add nothing to the sum. A line with words or a number alone
 * counts for no tax there. A rate is a number and a percent sign, with or without
 * a space between them, and that space may be one that does not break. A number alone is digits with their
 * signs, separators and spaces; anything else is words.</p>
 * <p>The tax in the totals is every row whose label is the label of the tax column, with nothing but signs
 * and digits after it, as the rate is. A row with a word after it may be a tax or not, so beside it the
 * totals confirm nothing. The words a preset may allow there are asked by its own test.
 * Amounts are the same where they are no more than the currency's smallest unit apart; the taxes and their
 * total, no more than that unit for each line.</p>
 *
 * @param value the tax, or null where the cell has none
 * @param words what the cell says in place of a number, empty where it says nothing
 */
record LineTax(BigDecimal value, String words) {

    private static final LineTax NOTHING = new LineTax(null, "");

    /** The spaces that keep a number and its sign on one line, as a French text has them. */
    private static final Pattern NO_BREAK_SPACE = Pattern.compile("[\\u00A0\\u202F]");
    private static final Pattern PERCENT = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*%");

    /** Signs, dashes, separators and spaces: what stands in a number beside its digits. */
    private static final Pattern MARKS_OF_A_NUMBER = Pattern.compile("[+\\p{Pd}\\u2212.,'\\u2018\\u2019\\s\\p{Z}]+");

    /** The places money is written with where the currency does not say. */
    private static final int PLACES = 2;

    /** The tax of each line, in the lines' order. */
    static List<LineTax> of(String currencyCode, String taxColumn, List<Line> lines, List<Row> totals) {
        BigDecimal unit = new BigDecimal(BigInteger.ONE, places(currencyCode));
        List<LineTax> taxes = new ArrayList<>();
        List<Integer> unconfirmed = new ArrayList<>();
        boolean explained = true;
        for (Line line : lines) {
            BigDecimal net = line.quantity().multiply(line.unitPrice());
            BigDecimal over = line.amount().subtract(net);
            BigDecimal rate = rate(line.vatRate());
            if (rate != null && isWithin(unit, over)) {
                taxes.add(of(net.multiply(rate), unit));
            } else if (rate != null && isWithin(unit, over.subtract(net.multiply(rate)))) {
                taxes.add(of(over, unit));
            } else if (rate != null) {
                taxes.add(NOTHING);
                explained = false;
            } else if (isNumberAlone(line.vatRate())) {
                taxes.add(NOTHING);
            } else if (!spaced(line.vatRate()).isBlank()) {
                taxes.add(new LineTax(null, line.vatRate()));
            } else {
                unconfirmed.add(taxes.size());
                taxes.add(of(over, unit));
            }
        }
        boolean bothWays = unconfirmed.stream().map(lines::get)
                .map(line -> line.amount().subtract(line.quantity().multiply(line.unitPrice())))
                .filter(difference -> !isWithin(unit, difference))
                .map(BigDecimal::signum).distinct().count() > 1;
        if (!explained || bothWays || !isTheTotal(taxes, taxColumn, totals, unit)) {
            unconfirmed.forEach(line -> taxes.set(line, NOTHING));
        }
        return List.copyOf(taxes);
    }

    /** The decimal places of the currency's smallest unit, two where the code is empty or not a currency's. */
    static int places(String currencyCode) {
        try {
            int places = Currency.getInstance(currencyCode.trim()).getDefaultFractionDigits();
            return places < 0 ? PLACES : places;
        } catch (IllegalArgumentException notACurrency) {
            return PLACES;
        }
    }

    private static boolean isTheTotal(List<LineTax> taxes, String taxColumn, List<Row> totals, BigDecimal unit) {
        List<Row> opening = totals.stream().filter(row -> after(taxColumn, row.label()) != null).toList();
        if (opening.stream().anyMatch(row -> after(taxColumn, row.label()).codePoints().anyMatch(Character::isLetter))) {
            return false;
        }
        List<BigDecimal> stated = opening.stream().map(Row::amount).toList();
        BigDecimal sum = taxes.stream().filter(tax -> tax.value() != null).map(LineTax::value)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return !stated.isEmpty() && isWithin(unit.multiply(BigDecimal.valueOf(taxes.size())),
                sum.subtract(stated.stream().reduce(BigDecimal.ZERO, BigDecimal::add)));
    }

    /** What the label has after that of the column, or null where it does not open with it. */
    private static String after(String column, String label) {
        String whole = label.strip().toLowerCase(Locale.ROOT);
        String opening = column.strip().toLowerCase(Locale.ROOT);
        return !opening.isEmpty() && whole.startsWith(opening) ? whole.substring(opening.length()) : null;
    }

    private static boolean isWithin(BigDecimal most, BigDecimal difference) {
        return difference.abs().compareTo(most) <= 0;
    }

    private static LineTax of(BigDecimal tax, BigDecimal unit) {
        return new LineTax(tax.setScale(unit.scale(), RoundingMode.HALF_UP), "");
    }

    private static BigDecimal rate(String written) {
        Matcher percent = PERCENT.matcher(spaced(written).strip());
        return percent.matches() ? fraction(percent) : null;
    }

    private static boolean isNumberAlone(String written) {
        return MARKS_OF_A_NUMBER.matcher(written).replaceAll("").matches("\\d+");
    }

    /** The text with ordinary spaces for those that do not break. */
    private static String spaced(String text) {
        return NO_BREAK_SPACE.matcher(text).replaceAll(" ");
    }

    /** The first rate a text names, as 0.20 for {@code VAT (20%)}, or null where it names none. */
    static BigDecimal rateNamedIn(String text) {
        Matcher percent = PERCENT.matcher(spaced(text));
        return percent.find() ? fraction(percent) : null;
    }

    private static BigDecimal fraction(Matcher percent) {
        return new BigDecimal(percent.group(1).replace(',', '.')).movePointLeft(2);
    }

    /** The number or the words, and nothing where the cell is empty. */
    @Override
    public String toString() {
        return value == null ? words : value.toPlainString();
    }
}
