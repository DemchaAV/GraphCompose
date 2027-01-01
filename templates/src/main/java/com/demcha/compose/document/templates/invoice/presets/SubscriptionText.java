package com.demcha.compose.document.templates.invoice.presets;

import java.math.BigDecimal;

/**
 * How the Subscription invoice writes its figures.
 *
 * <p>This design writes money with the currency's <em>symbol</em> against the
 * digits rather than with a code in front or a caption above, so every figure on
 * the sheet carries its own currency and none of the columns state one. The
 * locale is stated rather than inherited, so the same data renders the same
 * sheet on any machine.</p>
 */
final class SubscriptionText {

    private SubscriptionText() {
    }

    /**
     * A price or an amount behind its currency symbol, at the precision the author gave it.
     *
     * @param currencyCode the code the invoice is billed in
     * @param value        the amount
     * @return the amount as the sheet prints it
     */
    static String money(String currencyCode, BigDecimal value) {
        return InvoiceFigures.sign(currencyCode) + InvoiceFigures.money(currencyCode, value);
    }

    /**
     * A count, bare, with no fraction when it has none.
     *
     * @param value the count
     * @return the count as the sheet prints it
     */
    static String quantity(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() <= 0
                ? stripped.toBigInteger().toString()
                : stripped.toPlainString();
    }
}
