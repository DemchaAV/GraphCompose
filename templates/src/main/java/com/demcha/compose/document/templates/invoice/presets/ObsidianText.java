package com.demcha.compose.document.templates.invoice.presets;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Locale;

/**
 * How the Obsidian invoice writes its figures.
 *
 * <p>Money is written with the currency's mark against the digits, so every
 * figure names its own currency and no column states one.</p>
 */
final class ObsidianText {

    private ObsidianText() {
    }

    /**
     * An amount behind its currency mark, at the precision it was given with.
     * Prices, taxes and totals all go through here, so one amount looks the same
     * wherever it stands.
     *
     * @param currencyCode the code the invoice is billed in
     * @param value        the amount
     * @return the amount as the sheet prints it
     */
    static String money(String currencyCode, BigDecimal value) {
        return mark(currencyCode) + InvoiceFigures.money(currencyCode, value);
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
}
