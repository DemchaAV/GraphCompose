package com.demcha.compose.document.templates.invoice.presets;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.Currency;
import java.util.Locale;

/**
 * How the Obsidian invoice writes its figures.
 *
 * <p>Money is written with the currency's mark against the digits, so every
 * figure names its own currency and no column states one. The locale is stated
 * rather than inherited, so the same data renders the same sheet on any
 * machine.</p>
 */
final class ObsidianText {

    /** The decimal places money is written with where nothing else is said. */
    private static final int PLACES = 2;

    private ObsidianText() {
    }

    /**
     * An amount behind its currency mark, with two decimal places or with those
     * of the currency's smallest unit where it has more, rounded half up. Prices,
     * taxes and totals all go through here, so one amount looks the same wherever
     * it stands. An amount in yen keeps two places too: a fraction of a yen is
     * the author's, and is not rounded away.
     *
     * @param currencyCode the code the invoice is billed in
     * @param value        the amount
     * @return the amount as the sheet prints it
     */
    static String money(String currencyCode, BigDecimal value) {
        return mark(currencyCode) + amount(value, PLACES + placesPastTwo(currencyCode));
    }

    /**
     * How many decimal places an amount has past the usual two, for which the
     * figures need more room: one for the Kuwaiti dinar.
     *
     * @param currencyCode the code the invoice is billed in
     * @return the places past the second, none for most currencies
     */
    static int placesPastTwo(String currencyCode) {
        return Math.max(0, places(currencyCode) - PLACES);
    }

    /**
     * How many decimal places the currency's smallest unit has: none for the yen,
     * three for the Kuwaiti dinar.
     *
     * @param currencyCode the code the invoice is billed in
     * @return the places, two where the code is empty, no currency's or, as
     *         {@code XXX}, of one without a smallest unit
     */
    static int places(String currencyCode) {
        try {
            int places = Currency.getInstance(currencyCode.trim()).getDefaultFractionDigits();
            return places < 0 ? PLACES : places;
        } catch (IllegalArgumentException notACurrency) {
            return PLACES;
        }
    }

    /** A count, bare, with no fraction when it has none. */
    static String quantity(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() <= 0
                ? stripped.toBigInteger().toString()
                : stripped.toPlainString();
    }

    private static String mark(String currencyCode) {
        if (currencyCode == null || currencyCode.isBlank()) {
            return "";
        }
        try {
            return Currency.getInstance(currencyCode.trim()).getSymbol(Locale.ENGLISH);
        } catch (IllegalArgumentException notACurrency) {
            return currencyCode.trim();
        }
    }

    private static String amount(BigDecimal value, int places) {
        NumberFormat format = NumberFormat.getNumberInstance(Locale.ENGLISH);
        format.setGroupingUsed(true);
        format.setMinimumFractionDigits(places);
        format.setMaximumFractionDigits(places);
        format.setRoundingMode(RoundingMode.HALF_UP);
        return format.format(value);
    }
}
