package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.RecordFields.ListField;
import com.demcha.compose.document.templates.data.invoice.InvoiceServiceLines.Line;
import com.demcha.compose.document.templates.data.invoice.InvoiceTotalsBlock.Row;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * An invoice to draw with figures of one kind in it: a refund, a price of a fraction of a penny, an
 * amount of nine digits, a currency with three decimal places.
 *
 * <p>A figure that may be too large stands in an invoice of its own, so that a refusal is about it.
 * The figures round it are small, and every preset has to draw them. A large tax alone needs a large
 * price and a large amount beside it.</p>
 *
 * @param name      what the invoice is about: the figure that is unlike the others, where there is one
 * @param asks      what is read from it
 * @param code      the currency's code
 * @param lines     the service lines
 * @param rows      the rows of the totals
 * @param total     the total
 * @param mayNotFit the figures that may be too large for their place, in the first line or the first row
 *                  where they are of a line or a row. A preset may refuse one where that was decided for
 *                  it. Empty where every figure has to be drawn
 */
record InvoiceMoneyCase(String name, Asks asks, String code, List<Line> lines, List<Row> rows, BigDecimal total,
                        Set<Figure> mayNotFit) {

    /** What an invoice is drawn to show. */
    enum Asks {
        /** Every quantity, price, amount and total, and what says their currency. */
        FIGURES,
        /** What stands in the column of the lines' tax rates. */
        RATES,
        /** The tax of each line, of a preset that works it out. */
        TAXES
    }

    /** A figure of an invoice, and what the data calls it. */
    enum Figure {
        QUANTITY("quantity", "serviceLines.lines[].quantity"),
        PRICE("price", "serviceLines.lines[].unitPrice"),
        AMOUNT("amount", "serviceLines.lines[].amount"),
        ROW("row of the totals", "totals.rows[].amount"),
        TOTAL("total", "totals.totalAmount");

        final String called;
        final String field;

        Figure(String called, String field) {
            this.called = called;
            this.field = field;
        }

        /** What the lists call the figure with this value, as {@code amount -180.00}. */
        String of(BigDecimal value) {
            return called + " " + value.toPlainString();
        }
    }

    /** An invoice whose lines' taxes are worked out here by hand, and those taxes. */
    record Taxed(InvoiceMoneyCase invoice, List<String> taxes) {
    }

    static final String POUNDS = "GBP";

    /** The code of no currency. */
    static final String UNKNOWN_CODE = "ZZZ";

    /** The label of the tax column. A row of the totals with it and no other word is the tax. */
    static final String TAX_COLUMN = "VAT";

    /** The one figure an invoice is about may be too large for its place from here on, whatever its sign. */
    private static final BigDecimal LARGE = number("1000");

    /** An invoice whose figures all have to be drawn. */
    InvoiceMoneyCase(String name, Asks asks, String code, List<Line> lines, List<Row> rows, BigDecimal total) {
        this(name, asks, code, lines, rows, total, Set.of());
    }

    /**
     * What the taxes have to be: lines with a rate and without, confirmed by the totals and not, with
     * something else than tax in the amount, in currencies with none, two and three decimal places, and
     * taxes of up to nine digits before the decimal point.
     */
    static final List<Taxed> TAXED = List.of(
            taxed("the sample, no rates, confirmed by the total", POUNDS, List.of(line("1", "150.00", "180.00", ""),
                            line("1", "250.00", "300.00", ""), line("1", "200.00", "240.00", ""),
                            line("1", "100.00", "120.00", ""), line("1", "30.00", "36.00", "")),
                    List.of(row("Subtotal", "730.00"), row("VAT (20%)", "146.00")),
                    "30.00", "50.00", "40.00", "20.00", "6.00"),
            taxed("a net amount at 20%", POUNDS, List.of(line("3", "99.90", "299.70", "20%")),
                    List.of(row("VAT", "59.94")), "59.94"),
            taxed("no rates, two of them in the totals", POUNDS, List.of(line("1", "150", "180", ""),
                    line("1", "100", "105", "")), List.of(row("VAT 20%", "30"), row("VAT 5%", "5")), "30.00", "5.00"),
            taxed("a net amount at 0%", POUNDS, List.of(line("1", "150", "150", "0%")), List.of(), "0.00"),
            taxed("a net amount, no rate, not explained by the total", POUNDS, List.of(line("1", "150", "150", "")),
                    List.of(row("VAT (20%)", "146")), ""),
            taxed("delivery in the amount, no rate", POUNDS, List.of(line("1", "100", "110", "")),
                    List.of(row("Delivery", "10")), ""),
            taxed("delivery in the amount, no rate, as much as the exempt subtotal", POUNDS,
                    List.of(line("1", "100", "110", "")), List.of(row("VAT exempt subtotal", "10")), ""),
            taxed("two taxes in the totals, one of them with a word", POUNDS,
                    List.of(line("1", "100", "120", ""), line("1", "100", "100", "")),
                    List.of(row("VAT 20%", "20"), row("VAT on delivery 5%", "5")), "", ""),
            taxed("delivery in the amount at 20%", POUNDS, List.of(line("1", "100", "110", "20%")), List.of(), ""),
            taxed("a discount in the amount at 20%", POUNDS, List.of(line("1", "100", "90", "20%")),
                    List.of(row("VAT", "18")), ""),
            taxed("a refund at 20%", POUNDS, List.of(line("-1", "150", "-180", "20%")), List.of(), "-30.00"),
            taxed("a rate in words", POUNDS, List.of(line("1", "150", "150", "Exempt")), List.of(), "Exempt"),
            taxed("a number without its percent sign", POUNDS, List.of(line("1", "100", "120", "20")),
                    List.of(row("VAT", "20")), ""),
            taxed("a number without its percent sign beside a line without a rate, not counted", POUNDS,
                    List.of(line("1", "100", "120", "20"), line("1", "50", "60", "")), List.of(row("VAT", "10")), "", "10.00"),
            taxed("a number without its percent sign beside a line without a rate, both in the total", POUNDS,
                    List.of(line("1", "100", "120", "20"), line("1", "50", "60", "")), List.of(row("VAT", "30")), "", ""),
            taxed("yen at 10%", "JPY", List.of(line("1", "1234", "1357", "10%")), List.of(), "123"),
            taxed("dinars at 5%", "KWD", List.of(line("1", "10.005", "10.505", "5%")), List.of(), "0.500"),
            taxed("dinars at 5%, 0.005 too much", "KWD", List.of(line("1", "10.000", "10.505", "5%")), List.of(), ""),
            taxed("pounds at 5%, 0.005 too much", POUNDS, List.of(line("1", "10.00", "10.505", "5%")), List.of(), "0.51"),

            taxed("a refund, no rate, confirmed by the total", POUNDS, List.of(line("-1", "150", "-180", "")),
                    List.of(row("VAT", "-30")), "-30.00"),
            taxed("a discount in the amount, no rate", POUNDS, List.of(line("1", "100", "90", "")), List.of(), ""),
            taxed("a surcharge in the amount at 20%", POUNDS, List.of(line("1", "100", "130", "20%")), List.of(), ""),
            taxed("nothing to pay at 20%", POUNDS, List.of(line("1", "0", "0", "20%")), List.of(), "0.00"),
            taxed("a code of no currency at 5%", UNKNOWN_CODE, List.of(line("1", "10.00", "10.50", "5%")), List.of(), "0.50"),
            taxed("no currency at 5%", "", List.of(line("1", "10.00", "10.50", "5%")), List.of(), "0.50"),
            taxed("a line with a rate and one without, confirmed", POUNDS, List.of(line("1", "100", "120", "20%"),
                    line("1", "50", "60", "")), List.of(row("VAT", "30")), "20.00", "10.00"),
            taxed("a line that does not add up beside one without a rate", POUNDS, List.of(line("1", "100", "110", "20%"),
                    line("1", "50", "60", "")), List.of(row("VAT", "10")), "", ""),
            taxed("three lines, the total a penny a line off", POUNDS, List.of(line("1", "10", "12.01", ""),
                    line("1", "10", "12.01", ""), line("1", "10", "12.01", "")), List.of(row("VAT", "6.00")),
                    "2.01", "2.01", "2.01"),
            taxed("three lines, the total more than a penny a line off", POUNDS, List.of(line("1", "10", "12.01", ""),
                    line("1", "10", "12.01", ""), line("1", "10", "12.01", "")), List.of(row("VAT", "5.99")), "", "", ""),

            // one smallest unit off, which is a rounding, and just over it, which is not
            taxed("pounds at 5%, a penny over the tax", POUNDS, List.of(line("1", "10.00", "10.51", "5%")), List.of(), "0.51"),
            taxed("pounds at 5%, more than a penny over the tax", POUNDS, List.of(line("1", "10.00", "10.511", "5%")),
                    List.of(), ""),
            taxed("pounds at 5%, a penny over the net", POUNDS, List.of(line("1", "10.00", "10.01", "5%")), List.of(), "0.50"),
            taxed("pounds at 5%, two pennies over the net", POUNDS, List.of(line("1", "10.00", "10.02", "5%")), List.of(), ""),
            taxed("yen at 10%, one over the tax", "JPY", List.of(line("1", "1000", "1101", "10%")), List.of(), "101"),
            taxed("yen at 10%, two over the tax", "JPY", List.of(line("1", "1000", "1102", "10%")), List.of(), ""),
            taxed("yen at 10%, one over the net", "JPY", List.of(line("1", "1000", "1001", "10%")), List.of(), "100"),
            taxed("yen at 10%, two over the net", "JPY", List.of(line("1", "1000", "1002", "10%")), List.of(), ""),
            taxed("dinars at 5%, 0.001 over the tax", "KWD", List.of(line("1", "10.000", "10.501", "5%")), List.of(), "0.501"),
            taxed("dinars at 5%, 0.002 over the tax", "KWD", List.of(line("1", "10.000", "10.502", "5%")), List.of(), ""),
            taxed("dinars at 5%, 0.001 over the net", "KWD", List.of(line("1", "10.000", "10.001", "5%")), List.of(), "0.500"),
            taxed("dinars at 5%, 0.002 over the net", "KWD", List.of(line("1", "10.000", "10.002", "5%")), List.of(), ""),
            taxed("a refund at 20%, a penny over the tax", POUNDS, List.of(line("-1", "100", "-120.01", "20%")), List.of(),
                    "-20.01"),
            taxed("a refund at 20%, two pennies over the tax", POUNDS, List.of(line("-1", "100", "-120.02", "20%")), List.of(),
                    ""),
            taxed("a refund at 20%, a penny over the net", POUNDS, List.of(line("-1", "100", "-100.01", "20%")), List.of(),
                    "-20.00"),
            taxed("yen, two lines, the total one a line off", "JPY", List.of(line("1", "1000", "1101", ""),
                    line("1", "1000", "1101", "")), List.of(row("VAT", "200")), "101", "101"),
            taxed("yen, two lines, the total more than one a line off", "JPY", List.of(line("1", "1000", "1101", ""),
                    line("1", "1000", "1101", "")), List.of(row("VAT", "199")), "", ""),
            taxed("dinars, two lines, the total 0.001 a line off", "KWD", List.of(line("1", "10.000", "10.501", ""),
                    line("1", "10.000", "10.501", "")), List.of(row("VAT", "1.000")), "0.501", "0.501"),
            taxed("dinars, two lines, the total more than 0.001 a line off", "KWD", List.of(line("1", "10.000", "10.501", ""),
                    line("1", "10.000", "10.501", "")), List.of(row("VAT", "0.999")), "", ""),

            // the net is asked first, a line with a rate counts for the tolerance too, and the taxes are added up rounded
            taxed("pounds at 0%, a penny over the net", POUNDS, List.of(line("1", "10.00", "10.01", "0%")), List.of(), "0.00"),
            taxed("a line with a rate and one without, the total a penny a line off", POUNDS,
                    List.of(line("1", "100", "120", "20%"), line("1", "50", "60", "")), List.of(row("VAT", "29.98")),
                    "20.00", "10.00"),
            taxed("yen, two halves at 10% and a line without a rate, the total one a line off", "JPY",
                    List.of(line("1", "5", "5", "10%"), line("1", "5", "5", "10%"), line("1", "10", "11", "")),
                    List.of(row("VAT", "6")), "1", "1", "1"),
            taxed("a net amount at 250%", POUNDS, List.of(line("1", "10.00", "10.00", "250%")), List.of(), "25.00"),

            // half a penny goes away from zero
            taxed("half a penny of tax at 5%", POUNDS, List.of(line("1", "10.50", "10.50", "5%")), List.of(), "0.53"),
            taxed("half a penny of tax of a refund at 5%", POUNDS, List.of(line("-1", "10.50", "-10.50", "5%")), List.of(),
                    "-0.53"),

            // a delivery and a refund in the other currencies
            taxed("delivery in the amount in yen at 10%", "JPY", List.of(line("1", "1000", "1200", "10%")), List.of(), ""),
            taxed("delivery in the amount in dinars at 5%", "KWD", List.of(line("1", "10.000", "12.000", "5%")), List.of(), ""),
            taxed("a refund in yen at 10%", "JPY", List.of(line("-1", "1000", "-1100", "10%")), List.of(), "-100"),
            taxed("a refund in dinars at 5%", "KWD", List.of(line("-1", "10.000", "-10.500", "5%")), List.of(), "-0.500"),

            // without a rate, one difference above zero and one below may cancel out, so their sum confirms neither
            taxed("a delivery and a discount as large, no rates, no tax in the totals", POUNDS,
                    List.of(line("1", "100", "110", ""), line("1", "100", "90", "")), List.of(row("VAT", "0")), "", ""),
            taxed("a tax, a delivery and a discount as large, no rates, the tax in the totals", POUNDS,
                    List.of(line("1", "100", "120", ""), line("1", "100", "110", ""), line("1", "100", "90", "")),
                    List.of(row("VAT", "20")), "", "", ""),
            taxed("a tax at its rate, a delivery and a discount as large, no rates", POUNDS,
                    List.of(line("1", "100", "120", "20%"), line("1", "100", "110", ""), line("1", "100", "90", "")),
                    List.of(row("VAT", "20")), "20.00", "", ""),
            taxed("a sale and a refund, no rates, the sum in the totals", POUNDS, List.of(line("1", "100", "120", ""),
                    line("-1", "50", "-60", "")), List.of(row("VAT", "10")), "", ""),
            taxed("a sale and a refund at 20%", POUNDS, List.of(line("1", "100", "120", "20%"),
                    line("-1", "50", "-60", "20%")), List.of(row("VAT", "10")), "20.00", "-10.00"),
            taxed("a refund at its rate beside a sale without one, confirmed", POUNDS,
                    List.of(line("-1", "100", "-120", "20%"), line("1", "50", "60", "")), List.of(row("VAT", "-10")),
                    "-20.00", "10.00"),
            taxed("two refunds, no rates, confirmed by the total", POUNDS, List.of(line("-1", "100", "-120", ""),
                    line("-1", "50", "-60", "")), List.of(row("VAT", "-30")), "-20.00", "-10.00"),
            taxed("a line a penny under its net beside a tax, no rates", POUNDS, List.of(line("1", "100", "120", ""),
                    line("1", "10.00", "9.99", "")), List.of(row("VAT", "20")), "20.00", "-0.01"),
            taxed("a line two pennies under its net beside a tax, no rates", POUNDS, List.of(line("1", "100", "120", ""),
                    line("1", "10.00", "9.98", "")), List.of(row("VAT", "20")), "", ""),
            taxed("a line 1.4 pennies under its net beside a tax, no rates", POUNDS, List.of(line("1", "100", "120", ""),
                    line("3", "3.338", "10.00", "")), List.of(row("VAT", "20")), "", ""),
            taxed("dinars, a line 0.001 under its net beside a tax, no rates", "KWD", List.of(line("1", "100", "120", ""),
                    line("1", "10.000", "9.999", "")), List.of(row("VAT", "20")), "20.000", "-0.001"),
            taxed("dinars, a line 0.002 under its net beside a tax, no rates", "KWD", List.of(line("1", "100", "120", ""),
                    line("1", "10.000", "9.998", "")), List.of(row("VAT", "20")), "", ""),
            taxed("yen, a line one under its net beside a tax, no rates", "JPY", List.of(line("1", "1000", "1100", ""),
                    line("1", "10", "9", "")), List.of(row("VAT", "100")), "100", "-1"),
            taxed("yen, a line two under its net beside a tax, no rates", "JPY", List.of(line("1", "1000", "1100", ""),
                    line("1", "10", "8", "")), List.of(row("VAT", "100")), "", ""),
            taxed("a line a penny over its net beside a refund, no rates", POUNDS, List.of(line("-1", "100", "-120", ""),
                    line("1", "10.00", "10.01", "")), List.of(row("VAT", "-20")), "-20.00", "0.01"),
            taxed("a line two pennies over its net beside a refund, no rates", POUNDS,
                    List.of(line("-1", "100", "-120", ""), line("1", "10.00", "10.02", "")), List.of(row("VAT", "-20")),
                    "", ""),
            taxed("a rate in words beside a line without one, confirmed", POUNDS, List.of(line("1", "100", "100", "Exempt"),
                    line("1", "50", "60", "")), List.of(row("VAT", "10")), "Exempt", "10.00"),

            // the ways a percentage is written
            taxed("a rate with a decimal comma", POUNDS, List.of(line("1", "100", "117.50", "17,5%")), List.of(), "17.50"),
            taxed("a rate with a no-break space", POUNDS, List.of(line("1", "100", "120", "20\u00A0%")), List.of(), "20.00"),
            taxed("a rate with a narrow no-break space", POUNDS, List.of(line("1", "100", "120", "20\u202F%")), List.of(),
                    "20.00"),

            largeTax("12,345.67 of it at 20%", "61728.35", "74074.02", "12345.67"),
            largeTax("1,234,567.89 of it at 20%", "6172839.45", "7407407.34", "1234567.89"),
            largeTax("999,999,999.99 of it at 20%", "4999999999.95", "5999999999.94", "999999999.99"));

    /** Every invoice that is drawn. */
    static List<InvoiceMoneyCase> all() {
        InvoiceMoneyCase pounds = ordinaryIn(POUNDS);
        InvoiceMoneyCase kronor = ordinaryIn("SEK");
        // The dinar has three decimal places. The author gives them, or only two.
        InvoiceMoneyCase dinars = new InvoiceMoneyCase("an invoice in KWD", Asks.FIGURES, "KWD",
                List.of(line("2", "1.005", "2.010", ""), line("1", "3.25", "3.25", "")),
                List.of(row("Subtotal", "5.260"), row("Tax", "0.263")), number("5.523"));
        List<InvoiceMoneyCase> cases = new ArrayList<>(List.of(pounds, kronor, dinars));
        for (String code : List.of("USD", "EUR", "JPY", UNKNOWN_CODE, "")) {
            cases.add(ordinaryIn(code));
        }
        for (String value : List.of("0", "-1", "0.125", "3.377", "0.0005", "12345.67")) {
            cases.add(pounds.withQuantity(value, ""));
            cases.add(pounds.withQuantity(value, "hrs"));
        }
        for (String value : List.of("0", "-180.00", "-7180.00", "0.0035", "0.00001", "0.125", "12.500")) {
            cases.add(pounds.with(Figure.PRICE, value));
        }
        for (Figure money : List.of(Figure.AMOUNT, Figure.ROW, Figure.TOTAL)) {
            for (String value : List.of("0", "-180.00", "-7180.00", "0.125")) {
                cases.add(pounds.with(money, value));
            }
        }
        for (Figure money : List.of(Figure.PRICE, Figure.AMOUNT, Figure.ROW, Figure.TOTAL)) {
            for (String value : List.of("12345.67", "1234567.89", "999999999.99")) {
                cases.add(pounds.with(money, value));
            }
        }
        cases.add(kronor.with(Figure.TOTAL, "12345.67"));
        cases.add(dinars.with(Figure.TOTAL, "1234.567"));
        cases.add(new InvoiceMoneyCase("yen without decimal places", Asks.FIGURES, "JPY",
                List.of(line("1", "1000", "1000", ""), line("2", "330", "660", "")),
                List.of(row("Subtotal", "1660"), row("Tax", "166")), number("1826")));
        cases.add(new InvoiceMoneyCase("an invoice that pays back", Asks.FIGURES, POUNDS,
                List.of(line("-1", "180.00", "-180.00", ""), line("1", "-25.00", "-25.00", "")),
                List.of(row("Subtotal", "-205.00"), row("Tax", "-41.00")), number("-246.00")));
        cases.add(new InvoiceMoneyCase("an invoice paid in full in advance", Asks.FIGURES, POUNDS,
                List.of(line("1", "180.00", "180.00", ""), line("0", "0.00", "0.00", "")),
                List.of(row("Subtotal", "180.00"), row("Prepaid", "-180.00")), number("0.00")));
        cases.add(new InvoiceMoneyCase("an invoice paid in part, with a discount and a surcharge", Asks.FIGURES, POUNDS,
                List.of(line("1", "180.00", "162.00", ""), line("1", "25.00", "27.50", "")),
                List.of(row("Subtotal", "189.50"), row("Discount", "-9.50"), row("Surcharge", "12.00"),
                        row("Prepaid", "-100.00")), number("92.00")));
        cases.add(new InvoiceMoneyCase("an invoice at rates of 0% and 20%", Asks.RATES, POUNDS,
                List.of(line("1", "180.00", "180.00", "0%"), line("1", "25.00", "30.00", "20%")),
                List.of(), number("210.00")));
        TAXED.forEach(taxed -> cases.add(taxed.invoice()));
        return List.copyOf(cases);
    }

    /**
     * An invoice whose figures do not follow from one another: no amount is its line's quantity times its
     * price, and no total the sum of what is above it. A preset that works a figure out in place of
     * printing the author's shows another number.
     */
    private static InvoiceMoneyCase ordinaryIn(String code) {
        return new InvoiceMoneyCase("an invoice in " + (code.isEmpty() ? "no currency" : code), Asks.FIGURES, code,
                List.of(line("2", "1.10", "2.00", ""), line("3", "1.30", "4.10", "")),
                List.of(row("Subtotal", "6.30"), row("Tax", "0.70")), number("6.60"));
    }

    /** This invoice with one figure changed. */
    private InvoiceMoneyCase with(Figure figure, String written) {
        BigDecimal value = number(written);
        Line line = lines.get(0);
        Line changed = switch (figure) {
            case PRICE -> line(line.quantity(), "", value, line.amount(), "");
            case AMOUNT -> line(line.quantity(), "", line.unitPrice(), value, "");
            default -> line;
        };
        return new InvoiceMoneyCase(figure.of(value) + inCurrency(code), Asks.FIGURES, code,
                List.of(changed, lines.get(1)),
                List.of(figure == Figure.ROW ? new Row(rows.get(0).label(), value) : rows.get(0), rows.get(1)),
                figure == Figure.TOTAL ? value : total, ifLarge(value, figure));
    }

    private InvoiceMoneyCase withQuantity(String written, String unit) {
        BigDecimal value = number(written);
        Line line = lines.get(0);
        return new InvoiceMoneyCase((Figure.QUANTITY.of(value) + " " + unit).strip(), Asks.FIGURES, code,
                List.of(line(value, unit, line.unitPrice(), line.amount(), ""), lines.get(1)), rows, total,
                ifLarge(value, Figure.QUANTITY));
    }

    private static Set<Figure> ifLarge(BigDecimal value, Figure figure) {
        return value.abs().compareTo(LARGE) >= 0 ? Set.of(figure) : Set.of();
    }

    private static Taxed taxed(String name, String code, List<Line> lines, List<Row> rows, String... taxes) {
        return new Taxed(new InvoiceMoneyCase(name, Asks.TAXES, code, lines, rows, number("0")), List.of(taxes));
    }

    /** One line at 20%, whose price and amount may be too large for their place. */
    private static Taxed largeTax(String name, String price, String amount, String tax) {
        return new Taxed(new InvoiceMoneyCase(name, Asks.TAXES, POUNDS, List.of(line("1", price, amount, "20%")),
                List.of(), number("0"), Set.of(Figure.PRICE, Figure.AMOUNT)), List.of(tax));
    }

    private static Line line(String quantity, String price, String amount, String rate) {
        return line(number(quantity), "", number(price), number(amount), rate);
    }

    private static Line line(BigDecimal quantity, String unit, BigDecimal price, BigDecimal amount, String rate) {
        return new Line(0, "", "", "", quantity, unit, price, amount, rate);
    }

    private static Row row(String label, String amount) {
        return new Row(label, number(amount));
    }

    private static BigDecimal number(String written) {
        return new BigDecimal(written);
    }

    /** What the lists add to a figure that is not in pounds. */
    static String inCurrency(String code) {
        return code.equals(POUNDS) ? "" : " in " + (code.isEmpty() ? "no currency" : code);
    }

    /** The marks of the labels: first the heading of the table, then each line, each row and the total. */
    List<String> marks() {
        return Stream.of(IntStream.rangeClosed(0, lines.size()).mapToObj(FieldSurvey::textMark),
                IntStream.range(0, rows.size()).mapToObj(this::markOfRow), Stream.of(markOfTotal()))
                .flatMap(mark -> mark).toList();
    }

    String markOfLine(int line) {
        return FieldSurvey.textMark(1 + line);
    }

    /** Without a letter: another word after the label of the tax would make the row something else. */
    String markOfRow(int row) {
        return "#" + (100 + row);
    }

    String markOfTotal() {
        return FieldSurvey.textMark(1 + lines.size() + rows.size());
    }

    /**
     * The preset's sample with these figures in it, a mark in the label of each. What else the sample
     * says of its currency, an entry of its heading or of its payment details, is taken out: it would
     * answer for the figures.
     */
    Object in(Object sample) {
        Object data = sample;
        String said = (String) RecordFields.get(sample, RecordFields.field(sample, "currencyCode"));
        for (ListField list : RecordFields.listsOf(sample)) {
            List<Object> elements = RecordFields.elementsOrSample(sample, list);
            List<Object> silent = elements.stream()
                    .filter(element -> said.isEmpty() || !element.toString().contains(said)).toList();
            if (silent.size() < elements.size()) {
                data = RecordFields.withList(data, list, silent);
            }
        }
        data = RecordFields.withList(data, RecordFields.list(data, "serviceLines.lines[]"), IntStream
                .range(0, lines.size()).mapToObj(i -> marked(lines.get(i), i + 1, markOfLine(i))).toList());
        data = RecordFields.withList(data, RecordFields.list(data, "totals.rows[]"), IntStream
                .range(0, rows.size()).mapToObj(i -> new Row(rows.get(i).label() + " " + markOfRow(i),
                        rows.get(i).amount())).toList());
        data = with(data, "serviceLines.columns.description", FieldSurvey.textMark(0));
        data = with(data, "serviceLines.columns.vat", TAX_COLUMN);
        data = with(data, "totals.totalLabel", markOfTotal());
        data = with(data, "totals.totalAmount", total);
        data = with(data, "currencyCode", "");
        for (String mark : Stream.of(code, said).filter(each -> !each.isEmpty()).toList()) {
            if (data.toString().contains(mark)) {
                throw new IllegalStateException("the sample says " + mark + " outside its currency code");
            }
        }
        return with(data, "currencyCode", code);
    }

    private static Object with(Object data, String field, Object value) {
        return RecordFields.with(data, RecordFields.field(data, field), value);
    }

    private static Line marked(Line line, int number, String mark) {
        return new Line(number, mark, "", "", line.quantity(), line.unit(), line.unitPrice(), line.amount(), line.vatRate());
    }
}
