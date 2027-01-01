package com.demcha.compose.document.templates.data;

import java.util.List;
import java.util.Set;

import static com.demcha.compose.document.templates.data.InvoiceProposalDecisions.invoices;

/**
 * The figures the invoices print wrong today, and those they do not draw the invoice with.
 *
 * <p>{@link #WRONG} and {@link #REFUSED} are defects and may only get shorter: an entry added to them would
 * be a wrong number, or an invoice that is not drawn, accepted without a decision. {@link #REFUSED_BY_NAME}
 * is not a list of defects. Each entry of it is a decision, taken for one preset and one figure.</p>
 *
 * <p>An entry of {@link #WRONG} or {@link #REFUSED} is a record of what a preset does today, never an approval
 * of it, whatever the preset's Javadoc says. It goes when the preset is mended.</p>
 *
 * <p>An entry names the figure as {@link InvoiceMoneyCase} does, with the value the author gives, and what
 * the page or the preset's message says. {@value PrintedInvoice#NEXT_LINE} stands where a line ends inside
 * it. Amounts are in pounds where no currency is named.</p>
 */
final class InvoiceMoneyDecisions {

    /**
     * The presets that work out a line's tax themselves and print it in place of the author's percentage. It
     * is the one amount an invoice may work out, by the rule of {@link LineTax}.
     */
    static final Set<String> WORKS_OUT_THE_TAX = Set.of("ObsidianInvoice");

    /**
     * A figure these presets print wrong.
     *
     * @param figure  the figure and the author's value
     * @param says    what the page says, without a currency that stands where it should
     * @param cause   why
     * @param presets the presets that print it so
     */
    record Wrong(String figure, String says, String cause, List<String> presets) {
    }

    /** A figure these presets do not draw the invoice with, and what their message says of it. */
    record Refused(String figure, String message, List<String> presets) {
    }

    // ---------------------------------------------------------------- wrong figures

    private static final String DASH = "a dash is printed where the author gave zero, so the reader does not see the "
            + "quantity. The preset's Javadoc announces it, which does not make it right";
    private static final String SHARED_SIGN = "the sign belongs to several currencies, and the preset prints the "
            + "code nowhere. The page says it only where the author writes it in another field too";

    static final List<Wrong> WRONG = List.of(
            // zero
            wrong("quantity 0", "—", DASH, invoices("Merchant")),
            wrong("quantity 0 hrs", "—", DASH, invoices("Merchant")),

            // currencies
            wrong("the currency in USD", "$", SHARED_SIGN, invoices("LumaStudio", "Obsidian", "Subscription")),
            wrong("the currency in JPY", "¥", SHARED_SIGN, invoices("LumaStudio", "Obsidian", "Subscription")));

    // ---------------------------------------------------------------- refusals

    /**
     * Every refusal but those of a large figure by the name of its field. There is none: every preset draws
     * every figure of {@link InvoiceMoneyCase}.
     */
    static final List<Refused> REFUSED = List.of();

    /**
     * The large figures a preset refuses by the name of their field. This is a list of decisions and not of
     * defects: a figure gets here when a preset is given such a refusal on purpose, after wrapping and the
     * next page did not help. None has been decided on. A preset that starts to refuse a figure it prints
     * fails until its entry is here, however well its message names the field.
     */
    static final List<Refused> REFUSED_BY_NAME = List.of();

    private InvoiceMoneyDecisions() {
    }

    private static Wrong wrong(String figure, String says, String cause, List<String> presets) {
        return new Wrong(figure, says, cause, presets);
    }

    private static Refused refused(String figure, String message, List<String> presets) {
        return new Refused(figure, message, presets);
    }
}
