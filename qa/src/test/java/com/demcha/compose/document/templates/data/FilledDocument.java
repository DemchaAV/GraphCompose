package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.PresetDocument.MarkedAs;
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
import java.util.stream.Collectors;
import java.util.stream.Stream;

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
 * <p>The sections of a CV are filled each with words of its own, since a preset draws each in its own way, and a
 * field in one has the section behind its name, as {@code placements[].section.entries[].date [in EDUCATION]}. The
 * words of a section's title stay, because presets look for a section by them, and the others stand behind them. An
 * address is written as {@link PresetDocument#written} says, all its words without a space.</p>
 *
 * <p>Where a line of the sample ends in a bracket, as {@code Name (Java, Maven)}, the last word of the filled line stands in
 * one too, with a word or more before it if the sample has any there and is as long as two: some CVs draw what such a
 * bracket holds in a style of its own, and SidebarPortrait takes a row for a language by it. For a shorter sample, as
 * {@code VAT (20%)}, the bracket is the whole ordinary text. A long text is one line, and ends as the sample's last one does.
 * This and the lines of an ordinary text are all that is kept of a text's form. A bracket that only a later row of the sample
 * has is lost, and so are commas, the words a label is known by and the marks of bold and italic.</p>
 *
 * <p>A value the preset does not lay out with the others is left out again, and {@link #refused} says so and
 * why. The fields are filled together and, while that is refused, by halves, so the document has as many of
 * them as fit, the first ones first. An ordinary text that is refused so is then tried with fewer words, and
 * {@link Refusal#laidOut} says how many are left. A field that has no word in the end keeps the sample's value, and
 * {@link #notFilled} names it.</p>
 */
final class FilledDocument {

    /** What the fields are filled with. */
    enum Texts {
        /**
         * Every field has as many words as are not longer than the sample's text, line by line where that has lines of its
         * own, or one where the sample's is shorter than a word, and where it is empty too. A short one that ends in a
         * bracket is the bracket alone, with one word in it. In a list every row has the text made for the first: where the
         * sample's other rows are shorter, the list has more text than the sample. A section's title has one word more than
         * the sample's. A value with no room for a mark, a monogram or the code of a currency, stays the sample's own. A text
         * that is refused gets shorter, down to one word in each line, or two where one of them stands before a bracket,
         * until the preset lays it out: words of nine letters take more lines than the sample's. It is among the refused
         * ones all the same.
         */
        ORDINARY("ordinary"),

        /**
         * Every text field has eight words, or more where the sample's text is longer, and every list has many rows, one
         * in a row of another too. The numbers are those of the ordinary document, and so is a text that is refused; a
         * list has the sample's number of rows where many are.
         *
         * <p>Two kinds of lists are never made longer. More sections of a CV would be the same ones again, under the same
         * titles, and a preset looks for one of each; it is the lists in them that are long. And a list in a row
         * of a list in a row stays as the sample has it where both of those are long, as the days of each person in a
         * rota. The list between the two, the people of a group there, is long in the first row and in the last of the one
         * it is in, and has the sample's number of rows in the others: a long group between two others is not seen.</p>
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

    /** A text that ends in a bracket, and in front of it, if there are any, the words before. */
    private static final Pattern IN_A_BRACKET = Pattern.compile("(?:(.*\\S)\\s+)?\\([^()]*\\)\\s*", Pattern.DOTALL);

    private static final Pattern MARKED = Pattern.compile(
            FieldSurvey.TEXT_MARK + "[A-Z]{3}" + TAIL + "|\\d,?\\d{3}\\.\\d{2}", Pattern.CASE_INSENSITIVE);

    private final PresetDocument preset;
    /** The fields that are filled, by the name each goes by here: its own and the section's it is in. */
    private final Map<String, Field> fields = new LinkedHashMap<>();
    /** The word or number of each, in the fields' order. */
    private final Map<String, Object> marks = new LinkedHashMap<>();
    private final Map<String, String> fieldsByMark = new HashMap<>();
    private final Map<String, Object> values = new HashMap<>();
    private final Map<String, Integer> rows = new HashMap<>();
    private final Map<String, Refusal> refused = new TreeMap<>();

    private FilledDocument(PresetDocument preset, Predicate<String> leftOut) {
        this.preset = preset;
        for (Field field : RecordFields.of(preset.data())) {
            String name = field.name() + PresetReading.section(preset.data(), field.steps());
            if (FieldSurvey.takesAMark(field) && !leftOut.test(name) && !marks.containsKey(name)) {
                Object mark = field.kind() == Kind.TEXT ? FieldSurvey.textMark(marks.size()) + TAIL
                        : FieldSurvey.numberMark(marks.size());
                fields.put(name, field);
                marks.put(name, mark);
                fieldsByMark.put(key(mark.toString()), name);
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
            } else if (preset.marked().get(fields.get(field).name()) == MarkedAs.AFTER_ITS_WORDS) {
                texts.put(field, text(field, word));
            } else if (letters == 0 || letters >= MARK) {
                texts.put(field, ordinary(field, word, Integer.MAX_VALUE));
            }
        });
        fill(texts, List.copyOf(texts.keySet()));
        // Only when all the others stand: a shorter text takes the room that they leave.
        refused.keySet().forEach(this::shorten);
        refused.replaceAll((field, refusal) -> new Refusal(refusal.says(),
                new Printed(wordsOf(field, values.get(field)), wordsOf(field, texts.get(field)))));
    }

    /** How many words a field has in this text, and none where there is no text. */
    private int wordsOf(String field, Object text) {
        return text == null ? 0 : words(List.of(text.toString())).getOrDefault(field, 0);
    }

    /** The text of an ordinary document, with no more than so many words in a line but for the fewest its form takes. */
    private String ordinary(String field, String word, int most) {
        return text(field, Stream.of(sample(field).split("\n", -1))
                .map(line -> words(word, Math.max(fewest(line, word), Math.min(most, fitting(line, word))), line))
                .collect(Collectors.joining("\n")));
    }

    /** Fills a field whose ordinary text is refused with the most words the preset does lay out, if there is a number. */
    private void shorten(String field) {
        if (!(marks.get(field) instanceof String word)
                || preset.marked().get(fields.get(field).name()) == MarkedAs.AFTER_ITS_WORDS) {
            return;
        }
        int longest = Stream.of(sample(field).split("\n", -1)).mapToInt(line -> fitting(line, word)).max().orElse(1);
        for (int most = longest - 1; most > 0; most--) {
            values.put(field, ordinary(field, word, most));
            if (refusalOf(field) == null) {
                return;
            }
            values.remove(field);
        }
    }

    private void fillLong() {
        Map<String, Object> texts = new LinkedHashMap<>();
        marks.forEach((field, mark) -> {
            if (mark instanceof String word) {
                // A title keeps the sample's own words, and their form with them.
                String form = preset.marked().get(fields.get(field).name()) == MarkedAs.AFTER_ITS_WORDS ? "" : sample(field);
                texts.put(field, text(field, words(word, Math.max(WORDS, fitting(sample(field), word)), form)));
            }
        });
        fill(texts, List.copyOf(texts.keySet()));
        Map<String, ListField> lists = new LinkedHashMap<>();
        RecordFields.listsOf(preset.data()).stream().filter(list -> !RecordFields.comesInShapes(list.element()))
                .forEach(list -> {
                    String section = PresetReading.section(preset.data(), list.steps());
                    if (hasAField(list.rows(), section)) {
                        lists.putIfAbsent(list.rows() + section, list);
                    }
                });
        lists.forEach(this::lengthen);
    }

    /** The words as the field takes them. */
    private String text(String name, String words) {
        Field field = fields.get(name);
        String text = preset.written(field, words).toString();
        return preset.isAnAddress(field) ? text.replaceAll("\\s", "") : text;
    }

    /** So many of these words, the last one in a bracket where the text they stand for ends in one. */
    private static String words(String word, int times, String text) {
        String last = IN_A_BRACKET.matcher(text).matches() ? "(" + word + ")" : word;
        return (word + " ").repeat(times - 1) + last;
    }

    /** How many of these words are as long as the text, bracket and all, and one where it is shorter. */
    private static int fitting(String text, String word) {
        int brackets = IN_A_BRACKET.matcher(text).matches() ? 2 : 0;
        return Math.max(1, (text.length() + 1 - brackets) / (word.length() + 1));
    }

    /** One word, or two where the text ends in a bracket, has words before it and is as long as two. */
    private static int fewest(String text, String word) {
        Matcher bracket = IN_A_BRACKET.matcher(text);
        return bracket.matches() && bracket.group(1) != null && fitting(text, word) > 1 ? 2 : 1;
    }

    private String sample(String field) {
        Object value = RecordFields.get(preset.data(), fields.get(field));
        return value == null ? "" : value.toString();
    }

    /** Fills the named fields, all of them or, where that is refused, the halves of them. */
    private void fill(Map<String, Object> texts, List<String> names) {
        Map<String, Object> before = new HashMap<>(values);
        names.forEach(name -> values.put(name, texts.get(name)));
        String refusal = names.size() == 1 ? refusalOf(names.get(0)) : preset.refusal(data());
        if (refusal == null) {
            return;
        }
        if (names.size() == 1) {
            refused.put(names.get(0), new Refusal(refusal, null));
        }
        values.clear();
        values.putAll(before);
        if (names.size() > 1) {
            fill(texts, names.subList(0, names.size() / 2));
            fill(texts, names.subList(names.size() / 2, names.size()));
        }
    }

    /** Why the preset does not lay out the data with this field's text, which loses its spaces if it has to be an address. */
    private String refusalOf(String field) {
        String refusal = preset.refusal(data());
        if (refusal != null && refusal.contains(NO_ADDRESS)) {
            values.computeIfPresent(field, (name, text) -> text.toString().replace(" ", ""));
            refusal = preset.refusal(data());
        }
        return refusal;
    }

    private void lengthen(String name, ListField list) {
        if (rows.keySet().stream().filter(longer -> isIn(name, longer)).count() > 1) {
            return;
        }
        int sample = RecordFields.elementsOrSample(preset.data(), list).size();
        for (int count : ROWS) {
            if (count > sample) {
                rows.put(name, count);
                String refusal = preset.refusal(data());
                if (refusal == null) {
                    return;
                }
                refused.put(name + " [" + count + " rows]", new Refusal(refusal, null));
                rows.remove(name);
            }
        }
    }

    /** Whether a field or a list stands in the rows of this list, each by its name and its section. */
    static boolean isIn(String name, String list) {
        String rows = PresetReading.inEverySection(list);
        return name.startsWith(rows) && name.length() > list.length() && name.endsWith(list.substring(rows.length()));
    }

    private boolean hasAField(String rows, String section) {
        return marks.keySet().stream().anyMatch(field -> field.startsWith(rows) && field.endsWith(section));
    }

    /** Whether a row of this list has a list with a field in it. */
    private boolean holdsLists(String rows, String section) {
        return marks.keySet().stream().anyMatch(field -> field.startsWith(rows) && field.endsWith(section)
                && field.indexOf("[]", rows.length()) >= 0);
    }

    /** The data, filled. */
    Object data() {
        return filled(new Counted(Map.of()));
    }

    private Object filled(Counted counted) {
        return filled(preset.data(), "", "", 0, true, counted);
    }

    /**
     * Counts how many times each field is filled.
     *
     * @param times how many times, by the field
     * @param upTo  after how many rows a list ends, by the list, whatever number of rows it has otherwise
     */
    private record Counted(Map<String, Integer> times, Map<String, Integer> upTo) {

        Counted(Map<String, Integer> upTo) {
            this(new HashMap<>(), upTo);
        }

        void add(String field) {
            times.merge(field, 1, Integer::sum);
        }
    }

    /**
     * A record of the data, filled.
     *
     * @param record  the sample's
     * @param within  what the names of its fields start with
     * @param section what they end with, empty where the record is in no section
     * @param place   which row it is, from one, or zero where it is in no list
     * @param many    whether a list in it whose rows hold lists too has the number of rows it is to have, and not the
     *                sample's
     * @param counted counts the fields
     */
    private Object filled(Object record, String within, String section, int place, boolean many, Counted counted) {
        Object filled = record;
        for (Field field : RecordFields.of(record)) {
            if (field.name().contains("[]")) {
                continue;
            }
            String name = within + field.name() + sectionOf(record, field.steps(), section);
            if (values.containsKey(name)) {
                filled = RecordFields.with(filled, field, values.get(name));
                counted.add(name);
            } else if (field.kind() == Kind.COUNT && place > 0) {
                filled = RecordFields.with(filled, field, place);
            }
        }
        for (ListField list : RecordFields.listsOf(record)) {
            String rows = within + list.rows();
            String in = sectionOf(record, list.steps(), section);
            // A list in a row of this one is filled with the row.
            if (list.rows().indexOf("[]") == list.rows().length() - 2 && hasAField(rows, in)) {
                filled = RecordFields.withList(filled, list,
                        filledRows(RecordFields.elementsOrSample(record, list), rows, in, many, counted));
            }
        }
        return filled;
    }

    private static String sectionOf(Object record, List<String> steps, String section) {
        return section.isEmpty() ? PresetReading.section(record, steps) : section;
    }

    /** The rows of a list, filled: the sample's number of them, or many. */
    private List<Object> filledRows(List<?> sample, String list, String section, boolean many, Counted counted) {
        String name = list + section;
        int all = many || !holdsLists(list, section) ? rows.getOrDefault(name, sample.size()) : sample.size();
        int count = Math.min(all, counted.upTo().getOrDefault(name, Integer.MAX_VALUE));
        List<Object> filled = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Object element = sample.get(i % sample.size());
            boolean manyInIt = many && (i == 0 || i == all - 1 || !rows.containsKey(name));
            if (element instanceof List<?> inner) {
                // A day nobody works is an empty one, and stays so.
                filled.add(inner.isEmpty() ? inner : filledRows(inner, list + "[]", section, manyInIt, counted));
            } else if (element.getClass().isRecord()) {
                filled.add(filled(element, list + ".", section, i + 1, manyInIt, counted));
            } else if (values.containsKey(name)) {
                filled.add(values.get(name));
                counted.add(name);
            } else {
                filled.add(element);
            }
        }
        return filled;
    }

    /**
     * Why the preset does not lay out a text or a number of rows.
     *
     * @param says    the message of the refusal
     * @param laidOut of an ordinary text, how many of its words the preset did lay out in the end, each row having as many.
     *                Null for a long text and a number of rows, which are not tried shorter: the document has the ordinary
     *                text there, and the sample's number of rows or the smaller of the long ones
     */
    record Refusal(String says, Printed laidOut) {
    }

    /** What the preset does not lay out: a text by its field, or a list of so many rows by the list and the number. */
    Map<String, Refusal> refused() {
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
     * How much of a field is printed, in all its rows, or of its text is laid out, in one.
     *
     * @param words how many of its words
     * @param given how many it was given
     */
    record Printed(int words, int given) {

        @Override
        public String toString() {
            return words + " of " + given + " words";
        }
    }

    /**
     * The fields these texts have fewer words of than the data does, though the preset took them all.
     *
     * @param texts     what is printed
     * @param addresses the addresses a page has beside its words. A field that takes one may be there and in no text. A
     *                  link of two lines has its address twice, and so may make up for a link that is lost
     * @param upTo      the lists that end after so many rows, by their names: of those all words have to be printed and no
     *                  others, or the field is among these
     */
    Map<String, Printed> shortIn(Collection<String> texts, String addresses, Map<String, Integer> upTo) {
        Counted given = new Counted(Map.of());
        filled(given);
        Counted expected = new Counted(upTo);
        filled(expected);
        Map<String, Integer> printed = words(texts);
        Map<String, Integer> beside = words(List.of(addresses));
        Map<String, Printed> cut = new TreeMap<>();
        values.forEach((field, value) -> {
            int inARow = words(List.of(value.toString())).get(field);
            int all = inARow * Objects.requireNonNull(given.times().get(field), () -> field + " is in no row of the data");
            int due = inARow * expected.times().getOrDefault(field, 0);
            int has = printed.getOrDefault(field, 0);
            if (has == 0 && preset.isAnAddress(fields.get(field))) {
                // A link of several lines is several links.
                has = Math.min(due, beside.getOrDefault(field, 0));
            }
            if (has < all && has != due) {
                cut.put(field, new Printed(has, all));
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
