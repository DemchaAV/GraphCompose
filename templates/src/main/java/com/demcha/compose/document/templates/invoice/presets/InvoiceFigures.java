package com.demcha.compose.document.templates.invoice.presets;

import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.node.TextAlign;
import com.demcha.compose.document.style.DocumentTextAutoSize;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableStyle;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Currency;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * How the invoices write the figures an author gives them.
 *
 * <p>A figure of the author's is never rounded: a price of {@code 0.0035} written as
 * {@code 0.00} is another price. It keeps every decimal place it was given with, and has
 * no fewer than two, or than the currency has.</p>
 *
 * <p>The locale is stated rather than inherited, so the same data renders the same sheet
 * on any machine.</p>
 */
final class InvoiceFigures {

    /** The decimal places an amount has at least. */
    private static final int PLACES = 2;

    /** The smallest a figure is set to keep it on one line, as a share of its own size. */
    private static final double SMALLEST_SHARE = 0.5;

    /** A number, with a sign or a currency's code and no more before it. */
    private static final Pattern FIGURE = Pattern.compile("[^0-9]{0,5}[0-9][0-9.,]*");

    /** The signs that several currencies are written with. */
    private static final Set<String> SHARED_SIGNS = Set.of("$", "¥");

    private InvoiceFigures() {
    }

    /**
     * A price, an amount or a total: grouped, with the decimal places it was given with,
     * and no fewer than two or than the currency's smallest unit has. An amount in yen
     * has two as well.
     *
     * @param currencyCode the code the figure is in, {@code null} or blank for none
     * @param value        the figure
     * @return the figure without a mark of its currency
     */
    static String money(String currencyCode, BigDecimal value) {
        return grouped(value, Math.max(PLACES, currencyPlaces(currencyCode)));
    }

    /**
     * A figure grouped, with the decimal places it was given with and no fewer than these.
     *
     * @param value       the figure
     * @param leastPlaces the decimal places it has at least
     * @return the figure
     */
    static String grouped(BigDecimal value, int leastPlaces) {
        int places = Math.max(leastPlaces, value.scale());
        NumberFormat format = NumberFormat.getNumberInstance(Locale.ENGLISH);
        format.setGroupingUsed(true);
        format.setMinimumFractionDigits(places);
        format.setMaximumFractionDigits(places);
        return format.format(value);
    }

    /**
     * What stands before an amount for its currency: the sign of the code, or the code itself where the
     * platform knows no sign, or does not know the code. An amount is never left bare.
     *
     * @param currencyCode the code the invoice is billed in
     * @return the sign or the code, empty where there is none
     */
    static String sign(String currencyCode) {
        if (currencyCode == null || currencyCode.isBlank()) {
            return "";
        }
        try {
            return Currency.getInstance(currencyCode.trim()).getSymbol(Locale.ENGLISH);
        } catch (IllegalArgumentException notACurrency) {
            return currencyCode.trim();
        }
    }

    /**
     * The total's label in an invoice that writes its currency as a sign. A dollar and a yen sign belong to
     * several currencies, so the label names the code: {@code Total due (USD)}.
     *
     * @param label        the author's label
     * @param currencyCode the code the invoice is billed in
     * @return the label, with the code where the sign does not tell the currency
     */
    static String totalLabel(String label, String currencyCode) {
        return SHARED_SIGNS.contains(sign(currencyCode)) && !label.isBlank() && !label.contains(currencyCode.trim())
                ? label + " (" + currencyCode.trim() + ")"
                : label;
    }

    /**
     * How many decimal places an amount in this currency has past the usual two, for
     * which the figures need more room: one for the Kuwaiti dinar.
     *
     * @param currencyCode the code the invoice is billed in
     * @return the places past the second, none for most currencies
     */
    static int placesPastTwo(String currencyCode) {
        return Math.max(0, currencyPlaces(currencyCode) - PLACES);
    }

    /**
     * How many decimal places the currency's smallest unit has: none for the yen,
     * three for the Kuwaiti dinar.
     *
     * @param currencyCode the code the invoice is billed in
     * @return the places, two where the code is empty, no currency's or, as
     *         {@code XXX}, of one without a smallest unit
     */
    static int currencyPlaces(String currencyCode) {
        if (currencyCode == null) {
            return PLACES;
        }
        try {
            int places = Currency.getInstance(currencyCode.trim()).getDefaultFractionDigits();
            return places < 0 ? PLACES : places;
        } catch (IllegalArgumentException notACurrency) {
            return PLACES;
        }
    }

    /**
     * Keeps a figure on one line: at its own size where it fits, and smaller where it does not. A number
     * broken over two lines reads as two numbers. Words in its place keep their size and break into lines.
     *
     * @param value what is printed
     * @param size  the size it has where it fits
     * @return the sizes it may have, or {@code null} for words
     */
    static DocumentTextAutoSize fitted(String value, double size) {
        return isFigure(value) ? DocumentTextAutoSize.between(size, size * SMALLEST_SHARE) : null;
    }

    /** Whether this is a number, with nothing but a sign or a currency's code before it. */
    private static boolean isFigure(String value) {
        return FIGURE.matcher(value).matches();
    }

    /**
     * A table cell with a figure on one line. The table refuses a text wider than its column, so a figure
     * of more than {@code ordinary} digits is a paragraph that is set smaller instead.
     *
     * @param value    the figure as it is printed
     * @param ordinary how many digits wide a figure is that fits the column at its own size
     * @param style    the cell's style, with the figure's own
     * @param align    the side the figure stands on
     * @return the cell
     */
    static DocumentTableCell cell(String value, double ordinary, DocumentTableStyle style, TextAlign align) {
        if (digits(value) <= ordinary) {
            return DocumentTableCell.text(value).withStyle(style);
        }
        return DocumentTableCell.node(new ParagraphBuilder()
                .name("Figure")
                .text(value)
                .textStyle(style.textStyle())
                .autoSize(fitted(value, style.textStyle().size()))
                .align(align)
                .build()).withStyle(style);
    }

    /**
     * About how wide a printed figure is, in digits. A point, a comma and a space are half a digit, and a
     * letter of a currency's code is half as wide again as one.
     *
     * @param figure the figure as it is printed
     * @return its width in digits, none where it is not a figure
     */
    static double digits(String figure) {
        return !isFigure(figure) ? 0 : figure.chars().mapToDouble(c -> c == '.' || c == ',' || c == ' ' ? 0.5
                : Character.isLetter(c) ? 1.5 : 1).sum();
    }
}
