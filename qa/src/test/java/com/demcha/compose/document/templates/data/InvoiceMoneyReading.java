package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.FieldSurvey.Task;
import com.demcha.compose.document.templates.data.InvoiceMoneyCase.Asks;
import com.demcha.compose.document.templates.data.InvoiceMoneyCase.Figure;
import com.demcha.compose.document.templates.data.invoice.InvoiceServiceLines.Line;
import com.demcha.compose.document.templates.data.invoice.InvoiceTotalsBlock.Row;
import com.demcha.compose.document.templates.data.invoice.StructuredInvoiceData;

import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What the invoices print for the figures of every {@link InvoiceMoneyCase}.
 *
 * <p>A figure is right when the number on the page is the author's: the same value, with as many decimal
 * places as the author gave and no fewer than two or than the currency has, its minus against it, all on
 * one line. A quantity needs the value only. Before a number may stand the currency's code or its sign
 * and nothing else. Where the sign is one that several currencies share, or there is none, the code has
 * to be somewhere on the page. No other currency's code or sign may be there that the author did not
 * write. A figure in {@link InvoiceMoneyCase#mayNotFit()} may be refused by the name of its field, where
 * {@link InvoiceMoneyDecisions#REFUSED_BY_NAME} says that was decided for the preset.</p>
 *
 * @param figures what became of each figure, by preset and by what the figure is called
 * @param unread  what could not be read, and why
 */
record InvoiceMoneyReading(Map<String, Map<String, Figured>> figures, List<String> unread) {

    enum State {
        RIGHT,
        /** The page says something else. */
        WRONG,
        /** The preset does not draw the invoice, and has no reason to or does not say which field it is. */
        REFUSED,
        /**
         * The preset does not draw the invoice, and its message names the figure too large for its place. It may
         * do so only for the figures of {@link InvoiceMoneyDecisions#REFUSED_BY_NAME}.
         */
        REFUSED_BY_NAME
    }

    /**
     * What became of one figure.
     *
     * @param state what became of it
     * @param says  what the page says in its place, without a currency that stands where it should, or the
     *              preset's message
     */
    record Figured(State state, String says) {
    }

    private record Found(String preset, String invoice, String figure, Figured figured) {
    }

    /** The signs the presets write currencies with, those of the invoices drawn here. */
    private static final Map<String, String> SIGNS = Map.of("GBP", "£", "EUR", "€", "USD", "$", "JPY", "¥");

    /** The signs that belong to more than one currency. */
    private static final Set<String> SHARED_SIGNS = Set.of("$", "¥");

    private static final Pattern MONEY = Pattern.compile(
            "(?<before>[-\u2212]?)(?<currency>[^-\u2212\\d]*?)(?<after>[-\u2212]?)(?<number>(\\d{1,3}(,\\d{3})+|\\d+)(\\.\\d+)?)");
    private static final Pattern CURRENCY_WORD = Pattern.compile("(?<![A-Za-z])[A-Z]{3}(?![A-Za-z])|\\p{Sc}");

    /** A field of the data as a message names it: a part of the invoice, and a path from there. */
    private static final Pattern FIELD = Pattern.compile("\\bcurrencyCode\\b|\\b(?:"
            + Stream.of(StructuredInvoiceData.class.getRecordComponents()).map(RecordComponent::getName)
            .collect(Collectors.joining("|")) + ")\\.[\\w.\\[\\]]*\\w");

    /** Draws with every preset the invoices that ask something of it, and reads them. */
    static InvoiceMoneyReading of(List<PresetDocument> presets, List<InvoiceMoneyCase> invoices, int threads) {
        List<String> unread = new ArrayList<>();
        List<Task<List<Found>>> tasks = new ArrayList<>();
        for (PresetDocument preset : presets) {
            for (InvoiceMoneyCase invoice : invoices) {
                if (isAsked(preset.name(), invoice.asks())) {
                    tasks.add(new Task<>(preset.name() + ", " + invoice.name(), () -> read(preset, invoice)));
                }
            }
        }
        Map<String, Map<String, Figured>> figures = new TreeMap<>();
        for (List<Found> found : FieldSurvey.onThreads(threads, tasks)) {
            for (Found one : found) {
                if (one.figure() == null) {
                    unread.add(one.preset() + ", " + one.invoice() + ": " + one.figured().says());
                    continue;
                }
                Figured other = figures.computeIfAbsent(one.preset(), any -> new TreeMap<>())
                        .putIfAbsent(one.figure(), one.figured());
                if (other != null && !other.equals(one.figured())) {
                    unread.add(one.preset() + ", " + one.figure() + ": " + one.figured() + " in " + one.invoice()
                            + " and " + other + " in another. The preset prints one figure in two ways, or two "
                            + "cases of InvoiceMoneyCase have one name");
                }
            }
        }
        return new InvoiceMoneyReading(figures, List.copyOf(unread));
    }

    /** The figures in this state, one for each preset and figure, with what is said of it. */
    Map<String, String> in(State state) {
        Map<String, String> found = new TreeMap<>();
        figures.forEach((preset, all) -> all.forEach((figure, figured) -> {
            if (figured.state() == state) {
                found.put(preset + ", " + figure, figured.says());
            }
        }));
        return found;
    }

    /**
     * Taxes are asked only of the presets that work them out, and rates only of those that print them.
     * What a preset prints between the price and the amount and nobody asked for is unread, so another
     * preset that starts to work out a tax does not go by.
     */
    private static boolean isAsked(String preset, Asks asks) {
        return switch (asks) {
            case FIGURES -> true;
            case TAXES -> InvoiceMoneyDecisions.WORKS_OUT_THE_TAX.contains(preset);
            case RATES -> !InvoiceMoneyDecisions.WORKS_OUT_THE_TAX.contains(preset)
                    && !InvoiceProposalDecisions.LISTS.isNotPrinted(preset, "serviceLines.lines[].vatRate");
        };
    }

    private static List<Found> read(PresetDocument preset, InvoiceMoneyCase invoice) {
        List<Found> found = new ArrayList<>();
        Object data = invoice.in(preset.data());
        try {
            PrintedInvoice page = PrintedInvoice.of(preset.pdf(data));
            read(page, preset.name(), invoice).forEach((figure, figured) ->
                    found.add(new Found(preset.name(), invoice.name(), figure, figured)));
            if (invoice.asks() == Asks.FIGURES) {
                found.add(new Found(preset.name(), invoice.name(), "the currency" + InvoiceMoneyCase.inCurrency(invoice.code()),
                        currency(page.words(), data.toString(), invoice.code())));
            }
        } catch (PresetDocument.Refused refused) {
            found.add(new Found(preset.name(), invoice.name(), invoice.name(),
                    refusal(refused.getMessage(), invoice.mayNotFit())));
        } catch (IllegalStateException unreadable) {
            found.add(new Found(preset.name(), invoice.name(), null, new Figured(State.WRONG, unreadable.getMessage())));
        }
        return found;
    }

    private static Map<String, Figured> read(PrintedInvoice page, String preset, InvoiceMoneyCase invoice) {
        Map<String, Figured> read = new TreeMap<>();
        List<LineTax> taxes = LineTax.of(invoice.code(), InvoiceMoneyCase.TAX_COLUMN, invoice.lines(), invoice.rows());
        for (int i = 0; i < invoice.lines().size(); i++) {
            Line line = invoice.lines().get(i);
            List<String> cells = page.beside(invoice.markOfLine(i), invoice.marks());
            if (cells.size() < 3 || cells.size() > 4) {
                throw new IllegalStateException("beside line " + (i + 1) + " stand " + cells
                        + ", not a quantity, a price and an amount with a tax or without");
            }
            String between = cells.size() == 4 ? cells.get(2) : "";
            switch (invoice.asks()) {
                case FIGURES -> {
                    if (!between.isEmpty() && !InvoiceMoneyDecisions.WORKS_OUT_THE_TAX.contains(preset)) {
                        throw new IllegalStateException("between the price and the amount stands " + between
                                + ", and the author gave no rate. A preset that works out a tax goes into "
                                + "InvoiceMoneyDecisions.WORKS_OUT_THE_TAX");
                    }
                    put(read, (Figure.QUANTITY.of(line.quantity()) + " " + line.unit()).strip(),
                            quantity(cells.get(0), line.quantity(), line.unit()));
                    put(read, Figure.PRICE.of(line.unitPrice()) + InvoiceMoneyCase.inCurrency(invoice.code()),
                            money(cells.get(1), line.unitPrice(), invoice.code()));
                    put(read, Figure.AMOUNT.of(line.amount()) + InvoiceMoneyCase.inCurrency(invoice.code()),
                            money(cells.get(cells.size() - 1), line.amount(), invoice.code()));
                }
                case RATES -> put(read, "rate " + line.vatRate(), words(between, line.vatRate(), invoice.code()));
                case TAXES -> put(read, "tax of " + invoice.name()
                                + (invoice.lines().size() > 1 ? ", line " + (i + 1) : ""),
                        taxes.get(i).value() == null ? words(between, taxes.get(i).words(), invoice.code())
                                : money(between, taxes.get(i).value(), invoice.code()));
            }
        }
        if (invoice.asks() == Asks.FIGURES) {
            for (int i = 0; i < invoice.rows().size(); i++) {
                Row row = invoice.rows().get(i);
                put(read, Figure.ROW.of(row.amount()) + InvoiceMoneyCase.inCurrency(invoice.code()),
                        money(beside(page, invoice.markOfRow(i), invoice), row.amount(), invoice.code()));
            }
            put(read, Figure.TOTAL.of(invoice.total()) + InvoiceMoneyCase.inCurrency(invoice.code()),
                    money(beside(page, invoice.markOfTotal(), invoice), invoice.total(), invoice.code()));
        }
        return read;
    }

    private static void put(Map<String, Figured> read, String figure, Figured figured) {
        Figured other = read.putIfAbsent(figure, figured);
        if (other != null && !other.equals(figured)) {
            throw new IllegalStateException(figure + " is twice in the invoice, once " + other + " and once " + figured);
        }
    }

    private static String beside(PrintedInvoice page, String mark, InvoiceMoneyCase invoice) {
        List<String> cells = page.beside(mark, invoice.marks());
        if (cells.size() != 1) {
            throw new IllegalStateException("beside the total or the row " + mark + " stand " + cells + ", not one figure");
        }
        return cells.get(0);
    }

    /** What the page says for an amount of money the author gave. */
    static Figured money(String says, BigDecimal given, String code) {
        String sign = SIGNS.getOrDefault(code, code);
        Matcher money = MONEY.matcher(says);
        if (!money.matches()) {
            return wrong(says, code);
        }
        String before = money.group("before");
        String currency = money.group("currency");
        boolean joined = before.isEmpty() || money.group("after").isEmpty() && currency.equals(currency.strip());
        BigDecimal number = new BigDecimal(money.group("number").replace(",", ""));
        BigDecimal value = before.isEmpty() && money.group("after").isEmpty() ? number : number.negate();
        int places = Math.max(Math.max(2, LineTax.places(code)), given.scale());
        boolean right = joined && List.of("", code, sign).contains(currency.replaceFirst(" $", ""))
                && value.compareTo(given) == 0 && value.scale() == places && !isMinusZero(says, given);
        return right ? new Figured(State.RIGHT, "") : wrong(says, code);
    }

    /**
     * What the page says, without the currency where that stands as it should: before the number and its
     * minus, or between a minus and the number with no space. Anywhere else it is part of what is wrong.
     */
    private static Figured wrong(String says, String code) {
        String currency = "(?:" + Pattern.quote(code) + "|" + Pattern.quote(SIGNS.getOrDefault(code, code)) + ")";
        return new Figured(State.WRONG, says.replaceFirst(
                "^(?:([-\u2212])" + currency + "(?=\\d)|" + currency + " ?(?=[-\u2212\\d]))", "$1"));
    }

    /** What the page says for a quantity, whose unit may follow it or stand under it. */
    static Figured quantity(String says, BigDecimal given, String unit) {
        String number = says;
        for (String between : List.of(" ", PrintedInvoice.NEXT_LINE)) {
            if (!unit.isEmpty() && says.endsWith(between + unit)) {
                number = says.substring(0, says.length() - (between + unit).length());
            }
        }
        Matcher parts = MONEY.matcher(number);
        boolean right = parts.matches() && parts.group("currency").isEmpty() && parts.group("after").isEmpty()
                && new BigDecimal(number.replace(",", "").replace('\u2212', '-')).compareTo(given) == 0
                && !isMinusZero(number, given);
        return new Figured(right ? State.RIGHT : State.WRONG, right ? "" : number);
    }

    /** Whether the page has a minus against a zero, which a comparison of the values does not tell. */
    private static boolean isMinusZero(String says, BigDecimal given) {
        return given.signum() == 0 && (says.contains("-") || says.contains("\u2212"));
    }

    /** What the page says where it has to say these words, or nothing. */
    private static Figured words(String says, String given, String code) {
        return says.equals(given) ? new Figured(State.RIGHT, "") : wrong(says, code);
    }

    /**
     * What tells the reader the invoice's currency.
     *
     * @param words what the page says
     * @param data  what the author wrote
     * @param code  the currency's code, empty where the data names none
     */
    static Figured currency(String words, String data, String code) {
        Set<String> marks = CURRENCY_WORD.matcher(words).results().map(result -> result.group())
                .filter(mark -> mark.length() == 1 || isACurrency(mark)).collect(Collectors.toCollection(TreeSet::new));
        String sign = SIGNS.getOrDefault(code, code);
        boolean signed = !sign.equals(code) && words.contains(sign);
        boolean named = code.isEmpty() || signed && !SHARED_SIGNS.contains(sign)
                || Pattern.compile("(?<![A-Za-z])" + Pattern.quote(code) + "(?![A-Za-z])").matcher(words).find();
        marks.removeIf(mark -> mark.equals(code) || mark.equals(sign) || data.contains(mark));
        if (!named && signed) {
            marks.add(sign);
        }
        return new Figured(named && marks.isEmpty() ? State.RIGHT : State.WRONG, String.join(" ", marks));
    }

    private static boolean isACurrency(String word) {
        return Currency.getAvailableCurrencies().stream().anyMatch(currency -> currency.getCurrencyCode().equals(word));
    }

    /**
     * What became of an invoice the preset does not draw. It is refused by name only where the message names
     * one field, that of a figure which may be too large: with the number of the first line or row, where it
     * gives a number. The number of a column names no field.
     *
     * @param message   what the preset says
     * @param mayNotFit the figures that may be too large, none where all of them have to be drawn
     */
    static Figured refusal(String message, Set<Figure> mayNotFit) {
        Set<String> named = FIELD.matcher(message).results().map(field -> field.group().replace("[0]", "[]"))
                .collect(Collectors.toSet());
        boolean byName = mayNotFit.stream().anyMatch(figure -> named.equals(Set.of(figure.field)));
        return new Figured(byName ? State.REFUSED_BY_NAME : State.REFUSED, message);
    }
}
