package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.FilledDocument.Printed;
import com.demcha.compose.document.templates.data.FilledDocument.Refusal;
import com.demcha.compose.document.templates.data.FilledDocument.Texts;
import com.demcha.compose.document.templates.data.TextPlaces.Text;
import com.demcha.compose.document.templates.data.VisibilityDecisions.Lists;
import com.demcha.compose.document.templates.data.VisibilityDecisions.NotPrinted;
import com.demcha.compose.document.templates.data.VisibilityDecisions.NotVisible;
import com.demcha.compose.document.templates.data.VisibilityDecisions.Refused;
import com.demcha.compose.document.templates.data.VisibleText.Fault;
import com.demcha.compose.document.templates.data.VisibleText.Finding;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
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
     * @param refused   why the preset did not lay out a text or a number of rows, and how much of the text it did
     * @param notFilled the fields that keep the sample's value, though nothing is decided on them
     * @param missing   the fields that are not printed or not in full, and are not a listed loss
     * @param faulty    the fields a reader does not see right
     */
    record Seen(String preset, Texts texts, int pages, Map<String, Refusal> refused, Set<String> notFilled,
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
        DrawnDocument drawn = preset.drawn(data);
        VisibleText.Reading reading = VisibleText.of(drawn);
        Set<Text> printed = Collections.newSetFromMap(new IdentityHashMap<>());
        reading.letters().forEach(letter -> printed.add(letter.line().text()));
        Map<String, Printed> missing = filled.shortIn(printed.stream().map(Text::says).toList(),
                preset.addressesIn(drawn.pdf()), rowsPrinted(decided, preset.name()));
        missing.entrySet().removeIf(cut -> cut.getValue().words() == 0
                && (decided.isNotPrinted(preset.name(), cut.getKey())
                || isALossHere(decided, isTheCase, preset.name(), cut.getKey(), data)));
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

    /**
     * Whether the field is on a list already, as one that is never printed or takes no word at all. One that is lost in
     * one section only, in a list there that ends after so many rows, is asked all the same: it may be lost after those
     * rows and printed in them.
     */
    private static boolean isDecidedOn(FieldDecisions.Lists decided, String preset, String field) {
        String everywhere = PresetReading.inEverySection(field);
        return decided.isNotPrinted(preset, everywhere) || decided.refusals().stream()
                .anyMatch(refusal -> refusal.field().equals(everywhere + ANY_MARK) && refusal.presets().contains(preset))
                || decided.isNotPrinted(preset, field) && rowsPrinted(decided, preset).keySet().stream()
                .noneMatch(list -> FilledDocument.isIn(field, list));
    }

    /** The lists of a preset that the list of losses says end after so many rows, whatever the data has. */
    private static Map<String, Integer> rowsPrinted(FieldDecisions.Lists decided, String preset) {
        Map<String, Integer> rows = new HashMap<>();
        decided.losses().stream().filter(loss -> loss.presets().contains(preset)).map(loss -> AFTER_ROW.matcher(loss.field()))
                .filter(Matcher::matches).forEach(loss -> rows.put(loss.group(1), Integer.valueOf(loss.group(2))));
        return rows;
    }

    /** Whether the list of losses says that the preset does not print the field of a document such as this one. */
    private static boolean isALossHere(FieldDecisions.Lists decided, Case isTheCase, String preset, String field, Object data) {
        return decided.losses().stream().anyMatch(loss -> loss.presets().contains(preset)
                && loss.field().startsWith(field + " [")
                && isTheCase.holds(loss.field().substring(field.length()), field, data));
    }

    void theLongTextsRunOverThePage() {
        List<Seen> longOnes = documents.stream().filter(document -> document.texts() == Texts.LONG).toList();
        assertThat(longOnes).isNotEmpty();

        assertSame(longOnes.stream().filter(document -> document.pages() < 2).map(Seen::preset)
                        .collect(Collectors.toCollection(TreeSet::new)), new TreeSet<>(lists.onOnePage()),
                "a long document of one page, and " + lists.named() + ".ON_ONE_PAGE does not say so. Nothing is known of what "
                        + "the preset does at a page's end: make FilledDocument.ROWS more, or let the preset draw a second page",
                "a listed preset whose long document has more pages now. Take it off " + lists.named() + ".ON_ONE_PAGE");
    }

    void everyWordOfEveryFieldIsPrinted() {
        Set<String> missing = new TreeSet<>();
        documents.forEach(document -> document.missing().forEach((field, printed) ->
                missing.add(document.name() + ": " + field + " has " + printed)));
        Map<String, String> listed = new TreeMap<>();
        for (NotPrinted entry : lists.notPrinted()) {
            for (String field : entry.fields()) {
                String place = entry.preset() + " " + entry.texts() + ": " + field;
                assertThat(listed.put(place, place + " has " + entry.printed()))
                        .describedAs("%s.NOT_PRINTED names %s once", lists.named(), place).isNull();
            }
        }

        assertSame(missing, new TreeSet<>(listed.values()),
                "taken by the preset, and not or not all of it printed, though neither " + lists.fields().named()
                        + ".LOSSES says so of a document such as this one nor " + lists.named() + ".NOT_PRINTED. Print the field",
                "a listed field that is printed now, or in another number of words. Take it off " + lists.named()
                        + ".NOT_PRINTED");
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
        Map<String, Refused> listed = new TreeMap<>();
        for (Refused entry : lists.refused()) {
            for (String field : entry.fields()) {
                String place = entry.preset() + " " + entry.texts() + ": " + field;
                assertThat(listed.put(place, entry))
                        .describedAs("%s.REFUSED names %s once", lists.named(), place).isNull();
            }
        }
        Set<String> refused = new TreeSet<>();
        for (Seen document : documents) {
            document.refused().forEach((field, refusal) -> {
                String place = document.name() + ": " + field;
                Refused entry = listed.get(place);
                refused.add(refusal(place,
                        entry != null && refusal.says().contains(entry.message()) ? entry.message() : refusal.says(),
                        refusal.laidOut() == null ? "" : refusal.laidOut().toString()));
            });
        }

        assertSame(refused, listed.entrySet().stream()
                        .map(entry -> refusal(entry.getKey(), entry.getValue().message(), entry.getValue().laidOut()))
                        .collect(Collectors.toCollection(TreeSet::new)),
                "a text or a number of rows the preset does not lay out, and " + lists.named() + ".REFUSED "
                        + "does not say so, or not with this number of words. Draw it",
                "a listed refusal the preset no longer makes, or makes with another message, or with another number of words "
                        + "laid out after it. Take it off " + lists.named() + ".REFUSED");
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

    private static String refusal(String place, String message, String laidOut) {
        return place + " is refused with \"" + message + "\"" + (laidOut.isEmpty() ? "" : ", laid out are " + laidOut);
    }

    private static String named(Set<Fault> faults) {
        return faults.stream().sorted().map(Fault::toString).collect(Collectors.joining(", "));
    }
}
