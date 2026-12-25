package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.ShippedPresetLayoutSnapshotCoverageTest;
import com.demcha.compose.document.templates.data.InvoiceMoneyDecisions.Refused;
import com.demcha.compose.document.templates.data.InvoiceMoneyDecisions.Wrong;
import com.demcha.compose.document.templates.data.InvoiceMoneyReading.State;
import com.demcha.compose.document.templates.data.RecordFields.Kind;
import com.demcha.compose.document.templates.data.invoice.StructuredInvoiceData;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static com.demcha.compose.document.templates.data.InvoiceProposalFieldsTest.assertSame;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every invoice that takes its amounts as numbers prints them as the author gave them: refunds, zeros,
 * prices of a fraction of a penny, amounts of nine digits, currencies with none, two and three decimal
 * places, a code of no currency and none at all.
 *
 * <p>The presets come from the scan of the shipped sources and are told by the data they take, so a new
 * one is checked without anyone adding it here. Each draws the invoices of {@link InvoiceMoneyCase}, and
 * a figure on the page is found by the mark in the label it stands beside ({@link PrintedInvoice}). What
 * is not right is compared with {@link InvoiceMoneyDecisions} both ways: a wrong number that is not
 * listed fails, and so does a listed one that is mended or is wrong in another way. An invoice a preset
 * does not draw is held against the lists there too, whatever its message names.</p>
 *
 * <p>The figures are the author's and nothing here adds them up; whether our own samples add up is asked by
 * {@link InvoiceSampleSumsTest}. The one figure an invoice may work out is the tax of a line, and what that
 * has to be is worked out by {@link LineTax}, which knows no preset.</p>
 *
 * <p>What this does not see:</p>
 * <ul>
 *   <li>the invoices and proposals that take their amounts as texts. Those print them as they stand,
 *       and {@link InvoiceProposalFieldsTest} looks for them;</li>
 *   <li>whether a figure can be read. A number under a shape, over another cell or outside the page
 *       counts as printed;</li>
 *   <li>a value between those tried: a number that fits at five digits and at seven is not tried at
 *       six;</li>
 *   <li>large, small and negative figures in a currency other than the pound, but for two totals and an
 *       invoice in yen with figures of up to 1,826. A code of three letters leaves a number less room than
 *       a sign does;</li>
 *   <li>a figure that loses its currency's sign while another on the page keeps it: the currency has to be
 *       named once, not beside every figure;</li>
 *   <li>missing thousands separators: 1234.50 is as right as 1,234.50;</li>
 *   <li>the tax a preset works out, but in the invoices that ask for it;</li>
 *   <li>a second place where a preset prints one of these figures, under a label of its own.</li>
 * </ul>
 */
class InvoiceMoneyTest {

    private static final Path TEMPLATES = Path.of("..", "templates", "src", "main", "java",
            "com", "demcha", "compose", "document", "templates");

    private static final Pattern DOUBLE = Pattern.compile("\\b(doubleValue|floatValue|parseDouble|parseFloat)\\b"
            + "|\\b(Double|Float)\\s*(\\.|::)\\s*valueOf\\b|\\bnew\\s+(Double|Float)\\b");

    private static List<PresetDocument> invoices;
    private static InvoiceMoneyReading reading;

    @BeforeAll
    static void readEveryInvoice() throws IOException {
        invoices = shippedInvoices();
        reading = PresetDocument.withRefusalsUnlogged(() -> InvoiceMoneyReading.of(
                invoices.stream().filter(invoice -> invoice.data() instanceof StructuredInvoiceData).toList(),
                InvoiceMoneyCase.all(), Runtime.getRuntime().availableProcessors()));
    }

    /** The invoices that ship, from the scan of the sources, each with its sample. One without a sample fails. */
    static List<PresetDocument> shippedInvoices() throws IOException {
        List<PresetDocument> shipped = new ArrayList<>();
        for (String preset : new TreeSet<>(ShippedPresetLayoutSnapshotCoverageTest.shippedPresets())) {
            if (preset.startsWith("invoice/")) {
                String sample = InvoiceProposalDecisions.SAMPLES.get(preset);
                assertThat(sample).describedAs("the sample document of %s. Name it in InvoiceProposalDecisions.SAMPLES",
                        preset).isNotNull();
                shipped.add(PresetDocument.of(preset, sample));
            }
        }
        return List.copyOf(shipped);
    }

    @Test
    void everyInvoiceThatTakesNumbersIsRead() {
        Set<String> withNumbers = new TreeSet<>();
        for (PresetDocument invoice : invoices) {
            if (RecordFields.of(invoice.data()).stream().anyMatch(field -> field.kind() == Kind.NUMBER)) {
                withNumbers.add(invoice.name());
            }
        }

        assertThat(withNumbers).describedAs("the invoices whose data has numbers").isNotEmpty();
        assertThat(reading.figures().keySet())
                .describedAs("the invoices that were read, against those whose data has numbers. "
                        + "InvoiceMoneyCase.in fills StructuredInvoiceData only: teach it the other data")
                .isEqualTo(withNumbers);
    }

    @Test
    void nothingIsLeftUnread() {
        assertThat(reading.unread()).describedAs("the figures nothing could be said of. Look at the preset first: where "
                + "one figure is printed in two ways, one of them is most likely a wrong number. Then whether it draws "
                + "its figures in a way PrintedInvoice does not know, and last whether an invoice of InvoiceMoneyCase "
                + "is at fault").isEmpty();
    }

    @Test
    void theFiguresPrintedWrongAreTheListedOnes() {
        Map<String, String> listed = new TreeMap<>();
        for (Wrong wrong : InvoiceMoneyDecisions.WRONG) {
            for (String preset : wrong.presets()) {
                assertThat(listed.put(preset + ", " + wrong.figure(), wrong.says()))
                        .describedAs("InvoiceMoneyDecisions.WRONG names %s of %s once", wrong.figure(), preset).isNull();
            }
        }

        assertSame(printed(reading.in(State.WRONG)), printed(listed),
                "not what the author gave, and not on InvoiceMoneyDecisions.WRONG. Print the author's number",
                "a listed figure that is right now, or is wrong in another way. Take it off InvoiceMoneyDecisions.WRONG");
    }

    @Test
    void theFiguresRefusedWithoutTheFieldsNameAreTheListedOnes() {
        assertRefused(State.REFUSED, "REFUSED", InvoiceMoneyDecisions.REFUSED,
                "the preset does not draw the invoice with this figure, and InvoiceMoneyDecisions.REFUSED does not say "
                        + "so. Draw it");
    }

    @Test
    void theFiguresRefusedByTheFieldsNameAreTheOnesDecidedOn() {
        assertRefused(State.REFUSED_BY_NAME, "REFUSED_BY_NAME", InvoiceMoneyDecisions.REFUSED_BY_NAME,
                "the preset does not draw the invoice with this figure, and names its field. That is not enough: draw it, "
                        + "with the number whole, after wrapping or on the next page. Where neither helps, the refusal is a "
                        + "decision to be taken, and then goes on InvoiceMoneyDecisions.REFUSED_BY_NAME");
    }

    /**
     * Holds the figures refused in this way against their list both ways. A refusal is shown with what the
     * preset says, or with the listed part of it where that is what it says.
     */
    private static void assertRefused(State state, String list, List<Refused> decisions, String notListed) {
        Map<String, String> listed = new TreeMap<>();
        for (Refused refusal : decisions) {
            for (String preset : refusal.presets()) {
                assertThat(listed.put(preset + ", " + refusal.figure(), refusal.message()))
                        .describedAs("InvoiceMoneyDecisions.%s names %s of %s once", list, refusal.figure(), preset).isNull();
            }
        }
        Map<String, String> refused = reading.in(state);
        refused.replaceAll((figure, says) -> listed.containsKey(figure) && says.contains(listed.get(figure))
                ? listed.get(figure) : says);

        assertSame(refusals(refused), refusals(listed), notListed,
                "a listed refusal the preset no longer makes, or makes with another message. Take it off "
                        + "InvoiceMoneyDecisions." + list);
    }

    private static Set<String> refusals(Map<String, String> figures) {
        Set<String> refusals = new TreeSet<>();
        figures.forEach((figure, says) -> refusals.add(figure + " is refused with \"" + says + "\""));
        return refusals;
    }

    /**
     * No amount of an invoice goes through a {@code double}, which cannot hold most decimal fractions.
     *
     * <p>This is a search of the sources of the invoices and their data for the calls that make a
     * {@code double} of a number or a text. It does not see such a call in a class outside those two
     * folders that a preset hands an amount to, nor one that goes by another name, and it takes the name
     * in a comment for a call. A field of the data that is itself a {@code double} is found by
     * {@link RecordFields}, which does not know the type.</p>
     */
    @Test
    void noAmountGoesThroughADouble() throws IOException {
        assertThat(doublesIn(TEMPLATES.resolve("invoice"))).describedAs("in the invoices").isEmpty();
        assertThat(doublesIn(TEMPLATES.resolve("data").resolve("invoice"))).describedAs("in the invoices' data").isEmpty();
    }

    /** The lines under this folder that make a {@code double} of something, with their files. A folder without sources fails. */
    static List<String> doublesIn(Path folder) throws IOException {
        List<String> found = new ArrayList<>();
        try (Stream<Path> files = Files.walk(folder)) {
            List<Path> sources = files.filter(file -> file.toString().endsWith(".java")).sorted().toList();
            assertThat(sources).describedAs("the sources under %s", folder).isNotEmpty();
            for (Path source : sources) {
                Files.readAllLines(source).stream().filter(line -> DOUBLE.matcher(line).find())
                        .forEach(line -> found.add(source.getFileName() + ": " + line.strip()));
            }
        }
        return found;
    }

    private static Set<String> printed(Map<String, String> figures) {
        Set<String> printed = new TreeSet<>();
        figures.forEach((figure, says) -> printed.add(figure + " is printed as \"" + says + "\""));
        return printed;
    }
}
