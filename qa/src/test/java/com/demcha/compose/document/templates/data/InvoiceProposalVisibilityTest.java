package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.ShippedPresetLayoutSnapshotCoverageTest;
import com.demcha.compose.document.templates.data.FilledDocument.Printed;
import com.demcha.compose.document.templates.data.FilledDocument.Texts;
import com.demcha.compose.document.templates.data.InvoiceProposalVisibilityDecisions.NotVisible;
import com.demcha.compose.document.templates.data.InvoiceProposalVisibilityDecisions.Refused;
import com.demcha.compose.document.templates.data.TextPlaces.Text;
import com.demcha.compose.document.templates.data.VisibleText.Fault;
import com.demcha.compose.document.templates.data.VisibleText.Finding;
import com.demcha.compose.document.templates.data.invoice.StructuredInvoiceData;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static com.demcha.compose.document.templates.data.InvoiceProposalFieldsTest.assertSame;
import static com.demcha.compose.document.templates.data.InvoiceProposalReading.ANY_MARK;
import static com.demcha.compose.document.templates.data.InvoiceProposalReading.NOT_IN_THE_NOTES;
import static com.demcha.compose.document.templates.data.InvoiceProposalReading.NOT_IN_THE_NOTICE;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every invoice and proposal shows its reader the text the author put in, but for what is listed: no letter is off the
 * page, cut, over another text, out of its cell or column, or painted over.
 *
 * <p>The presets come from the scan of the shipped sources. Each draws two documents, with its fields filled: one with
 * texts about as long as the sample's, one with texts of several lines and lists that run over the page
 * ({@link FilledDocument}). {@link VisibleText} asks every letter of them, the preset's own words too, whether a reader
 * sees it. What is wrong is named by the field, whose word the letters are part of, and compared with
 * {@link InvoiceProposalVisibilityDecisions} both ways: a fault that is not listed fails, and so does a listed one that
 * is mended or has become another.</p>
 *
 * <p>What is not filled is listed. A field the preset does not lay out the document with is held against the list of
 * refusals, both ways too. One that {@link InvoiceProposalDecisions} already lists as not printed, or that takes the
 * name of an icon, is not filled and keeps the sample's value. So does a value of one to four letters in the ordinary
 * document, where a word would not be about as long; if the preset refuses the long text for it as well, the field is
 * filled in neither, and there is a list of those, both ways again.</p>
 *
 * <p>Of a field that is filled every word has to be printed in every row, unless {@link InvoiceProposalDecisions} lists
 * the loss for just such a document: one with a logo, or one whose notes or due notice do not say the address or the
 * phone number. Where it lists that the rows after the third are lost, the first three have to be there, and no more.</p>
 *
 * <p>What this does not see, besides what {@link VisibleText} says of itself:</p>
 * <ul>
 *   <li>a refused text, or a list of so many rows: the document has the shorter one instead, and nothing is known of
 *       the longer;</li>
 *   <li>whether a field that is not filled is printed at all, and whose fault it is where its letters are wrong. They
 *       are the sample's, and are looked at like all others, but a fault goes under the name of a field in the same text
 *       or, where there is none, under the text itself in quotation marks;</li>
 *   <li>texts of a length between the two. A field that is right with one word and with eight may be wrong with
 *       three;</li>
 *   <li>which row of a list a text is in, or how many of its letters are wrong: the field is listed once;</li>
 *   <li>a second fault of the same kind in a listed field;</li>
 *   <li>a document with fields left empty, or without a logo where the sample has one;</li>
 *   <li>a payment notice with a part that is set apart. The part is not filled and the notice is, so in Consulting,
 *       LumaStudio, Obsidian and Subscription the notice does not say it;</li>
 *   <li>a word that is lost in one place, where the preset prints the field in another too;</li>
 *   <li>whose fault it is where the preset sets words of its own between two fields: they count to the field before
 *       them.</li>
 * </ul>
 */
class InvoiceProposalVisibilityTest {

    /**
     * What one document of a preset showed.
     *
     * @param preset    the preset
     * @param texts     what its fields are filled with
     * @param pages     how many pages it has
     * @param refused   why the preset did not lay out a text or a number of rows
     * @param notFilled the fields that keep the sample's value, though nothing is decided on them
     * @param missing   the fields that are not printed or not in full, and are not a listed loss
     * @param faulty    the fields a reader does not see right
     */
    private record Seen(String preset, Texts texts, int pages, Map<String, String> refused, Set<String> notFilled,
                        Map<String, Printed> missing, Map<String, Fields> faulty) {

        String name() {
            return preset + " " + texts;
        }
    }

    /** What is wrong with a field, and where it was seen first. */
    private record Fields(Set<Fault> faults, String first) {
    }

    /** How a loss of the rows after the first ones is listed. */
    private static final Pattern AFTER_ROW = Pattern.compile("(.*) \\[after row (\\d+)]");

    private static List<Seen> documents;

    @BeforeAll
    static void readEveryDocument() throws IOException {
        List<FieldSurvey.Task<Seen>> tasks = new ArrayList<>();
        for (String preset : new TreeSet<>(ShippedPresetLayoutSnapshotCoverageTest.shippedPresets())) {
            if (preset.startsWith("invoice/") || preset.startsWith("proposal/")) {
                String sample = InvoiceProposalDecisions.SAMPLES.get(preset);
                assertThat(sample).describedAs("the sample document of %s. Name it in InvoiceProposalDecisions.SAMPLES",
                        preset).isNotNull();
                PresetDocument document = PresetDocument.of(preset, sample);
                for (Texts texts : Texts.values()) {
                    tasks.add(new FieldSurvey.Task<>(document.name() + " " + texts, () -> read(document, texts)));
                }
            }
        }
        documents = PresetDocument.withRefusalsUnlogged(
                () -> FieldSurvey.onThreads(Runtime.getRuntime().availableProcessors(), tasks));
    }

    private static Seen read(PresetDocument preset, Texts texts) throws PresetDocument.Refused {
        FilledDocument filled = FilledDocument.of(preset, texts, field -> isDecidedOn(preset.name(), field));
        Object data = filled.data();
        VisibleText.Reading reading = VisibleText.of(preset.drawn(data));
        Set<Text> printed = Collections.newSetFromMap(new IdentityHashMap<>());
        reading.letters().forEach(letter -> printed.add(letter.line().text()));
        Map<String, Printed> missing = filled.shortIn(printed.stream().map(Text::says).toList());
        missing.entrySet().removeIf(cut -> isALossHere(preset.name(), cut.getKey(), cut.getValue(), data));
        Map<String, Fields> faulty = new TreeMap<>();
        for (Finding finding : reading.findings()) {
            String field = filled.fieldAt(finding.text().says(), finding.at());
            faulty.computeIfAbsent(field == null ? own(finding.text()) : field,
                    first -> new Fields(EnumSet.noneOf(Fault.class), "page " + (finding.text().page() + 1) + ", at "
                            + finding.text().name())).faults().add(finding.fault());
        }
        return new Seen(preset.name(), texts, reading.pages(), filled.refused(), filled.notFilled(), missing, faulty);
    }

    /** What a text of the preset's own is listed as. */
    private static String own(Text text) {
        return "\"" + text.says().replaceAll("\\d+", "#") + "\""
                + (text.name().equals(VisibleText.HEADER_OR_FOOTER) ? " in " + VisibleText.HEADER_OR_FOOTER : "");
    }

    /** Whether the field is on a list already, as one that is never printed or takes no word at all. */
    private static boolean isDecidedOn(String preset, String field) {
        return InvoiceProposalDecisions.isNotPrinted(preset, field) || InvoiceProposalDecisions.REFUSALS.stream()
                .anyMatch(refusal -> refusal.field().equals(field + ANY_MARK) && refusal.presets().contains(preset));
    }

    /**
     * Whether the list of losses says that the preset does not print the field of a document such as this one, or not
     * after a row, and the words of just so many rows are printed.
     */
    private static boolean isALossHere(String preset, String field, Printed printed, Object data) {
        return InvoiceProposalDecisions.LOSSES.stream().filter(loss -> loss.presets().contains(preset)).anyMatch(loss -> {
            Matcher rows = AFTER_ROW.matcher(loss.field());
            if (rows.matches()) {
                return (field + ".").startsWith(rows.group(1) + ".")
                        && printed.words() == Integer.parseInt(rows.group(2)) * printed.inARow();
            }
            return printed.words() == 0 && loss.field().startsWith(field + " [")
                    && isTheCase(loss.field().substring(field.length()), field, data);
        });
    }

    /** Whether the case a loss is listed for is the document's. One that is not known here is not. */
    private static boolean isTheCase(String listed, String field, Object data) {
        return switch (listed) {
            case " [with a logo]" -> ((StructuredInvoiceData) data).brand().hasLogo();
            case NOT_IN_THE_NOTICE ->
                    !((StructuredInvoiceData) data).payment().dueNotice().contains(valueOf(field, data));
            case NOT_IN_THE_NOTES -> ((StructuredInvoiceData) data).notes().paragraphs().stream()
                    .noneMatch(paragraph -> paragraph.contains(valueOf(field, data)));
            default -> false;
        };
    }

    private static String valueOf(String field, Object data) {
        return RecordFields.get(data, RecordFields.field(data, field)).toString();
    }

    @Test
    void theLongTextsRunOverThePage() {
        assertThat(documents).filteredOn(document -> document.texts() == Texts.LONG)
                .isNotEmpty()
                .allSatisfy(document -> assertThat(document.pages()).describedAs("the pages of %s. With fewer than two "
                        + "nothing is known of a page's end: make FilledDocument.ROWS more", document.name()).isGreaterThan(1));
    }

    @Test
    void everyWordOfEveryFieldIsPrinted() {
        Set<String> missing = new TreeSet<>();
        documents.forEach(document -> document.missing().forEach((field, printed) ->
                missing.add(document.name() + ": " + field + " has " + printed)));

        assertThat(missing).describedAs("taken by the preset, and not or not all of it printed, though "
                + "InvoiceProposalDecisions.LOSSES does not say so of a document such as this one. Print the field").isEmpty();
    }

    @Test
    void theTextsAReaderDoesNotSeeRightAreTheListedOnes() {
        Map<String, String> firsts = new TreeMap<>();
        for (Seen document : documents) {
            document.faulty().forEach((field, fields) ->
                    firsts.put(document.name() + ": " + field + " is " + named(fields.faults()), fields.first()));
        }
        Map<String, String> listed = new TreeMap<>();
        for (NotVisible entry : InvoiceProposalVisibilityDecisions.NOT_VISIBLE) {
            for (String field : entry.fields()) {
                String place = entry.preset() + " " + entry.texts() + ": " + field;
                assertThat(listed.put(place, place + " is " + named(entry.faults())))
                        .describedAs("InvoiceProposalVisibilityDecisions.NOT_VISIBLE names %s once", place).isNull();
            }
        }

        assertSame(firsts.keySet(), new TreeSet<>(listed.values()),
                "a text a reader does not see right, and InvoiceProposalVisibilityDecisions.NOT_VISIBLE does not say so. "
                        + "Mend the preset. Where each was seen first: " + firsts.entrySet().stream()
                                .filter(found -> !listed.containsValue(found.getKey())).toList(),
                "a listed text that is seen now, or has another fault. Take it off "
                        + "InvoiceProposalVisibilityDecisions.NOT_VISIBLE");
    }

    @Test
    void theTextsAPresetDoesNotLayOutAreTheListedOnes() {
        Map<String, String> listed = new TreeMap<>();
        for (Refused entry : InvoiceProposalVisibilityDecisions.REFUSED) {
            for (String field : entry.fields()) {
                String place = entry.preset() + " " + entry.texts() + ": " + field;
                assertThat(listed.put(place, entry.message()))
                        .describedAs("InvoiceProposalVisibilityDecisions.REFUSED names %s once", place).isNull();
            }
        }
        Set<String> refused = new TreeSet<>();
        for (Seen document : documents) {
            document.refused().forEach((field, says) -> {
                String place = document.name() + ": " + field;
                String message = listed.get(place);
                refused.add(refusal(place, message != null && says.contains(message) ? message : says));
            });
        }

        assertSame(refused, listed.entrySet().stream().map(entry -> refusal(entry.getKey(), entry.getValue()))
                        .collect(Collectors.toCollection(TreeSet::new)),
                "a text or a number of rows the preset does not lay out, and InvoiceProposalVisibilityDecisions.REFUSED "
                        + "does not say so. Draw it",
                "a listed refusal the preset no longer makes, or makes with another message. Take it off "
                        + "InvoiceProposalVisibilityDecisions.REFUSED");
    }

    @Test
    void theFieldsFilledInNeitherDocumentAreTheListedOnes() {
        Set<String> notFilled = new TreeSet<>();
        documents.stream().filter(document -> document.texts() == Texts.LONG).forEach(document ->
                document.notFilled().forEach(field -> notFilled.add(document.preset() + ": " + field)));
        Set<String> listed = new TreeSet<>();
        InvoiceProposalVisibilityDecisions.FILLED_IN_NEITHER.forEach((preset, fields) ->
                fields.forEach(field -> listed.add(preset + ": " + field)));

        assertSame(notFilled, listed,
                "a field with the sample's value in both documents, and InvoiceProposalVisibilityDecisions."
                        + "FILLED_IN_NEITHER does not say so. Let the preset draw a longer text there",
                "a listed field that is filled now. Take it off InvoiceProposalVisibilityDecisions.FILLED_IN_NEITHER");
    }

    private static String refusal(String place, String message) {
        return place + " is refused with \"" + message + "\"";
    }

    private static String named(Set<Fault> faults) {
        return faults.stream().sorted().map(Fault::toString).collect(Collectors.joining(", "));
    }
}
