package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.RecordFields.Kind;
import com.demcha.compose.document.templates.data.invoice.InvoiceServiceLines.Line;
import com.demcha.compose.document.templates.data.invoice.InvoiceTotalsBlock.Row;
import com.demcha.compose.document.templates.data.invoice.StructuredInvoiceData;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static com.demcha.compose.document.templates.data.InvoiceProposalFieldsTest.assertSame;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The figures of our own sample invoices add up: the lines, the subtotal, the tax and the total.
 *
 * <p>The samples are the documents {@link InvoiceProposalDecisions#SAMPLES} names for the shipped presets.
 * In each that has numbers, a line's amount is its quantity times its price, the lines come to the
 * subtotal, the tax is the subtotal at the rate its label names, and the total is the two together, to the
 * last penny. Where the lines have their tax inside, an amount is that with the tax, and the lines come to
 * the total. The rule is worked out here on {@link BigDecimal}; no preset is asked.</p>
 *
 * <p>This is asked of our samples only. An author's invoice with a discount or a prepayment does not add
 * up like this, and lawfully so: nobody asks it of an author's data.</p>
 *
 * <p>A sample without lines, without a subtotal or without a tax and its rate fails, and so does one with
 * another row in its totals. What else a sample has no figure for is said by the three lists below, each
 * compared both ways.</p>
 *
 * <p>Not read are the other documents of the presets' tests, the long ones among them, and the copies of
 * these samples in the examples.</p>
 */
class InvoiceSampleSumsTest {

    /** The samples whose data takes amounts as texts. They have no number to add up, and nothing here reads them. */
    private static final Set<String> AMOUNTS_AS_TEXTS = Set.of("ClassicInvoice", "ModernInvoice");

    /**
     * The samples whose lines name no tax rate, so that no line can disagree with the tax in the totals.
     * The rate in the label of that tax is the only one there, but for the heading of Obsidian's tax column.
     */
    private static final Set<String> NO_RATE_IN_THE_LINES = Set.of("ConsultingInvoice", "MerchantInvoice",
            "MeteredInvoice", "ObsidianInvoice", "PlatformInvoice", "WorkspaceInvoice");

    /**
     * The samples whose lines have their tax inside the amount, and so no figure of their own that comes to
     * the subtotal. There the quantities times the prices come to it, and the amounts to the total.
     */
    private static final Set<String> TAX_INSIDE_THE_AMOUNTS = Set.of("ObsidianInvoice");

    private static final BigDecimal PENNY = new BigDecimal("0.01");

    private static List<PresetDocument> invoices;
    private static Map<String, StructuredInvoiceData> samples;

    @BeforeAll
    static void readTheSamples() throws IOException {
        invoices = InvoiceMoneyTest.shippedInvoices();
        samples = new TreeMap<>();
        for (PresetDocument invoice : invoices) {
            if (invoice.data() instanceof StructuredInvoiceData data) {
                samples.put(invoice.name(), data);
            }
        }
    }

    @Test
    void everySampleAddsUp() {
        List<String> faults = new ArrayList<>();
        samples.forEach((preset, sample) -> faultsOf(preset, sample).forEach(fault -> faults.add(preset + ", sample "
                + InvoiceProposalDecisions.SAMPLES.get("invoice/" + preset) + ": " + fault)));

        assertThat(samples).describedAs("the samples with numbers").isNotEmpty();
        assertThat(faults).describedAs("what does not add up in our own sample invoices. Mend the sample. Where its "
                + "lines have the tax inside their amounts, name it in InvoiceSampleSumsTest.TAX_INSIDE_THE_AMOUNTS").isEmpty();
    }

    @Test
    void whatASampleHasNoFigureForIsListed() {
        Set<String> texts = new TreeSet<>();
        Set<String> unread = new TreeSet<>();
        for (PresetDocument invoice : invoices) {
            boolean numbers = RecordFields.of(invoice.data()).stream().anyMatch(field -> field.kind() == Kind.NUMBER);
            if (!numbers) {
                texts.add(invoice.name());
            } else if (!samples.containsKey(invoice.name())) {
                unread.add(invoice.name());
            }
        }
        assertThat(unread).describedAs("the samples with numbers in data other than StructuredInvoiceData. Teach "
                + "InvoiceSampleSumsTest to add them up").isEmpty();
        assertSame(texts, AMOUNTS_AS_TEXTS,
                "a sample this test does not add up, and InvoiceSampleSumsTest.AMOUNTS_AS_TEXTS does not say so",
                "a sample whose data has numbers now. Take it off InvoiceSampleSumsTest.AMOUNTS_AS_TEXTS");

        Set<String> withoutRates = new TreeSet<>();
        samples.forEach((preset, sample) -> {
            if (sample.serviceLines().lines().stream().allMatch(line -> line.vatRate().isBlank())) {
                withoutRates.add(preset);
            }
        });
        assertSame(withoutRates, NO_RATE_IN_THE_LINES,
                "a sample whose lines name no tax rate, and InvoiceSampleSumsTest.NO_RATE_IN_THE_LINES does not say so",
                "a sample whose lines name a tax rate now. Take it off InvoiceSampleSumsTest.NO_RATE_IN_THE_LINES");

        assertThat(samples.keySet()).describedAs("the samples, against InvoiceSampleSumsTest.TAX_INSIDE_THE_AMOUNTS. "
                + "Whether the tax is inside is seen by everySampleAddsUp").containsAll(TAX_INSIDE_THE_AMOUNTS);
    }

    @Test
    void aFigureAPennyOffIsSeenInEverySample() {
        soundSamples().forEach((preset, sample) -> {
            List<Line> lines = sample.serviceLines().lines();
            for (int i = 0; i < lines.size(); i++) {
                Line line = lines.get(i);
                assertThat(faultsOf(preset, withLine(sample, i, line.unitPrice(), line.amount().add(PENNY), line.vatRate())))
                        .describedAs("%s, the amount of line %s", preset, i + 1).isNotEmpty();
                // The price of nothing does not count, and Merchant's sample has such a line.
                if (line.quantity().signum() != 0) {
                    assertThat(faultsOf(preset, withLine(sample, i, line.unitPrice().add(PENNY), line.amount(),
                            line.vatRate()))).describedAs("%s, the price of line %s", preset, i + 1).isNotEmpty();
                }
            }
            List<Row> rows = sample.totals().rows();
            for (int i = 0; i < rows.size(); i++) {
                List<Row> changed = new ArrayList<>(rows);
                changed.set(i, new Row(rows.get(i).label(), rows.get(i).amount().subtract(PENNY)));
                assertThat(faultsOf(preset, withRows(sample, changed))).describedAs("%s, %s", preset, rows.get(i)).isNotEmpty();
            }
            assertThat(faultsOf(preset, RecordFields.with(sample, RecordFields.field(sample, "totals.totalAmount"),
                    sample.totals().totalAmount().add(PENNY)))).describedAs("%s, the total", preset)
                    .isNotEmpty().allMatch(fault -> fault.startsWith("the total is "));
        });
    }

    @Test
    void aSampleWithoutItsTaxOrWithARowNobodyReadsIsAFault() {
        soundSamples().forEach((preset, sample) -> {
            Row subtotal = sample.totals().rows().get(0);
            Row tax = sample.totals().rows().get(1);
            for (List<Row> rows : List.of(List.<Row>of(), List.of(subtotal), List.of(tax),
                    List.of(subtotal, new Row("Tax", tax.amount())),
                    List.of(subtotal, tax, new Row("Discount", BigDecimal.ZERO)))) {
                assertThat(faultsOf(preset, withRows(sample, rows))).describedAs("%s with %s", preset, rows)
                        .singleElement().asString().startsWith("the totals have the rows ");
            }
            assertThat(faultsOf(preset, RecordFields.withList(sample, RecordFields.list(sample, "serviceLines.lines[]"),
                    List.of()))).describedAs("%s without lines", preset).contains("there are no lines");
        });
    }

    @Test
    void aRateThatIsNotTheOneInTheTotalsIsAFault() {
        StructuredInvoiceData rated = samples.get("PaymentsInvoice");
        Line line = rated.serviceLines().lines().get(0);
        for (String rate : List.of("5%", "Exempt", "")) {
            assertThat(faultsOf("PaymentsInvoice", withLine(rated, 0, line.unitPrice(), line.amount(), rate)))
                    .describedAs("a line at \"%s\" among lines at 20%%", rate)
                    .anyMatch(fault -> fault.startsWith("the rate of line 1 is \"" + rate + "\""));
        }

        StructuredInvoiceData headed = samples.get("ObsidianInvoice");
        assertThat(faultsOf("ObsidianInvoice", RecordFields.with(headed,
                RecordFields.field(headed, "serviceLines.columns.vat"), "VAT (5%)")))
                .anyMatch(fault -> fault.startsWith("the tax column is headed VAT (5%)"));
    }

    @Test
    void whetherTheTaxIsInsideTheAmountsIsSeen() {
        soundSamples().forEach((preset, sample) -> assertThat(faults(sample, !TAX_INSIDE_THE_AMOUNTS.contains(preset)))
                .describedAs("%s, read the other way", preset).isNotEmpty());
    }

    /** The samples that add up, to be broken. One that does not is reported by {@link #everySampleAddsUp}. */
    private static Map<String, StructuredInvoiceData> soundSamples() {
        Map<String, StructuredInvoiceData> sound = new TreeMap<>(samples);
        sound.entrySet().removeIf(sample -> !faultsOf(sample.getKey(), sample.getValue()).isEmpty());
        assertThat(sound).describedAs("the samples that add up").isNotEmpty();
        return sound;
    }

    private static List<String> faultsOf(String preset, StructuredInvoiceData sample) {
        return faults(sample, TAX_INSIDE_THE_AMOUNTS.contains(preset));
    }

    /** What does not add up in this invoice, in words. */
    private static List<String> faults(StructuredInvoiceData invoice, boolean taxInside) {
        List<Row> subtotals = new ArrayList<>();
        List<Row> others = new ArrayList<>();
        for (Row row : invoice.totals().rows()) {
            (row.label().toLowerCase(Locale.ROOT).startsWith("subtotal") ? subtotals : others).add(row);
        }
        BigDecimal rate = others.size() == 1 ? LineTax.rateNamedIn(others.get(0).label()) : null;
        if (subtotals.size() != 1 || rate == null) {
            return List.of("the totals have the rows " + invoice.totals().rows()
                    + ", not one subtotal and one tax whose label names its rate");
        }
        BigDecimal subtotal = subtotals.get(0).amount();
        BigDecimal tax = others.get(0).amount();
        int places = LineTax.places(invoice.currencyCode());

        List<String> faults = new ArrayList<>();
        if (taxInside && tax.signum() == 0) {
            faults.add("there is no tax, so none is inside the amounts. Take it off TAX_INSIDE_THE_AMOUNTS");
        }
        List<Line> lines = invoice.serviceLines().lines();
        if (lines.isEmpty()) {
            faults.add("there are no lines");
        }
        boolean rated = lines.stream().anyMatch(line -> !line.vatRate().isBlank());
        BigDecimal nets = BigDecimal.ZERO;
        BigDecimal amounts = BigDecimal.ZERO;
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            BigDecimal net = rounded(line.quantity().multiply(line.unitPrice()), places);
            compare(faults, "the amount of line " + (i + 1), line.amount(),
                    taxInside ? net.add(rounded(net.multiply(rate), places)) : net,
                    "its quantity times its price" + (taxInside ? ", with the tax" : ""));
            if (rated && !isRate(rate, line.vatRate())) {
                faults.add("the rate of line " + (i + 1) + " is \"" + line.vatRate() + "\", and the tax in the totals is "
                        + others.get(0).label());
            }
            nets = nets.add(net);
            amounts = amounts.add(line.amount());
        }
        String heading = invoice.serviceLines().columns().vat();
        if (LineTax.rateNamedIn(heading) != null && !isRate(rate, heading)) {
            faults.add("the tax column is headed " + heading + ", and the tax in the totals is " + others.get(0).label());
        }
        compare(faults, "the subtotal", subtotal, nets, "the sum of the quantities times the prices");
        compare(faults, taxInside ? "the total" : "the subtotal", taxInside ? invoice.totals().totalAmount() : subtotal,
                amounts, "the sum of the lines' amounts");
        compare(faults, "the tax", tax, rounded(subtotal.multiply(rate), places), "the subtotal at the rate in "
                + others.get(0).label());
        compare(faults, "the total", invoice.totals().totalAmount(), subtotal.add(tax), "the subtotal and the tax together");
        return faults;
    }

    private static void compare(List<String> faults, String figure, BigDecimal given, BigDecimal due, String from) {
        if (given.compareTo(due) != 0) {
            faults.add(figure + " is " + given.toPlainString() + ", not " + due.toPlainString() + ", " + from);
        }
    }

    private static boolean isRate(BigDecimal rate, String written) {
        BigDecimal named = LineTax.rateNamedIn(written);
        return named != null && named.compareTo(rate) == 0;
    }

    private static BigDecimal rounded(BigDecimal value, int places) {
        return value.setScale(places, RoundingMode.HALF_UP);
    }

    private static StructuredInvoiceData withLine(StructuredInvoiceData sample, int index, BigDecimal price,
                                                  BigDecimal amount, String rate) {
        List<Line> lines = new ArrayList<>(sample.serviceLines().lines());
        Line line = lines.get(index);
        lines.set(index, new Line(line.lineNumber(), line.title(), line.description(), line.servicePeriod(),
                line.quantity(), line.unit(), price, amount, rate, line.icon(), line.region()));
        return RecordFields.withList(sample, RecordFields.list(sample, "serviceLines.lines[]"), lines);
    }

    private static StructuredInvoiceData withRows(StructuredInvoiceData sample, List<Row> rows) {
        return RecordFields.withList(sample, RecordFields.list(sample, "totals.rows[]"), rows);
    }
}
