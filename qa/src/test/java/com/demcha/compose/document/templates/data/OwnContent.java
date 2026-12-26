package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.data.PresetDocument.MarkedAs;
import com.demcha.compose.document.templates.data.PresetDocument.Refused;
import com.demcha.compose.document.templates.data.RecordFields.Field;
import com.demcha.compose.document.templates.data.RecordFields.Kind;
import com.demcha.compose.document.templates.data.RecordFields.ListField;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * What a preset puts on the page by itself, beside what the author gave: its own words and its own pictures.
 *
 * <p>The document is the preset's sample with a mark in the place of every text and number the author filled, in
 * every element of its lists, or also in those they left blank. The author's values are taken out of its texts, and
 * what is left was not given. A value has its mark in it, so no word of the preset's own can hide behind an equal one
 * of the author's. The same document is then read with a field empty, and what came and what went is told by comparing
 * the two.</p>
 *
 * <p>What counts as the author's, and there is no other rule:</p>
 * <ul>
 *   <li>a text of the data as a whole, in any case and whatever spaces and signs stand between its letters: a line
 *       that is wrapped, a heading in spaced capitals;</li>
 *   <li>a number of the data with all its digits and its point, a comma between its thousands or none, and no minus the
 *       data has not. A zero is not the author's: the data puts it where they gave no number;</li>
 *   <li>a whole number of the data with a zero before it, {@code 01} for 1;</li>
 *   <li>the initials of the values, which are all {@code Q} here: every mark begins with it;</li>
 *   <li>the signs {@value #SEPARATORS} beside a value. In the place of an empty value they are told all the same,
 *       see {@link Emptied#words}.</li>
 * </ul>
 */
final class OwnContent {

    /** The signs that part one value from another, or stand before one as a bullet. */
    static final String SEPARATORS = "•·|/,;:()–—-";
    private static final String SIGNS = "[\\s•·|/,;:()–—\\-]+";
    /** Stands where a value of the author's was. */
    private static final char GIVEN = '\u0001';
    /** The letters and digits of a value with a mark in it, of a text and of a number. */
    private static final Pattern MARK = Pattern.compile("QZ|^\\d{4}97$");
    private static final String INITIALS = "Q{1,3}";

    /** Before the first words of a title, in the place of a field: that section of a CV. */
    static final String SECTION = "section ";

    /**
     * A document as it is read.
     *
     * @param data  its data
     * @param page  what stands on its pages
     * @param rests its texts with {@link #GIVEN} in the place of what is the author's
     */
    private record Read(Object data, PageContent page, List<String> rests) {

        List<String> own() {
            return rests.stream().flatMap(rest -> OwnContent.own(rest).stream()).toList();
        }

        List<String> words() {
            return own().stream().flatMap(own -> Stream.of(own.split(" "))).toList();
        }

        /** The words, signs and numbers this document has and the other has not, text by text where both have as many. */
        String beside(Read other) {
            List<String> more = new ArrayList<>();
            if (rests.size() == other.rests.size()) {
                for (int i = 0; i < rests.size(); i++) {
                    more.addAll(less(signsAndWords(List.of(rests.get(i))), signsAndWords(List.of(other.rests.get(i)))));
                }
            } else {
                more.addAll(less(signsAndWords(less(rests, other.rests)), signsAndWords(less(other.rests, rests))));
            }
            return String.join(" ", more);
        }

        private static List<String> signsAndWords(List<String> rests) {
            return rests.stream().flatMap(rest -> Stream.of(rest.split("[ " + GIVEN + "]+")))
                    .filter(word -> !word.isEmpty() && !word.matches(INITIALS)).toList();
        }
    }

    /**
     * What an empty field changes on the page.
     *
     * @param refusal      why the document cannot be had with the field empty, or null. Then nothing else is known
     * @param words        the words, signs and numbers that were not there before, in one text: what stands in the
     *                     value's place. Blank where nothing does
     * @param pictures     the pictures that were not there before
     * @param wordsGone    the words of the preset's own that are there no more
     * @param picturesGone the pictures that are there no more
     * @param captions     the captions the author gave for this value that are still there
     */
    record Emptied(String refusal, String words, List<String> pictures, List<String> wordsGone,
                   List<String> picturesGone, List<String> captions) {
    }

    /**
     * What is left of a document in which everything is empty that may be.
     *
     * @param words    the words that are not the author's
     * @param pictures the pictures
     * @param kept     the fields and lists that are not empty in it, for there is no document when they are
     */
    record Left(List<String> words, List<String> pictures, Set<String> kept) {
    }

    private final PresetDocument preset;
    private final boolean blanksToo;
    private final Set<String> unmarked = new TreeSet<>();
    private final Read filled;
    private final Map<Field, Emptied> byField = new HashMap<>();
    private final Map<String, Emptied> byName = new HashMap<>();

    private OwnContent(PresetDocument sample, boolean blanksToo) throws Refused {
        this.blanksToo = blanksToo;
        Map<String, MarkedAs> marks = new HashMap<>(sample.marked());
        // A preset picks the icon of a link by the words of its label.
        marks.put("identity.links[].label", MarkedAs.AFTER_ITS_WORDS);
        preset = sample.with(marks, sample.fonts());
        Object marked = marked(false);
        filled = read(takes(marked) ? marked : marked(true));
    }

    /** Reads the preset's sample with the marks in it. */
    static OwnContent of(PresetDocument sample) throws Refused {
        return new OwnContent(sample, false);
    }

    /** The same with a mark also in every text and number that the sample leaves blank: some words come only then. */
    static OwnContent withTheBlanksFilled(PresetDocument sample) throws Refused {
        return new OwnContent(sample, true);
    }

    private boolean takes(Object data) {
        return preset.refusal(data) == null;
    }

    /** The sample with its marks; one by one, without those the preset refuses, which are noted. */
    private Object marked(boolean oneByOne) {
        Object data = preset.data();
        List<Field> fields = (blanksToo ? thatMayBeFilled(data) : filled(data)).stream().filter(OwnContent::takesAMark).toList();
        for (int i = 0; i < fields.size(); i++) {
            Field field = fields.get(i);
            // Two digits, as a line's number may have, and for a number whose column is narrow.
            int few = 71 + i % 29;
            Object one = preset.marked(data, field, switch (field.kind()) {
                case TEXT -> FieldSurvey.textMark(i);
                case NUMBER -> FieldSurvey.numberMark(i);
                default -> few;
            });
            if (oneByOne && !takes(one)) {
                one = preset.marked(data, field, switch (field.kind()) {
                    case TEXT -> FieldSurvey.TEXT_MARK;
                    case NUMBER -> BigDecimal.valueOf(few);
                    default -> few;
                });
            }
            if (oneByOne && !takes(one)) {
                unmarked.add(field.name());
            } else {
                data = one;
            }
        }
        return data;
    }

    /** Not an icon, which is a name the preset knows, and not the address of a link, which may pick one. */
    private static boolean takesAMark(Field field) {
        return field.kind() != Kind.PICTURE && !Set.of("icon", "link", "url").contains(last(field));
    }

    private static String last(Field field) {
        return field.steps().get(field.steps().size() - 1);
    }

    /** The texts, the numbers and the pictures of the data, in every element of its lists and in one of an empty list. */
    private static List<Field> thatMayBeFilled(Object data) {
        return RecordFields.ofEveryElement(data).stream()
                .filter(field -> Set.of(Kind.TEXT, Kind.NUMBER, Kind.PICTURE, Kind.COUNT).contains(field.kind())).toList();
    }

    /** Those of them that the data has. */
    private static List<Field> filled(Object data) {
        return thatMayBeFilled(data).stream().filter(field -> isGiven(data, field)).toList();
    }

    /** Whether the data has something in the field. A whole number may be 0 for none. */
    private static boolean isGiven(Object data, Field field) {
        Object value = RecordFields.get(data, field);
        return !RecordFields.blank(value) && !Integer.valueOf(0).equals(value);
    }

    /** Whether this document has something in the field, or in what is named so. */
    boolean has(Field field) {
        return isGiven(filled.data(), field);
    }

    boolean has(String what) {
        return what.startsWith(SECTION) || Stream.of(what.split(" \\+ ")).allMatch(one -> filled(filled.data()).stream()
                .anyMatch(field -> isNamed(field.name(), one)));
    }

    /** Whether the field or the list is what is named, or stands in the record or the list that is. */
    private static boolean isNamed(String name, String what) {
        return name.equals(what) || name.startsWith(what + ".");
    }

    /**
     * The texts, the numbers and the pictures of the marked document that are wanted, of those with one name the first
     * and the last. Of a CV these are the first and the last in each section.
     */
    List<Field> fields(Predicate<Field> wanted) {
        Map<String, List<Field>> named = new LinkedHashMap<>();
        for (Field field : filled(filled.data()).stream().filter(wanted).toList()) {
            String section = filled.data() instanceof CvDocument && field.path().startsWith("placements") ? field.steps().get(1) : "";
            named.computeIfAbsent(section + field.name(), name -> new ArrayList<>()).add(field);
        }
        return named.values().stream()
                .flatMap(all -> Stream.of(all.get(0), all.get(all.size() - 1)).distinct()).toList();
    }

    /** The sample's data with the marks in it. */
    Object data() {
        return filled.data();
    }

    /** The preset's own words, one text for each run of them. */
    List<String> words() {
        return filled.own();
    }

    /** The fields that stand in the document as the sample has them: the preset refuses the full mark and the short one. */
    Set<String> unmarked() {
        return unmarked;
    }

    /**
     * The pictures that are neither the author's nor named by the data. Named are those that go when an icon, a
     * picture or the address in a code is empty, and where none goes with the icon, one whose file is called as it.
     */
    List<String> pictures() {
        List<String> left = new ArrayList<>(filled.page().pictures());
        for (Field field : filled(filled.data())) {
            if (isIcon(field) || field.kind() == Kind.PICTURE
                    || preset.marked().get(field.name()) == MarkedAs.ADDRESS_IN_A_CODE) {
                List<String> gone = emptied(field).picturesGone();
                (gone.isEmpty() ? namedBy(filled.data(), field, left).stream().limit(1).toList() : gone).forEach(left::remove);
            }
        }
        return left;
    }

    private static boolean isIcon(Field field) {
        return last(field).equals("icon");
    }

    /** Those of the pictures whose file is called as this icon of the data. */
    private static List<String> namedBy(Object data, Field icon, List<String> pictures) {
        if (!isIcon(icon)) {
            return List.of();
        }
        String name = RecordFields.get(data, icon).toString().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
        return pictures.stream().filter(picture -> Stream.of(picture.split(" or "))
                .anyMatch(file -> file.replaceAll(".*/|\\.\\w+$", "").equals(name))).toList();
    }

    /** The document with this field alone empty. A picture its icon named, and that is still there, came in its place. */
    Emptied emptied(Field field) {
        return byField.computeIfAbsent(field, one -> {
            Emptied emptied = without(() -> empty(filled.data(), one), captionsOf(one));
            List<String> named = namedBy(filled.data(), one, filled.page().pictures());
            if (emptied.refusal() == null && !named.isEmpty() && emptied.picturesGone().isEmpty()) {
                List<String> came = new ArrayList<>(emptied.pictures());
                came.add(named.get(0));
                return new Emptied(null, emptied.words(), came, emptied.wordsGone(), emptied.picturesGone(), emptied.captions());
            }
            return emptied;
        });
    }

    /**
     * The document without what this names: a field, everything in a record by its path, a list by its rows, each
     * with the elements folded, {@link #SECTION} and the first words of a title, or several of them with a plus
     * between.
     */
    Emptied emptied(String what) {
        return byName.computeIfAbsent(what, names -> without(() -> {
            Object data = filled.data();
            for (String one : names.split(" \\+ ")) {
                data = one.startsWith(SECTION) ? withoutSection(data, one.substring(SECTION.length())) : without(data, one);
            }
            return data;
        }, List.of()));
    }

    private Object withoutSection(Object data, String title) {
        List<CvDocument.Placement> all = ((CvDocument) data).placements();
        List<CvDocument.Placement> left = all.stream()
                .filter(placed -> !placed.section().title().toUpperCase(Locale.ROOT).startsWith(title)).toList();
        if (left.size() == all.size()) {
            throw new IllegalStateException(preset.name() + " has no section " + title + ", which OwnContentDecisions names");
        }
        return RecordFields.withList(data, RecordFields.list(data, "placements[]"), left);
    }

    private Object without(Object full, String what) {
        Object data = full;
        boolean found = false;
        for (ListField list : RecordFields.listsOf(data)) {
            if (isNamed(list.rows(), what) && RecordFields.get(data, list.steps()) != null) {
                data = RecordFields.withList(data, list, List.of());
                found = true;
            }
        }
        for (Field field : filled(data)) {
            if (isNamed(field.name(), what)) {
                data = empty(data, field);
                found = true;
            }
        }
        if (!found) {
            throw new IllegalStateException(preset.name() + " has no " + what + ", which OwnContentDecisions names");
        }
        return data;
    }

    private static Object empty(Object data, Field field) {
        return RecordFields.with(data, field, field.kind() == Kind.TEXT ? "" : field.kind() == Kind.COUNT ? 0 : null);
    }

    private Emptied without(Supplier<Object> emptied, List<Field> captions) {
        Read now;
        try {
            now = read(emptied.get());
        } catch (Refused | IllegalArgumentException refused) {
            // The data says why in the cause, a preset in the refusal itself.
            Throwable said = refused instanceof Refused || refused.getCause() == null ? refused : refused.getCause();
            return new Emptied(said.getMessage(), "", List.of(), List.of(), List.of(), List.of());
        }
        return new Emptied(null, now.beside(filled),
                less(now.page().pictures(), filled.page().pictures()),
                less(filled.words(), now.words()),
                less(filled.page().pictures(), now.page().pictures()),
                captions.stream().filter(caption -> isTold(filled, caption) && isTold(now, caption)).map(Field::name).toList());
    }

    /**
     * The caption the data has for this value: {@code totalLabel} for {@code totalAmount}, {@code label} for the value,
     * the amount, the body or the name beside it.
     */
    private List<Field> captionsOf(Field value) {
        List<String> beside = value.steps().subList(0, value.steps().size() - 1);
        return filled(filled.data()).stream().filter(field -> field.steps().subList(0, field.steps().size() - 1).equals(beside))
                // A label or a caption is no value another one stands over.
                .filter(field -> !last(value).matches(".*(Label|Caption)"))
                .filter(field -> last(field).matches(".+Label") && last(value).startsWith(last(field).replaceFirst("Label$", ""))
                        || last(field).equals("label") && Set.of("value", "amount", "body", "name").contains(last(value))).toList();
    }

    private boolean isTold(Read document, Field field) {
        String value = letters(RecordFields.get(filled.data(), field).toString());
        return document.page().texts().stream().anyMatch(text -> letters(text).contains(value));
    }

    /** The document with everything empty that may be: with no element in any list, or with one empty element in each. */
    Left bare(boolean withRows) throws Refused {
        Set<String> kept = new TreeSet<>();
        Object data = stripped(withRows, false, kept);
        if (!takes(data)) {
            kept.clear();
            data = stripped(withRows, true, kept);
        }
        Read now = read(data);
        List<String> pictures = new ArrayList<>(now.page().pictures());
        // An icon that may not be empty still names its picture.
        for (Field field : withRows ? filled(now.data()) : List.<Field>of()) {
            namedBy(now.data(), field, pictures).stream().findFirst().ifPresent(pictures::remove);
        }
        return new Left(now.words(), pictures, kept);
    }

    private Object stripped(boolean withRows, boolean asThePresetTakesIt, Set<String> kept) {
        Object data = filled.data();
        ListField sections = null;
        for (ListField list : RecordFields.listsOf(data)) {
            List<?> elements = (List<?>) RecordFields.get(data, list.steps());
            if (RecordFields.comesInShapes(list.element())) {
                sections = list;
            } else if (elements != null && !elements.isEmpty()) {
                List<?> left = withRows ? elements.subList(0, 1) : List.of();
                data = changed(data, from -> RecordFields.withList(from, list, left), asThePresetTakesIt, list.rows(), kept);
            }
        }
        for (Field field : filled(data)) {
            data = changed(data, from -> empty(from, field), asThePresetTakesIt, field.name(), kept);
        }
        // A CV's sections go last: the walk over the fields needs one to go by.
        ListField all = sections;
        return sections == null || withRows ? data
                : changed(data, from -> RecordFields.withList(from, all, List.of()), asThePresetTakesIt, all.rows(), kept);
    }

    /** The data changed, or as it was and noted where it does not take the change, or the preset does not and is asked. */
    private Object changed(Object data, UnaryOperator<Object> change, boolean asThePresetTakesIt, String what, Set<String> kept) {
        try {
            Object changed = change.apply(data);
            if (!asThePresetTakesIt || takes(changed)) {
                return changed;
            }
        } catch (IllegalArgumentException refused) {
            // The data does not take it, and what is kept says so.
        }
        kept.add(what);
        return data;
    }

    private Read read(Object data) throws Refused {
        PageContent page = preset.content(data);
        List<Value> values = values(data);
        return new Read(data, page, page.texts().stream().map(text -> rest(text, values)).toList());
    }

    /** The runs of a text's words that are not the author's, without the signs round them. */
    private static List<String> own(String rest) {
        return Stream.of(rest.split(String.valueOf(GIVEN))).map(run -> run.replaceAll("^" + SIGNS + "|" + SIGNS + "$", ""))
                .filter(run -> !run.isEmpty() && !run.matches(INITIALS)).toList();
    }

    /** The preset's own words in a text, one for each run of them, when the document is drawn from this data. */
    static List<String> own(String text, Object data) {
        return own(rest(text, values(data)));
    }

    /**
     * A value of the data.
     *
     * @param letters its letters and digits
     * @param after   the signs that follow them, a percent sign for one
     * @param number  the number as it is written without its sign, or null for a text
     * @param minus   whether it is a number below zero
     */
    private record Value(String letters, String after, String number, boolean minus) {

        static Value of(String text) {
            return new Value(OwnContent.letters(text), text.replaceAll("(?s).*[\\p{L}\\p{N}]", "").strip(), null, false);
        }

        static Value ofNumber(String number) {
            String written = number.replaceFirst("^-", "");
            return new Value(OwnContent.letters(written), "", written, number.startsWith("-"));
        }

        /** Whether the letters from here to there spell the value: those of a number may have another point or sign. */
        boolean isAt(String text, int from, int to) {
            if (number == null) {
                return true;
            }
            // A number too wide for its column is wrapped.
            String found = text.substring(from, to + 1).replaceAll("\\s", "");
            if (found.matches("\\d{1,3}(,\\d{3})+(\\.\\d+)?")) {
                found = found.replace(",", "");
            }
            // A minus close to the number or to its currency's sign, or brackets round them.
            String before = text.substring(0, from).replaceFirst("\\p{Sc}$", "");
            boolean below = before.matches("(?s)(.*[^\\p{L}\\p{N}])?[-−–]")
                    || before.endsWith("(") && text.startsWith(")", to + 1);
            return found.equals(number) && (minus || !below);
        }
    }

    /** The text with {@link #GIVEN} in the place of each value of the data. */
    private static String rest(String text, List<Value> values) {
        StringBuilder letters = new StringBuilder();
        List<Integer> places = new ArrayList<>();
        for (int i = 0; i < text.length(); i++) {
            if (Character.isLetterOrDigit(text.charAt(i))) {
                letters.append(Character.toUpperCase(text.charAt(i)));
                places.add(i);
            }
        }
        char[] rest = text.toCharArray();
        for (Value value : values) {
            int length = value.letters().length();
            if (length == 0) {
                // A value of signs alone counts where it is the whole text.
                if (value.after().equals(text)) {
                    return String.valueOf(GIVEN);
                }
                continue;
            }
            for (int at = letters.indexOf(value.letters()); at >= 0; at = letters.indexOf(value.letters(), at + 1)) {
                int from = places.get(at);
                int to = places.get(at + length - 1);
                // A mark may stand close to another one, and what else is close to it is left to be told.
                if (value.isAt(text, from, to)
                        && (MARK.matcher(value.letters()).find() || !goesOn(rest, from, -1) && !goesOn(rest, to, 1))) {
                    to += text.startsWith(value.after(), to + 1) ? value.after().length() : 0;
                    for (int i = from; i <= to; i++) {
                        rest[i] = GIVEN;
                    }
                    for (int i = at; i < at + length; i++) {
                        letters.setCharAt(i, GIVEN);
                    }
                }
            }
        }
        return new String(rest).replaceAll(GIVEN + "+", String.valueOf(GIVEN));
    }

    /** Whether the word or the number at this place goes on beside it. A number does over its point or comma. */
    private static boolean goesOn(char[] text, int place, int step) {
        int beside = place + step;
        if (beside < 0 || beside >= text.length) {
            return false;
        }
        int next = beside + step;
        return Character.isLetterOrDigit(text[beside])
                || (text[beside] == '.' || text[beside] == ',') && Character.isDigit(text[place])
                        && next >= 0 && next < text.length && Character.isDigit(text[next]);
    }

    /** Every value of the data, the longest first. */
    private static List<Value> values(Object data) {
        List<Value> values = new ArrayList<>();
        for (Object value : RecordFields.valuesOf(data)) {
            if (value instanceof String text && !text.isBlank()) {
                values.add(Value.of(text));
            } else if (value instanceof BigDecimal number && number.signum() != 0) {
                values.add(Value.ofNumber(number.toPlainString()));
            } else if (value instanceof Integer number && number != 0) {
                values.add(Value.ofNumber(number.toString()));
                values.add(Value.ofNumber("0" + number));
            }
        }
        values.sort(Comparator.comparingInt((Value value) -> value.letters().length()).reversed());
        return values;
    }

    private static String letters(String text) {
        return text.codePoints().filter(Character::isLetterOrDigit).map(Character::toUpperCase)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
    }

    /** What the first has and the second has not, each as many times as it has it more. */
    static List<String> less(List<String> all, List<String> taken) {
        List<String> left = new ArrayList<>(all);
        taken.forEach(left::remove);
        return left;
    }
}
