package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.FilledDocument.Printed;
import com.demcha.compose.document.templates.data.FilledDocument.Texts;
import com.demcha.compose.document.templates.data.TextPlaces.Text;
import com.demcha.compose.document.templates.data.VisibilityDecisions.Lists;
import com.demcha.compose.document.templates.data.VisibilityDecisions.NotVisible;
import com.demcha.compose.document.templates.data.VisibilityDecisions.Refused;
import com.demcha.compose.document.templates.data.VisibleText.Fault;
import com.demcha.compose.document.templates.data.VisibleText.Finding;

import java.util.ArrayList;
import java.util.Collection;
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
import static com.demcha.compose.document.templates.data.PresetReading.ANY_MARK;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * What a reader sees of presets whose fields are filled, in two documents of each, and how it is held against the lists of
 * what is wrong with them.
 *
 * @param documents what each document showed
 * @param lists     what is known to be wrong with them
 */
record VisibilityReading(List<Seen> documents, Lists lists) {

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
    record Seen(String preset, Texts texts, int pages, Map<String, String> refused, Set<String> notFilled,
                Map<String, Printed> missing, Map<String, Fields> faulty) {

        String name() {
            return preset + " " + texts;
        }
    }

    /** What is wrong with a field, and where it was seen first. */
    record Fields(Set<Fault> faults, String first) {
    }

    /** Whether the case a loss is listed for, in square brackets behind the field, is the document's. */
    interface Case {
        boolean holds(String listed, String field, Object data);
    }

    /** How a loss of the rows after the first ones is listed. */
    private static final Pattern AFTER_ROW = Pattern.compile("(.*) \\[after row (\\d+)]");

    /** Reads both documents of every preset, drawing on this many threads. */
    static VisibilityReading of(Collection<PresetDocument> presets, Lists lists, Case isTheCase, int threads) {
        List<FieldSurvey.Task<Seen>> tasks = new ArrayList<>();
        for (PresetDocument preset : presets) {
            for (Texts texts : Texts.values()) {
                tasks.add(new FieldSurvey.Task<>(preset.name() + " " + texts, () -> read(preset, texts, lists.fields(), isTheCase)));
            }
        }
        return new VisibilityReading(PresetDocument.withRefusalsUnlogged(() -> FieldSurvey.onThreads(threads, tasks)), lists);
    }

    private static Seen read(PresetDocument preset, Texts texts, FieldDecisions.Lists decided, Case isTheCase)
            throws PresetDocument.Refused {
        FilledDocument filled = FilledDocument.of(preset, texts, field -> isDecidedOn(decided, preset.name(), field));
        Object data = filled.data();
        VisibleText.Reading reading = VisibleText.of(preset.drawn(data));
        Set<Text> printed = Collections.newSetFromMap(new IdentityHashMap<>());
        reading.letters().forEach(letter -> printed.add(letter.line().text()));
        Map<String, Printed> missing = filled.shortIn(printed.stream().map(Text::says).toList());
        missing.entrySet().removeIf(cut -> isALossHere(decided, isTheCase, preset.name(), cut.getKey(), cut.getValue(), data));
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
    private static boolean isDecidedOn(FieldDecisions.Lists decided, String preset, String field) {
        return decided.isNotPrinted(preset, field) || decided.refusals().stream()
                .anyMatch(refusal -> refusal.field().equals(field + ANY_MARK) && refusal.presets().contains(preset));
    }

    /**
     * Whether the list of losses says that the preset does not print the field of a document such as this one, or not
     * after a row, and the words of just so many rows are printed.
     */
    private static boolean isALossHere(FieldDecisions.Lists decided, Case isTheCase, String preset, String field,
                                       Printed printed, Object data) {
        return decided.losses().stream().filter(loss -> loss.presets().contains(preset)).anyMatch(loss -> {
            Matcher rows = AFTER_ROW.matcher(loss.field());
            if (rows.matches()) {
                return (field + ".").startsWith(rows.group(1) + ".")
                        && printed.words() == Integer.parseInt(rows.group(2)) * printed.inARow();
            }
            return printed.words() == 0 && loss.field().startsWith(field + " [")
                    && isTheCase.holds(loss.field().substring(field.length()), field, data);
        });
    }

    void theLongTextsRunOverThePage() {
        assertThat(documents).filteredOn(document -> document.texts() == Texts.LONG)
                .isNotEmpty()
                .allSatisfy(document -> assertThat(document.pages()).describedAs("the pages of %s. With fewer than two "
                        + "nothing is known of a page's end: make FilledDocument.ROWS more", document.name()).isGreaterThan(1));
    }

    void everyWordOfEveryFieldIsPrinted() {
        Set<String> missing = new TreeSet<>();
        documents.forEach(document -> document.missing().forEach((field, printed) ->
                missing.add(document.name() + ": " + field + " has " + printed)));

        assertThat(missing).describedAs("taken by the preset, and not or not all of it printed, though "
                + "%s.LOSSES does not say so of a document such as this one. Print the field", lists.fields().named()).isEmpty();
    }

    void theTextsAReaderDoesNotSeeRightAreTheListedOnes() {
        Map<String, String> firsts = new TreeMap<>();
        for (Seen document : documents) {
            document.faulty().forEach((field, fields) ->
                    firsts.put(document.name() + ": " + field + " is " + named(fields.faults()), fields.first()));
        }
        Map<String, String> listed = new TreeMap<>();
        for (NotVisible entry : lists.notVisible()) {
            for (String field : entry.fields()) {
                String place = entry.preset() + " " + entry.texts() + ": " + field;
                assertThat(listed.put(place, place + " is " + named(entry.faults())))
                        .describedAs("%s.NOT_VISIBLE names %s once", lists.named(), place).isNull();
            }
        }

        assertSame(firsts.keySet(), new TreeSet<>(listed.values()),
                "a text a reader does not see right, and " + lists.named() + ".NOT_VISIBLE does not say so. "
                        + "Mend the preset. Where each was seen first: " + firsts.entrySet().stream()
                                .filter(found -> !listed.containsValue(found.getKey())).toList(),
                "a listed text that is seen now, or has another fault. Take it off " + lists.named() + ".NOT_VISIBLE");
    }

    void theTextsAPresetDoesNotLayOutAreTheListedOnes() {
        Map<String, String> listed = new TreeMap<>();
        for (Refused entry : lists.refused()) {
            for (String field : entry.fields()) {
                String place = entry.preset() + " " + entry.texts() + ": " + field;
                assertThat(listed.put(place, entry.message()))
                        .describedAs("%s.REFUSED names %s once", lists.named(), place).isNull();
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
                "a text or a number of rows the preset does not lay out, and " + lists.named() + ".REFUSED "
                        + "does not say so. Draw it",
                "a listed refusal the preset no longer makes, or makes with another message. Take it off "
                        + lists.named() + ".REFUSED");
    }

    void theFieldsFilledInNeitherDocumentAreTheListedOnes() {
        Set<String> notFilled = new TreeSet<>();
        documents.stream().filter(document -> document.texts() == Texts.LONG).forEach(document ->
                document.notFilled().forEach(field -> notFilled.add(document.preset() + ": " + field)));
        Set<String> listed = new TreeSet<>();
        lists.filledInNeither().forEach((preset, fields) -> fields.forEach(field -> listed.add(preset + ": " + field)));

        assertSame(notFilled, listed,
                "a field with the sample's value in both documents, and " + lists.named()
                        + ".FILLED_IN_NEITHER does not say so. Let the preset draw a longer text there",
                "a listed field that is filled now. Take it off " + lists.named() + ".FILLED_IN_NEITHER");
    }

    private static String refusal(String place, String message) {
        return place + " is refused with \"" + message + "\"";
    }

    private static String named(Set<Fault> faults) {
        return faults.stream().sorted().map(Fault::toString).collect(Collectors.joining(", "));
    }
}
