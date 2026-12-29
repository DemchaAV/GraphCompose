package com.demcha.compose.document.templates.invoice.presets;

import com.demcha.compose.document.templates.data.invoice.InvoiceServiceLines;
import com.demcha.compose.document.templates.data.invoice.InvoiceTotalsBlock;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the Obsidian invoice prints in the tax column of each line.
 *
 * <p>What a line's amount has over its quantity times its price may be tax, and
 * may as well be a delivery, a discount or a rounding. It is printed as tax only
 * where the author's own data confirms it, and the cell is empty otherwise:</p>
 * <ul>
 *   <li>a rate in percent and an amount that is the net one: the net at that
 *       rate;</li>
 *   <li>a rate in percent and an amount that is the net with that tax: the
 *       difference;</li>
 *   <li>a rate in percent and any other amount: nothing, and the totals confirm
 *       no line without a rate either, since it is not known what else is in
 *       them;</li>
 *   <li>a rate in words, {@code Exempt} for one: the words;</li>
 *   <li>a number without its percent sign: nothing, since alone in a column of
 *       money it would read as an amount;</li>
 *   <li>no rate: the difference, where the taxes of all lines come to the tax in
 *       the totals.</li>
 * </ul>
 *
 * <p>What the amount of a line with words or a bare number has over its net is not
 * counted among the taxes, so the totals may confirm no line without a rate
 * because of it.</p>
 *
 * <p>The tax in the totals is every row whose label is the column's, added up. One
 * of the two may go on after the other with a rate, a number, the currency or a
 * word such as {@code at} or {@code amount}. With any other word the row is
 * something else, as {@code VAT exempt subtotal} is.</p>
 *
 * <p>Two amounts are the same where they are no more than the currency's smallest
 * unit apart, and the taxes and their total no more than that unit for each
 * line. A refund goes by the same rules, below zero.</p>
 */
final class ObsidianTax {

    private static final Pattern PERCENT = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*%");

    /** What a number has beside its digits: signs and dashes, points, commas and apostrophes, spaces of any width. */
    private static final String BESIDE_DIGITS = "+\\p{Pd}\\u2212.,'\\u2018\\u2019\\p{Z}\\s";

    /** Nothing but those and at least one digit. A dash alone is no number. */
    private static final Pattern BARE_NUMBER =
            Pattern.compile("[" + BESIDE_DIGITS + "]*+\\d[\\d" + BESIDE_DIGITS + "]*+");

    /** The spaces that keep a number and its sign on one line, as a French text has them. */
    private static final Pattern NO_BREAK_SPACE = Pattern.compile("[\\u00A0\\u202F]");

    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{M}]+");
    private static final Pattern OPENS_INSIDE_A_WORD = Pattern.compile("[\\p{L}\\p{M}]");

    /**
     * The words that leave a tax what it is, {@code VAT at 20%} for one. Any other word may turn it
     * into the amount that is taxed, or that is not, so a word missing here costs a figure and never
     * prints a wrong one.
     */
    private static final Set<String> BESIDE_A_TAX = Set.of("at", "rate", "amount", "total", "zu", "\u00E0", "al");

    private ObsidianTax() {
    }

    /**
     * The tax cell of each line.
     *
     * @param currencyCode the code the invoice is billed in
     * @param columnLabel  the label of the tax column
     * @param lines        the service lines
     * @param totals       the rows of the totals
     * @return one text for each line, in the lines' order, empty where nothing
     *         confirms a tax
     */
    static List<String> cells(String currencyCode, String columnLabel,
                              List<InvoiceServiceLines.Line> lines,
                              List<InvoiceTotalsBlock.Row> totals) {
        BigDecimal unit = BigDecimal.ONE.movePointLeft(ObsidianText.places(currencyCode));
        List<String> cells = new ArrayList<>();
        List<Integer> withoutRate = new ArrayList<>();
        BigDecimal sum = BigDecimal.ZERO;
        boolean explained = true;
        for (InvoiceServiceLines.Line line : lines) {
            BigDecimal net = line.quantity().multiply(line.unitPrice());
            BigDecimal over = line.amount().subtract(net);
            String written = NO_BREAK_SPACE.matcher(line.vatRate()).replaceAll(" ").strip();
            Matcher percent = PERCENT.matcher(written);
            BigDecimal tax = null;
            String words = "";
            if (written.isEmpty()) {
                withoutRate.add(cells.size());
                tax = over;
            } else if (percent.matches()) {
                BigDecimal due = net.multiply(fraction(percent.group(1)));
                if (isWithin(unit, over)) {
                    tax = due;
                } else if (isWithin(unit, over.subtract(due))) {
                    tax = over;
                } else {
                    explained = false;
                }
            } else if (!BARE_NUMBER.matcher(written).matches()) {
                words = line.vatRate();
            }
            if (tax == null) {
                cells.add(words);
            } else {
                BigDecimal rounded = tax.setScale(unit.scale(), RoundingMode.HALF_UP);
                sum = sum.add(rounded);
                cells.add(ObsidianText.tax(currencyCode, rounded));
            }
        }
        BigDecimal tolerance = unit.multiply(BigDecimal.valueOf(lines.size()));
        if (!explained || !isTheTaxOf(totals, columnLabel, currencyCode, sum, tolerance)) {
            withoutRate.forEach(line -> cells.set(line, ""));
        }
        return List.copyOf(cells);
    }

    /** Whether the totals state this tax. Where no row of theirs is a tax they do not. */
    private static boolean isTheTaxOf(List<InvoiceTotalsBlock.Row> totals, String columnLabel,
                                      String currencyCode, BigDecimal sum, BigDecimal tolerance) {
        List<BigDecimal> stated = totals.stream()
                .filter(row -> isSameLabel(row.label(), columnLabel, currencyCode))
                .map(InvoiceTotalsBlock.Row::amount)
                .toList();
        BigDecimal all = stated.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return !stated.isEmpty() && isWithin(tolerance, sum.subtract(all));
    }

    /**
     * Whether the two labels name one thing: they are the same, or the longer one goes on after the
     * other with nothing that changes what it names, as {@code VAT (20%)} does after {@code VAT}.
     */
    private static boolean isSameLabel(String label, String other, String currencyCode) {
        String one = label.strip().toLowerCase(Locale.ROOT);
        String two = other.strip().toLowerCase(Locale.ROOT);
        String shorter = one.length() <= two.length() ? one : two;
        String longer = one.length() <= two.length() ? two : one;
        if (shorter.isEmpty() || !longer.startsWith(shorter)) {
            return false;
        }
        String rest = longer.substring(shorter.length());
        String currency = currencyCode.strip().toLowerCase(Locale.ROOT);
        return !OPENS_INSIDE_A_WORD.matcher(rest).lookingAt()
                && WORD.matcher(rest).results().map(MatchResult::group)
                        .allMatch(word -> BESIDE_A_TAX.contains(word) || word.equals(currency));
    }

    private static boolean isWithin(BigDecimal tolerance, BigDecimal difference) {
        return difference.abs().compareTo(tolerance) <= 0;
    }

    /** A percentage as a share of one, with a decimal point or comma. */
    private static BigDecimal fraction(String percentage) {
        return new BigDecimal(percentage.replace(',', '.')).movePointLeft(2);
    }
}
