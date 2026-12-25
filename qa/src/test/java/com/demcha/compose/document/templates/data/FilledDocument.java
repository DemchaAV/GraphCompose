package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.RecordFields.Field;
import com.demcha.compose.document.templates.data.RecordFields.Kind;
import com.demcha.compose.document.templates.data.RecordFields.ListField;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The data of a preset with its fields filled, by words that say which field they are of.
 *
 * <p>A text field takes a word of its own, which starts with the {@link FieldSurvey#textMark mark} of the
 * field and ends with letters that go below the line, as many times as there are to be words. A number field
 * takes a number of its own. Every row of a list is filled, and of a list in a row too, so a row says which field each
 * of its texts is of, but not which row it is. Pictures, flags and choices stay as the sample has them, and a count is
 * the row's place. Where the preset makes a link of a text and the words are no address with spaces between them, they
 * stand without.</p>
 *
 * <p>A value the preset does not lay out with the others is left out again, and {@link #refused} says so and
 * why. The fields are filled together and, while that is refused, by halves, so the document has as many of
 * them as fit, the first ones first. A field that has no word in the end keeps the sample's value, and
 * {@link #notFilled} names it.</p>
 */
final class FilledDocument {

    /** What the fields are filled with. */
    enum Texts {
        /**
         * Every field has as many words as are not longer than the sample's text, or one where the sample's is shorter
         * than a word. A value with no room for a mark, a monogram or the code of a currency, stays the sample's own.
         */
        ORDINARY("ordinary"),

        /**
         * Every text field has eight words, or more where the sample's text is longer, and every list has many rows, one
         * in a row of another too. The numbers are those of the ordinary document, and so is a text that is refused; a
         * list has the sample's number of rows where many are.
         */
        LONG("long");

        private final String word;

        Texts(String word) {
            this.word = word;
        }

        @Override
        public String toString() {
            return word;
        }
    }

    /** How each word ends: the mark's capitals are all of one height, and these letters are not. */
    private static final String TAIL = "dgpy";

    /** What the engine says of a link's address that is none. */
    private static final String NO_ADDRESS = "Invalid link URI";

    /** How many letters a mark has. */
    private static final int MARK = 5;

    /** How many words a long text has, or as many as the sample's where that is more. */
    private static final int WORDS = 8;

    /** How many rows a long list has: the first of these that the preset lays out. */
    private static final List<Integer> ROWS = List.of(20, 10);

    private static final Pattern MARKED = Pattern.compile(
            FieldSurvey.TEXT_MARK + "[A-Z]{3}" + TAIL + "|\\d,?\\d{3}\\.\\d{2}", Pattern.CASE_INSENSITIVE);

    private final PresetDocument preset;
    /** The word or number of each field that is filled, in the fields' order. */
    private final Map<String, Object> marks = new LinkedHashMap<>();
    private final Map<String, String> fieldsByMark = new HashMap<>();
    private final Map<String, Object> values = new HashMap<>();
    private final Map<String, Integer> rows = new HashMap<>();
    private final Map<String, String> refused = new TreeMap<>();

    private FilledDocument(PresetDocument preset, Predicate<String> leftOut) {
        this.preset = preset;
        for (Field field : RecordFields.of(preset.data())) {
            if (FieldSurvey.takesAMark(field) && !leftOut.test(field.name()) && !marks.containsKey(field.name())) {
                Object mark = field.kind() == Kind.TEXT ? FieldSurvey.textMark(marks.size()) + TAIL
                        : FieldSurvey.numberMark(marks.size());
                marks.put(field.name(), mark);
                fieldsByMark.put(key(mark.toString()), field.name());
            }
        }
    }

    /**
     * The preset's fields, filled.
     *
     * @param preset  the preset and its sample
     * @param texts   what to fill them with
     * @param leftOut the fields, by name, that are not filled
     */
    static FilledDocument of(PresetDocument preset, Texts texts, Predicate<String> leftOut) {
        FilledDocument document = new FilledDocument(preset, leftOut);
        document.fillOrdinary();
        if (texts == Texts.LONG) {
            document.refused.clear();
            document.fillLong();
        }
        return document;
    }

    private void fillOrdinary() {
        Map<String, Object> texts = new LinkedHashMap<>();
        marks.forEach((field, mark) -> {
            String sample = sample(field);
            int letters = TextPlaces.letters(sample).length();
            if (!(mark instanceof String word)) {
                texts.put(field, mark);
            } else if (letters == 0 || letters >= MARK) {
                texts.put(field, words(word, fitting(sample, word)));
            }
        });
        fill(texts, List.copyOf(texts.keySet()));
    }

    private void fillLong() {
        Map<String, Object> texts = new LinkedHashMap<>();
        marks.forEach((field, mark) -> {
            if (mark instanceof String word) {
                texts.put(field, words(word, Math.max(WORDS, fitting(sample(field), word))));
            }
        });
        fill(texts, List.copyOf(texts.keySet()));
        Map<String, ListField> lists = new LinkedHashMap<>();
        RecordFields.listsOf(preset.data()).stream().filter(list -> hasAField(list.rows()))
                .forEach(list -> lists.putIfAbsent(list.rows(), list));
        lists.values().forEach(this::lengthen);
    }

    private static String words(String word, int times) {
        return String.join(" ", Collections.nCopies(times, word));
    }

    /** How many of these words are as long as the text, and one where it is shorter. */
    private static int fitting(String text, String word) {
        return Math.max(1, (text.length() + 1) / (word.length() + 1));
    }

    private String sample(String field) {
        Object value = RecordFields.get(preset.data(), RecordFields.field(preset.data(), field));
        return value == null ? "" : value.toString();
    }

    /** Fills the named fields, all of them or, where that is refused, the halves of them. */
    private void fill(Map<String, Object> texts, List<String> names) {
        Map<String, Object> before = new HashMap<>(values);
        names.forEach(name -> values.put(name, texts.get(name)));
        String refusal = preset.refusal(data());
        if (names.size() == 1 && refusal != null && refusal.contains(NO_ADDRESS)) {
            values.computeIfPresent(names.get(0), (name, text) -> text.toString().replace(" ", ""));
            refusal = preset.refusal(data());
        }
        if (refusal == null) {
            return;
        }
        if (names.size() == 1) {
            refused.put(names.get(0), refusal);
        }
        values.clear();
        values.putAll(before);
        if (names.size() > 1) {
            fill(texts, names.subList(0, names.size() / 2));
            fill(texts, names.subList(names.size() / 2, names.size()));
        }
    }

    private void lengthen(ListField list) {
        int sample = RecordFields.elementsOrSample(preset.data(), list).size();
        for (int count : ROWS) {
            if (count > sample) {
                rows.put(list.rows(), count);
                String refusal = preset.refusal(data());
                if (refusal == null) {
                    return;
                }
                refused.put(list.rows() + " [" + count + " rows]", refusal);
                rows.remove(list.rows());
            }
        }
    }

    /** The record's lists with a field that is filled, but for those in a row of another. */
    private List<ListField> lists(Object record, String within) {
        return RecordFields.listsOf(record).stream()
                .filter(list -> list.rows().indexOf("[]") == list.rows().length() - 2)
                .filter(list -> hasAField(within + list.rows())).toList();
    }

    private boolean hasAField(String rows) {
        return marks.keySet().stream().anyMatch(field -> field.startsWith(rows));
    }

    /** The data, filled. */
    Object data() {
        return filled(preset.data(), "", 0, new HashMap<>());
    }

    /**
     * A record of the data, filled.
     *
     * @param record the sample's
     * @param within what the names of its fields start with
     * @param place  which row it is, from one, or zero where it is in no list
     * @param times  counts how many times each field is filled
     */
    private Object filled(Object record, String within, int place, Map<String, Integer> times) {
        Object filled = record;
        for (Field field : RecordFields.of(record)) {
            String name = within + field.name();
            if (field.name().contains("[]")) {
                continue;
            }
            if (values.containsKey(name)) {
                filled = RecordFields.with(filled, field, values.get(name));
                times.merge(name, 1, Integer::sum);
            } else if (field.kind() == Kind.COUNT && place > 0) {
                filled = RecordFields.with(filled, field, place);
            }
        }
        for (ListField list : lists(record, within)) {
            String name = within + list.rows();
            List<Object> sample = RecordFields.elementsOrSample(record, list);
            List<Object> elements = new ArrayList<>();
            for (int i = 0; i < rows.getOrDefault(name, sample.size()); i++) {
                Object element = sample.get(i % sample.size());
                if (element.getClass().isRecord()) {
                    elements.add(filled(element, name + ".", i + 1, times));
                } else if (values.containsKey(name)) {
                    elements.add(values.get(name));
                    times.merge(name, 1, Integer::sum);
                } else {
                    elements.add(element);
                }
            }
            filled = RecordFields.withList(filled, list, elements);
        }
        return filled;
    }

    /** Why the preset does not lay out a text, by its field, or a list of so many rows, by the list and the number. */
    Map<String, String> refused() {
        return Collections.unmodifiableMap(refused);
    }

    /**
     * The fields that were to be filled and keep the sample's value: it is too short for a mark and the text is an
     * ordinary one, or the preset refused every text. Of a long document they are filled in the ordinary one neither.
     */
    Set<String> notFilled() {
        Set<String> fields = new TreeSet<>(marks.keySet());
        fields.removeAll(values.keySet());
        return fields;
    }

    /**
     * How much of a field is printed.
     *
     * @param words  how many of its words
     * @param given  how many the data has, in all its rows
     * @param inARow how many each row has
     */
    record Printed(int words, int given, int inARow) {

        @Override
        public String toString() {
            return words + " of " + given + " words";
        }
    }

    /** The fields these texts have fewer words of than the data does, though the preset took them all. */
    Map<String, Printed> shortIn(Collection<String> texts) {
        Map<String, Integer> times = new HashMap<>();
        filled(preset.data(), "", 0, times);
        Map<String, Integer> printed = words(texts);
        Map<String, Printed> cut = new TreeMap<>();
        values.forEach((field, value) -> {
            int inARow = words(List.of(value.toString())).get(field);
            int given = inARow * Objects.requireNonNull(times.get(field), () -> field + " is in no row of the data");
            int has = printed.getOrDefault(field, 0);
            if (has < given) {
                cut.put(field, new Printed(has, given, inARow));
            }
        });
        return cut;
    }

    private Map<String, Integer> words(Collection<String> texts) {
        Map<String, Integer> words = new HashMap<>();
        for (String text : texts) {
            MARKED.matcher(text).results().map(mark -> fieldsByMark.get(key(mark.group()))).filter(Objects::nonNull)
                    .forEach(field -> words.merge(field, 1, Integer::sum));
        }
        return words;
    }

    /**
     * The field a letter of a text tells of: the one whose word it is in, or stands behind, or else in front of. Null
     * where the text has no such word and is the preset's own, or the sample's.
     */
    String fieldAt(String text, int at) {
        String field = null;
        Matcher mark = MARKED.matcher(text);
        while (mark.find() && (field == null || mark.start() <= at)) {
            field = fieldsByMark.getOrDefault(key(mark.group()), field);
        }
        return field;
    }

    private static String key(String mark) {
        return mark.replace(",", "").toUpperCase(Locale.ROOT);
    }
}
