package com.demcha.compose.document.templates.invoice.presets;

import com.demcha.compose.document.node.DocumentLinkOptions;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

import static com.demcha.compose.document.templates.invoice.presets.ConsultingStyles.DESCRIPTION_CONTENT_WIDTH;
import static com.demcha.compose.document.templates.invoice.presets.ConsultingStyles.SMALL_SIZE;

/**
 * The text and number utilities the Consulting Invoice regions share:
 * money and quantity formatting, link URIs, and the measurement behind the
 * line-item title breaker.
 */
final class ConsultingText {

    /**
     * The face the line-item title is measured in.
     *
     * <p><strong>The templates artifact does not carry it.</strong> The
     * face ships in {@code graph-compose-fonts}, which this module does not
     * depend on, so a caller that adds only the templates artifact measures
     * in the platform's {@code SansSerif} instead — a different width, and
     * one that differs between operating systems. That caller also renders
     * the document in a substituted face, so the page is already not the
     * designed one; what the fallback adds is that the description column's
     * break lands differently per platform. Put the font artifact on the
     * classpath to get the designed render.</p>
     */
    private static final Font DESCRIPTION_BOLD_FONT = loadDescriptionBoldFont();

    private static final FontRenderContext FONT_RENDER_CONTEXT =
            new FontRenderContext(null, true, true);

    private ConsultingText() {
    }

    /**
     * Width of the invisible breaker that pushes a line item's description
     * onto its own line: what is left of the description column once the
     * title has been set.
     *
     * <p>A rich run cannot carry a line break — the engine strips a newline
     * inside one — so the description column ends its title run with a
     * zero-height rectangle wide enough to fill the line instead. Sizing
     * that rectangle needs the rendered title width, which is measured here
     * rather than laid out.</p>
     *
     * @param title the line-item title
     * @return the breaker width, never below one point
     */
    static double titleBreakerWidth(String title) {
        return Math.max(1.0, DESCRIPTION_CONTENT_WIDTH - smallBoldWidth(title) - 4.0);
    }

    /**
     * Whether a small text keeps to the lines it is written in. It is measured in the bold face, which is
     * the wider one, so a text that is said to fit does.
     *
     * @param text  the text, with its line breaks
     * @param lines how many lines there is room for
     * @param width how wide a line may be
     * @return whether it takes no more lines than that
     */
    static boolean fits(String text, int lines, double width) {
        List<String> written = text.lines().toList();
        return written.size() <= lines && written.stream().allMatch(line -> smallBoldWidth(line) <= width);
    }

    private static double smallBoldWidth(String text) {
        return DESCRIPTION_BOLD_FONT
                .deriveFont((float) SMALL_SIZE)
                .getStringBounds(Objects.requireNonNullElse(text, ""), FONT_RENDER_CONTEXT)
                .getWidth();
    }

    private static Font loadDescriptionBoldFont() {
        try (InputStream stream = ConsultingText.class.getClassLoader()
                .getResourceAsStream("fonts/google/poppins/Poppins-Bold.ttf")) {
            if (stream != null) {
                return Font.createFont(Font.TRUETYPE_FONT, stream);
            }
        } catch (Exception cause) {
            // A present-but-unreadable font is worth saying out loud; a
            // missing one is the documented fallback below.
            System.getLogger(ConsultingText.class.getName())
                    .log(System.Logger.Level.WARNING,
                            "Falling back to the platform face: the packaged Poppins Bold "
                                    + "could not be read",
                            cause);
        }
        return new Font("SansSerif", Font.BOLD, 1);
    }

    /**
     * Formats a quantity without grouping, at the precision the author gave it and with
     * no fewer than two decimal places.
     *
     * @param value the quantity
     * @return the formatted quantity
     */
    static String decimal(BigDecimal value) {
        return value.setScale(Math.max(2, value.scale())).toPlainString();
    }

    /**
     * Formats a price or an amount with thousands grouping, at the precision the author
     * gave it. The currency itself is printed in the column header, not per figure.
     *
     * @param currencyCode the currency the amount is in
     * @param value        the amount
     * @return the formatted amount
     */
    static String money(String currencyCode, BigDecimal value) {
        return InvoiceFigures.money(currencyCode, value);
    }

    /**
     * Wraps a URI as link options.
     *
     * @param uri the target
     * @return the link options
     */
    static DocumentLinkOptions link(String uri) {
        return new DocumentLinkOptions(uri);
    }

    /**
     * Keeps a printed phone number on one line.
     *
     * @param phone the printed number
     * @return the number with non-breaking spaces
     */
    static String nonBreakingPhone(String phone) {
        return phone.replace(' ', '\u00A0');
    }
}
