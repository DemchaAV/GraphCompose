package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.image.DocumentImageData;
import com.demcha.compose.document.templates.cv.data.CvSection;
import com.demcha.compose.document.templates.data.FieldDecisions.Exemption;
import com.demcha.compose.document.templates.data.FieldDecisions.Lists;
import com.demcha.compose.document.templates.data.FieldSurvey.Outcome;
import com.demcha.compose.document.templates.data.FieldSurvey.State;
import com.demcha.compose.document.templates.data.FieldSurvey.Task;
import com.demcha.compose.document.templates.data.PresetDocument.Refused;
import com.demcha.compose.document.templates.data.RecordFields.Field;
import com.demcha.compose.document.templates.data.RecordFields.Kind;
import com.demcha.compose.document.templates.data.RecordFields.ListField;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * What presets do with their data, read from the documents they draw: the fields they lose, those they
 * leave out by an exemption, and those they refuse.
 *
 * <p>An entry is the preset's name, a space, and the field as the lists of decisions write it. Whether a
 * field left out is exempt is asked of the exemption's own condition, with the data the document was
 * drawn with: a field whose condition does not hold is lost.</p>
 *
 * <p>A field of a CV's section that is lost in some of the sample's sections has an entry for each of
 * them; one lost in all of them has one entry.</p>
 *
 * @param lost    the fields that are filled and not on the page
 * @param exempt  the fields not on the page that an exemption covers, its condition holding
 * @param refused the fields a preset would not draw a value of and the numbers of rows it would not
 *                draw a list with, each with its messages: a list's first and last element have one entry
 * @param unseen  the addresses that are in no word of the pages, and in a link or a QR code instead
 * @param unread  what could not be checked, and why. Nothing may stand here
 */
record PresetReading(Set<String> lost, Set<String> exempt, Map<String, Set<String>> refused, Set<String> unseen,
                     Map<String, String> unread) {

    /** What is written after a field that takes a shorter mark than the full one. */
    static final String WIDE_MARK = " [a wide mark]";
    /** What is written after a field that no mark was drawn in: nothing is known of whether it is printed. */
    static final String ANY_MARK = " [any mark]";

    /** What is written after a field that is lost where another text does not say it too. */
    static final String NOT_IN_THE_NOTICE = " [not in the due notice]";
    static final String NOT_IN_THE_NOTES = " [not in the notes]";

    /** How many rows a list is drawn with: the first of these that the preset takes. */
    static final List<Integer> LONG_LISTS = List.of(40, 12, 5);

    private static final String LINES = "serviceLines.lines[]";
    private static final String NUMBER = LINES + ".lineNumber";

    /** The mark of a field drawn alone here, and how the page's text says it. */
    private static final String MARK = "QZVKX";
    private static final String NOTICE = "Pay by " + MARK + " now";
    private static final String NOTICE_READ = "PAYBY" + MARK + "NOW";

    /** The address and the telephone number of a sentence that a preset may look for them in, to make links there. */
    private static final String MAIL = "qzvkx@paper.test";
    private static final String PHONE = "+44 20 7531 9700";
    private static final String SENTENCE = "Write to " + MAIL + " or call " + PHONE;

    /** The brand's texts, which a preset may set only where there is no logo. */
    private static final List<String> BRAND_TEXTS = List.of("brand.name", "brand.qualifier", "brand.tagline");

    /** The colours of the four quarters of the picture that stands for a logo; no preset uses one. */
    private static final int[] PICTURE_MARK = {0xFF00FE, 0x00FF01, 0x01FEFF, 0xFEFF00};

    /** One check of a preset, and what it is about. */
    private record Check(String about, Reader reader) {
    }

    private interface Reader {
        void read(PresetReading found) throws Refused;
    }

    private static PresetReading empty() {
        return new PresetReading(new TreeSet<>(), new TreeSet<>(), new TreeMap<>(), new TreeSet<>(), new TreeMap<>());
    }

    /** Reads every preset, drawing on this many threads. */
    static PresetReading of(List<PresetDocument> presets, Lists lists, int threads) {
        FieldSurvey.Survey survey = FieldSurvey.of(presets, threads);
        List<Task<PresetReading>> checks = new ArrayList<>();
        for (PresetDocument preset : presets) {
            for (Check check : new Preset(preset, lists, survey.outcomes().get(preset.name())).checks()) {
                checks.add(new Task<>(preset.name() + " " + check.about(), () -> {
                    PresetReading found = empty();
                    check.reader().read(found);
                    return found;
                }));
            }
        }
        PresetReading all = empty();
        survey.refused().forEach((preset, message) -> all.unread.put(preset + " [every mark]",
                "the preset takes each field's mark alone and refuses the document with all of them: " + message));
        for (PresetReading found : FieldSurvey.onThreads(threads, checks)) {
            all.lost.addAll(found.lost);
            all.exempt.addAll(found.exempt);
            found.refused.forEach((what, messages) -> messages.forEach(message -> all.refuses(what, message)));
            all.unseen.addAll(found.unseen);
            all.unread.putAll(found.unread);
        }
        return all;
    }

    /**
     * The section of a CV that the steps lead into, by its title in the sample, in capitals: a preset
     * can print a field in one section and not in another. Empty for steps that lead into none.
     */
    static String section(Object data, List<String> steps) {
        for (int step = 1; step < steps.size(); step++) {
            if (RecordFields.get(data, steps.subList(0, step)) instanceof CvSection section) {
                return " [in " + section.title().toUpperCase(Locale.ROOT) + "]";
            }
        }
        return "";
    }

    /** The field as the lists name it where it is meant in every section. */
    static String inEverySection(String field) {
        int section = field.indexOf(" [in ");
        return section < 0 ? field : field.substring(0, section);
    }

    private void refuses(String what, String message) {
        refused.computeIfAbsent(what, none -> new TreeSet<>()).add(message);
    }

    /** The checks of one preset, after its texts and numbers were surveyed. */
    private record Preset(PresetDocument document, Lists lists, List<Outcome> survey) {

        List<Check> checks() {
            List<Check> checks = new ArrayList<>();
            checks.add(new Check("sample", this::sample));
            checks.add(new Check("texts and numbers", this::textsAndNumbers));
            RecordFields.of(document.data()).stream().filter(field -> field.kind() == Kind.PICTURE)
                    .forEach(picture -> checks.add(new Check(picture.path(), found -> picture(picture, found))));
            // A list whose elements differ in shape has no sample row to repeat: each of its elements was surveyed.
            RecordFields.listsOf(document.data()).stream().filter(list -> !RecordFields.comesInShapes(list.element()))
                    .forEach(list -> checks.add(new Check(list.path() + "[]", found -> longList(list, found))));
            if (has("payment.dueNotice")) {
                checks.add(new Check("payment.dueNotice", this::dueNotice));
            }
            BRAND_TEXTS.stream().filter(this::hasCasesOfItsOwn)
                    .forEach(text -> checks.add(new Check(text, found -> brandText(text, found))));
            return checks;
        }

        /** The sample as it is, which may not say what the marks are told by. */
        private void sample(PresetReading found) throws Refused {
            List<String> marks = FieldSurvey.marksInTheSample(document);
            if (!marks.isEmpty()) {
                found.unread.put(document.name(), "the sample itself says " + marks + ", which every mark has in it");
            }
        }

        /** The survey's outcomes, and the line numbers, which carry no mark. */
        private void textsAndNumbers(PresetReading found) throws Refused {
            Set<String> omitted = survey.stream().filter(outcome -> outcome.state() != State.PRINTED)
                    .map(outcome -> outcome.field().name()).collect(Collectors.toCollection(TreeSet::new));
            if (has(NUMBER) && !lineNumbers(found)) {
                omitted.add(NUMBER);
            }
            for (Outcome outcome : survey) {
                Field field = outcome.field();
                if (outcome.unseen()) {
                    found.unseen.add(entry(field.name()));
                }
                if (outcome.refusal() != null) {
                    String marks = outcome.state() == State.REFUSED ? ANY_MARK : WIDE_MARK;
                    found.refuses(entry(field.name() + marks), outcome.refusal());
                }
                if (outcome.neighbours() != null) {
                    found.unread.put(entry(field.name() + " [its neighbours filled]"), outcome.neighbours());
                }
                if (outcome.state() == State.LOST && !hasCasesOfItsOwn(field.name()) && listCutBefore(field) == null) {
                    Object mark = field.kind() == Kind.TEXT ? MARK : FieldSurvey.numberMark(0);
                    Object marked = document.marked(document.data(), field, mark);
                    if (!document.written(field, mark).equals(RecordFields.get(marked, field)) && lists
                            .exemptionOf(document.name(), field.name()) != Exemption.LINE_OF_THE_TITLE) {
                        found.unread.put(entry(field.name()), "its record does not keep the mark it is given");
                    }
                    leftOut(field.name(), caseOfTheLoss(field), marked, name -> !omitted.contains(name), found);
                }
            }
        }

        /**
         * The steps of the list that ends before the field, null where none does: the field is printed in
         * the list's first row, and nothing of its last row is. It is the row that is lost then, and
         * {@link #longList} says after which one. A field that is lost in a row with something printed in
         * it is lost itself.
         */
        private List<String> listCutBefore(Field field) {
            List<Field> printed = survey.stream().filter(outcome -> outcome.state() == State.PRINTED).map(Outcome::field).toList();
            for (int step = field.steps().size() - 1; step > 0; step--) {
                if (field.steps().get(step).equals(RecordFields.LAST)) {
                    List<String> first = new ArrayList<>(field.steps());
                    first.set(step, RecordFields.FIRST);
                    List<String> lastRow = field.steps().subList(0, step + 1);
                    if (printed.stream().anyMatch(shown -> shown.steps().equals(first))
                            && printed.stream().noneMatch(shown -> isUnder(lastRow, shown))) {
                        return field.steps().subList(0, step);
                    }
                }
            }
            return null;
        }

        private String section(List<String> steps) {
            return PresetReading.section(document.data(), steps);
        }

        /**
         * The case in which a field is lost that the sample was drawn with and did not show, empty where
         * it is every case. The survey's mark is in none of the sample's other texts, and a preset may
         * look for the field in one of them, to set it apart there or to make a link of it.
         */
        private String caseOfTheLoss(Field field) throws Refused {
            return switch (field.name()) {
                // Where the notice does say it, dueNotice() reads what becomes of it.
                case "payment.dueNoticeEmphasis" -> NOT_IN_THE_NOTICE;
                case "supplier.phone" -> isLinkedWhereSaid(field, PHONE, "payment.dueNotice") ? NOT_IN_THE_NOTICE : "";
                case "notes.contactPhone" -> isLinkedInTheNotes(field, PHONE) ? NOT_IN_THE_NOTES : "";
                case "notes.contactEmail" -> isLinkedInTheNotes(field, MAIL) ? NOT_IN_THE_NOTES : "";
                default -> isLostInEverySection(field.name()) ? "" : section(field.steps());
            };
        }

        private boolean isLostInEverySection(String field) {
            return survey.stream().filter(outcome -> outcome.field().name().equals(field))
                    .allMatch(outcome -> outcome.state() == State.LOST && listCutBefore(outcome.field()) == null);
        }

        private boolean isLinkedInTheNotes(Field field, String value) throws Refused {
            return isLinkedWhereSaid(field, value, "notes.paragraphs[]");
        }

        /**
         * Whether the field makes a link where the text says the same: its value then stands in the
         * document more often than with the field blank, in the words and in the link's address. The
         * notes' e-mail address is filled for a telephone number too, which may be looked for only after it.
         */
        private boolean isLinkedWhereSaid(Field field, String value, String text) throws Refused {
            Object said = RecordFields.with(document.data(), field(text), SENTENCE);
            said = RecordFields.with(said, field("notes.contactEmail"), MAIL);
            return times(value, RecordFields.with(said, field, value))
                    > times(value, RecordFields.with(said, field, ""));
        }

        private int times(String value, Object data) throws Refused {
            return document.said(data).everything().split(Pattern.quote(PresetDocument.asRead(value)), -1).length - 1;
        }

        /**
         * The numbers of three service lines, by the whole numbers that come to the page and go from
         * it when the lines are numbered otherwise than one, two, three.
         *
         * @return whether the preset prints a line's number
         */
        private boolean lineNumbers(PresetReading found) throws Refused {
            Object ordinary = numbered(1, 2, 3);
            Map<Integer, Integer> before = numbersOf(ordinary);
            boolean printed = change(before, numbersOf(numbered(10, 20, 30)))
                    .equals(change(List.of(1, 2, 3), List.of(10, 20, 30)));
            if (!printed) {
                leftOut(NUMBER, "", ordinary, found);
                leftOut(NUMBER, " [numbered 10, 20, 30]", numbered(10, 20, 30), found);
            }
            if (!change(before, numbersOf(numbered(1, 2, 7))).equals(change(List.of(3), List.of(7)))) {
                leftOut(NUMBER, " [numbered 1, 2, 7]", numbered(1, 2, 7), found);
            }
            if (!change(before, numbersOf(numbered(0, 0, 0))).isEmpty()) {
                found.lost.add(entry(NUMBER + " [no number set]"));
            }
            return printed;
        }

        private Object numbered(int... numbers) {
            ListField lines = RecordFields.list(document.data(), LINES);
            List<Object> sample = RecordFields.elementsOrSample(document.data(), lines);
            List<Object> rows = new ArrayList<>();
            for (int number : numbers) {
                Object line = sample.get(rows.size() % sample.size());
                rows.add(RecordFields.with(line, RecordFields.field(line, "lineNumber"), number));
            }
            return RecordFields.withList(document.data(), lines, rows);
        }

        /** How often each whole number stands on the page as a word of its own, its leading zeros left out. */
        private Map<Integer, Integer> numbersOf(Object data) throws Refused {
            Map<Integer, Integer> numbers = new TreeMap<>();
            for (String word : document.words(data).split("\\s+")) {
                if (word.matches("[0-9]{1,9}")) {
                    numbers.merge(Integer.valueOf(word), 1, Integer::sum);
                }
            }
            return numbers;
        }

        private static Map<Integer, Integer> change(Map<Integer, Integer> before, Map<Integer, Integer> after) {
            Map<Integer, Integer> change = new TreeMap<>(after);
            before.forEach((number, times) -> change.merge(number, -times, Integer::sum));
            change.values().removeIf(times -> times == 0);
            return change;
        }

        private static Map<Integer, Integer> change(List<Integer> gone, List<Integer> come) {
            Map<Integer, Integer> change = new TreeMap<>();
            gone.forEach(number -> change.put(number, -1));
            come.forEach(number -> change.put(number, 1));
            return change;
        }

        /** A picture of four colours, looked for among the pixels of the drawn pages. */
        private void picture(Field picture, PresetReading found) throws Refused {
            if (!coloursOf(RecordFields.with(document.data(), picture, null)).isEmpty()) {
                throw new IllegalStateException(document.name() + " draws a colour of the marked picture without it");
            }
            Object marked = RecordFields.with(document.data(), picture, markedPicture());
            if (coloursOf(marked).size() < PICTURE_MARK.length) {
                leftOut(picture.name(), "", marked, found);
            }
        }

        /** Which of the marked picture's colours the drawn pages hold. */
        private Set<Integer> coloursOf(Object data) throws Refused {
            Set<Integer> seen = new HashSet<>();
            for (BufferedImage page : document.pages(data)) {
                int width = page.getWidth();
                for (int pixel : page.getRGB(0, 0, width, page.getHeight(), null, 0, width)) {
                    for (int colour : PICTURE_MARK) {
                        if ((pixel & 0xFFFFFF) == colour) {
                            seen.add(colour);
                        }
                    }
                }
            }
            return seen;
        }

        private static DocumentImageData markedPicture() {
            BufferedImage picture = new BufferedImage(240, 80, BufferedImage.TYPE_INT_RGB);
            Graphics2D pen = picture.createGraphics();
            for (int quarter = 0; quarter < PICTURE_MARK.length; quarter++) {
                pen.setColor(new Color(PICTURE_MARK[quarter]));
                pen.fillRect(quarter % 2 * 120, quarter / 2 * 40, 120, 40);
            }
            pen.dispose();
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            try {
                ImageIO.write(picture, "png", png);
            } catch (IOException broken) {
                throw new UncheckedIOException(broken);
            }
            return DocumentImageData.fromBytes(png.toByteArray());
        }

        /**
         * A list of many rows, each with a mark of its own in the first field of a row that the preset
         * prints. A preset can refuse a number of rows: they are higher than the page in a block that may
         * not break, or wider than the page where they stand side by side, or the design takes one number
         * of them only. Each number it refuses is noted, and the list is drawn with the next smaller one,
         * at last with as many rows as the sample has. So is a list no row of which is left.
         */
        private void longList(ListField list, PresetReading found) throws Refused {
            Field marked = markedField(list);
            String called = list.rows() + section(list.steps());
            if (marked == null) {
                if (!isNotPrintedByDecision(list)) {
                    found.unread.put(entry(called), "no text of the first row can carry a mark, and a field of a row "
                            + "is not in " + lists.named() + ".LOSSES or EXEMPT, or is there and printed all the same");
                }
                return;
            }
            List<Object> sample = RecordFields.elementsOrSample(document.data(), list);
            for (int rows : LONG_LISTS) {
                try {
                    if (rowsShown(list, sample, marked, rows, found)) {
                        return;
                    }
                } catch (Refused refused) {
                    found.refuses(entry(called + " [" + rows + " rows]"), refused.getMessage());
                }
            }
            rowsShown(list, sample, marked, sample.size(), found);
        }

        /**
         * Whether every text and number of the list's rows is a listed loss, or left out by an exemption,
         * or in a row of a list outside this one that is lost as a whole.
         */
        private boolean isNotPrintedByDecision(ListField list) {
            List<Outcome> outcomes = survey.stream().filter(outcome -> isOfARow(list, outcome.field())).toList();
            return !outcomes.isEmpty() && outcomes.stream().allMatch(outcome -> {
                Field field = outcome.field();
                List<String> cut = listCutBefore(field);
                return outcome.state() != State.PRINTED && (lists.isNotPrinted(document.name(), field.name())
                        || lists.isNotPrinted(document.name(), field.name() + section(field.steps()))
                        || cut != null && cut.size() < list.steps().size());
            });
        }

        private static boolean isOfARow(ListField list, Field field) {
            return isUnder(list.steps(), field);
        }

        private static boolean isUnder(List<String> steps, Field field) {
            return field.steps().size() >= steps.size() && field.steps().subList(0, steps.size()).equals(steps);
        }

        /**
         * The field of the first row that carries a row's mark, null where none is printed. One that is too
         * narrow for the mark in any row is passed by, and one of the row's own is taken before one of a list
         * in the row.
         */
        private Field markedField(ListField list) {
            Set<String> narrow = survey.stream()
                    .filter(outcome -> outcome.refusal() != null && isOfARow(list, outcome.field()))
                    .map(outcome -> outcome.field().name()).collect(Collectors.toSet());
            return survey.stream().filter(outcome -> outcome.state() == State.PRINTED).map(Outcome::field)
                    .filter(field -> field.kind() == Kind.TEXT && isOfARow(list, field) && !narrow.contains(field.name())
                            && field.steps().get(list.steps().size()).equals(RecordFields.FIRST))
                    .min(Comparator.comparing(field -> field.name().substring(list.rows().length()).contains("[]")))
                    .orElse(null);
        }

        /** Draws the list with this many rows and notes those that are lost. Gives back whether any is left. */
        private boolean rowsShown(ListField list, List<Object> sample, Field marked, int count,
                                  PresetReading found) throws Refused {
            List<Integer> missing = rowsMissing(list, sample, marked, count);
            String called = list.rows() + section(list.steps());
            int left = count - missing.size();
            boolean cut = left > 0 && !missing.isEmpty() && missing.get(0) == left + 1
                    && isCutAfter(left, list, sample, marked, found);
            if (left > 0 && !(cut && left < sample.size())) {
                // The list is not cut before the sample's last row: that this row is lost has another cause.
                survey.stream().filter(outcome -> outcome.state() == State.LOST
                                && list.steps().equals(listCutBefore(outcome.field())))
                        .forEach(outcome -> found.lost.add(entry(outcome.field().name() + section(list.steps())
                                + " [in the sample's last row]")));
            }
            if (!missing.isEmpty()) {
                found.lost.add(entry(called + (cut ? " [after row " + left + "]"
                        : missing.size() <= left ? " [rows " + missing + " of " + count + "]"
                        : " [" + left + " of " + count + " rows left]")));
            }
            return left > 0;
        }

        /** Whether the list is cut after this row: the next one is lost however few rows there are. */
        private boolean isCutAfter(int row, ListField list, List<Object> sample, Field marked, PresetReading found) {
            try {
                return rowsMissing(list, sample, marked, row + 1).equals(List.of(row + 1));
            } catch (Refused refused) {
                found.refuses(entry(list.rows() + section(list.steps()) + " [" + (row + 1) + " rows]"), refused.getMessage());
                return false;
            }
        }

        /** The numbers of the rows whose mark is not on the page, of a list of this many. */
        private List<Integer> rowsMissing(ListField list, List<Object> sample, Field marked, int count) throws Refused {
            Object data = RecordFields.withList(document.data(), list,
                    IntStream.range(0, count).mapToObj(row -> sample.get(row % sample.size())).toList());
            for (int row = 0; row < count; row++) {
                List<String> steps = new ArrayList<>(marked.steps());
                steps.set(list.steps().size(), "[" + row + "]");
                data = RecordFields.with(data, new Field(steps, Kind.TEXT), document.written(marked, FieldSurvey.textMark(row)));
            }
            PresetDocument.Said said = document.said(data);
            List<Integer> missing = new ArrayList<>();
            for (int row = 0; row < count; row++) {
                if (!document.isTold(marked, FieldSurvey.textMark(row), said)) {
                    missing.add(row + 1);
                }
            }
            return missing;
        }

        /**
         * The due notice with a part of it to set apart, and with none. The third case, a part the
         * notice does not say, is the one the survey's mark makes.
         */
        private void dueNotice(PresetReading found) throws Refused {
            Object noticed = RecordFields.with(document.data(), field("payment.dueNotice"), NOTICE);
            Field emphasis = field("payment.dueNoticeEmphasis");
            Object inside = RecordFields.with(noticed, emphasis, MARK);
            String text = document.text(inside);
            if (!text.contains(NOTICE_READ)) {
                leftOut("payment.dueNotice", " [with its emphasis]", inside, found);
            }
            if (text.indexOf(MARK) == text.lastIndexOf(MARK)) {
                leftOut(emphasis.name(), "", inside, found);
            }
            Object plain = RecordFields.with(noticed, emphasis, "");
            if (!document.text(plain).contains(NOTICE_READ)) {
                leftOut("payment.dueNotice", " [with no emphasis]", plain, found);
            }
        }

        /**
         * One of the brand's texts without a logo and beside one. A text lost in both is lost in every
         * case. Where an exemption lets it go beside a logo, it is drawn beside one once more, with no
         * legal name of the supplier.
         */
        private void brandText(String name, PresetReading found) throws Refused {
            Object marked = RecordFields.with(document.data(), field(name), MARK);
            Object plain = RecordFields.with(marked, field("brand.logo"), null);
            Object pictured = RecordFields.with(marked, field("brand.logo"), markedPicture());
            boolean inPlain = document.text(plain).contains(MARK);
            boolean besideLogo = document.text(pictured).contains(MARK);
            if (!inPlain) {
                leftOut(name, besideLogo ? " [with no logo]" : "", plain, found);
            } else if (!besideLogo) {
                if (leftOut(name, " [with a logo]", pictured, found)) {
                    Object unsigned = RecordFields.with(pictured, field("supplier.legalName"), "");
                    if (!document.text(unsigned).contains(MARK)) {
                        leftOut(name, " [with a logo and no legal name]", unsigned, found);
                    }
                }
            } else if (survey.stream().anyMatch(outcome -> outcome.field().name().equals(name)
                    && outcome.state() == State.LOST)) {
                found.unread.put(entry(name), "lost in the sample, and printed there both with a logo and without");
            }
        }

        /** Whether the field is a text of a brand that may have a logo, which {@link #brandText} reads. */
        private boolean hasCasesOfItsOwn(String name) {
            return BRAND_TEXTS.contains(name) && has(name) && has("brand.logo");
        }

        private boolean leftOut(String name, String situation, Object data, PresetReading found) {
            return leftOut(name, situation, data, field -> true, found);
        }

        /**
         * Notes a filled field that is not on the page: exempt where its exemption holds for the data,
         * else lost, in the situation it was lost in.
         *
         * @return whether it is exempt
         */
        private boolean leftOut(String name, String situation, Object data, Predicate<String> printed,
                                PresetReading found) {
            Exemption exemption = lists.exemptionOf(document.name(), name);
            boolean exempt = exemption != null && exemption.holds(name, data, printed);
            if (exempt) {
                found.exempt.add(entry(name));
            } else {
                found.lost.add(entry(name + situation));
            }
            return exempt;
        }

        private String entry(String field) {
            return document.name() + " " + field;
        }

        private boolean has(String name) {
            return RecordFields.of(document.data()).stream().anyMatch(field -> field.name().equals(name));
        }

        private Field field(String name) {
            return RecordFields.field(document.data(), name);
        }
    }
}
