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
 * listed fails, and so does a listed one that is mended or is wrong in another way.</p>
 *
 * <p>The figures are the author's and nothing here adds them up. The one an invoice may work out is the
 * tax of a line, and what that has to be is worked out by {@link LineTax}, which knows no preset.</p>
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
        invoices = new ArrayList<>();
        for (String preset : new TreeSet<>(ShippedPresetLayoutSnapshotCoverageTest.shippedPresets())) {
            if (preset.startsWith("invoice/")) {
                String sample = InvoiceProposalDecisions.SAMPLES.get(preset);
                assertThat(sample).describedAs("the sample document of %s. Name it in InvoiceProposalDecisions.SAMPLES",
                        preset).isNotNull();
                invoices.add(PresetDocument.of(preset, sample));
            }
        }
        reading = PresetDocument.withRefusalsUnlogged(() -> InvoiceMoneyReading.of(
                invoices.stream().filter(invoice -> invoice.data() instanceof StructuredInvoiceData).toList(),
                InvoiceMoneyCase.all(), Runtime.getRuntime().availableProcessors()));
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
        assertThat(reading.unread()).describedAs("the figures that could not be told apart on the page. Either the "
                + "preset draws them in a way PrintedInvoice does not know, or an invoice of InvoiceMoneyCase is at fault")
                .isEmpty();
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
        Map<String, String> refused = reading.in(State.REFUSED);
        Map<String, String> listed = new TreeMap<>();
        for (Refused refusal : InvoiceMoneyDecisions.REFUSED) {
            for (String preset : refusal.presets()) {
                assertThat(listed.put(preset + ", " + refusal.figure(), refusal.message()))
                        .describedAs("InvoiceMoneyDecisions.REFUSED names %s of %s once", refusal.figure(), preset).isNull();
            }
        }

        assertSame(refused.keySet(), listed.keySet(),
                "the preset does not draw the invoice with this figure, and it is not on InvoiceMoneyDecisions.REFUSED. "
                        + "It has to be drawn, or the message has to name the field of a figure in InvoiceMoneyCase.mayNotFit",
                "a listed refusal the preset no longer makes, or makes by the figure's field. "
                        + "Take it off InvoiceMoneyDecisions.REFUSED");
        listed.forEach((figure, message) -> assertThat(refused.get(figure))
                .describedAs("what is said when %s is refused, against InvoiceMoneyDecisions.REFUSED", figure)
                .contains(message));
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
