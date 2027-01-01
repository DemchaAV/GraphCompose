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
 *       the totals, and no line without a rate has a difference above zero while
 *       another has one below: a delivery and a discount cancel out in the
 *       sum.</li>
 * </ul>
 *
 * <p>What the amount of a line with words or a bare number has over its net is not
 * counted among the taxes, so the totals may confirm no line without a rate
 * because of it.</p>
 *
 * <p>The tax in the totals is every row whose label is the column's, added up. One
 * of the two may go on after the other with a rate, a number, the currency or a
 * word such as {@code at} or {@code amount}. A row that opens with the name of the
 * tax and has any other word, {@code VAT exempt subtotal} for one, may be a tax
 * or not, so beside it the totals confirm nothing. An amount at {@code 0%} is no
 * tax and is left out.</p>
 *
 * <p>Two amounts are the same where they are no more than the currency's smallest
 * unit apart, and the taxes and their total no more than that unit for each
 * line. A difference of one unit at most is a rounding and is neither above zero
 * nor below. A refund goes by the same rules, below zero.</p>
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

    /**
     * The words that leave a tax what it is, {@code VAT at 20%} for one. Any other word may turn it
     * into the amount that is taxed, or that is not, and may as well not. A row with such a word
     * takes the confirmation away, so a word missing here leaves cells empty.
     */
    private static final Set<String> BESIDE_A_TAX = Set.of(
            "at", "rate", "standard", "reduced", "amount", "total", "due", "payable",
            "zu", "betrag",
            "\u00E0", "au", "taux", "de",
            "al", "del",
            "\u043F\u043E", "\u0441\u0442\u0430\u0432\u043A\u0435",
            "\u0437\u0430", "\u0441\u0442\u0430\u0432\u043A\u043E\u044E");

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
        BigDecimal unit = BigDecimal.ONE.movePointLeft(InvoiceFigures.currencyPlaces(currencyCode));
        List<String> cells = new ArrayList<>();
        List<Integer> withoutRate = new ArrayList<>();
        BigDecimal sum = BigDecimal.ZERO;
        boolean explained = true;
        boolean above = false;
        boolean below = false;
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
                above |= over.compareTo(unit) > 0;
                below |= over.compareTo(unit.negate()) < 0;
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
                cells.add(ObsidianText.money(currencyCode, rounded));
            }
        }
        // A delivery and a discount of the same size leave the sum as it was, so the totals would confirm both.
        boolean mayCancelOut = above && below;
        BigDecimal tolerance = unit.multiply(BigDecimal.valueOf(lines.size()));
        if (!explained || mayCancelOut || !isTheTaxOf(totals, columnLabel, currencyCode, sum, tolerance)) {
            withoutRate.forEach(line -> cells.set(line, ""));
        }
        return List.copyOf(cells);
    }

    /** Whether the totals state this tax. Where no row of theirs is a tax they do not. */
    private static boolean isTheTaxOf(List<InvoiceTotalsBlock.Row> totals, String columnLabel,
                                      String currencyCode, BigDecimal sum, BigDecimal tolerance) {
        String column = lowerCase(columnLabel);
        String currency = lowerCase(currencyCode);
        String name = nameOfTheTax(column, currency);
        boolean stated = false;
        BigDecimal all = BigDecimal.ZERO;
        for (InvoiceTotalsBlock.Row row : totals) {
            String label = lowerCase(row.label());
            if (label.isEmpty() || column.isEmpty()) {
                continue;
            }
            boolean isTax = label.startsWith(column) && leavesATax(label.substring(column.length()), currency)
                    || column.startsWith(label) && leavesATax(column.substring(label.length()), currency);
            if (!isTax && label.startsWith(name)) {
                return false;
            }
            if (isTax && !isTheAmountTaxedAtZero(label, row.amount())) {
                stated = true;
                all = all.add(row.amount());
            }
        }
        return stated && isWithin(tolerance, sum.subtract(all));
    }

    /** Whether what one label has after the other keeps both the name of one tax, as {@code (20%)} after {@code VAT}. */
    private static boolean leavesATax(String rest, String currency) {
        return WORD.matcher(rest).results().map(MatchResult::group)
                .allMatch(word -> BESIDE_A_TAX.contains(word) || word.equals(currency));
    }

    /** The label of the column up to its last word that is more than an addition, {@code vat} of {@code vat amount}. */
    private static String nameOfTheTax(String column, String currency) {
        return WORD.matcher(column).results()
                .filter(word -> !leavesATax(word.group(), currency))
                .reduce((first, second) -> second)
                .map(last -> column.substring(0, last.end()))
                .orElse(column);
    }

    /** At no rate but zero there is no tax, so an amount beside it is what was charged. */
    private static boolean isTheAmountTaxedAtZero(String label, BigDecimal amount) {
        List<String> rates = PERCENT.matcher(label).results().map(rate -> rate.group(1)).toList();
        return amount.signum() != 0 && !rates.isEmpty()
                && rates.stream().allMatch(rate -> fraction(rate).signum() == 0);
    }

    private static String lowerCase(String text) {
        return NO_BREAK_SPACE.matcher(text).replaceAll(" ").strip().toLowerCase(Locale.ROOT);
    }

    private static boolean isWithin(BigDecimal tolerance, BigDecimal difference) {
        return difference.abs().compareTo(tolerance) <= 0;
    }

    /** A percentage as a share of one, with a decimal point or comma. */
    private static BigDecimal fraction(String percentage) {
        return new BigDecimal(percentage.replace(',', '.')).movePointLeft(2);
    }
}
