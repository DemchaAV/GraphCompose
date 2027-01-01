package com.demcha.compose.document.templates.invoice.presets;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Currency;
import java.util.Locale;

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
}
