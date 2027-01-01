package com.demcha.compose.document.templates.invoice.presets;

import java.math.BigDecimal;

/**
 * How the Platform invoice writes its figures.
 *
 * <p>This design states its currency once per money column and writes the
 * figures under it bare, so nothing here carries a code. The locale is stated
 * rather than inherited, so the same data renders the same sheet on any
 * machine.</p>
 */
final class PlatformText {

    /** The decimal places a measured count has at least. */
    private static final int MEASURED_DIGITS = 2;

    private PlatformText() {
    }

    /**
     * A price or an amount at the precision the author gave it.
     *
     * <p>Metered rates are fractions of a currency unit — an hour of compute at
     * 0.0670 rounds to 0.07 at two places, which is a different price and multiplies
     * out to a different bill.</p>
     */
    static String money(String currencyCode, BigDecimal value) {
        return InvoiceFigures.money(currencyCode, value);
    }

    /** An amount behind its currency code, for the one figure that stands alone. */
    static String coded(String currencyCode, BigDecimal value) {
        return currencyCode == null || currencyCode.isBlank()
                ? money(currencyCode, value)
                : currencyCode.trim() + " " + money(currencyCode, value);
    }

    /**
     * A usage figure, written the way the design writes it.
     *
     * <p>Usage that names a unit is a measurement and carries two places at least, even
     * when it lands on a whole number — 730.00 hours, 250.00 gigabytes — because
     * the meter reads to that precision and a bare "730" claims it did not.
     * Usage that names no unit is a tally of whole things, and the design writes
     * it bare.</p>
     *
     * @param value the metered figure
     * @param unit  what it counts, blank when the line counts whole things
     * @return the figure as the sheet prints it
     */
    static String usage(BigDecimal value, String unit) {
        if (unit == null || unit.isBlank()) {
            BigDecimal stripped = value.stripTrailingZeros();
            return stripped.scale() <= 0
                    ? stripped.toBigInteger().toString()
                    : stripped.toPlainString();
        }
        return InvoiceFigures.grouped(value, MEASURED_DIGITS);
    }
}
