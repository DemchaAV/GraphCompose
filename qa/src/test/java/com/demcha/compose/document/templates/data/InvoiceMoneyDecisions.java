package com.demcha.compose.document.templates.data;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static com.demcha.compose.document.templates.data.InvoiceProposalDecisions.invoices;
import static com.demcha.compose.document.templates.data.InvoiceProposalDecisions.structuredInvoices;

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
     * The presets that work out a line's tax themselves, where the author's rate is not printed. It is the
     * one amount an invoice may work out, by the rule of {@link LineTax}.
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

    private static final String TWO_PLACES = "an amount is written with two decimal places whatever the author "
            + "gave, and the rest is rounded off";
    private static final String PRICE_AS_AN_AMOUNT = "a price is written as an amount is, with two decimal places "
            + "whatever the author gave, and the rest is rounded off";
    private static final String FOUR_PLACES = "a price has the author's decimal places, but no more than four, and "
            + "the rest is rounded off";
    private static final String A_THIRD_PLACE = "every currency is written with two decimal places, and this one has "
            + "three";
    private static final String THE_AUTHORS_PLACES = "a price has the author's decimal places, from two to four, and "
            + "this currency has three, which the preset does not know";
    private static final String QUANTITY_OF_TWO_PLACES = "a quantity is written with two decimal places, and the "
            + "rest is rounded off";
    private static final String MEASURED_QUANTITY = "a quantity with a unit is written with two decimal places, and "
            + "the rest is rounded off";
    private static final String DASH = "a dash is printed where the author gave zero, so the reader does not see the "
            + "quantity. The preset's Javadoc announces it, which does not make it right";
    private static final String BROKEN = "the number is wider than its place, and is broken after its decimal point "
            + "or inside its digits";
    private static final String CODE_APART = "the code and the number are one text, wider than its place, and it is "
            + "broken between them: the number is whole, and its currency is on another line";
    private static final String SHARED_SIGN = "the sign belongs to several currencies, and the preset prints the "
            + "code nowhere. The page says it only where the author writes it in another field too";

    private static final String RATE_NOT_READ = "the tax is always what the amount has over the quantity times the "
            + "price, and never below zero, and the line's rate is not read";
    private static final String NEVER_BELOW_ZERO = "an amount below the quantity times the price is printed as no tax";
    private static final String NOT_CONFIRMED = "what the amount has over the quantity times the price is printed as "
            + "tax, and nothing the author gave says it is one";
    private static final String NOT_THE_RATE = "what the amount has over the quantity times the price is printed as "
            + "tax, and the line's rate gives another one";
    private static final String OTHER_LINE = "what the amount has over the quantity times the price is printed as tax, "
            + "but another line has something else than tax in its amount, so the tax in the totals confirms none";
    private static final String NOTHING_SAID = "a zero is printed where nothing the author gave says the line has no tax";

    static final List<Wrong> WRONG = List.of(
            // decimal places
            wrong("price 0.0035", "0.00", PRICE_AS_AN_AMOUNT, invoicesBut("Metered", "Platform")),
            wrong("price 0.00001", "0.00", PRICE_AS_AN_AMOUNT, invoicesBut("Metered", "Platform")),
            wrong("price 0.00001", "0.0000", FOUR_PLACES, invoices("Metered", "Platform")),
            wrong("price 0.125", "0.12", PRICE_AS_AN_AMOUNT, invoicesBut("Metered", "Platform")),
            wrong("price 12.500", "12.50", PRICE_AS_AN_AMOUNT, invoicesBut("Metered", "Platform")),
            wrong("price 1.005 in KWD", "1.00", PRICE_AS_AN_AMOUNT, invoicesBut("Metered", "Platform")),
            wrong("price 3.25 in KWD", "3.25", A_THIRD_PLACE, invoicesBut("Metered", "Platform")),
            wrong("price 3.25 in KWD", "3.25", THE_AUTHORS_PLACES, invoices("Metered", "Platform")),
            wrong("amount 0.125", "0.12", TWO_PLACES, structuredInvoices()),
            wrong("amount 2.010 in KWD", "2.01", TWO_PLACES, structuredInvoices()),
            wrong("amount 3.25 in KWD", "3.25", A_THIRD_PLACE, structuredInvoices()),
            wrong("row of the totals 0.125", "0.12", TWO_PLACES, structuredInvoices()),
            wrong("row of the totals 5.260 in KWD", "5.26", TWO_PLACES, structuredInvoices()),
            wrong("row of the totals 0.263 in KWD", "0.26", TWO_PLACES, structuredInvoices()),
            wrong("total 0.125", "0.12", TWO_PLACES, structuredInvoices()),
            wrong("total 5.523 in KWD", "5.52", TWO_PLACES, structuredInvoices()),
            wrong("total 1234.567 in KWD", "1,234.57", TWO_PLACES, invoicesBut("Obsidian", "Subscription")),
            wrong("quantity 0.125", "0.13", QUANTITY_OF_TWO_PLACES, invoices("Consulting")),
            wrong("quantity 0.125 hrs", "0.13", QUANTITY_OF_TWO_PLACES, invoices("Consulting")),
            wrong("quantity 0.125 hrs", "0.12", MEASURED_QUANTITY, invoices("Platform")),
            wrong("quantity 3.377", "3.38", QUANTITY_OF_TWO_PLACES, invoices("Consulting")),
            wrong("quantity 3.377 hrs", "3.38", QUANTITY_OF_TWO_PLACES, invoices("Consulting")),
            wrong("quantity 3.377 hrs", "3.38", MEASURED_QUANTITY, invoices("Platform")),
            wrong("quantity 0.0005", "0.00", QUANTITY_OF_TWO_PLACES, invoices("Consulting")),
            wrong("quantity 0.0005 hrs", "0.00", QUANTITY_OF_TWO_PLACES, invoices("Consulting")),
            wrong("quantity 0.0005 hrs", "0.00", MEASURED_QUANTITY, invoices("Platform")),
            wrong("quantity 0", "—", DASH, invoices("Merchant")),
            wrong("quantity 0 hrs", "—", DASH, invoices("Merchant")),

            // large numbers
            wrong("quantity 12345.67", "12345. / 67", BROKEN, invoices("Obsidian")),
            wrong("quantity 12345.67 hrs", "12345. / 67", BROKEN, invoices("Obsidian")),
            wrong("amount 999999999.99", "999,999,999. / 99", BROKEN, invoices("Obsidian")),
            wrong("total 1234.567 in KWD", "1,234. / 57", BROKEN + ". Its third decimal place is rounded off too",
                    invoices("Obsidian")),
            wrong("total 12345.67 in SEK", "12,345. / 67", BROKEN, invoices("Obsidian")),
            wrong("total 1234567.89", "1,234,567. / 89", BROKEN, invoices("Obsidian")),
            wrong("total 999999999.99", "999,999,99 / 9.99", BROKEN, invoices("Obsidian")),
            wrong("total 999999999.99", "999,999,999. / 99", BROKEN, invoices("Payments")),
            wrong("total 1234567.89", "GBP / 1,234,567.89", CODE_APART,
                    invoices("Merchant", "Metered", "Platform", "Workspace")),
            wrong("total 999999999.99", "GBP / 999,999,999.99", CODE_APART,
                    invoices("Merchant", "Metered", "Platform", "Workspace")),

            // currencies
            wrong("the currency in USD", "$", SHARED_SIGN, invoices("LumaStudio", "Obsidian", "Subscription")),
            wrong("the currency in JPY", "¥", SHARED_SIGN, invoices("LumaStudio", "Obsidian", "Subscription")),

            // the tax of a line
            tax("a net amount at 20%", "0.00", RATE_NOT_READ),
            tax("a rate in words", "0.00", RATE_NOT_READ),
            tax("dinars at 5%", "0.50", A_THIRD_PLACE),
            tax("a refund at 20%", "0.00", NEVER_BELOW_ZERO),
            tax("a refund, no rate, confirmed by the total", "0.00", NEVER_BELOW_ZERO),
            tax("a discount in the amount at 20%", "0.00", NEVER_BELOW_ZERO),
            tax("a discount in the amount, no rate", "0.00", NEVER_BELOW_ZERO),
            tax("a net amount, no rate, not explained by the total", "0.00", NOTHING_SAID),
            tax("delivery in the amount, no rate", "10.00", NOT_CONFIRMED),
            tax("delivery in the amount at 20%", "10.00", NOT_THE_RATE),
            tax("a surcharge in the amount at 20%", "30.00", NOT_THE_RATE),
            tax("dinars at 5%, 0.005 too much", "0.51", NOT_THE_RATE + ". Its third decimal place is rounded off too"),
            tax("a line that does not add up beside one without a rate, line 1", "10.00", NOT_THE_RATE),
            tax("a line that does not add up beside one without a rate, line 2", "10.00", OTHER_LINE),
            tax("three lines, the total more than a penny a line off, line 1", "2.01", NOT_CONFIRMED),
            tax("three lines, the total more than a penny a line off, line 2", "2.01", NOT_CONFIRMED),
            tax("three lines, the total more than a penny a line off, line 3", "2.01", NOT_CONFIRMED));

    // ---------------------------------------------------------------- refusals

    /**
     * Every refusal but those of a large figure by the name of its field. Today's do not say which field is
     * too large: the messages name a column by its number. The columns do not grow, and the number is wider
     * than its own.
     */
    static final List<Refused> REFUSED = List.of(
            refused("quantity 12345.67", "Fixed column 2 width", invoices("LumaStudio", "Subscription")),
            refused("quantity 12345.67 hrs", "Fixed column 2 width", invoices("LumaStudio", "Subscription")),
            refused("price -7180.00", "Fixed column 3 width", invoices("Subscription")),
            refused("price 12345.67", "Fixed column 3 width", invoices("Subscription")),
            refused("price 1234567.89", "Fixed column 3 width", invoices("Subscription")),
            refused("price 999999999.99", "Fixed column 3 width", invoices("Subscription")),
            refused("amount -7180.00", "Fixed column 5 width", invoices("Subscription")),
            refused("amount 12345.67", "Fixed column 5 width", invoices("Subscription")),
            refused("amount 1234567.89", "Fixed column 5 width", invoices("Subscription")),
            refused("amount 999999999.99", "Fixed column 5 width", invoices("Subscription")),
            refused("total 1234567.89", "Fixed column 1 width", invoices("Subscription")),
            refused("total 999999999.99", "Fixed column 1 width", invoices("Subscription")),
            refused("total 12345.67 in SEK", "Fixed column 1 width", invoices("Subscription")),
            refused("total 1234.567 in KWD", "Fixed column 1 width", invoices("Subscription")));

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

    private static Wrong tax(String invoice, String says, String cause) {
        return new Wrong("tax of " + invoice, says, cause, invoices("Obsidian"));
    }

    private static Refused refused(String figure, String message, List<String> presets) {
        return new Refused(figure, message, presets);
    }

    private static List<String> invoicesBut(String... names) {
        List<String> others = new ArrayList<>(structuredInvoices());
        Stream.of(names).forEach(name -> others.removeAll(invoices(name)));
        return List.copyOf(others);
    }
}
