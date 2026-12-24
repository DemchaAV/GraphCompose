package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.image.DocumentImageData;
import com.demcha.compose.document.templates.data.FieldSurvey.Outcome;
import com.demcha.compose.document.templates.data.FieldSurvey.State;
import com.demcha.compose.document.templates.data.FieldSurvey.Task;
import com.demcha.compose.document.templates.data.InvoiceProposalDecisions.Exemption;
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

/**
 * What the invoice and proposal presets do with their data, read from the documents they draw:
 * the fields they lose, those they leave out by an exemption, and those they refuse.
 *
 * <p>An entry is the preset's name, a space, and the field as {@link InvoiceProposalDecisions}
 * writes it. Whether a field left out is exempt is asked of the exemption's own condition, with the
 * data the document was drawn with: a field whose condition does not hold is lost.</p>
 *
 * @param lost    the fields that are filled and not on the page
 * @param exempt  the fields not on the page that an exemption covers, its condition holding
 * @param refused the fields a preset would not draw a value of and the numbers of rows it would not
 *                draw a list with, each with its messages: a list's first and last element have one entry
 * @param unread  what could not be checked, and why. Nothing may stand here
 */
record InvoiceProposalReading(Set<String> lost, Set<String> exempt, Map<String, Set<String>> refused,
                              Map<String, String> unread) {

    /** What is written after a field that takes a shorter mark than the full one. */
    static final String WIDE_MARK = " [a wide mark]";
    /** What is written after a field that no mark was drawn in: nothing is known of whether it is printed. */
    static final String ANY_MARK = " [any mark]";

    /** What is written after a field that is lost where another text does not say it too. */
    static final String NOT_IN_THE_NOTICE = " [not in the due notice]";
    static final String NOT_IN_THE_NOTES = " [not in the notes]";

    /** How many rows a list is drawn with: the first of these that the preset takes. */
    private static final List<Integer> LONG_LISTS = List.of(40, 12, 5);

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
        void read(InvoiceProposalReading found) throws Refused;
    }

    private static InvoiceProposalReading empty() {
        return new InvoiceProposalReading(new TreeSet<>(), new TreeSet<>(), new TreeMap<>(), new TreeMap<>());
    }

    /** Reads every preset, drawing on this many threads. */
    static InvoiceProposalReading of(List<PresetDocument> presets, int threads) {
        FieldSurvey.Survey survey = FieldSurvey.of(presets, threads);
        List<Task<InvoiceProposalReading>> checks = new ArrayList<>();
        for (PresetDocument preset : presets) {
            for (Check check : new Preset(preset, survey.outcomes().get(preset.name())).checks()) {
                checks.add(new Task<>(preset.name() + " " + check.about(), () -> {
                    InvoiceProposalReading found = empty();
                    check.reader().read(found);
                    return found;
                }));
            }
        }
        InvoiceProposalReading all = empty();
        survey.refused().forEach((preset, message) -> all.unread.put(preset + " [every mark]",
                "the preset takes each field's mark alone and refuses the document with all of them: " + message));
        for (InvoiceProposalReading found : FieldSurvey.onThreads(threads, checks)) {
            all.lost.addAll(found.lost);
            all.exempt.addAll(found.exempt);
            found.refused.forEach((what, messages) -> messages.forEach(message -> all.refuses(what, message)));
            all.unread.putAll(found.unread);
        }
        return all;
    }

    private void refuses(String what, String message) {
        refused.computeIfAbsent(what, none -> new TreeSet<>()).add(message);
    }

    /** The checks of one preset, after its texts and numbers were surveyed. */
    private record Preset(PresetDocument document, List<Outcome> survey) {

        List<Check> checks() {
            List<Check> checks = new ArrayList<>();
            checks.add(new Check("sample", this::sample));
            checks.add(new Check("texts and numbers", this::textsAndNumbers));
            RecordFields.of(document.data()).stream().filter(field -> field.kind() == Kind.PICTURE)
                    .forEach(picture -> checks.add(new Check(picture.path(), found -> picture(picture, found))));
            RecordFields.listsOf(document.data())
                    .forEach(list -> checks.add(new Check(list.rows(), found -> longList(list, found))));
            if (has("payment.dueNotice")) {
                checks.add(new Check("payment.dueNotice", this::dueNotice));
            }
            BRAND_TEXTS.stream().filter(this::hasCasesOfItsOwn)
                    .forEach(text -> checks.add(new Check(text, found -> brandText(text, found))));
            return checks;
        }

        /** The sample as it is, which may not say what the marks are told by. */
        private void sample(InvoiceProposalReading found) throws Refused {
            List<String> marks = FieldSurvey.marksInTheSample(document);
            if (!marks.isEmpty()) {
                found.unread.put(document.name(), "the sample itself says " + marks + ", which every mark has in it");
            }
        }

        /** The survey's outcomes, and the line numbers, which carry no mark. */
        private void textsAndNumbers(InvoiceProposalReading found) throws Refused {
            Set<String> omitted = survey.stream().filter(outcome -> outcome.state() != State.PRINTED)
                    .map(outcome -> outcome.field().name()).collect(Collectors.toCollection(TreeSet::new));
            if (has(NUMBER) && !lineNumbers(found)) {
                omitted.add(NUMBER);
            }
            for (Outcome outcome : survey) {
                Field field = outcome.field();
                if (outcome.refusal() != null) {
                    String marks = outcome.state() == State.REFUSED ? ANY_MARK : WIDE_MARK;
                    found.refuses(entry(field.name() + marks), outcome.refusal());
                }
                if (outcome.neighbours() != null) {
                    found.unread.put(entry(field.name() + " [its neighbours filled]"), outcome.neighbours());
                }
                if (outcome.state() == State.LOST && !hasCasesOfItsOwn(field.name())) {
                    Object mark = field.kind() == Kind.TEXT ? MARK : FieldSurvey.numberMark(0);
                    Object marked = RecordFields.with(document.data(), field, mark);
                    if (!mark.equals(RecordFields.get(marked, field)) && InvoiceProposalDecisions
                            .exemptionOf(document.name(), field.name()) != Exemption.LINE_OF_THE_TITLE) {
                        found.unread.put(entry(field.name()), "its record does not keep the mark it is given");
                    }
                    leftOut(field.name(), caseOfTheLoss(field), marked, name -> !omitted.contains(name), found);
                }
            }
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
                default -> "";
            };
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
            String read = value.replace(" ", "").toUpperCase(Locale.ROOT);
            return document.text(data).split(Pattern.quote(read), -1).length - 1;
        }

        /**
         * The numbers of three service lines, by the whole numbers that come to the page and go from
         * it when the lines are numbered otherwise than one, two, three.
         *
         * @return whether the preset prints a line's number
         */
        private boolean lineNumbers(InvoiceProposalReading found) throws Refused {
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
            for (String word : PresetDocument.wordsOf(document.pdf(data)).split("\\s+")) {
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
        private void picture(Field picture, InvoiceProposalReading found) throws Refused {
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
         * at last with as many rows as the sample has.
         */
        private void longList(ListField list, InvoiceProposalReading found) throws Refused {
            String marked = markedField(list);
            if (marked == null) {
                if (!isNotPrintedByDecision(list)) {
                    found.unread.put(entry(list.rows()), "no text of a row can carry a mark, "
                            + "and not every field of a row is in InvoiceProposalDecisions.LOSSES or EXEMPT");
                }
                return;
            }
            List<Object> sample = RecordFields.elementsOrSample(document.data(), list);
            for (int rows : LONG_LISTS) {
                try {
                    rowsShown(list, sample, marked, rows, found);
                    return;
                } catch (Refused refused) {
                    found.refuses(entry(list.rows() + " [" + rows + " rows]"), refused.getMessage());
                }
            }
            rowsShown(list, sample, marked, sample.size(), found);
        }

        /** Whether every text and number of the list's rows is a listed loss, or left out by an exemption. */
        private boolean isNotPrintedByDecision(ListField list) {
            List<String> fields = survey.stream().map(outcome -> outcome.field().name())
                    .filter(name -> isOfARow(list, name)).toList();
            return !fields.isEmpty() && fields.stream()
                    .allMatch(name -> InvoiceProposalDecisions.isNotPrinted(document.name(), name));
        }

        private static boolean isOfARow(ListField list, String field) {
            return field.equals(list.rows()) || field.startsWith(list.rows() + ".");
        }

        /** The field of a row that carries its mark, empty where the row is a text; null where none is printed. */
        private String markedField(ListField list) {
            Set<String> unfit = survey.stream()
                    .filter(outcome -> outcome.state() != State.PRINTED || outcome.refusal() != null)
                    .map(outcome -> outcome.field().name()).collect(Collectors.toSet());
            return survey.stream().map(Outcome::field)
                    .filter(field -> field.kind() == Kind.TEXT && !unfit.contains(field.name()))
                    .map(Field::name)
                    .filter(name -> isOfARow(list, name))
                    .map(name -> name.equals(list.rows()) ? "" : name.substring(list.rows().length() + 1))
                    .filter(name -> !name.contains("[]"))
                    .findFirst().orElse(null);
        }

        private void rowsShown(ListField list, List<Object> sample, String marked, int count,
                               InvoiceProposalReading found) throws Refused {
            List<Object> rows = new ArrayList<>();
            for (int row = 0; row < count; row++) {
                Object element = sample.get(row % sample.size());
                String mark = FieldSurvey.textMark(row);
                rows.add(marked.isEmpty() ? mark : RecordFields.with(element, RecordFields.field(element, marked), mark));
            }
            String text = document.text(RecordFields.withList(document.data(), list, rows));
            List<Integer> missing = new ArrayList<>();
            for (int row = 0; row < count; row++) {
                if (!text.contains(FieldSurvey.textMark(row))) {
                    missing.add(row + 1);
                }
            }
            if (!missing.isEmpty()) {
                int first = missing.get(0);
                found.lost.add(entry(list.rows() + (missing.size() == count - first + 1
                        ? " [after row " + (first - 1) + "]" : " [rows " + missing + " of " + count + "]")));
            }
        }

        /**
         * The due notice with a part of it to set apart, and with none. The third case, a part the
         * notice does not say, is the one the survey's mark makes.
         */
        private void dueNotice(InvoiceProposalReading found) throws Refused {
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
        private void brandText(String name, InvoiceProposalReading found) throws Refused {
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

        private boolean leftOut(String name, String situation, Object data, InvoiceProposalReading found) {
            return leftOut(name, situation, data, field -> true, found);
        }

        /**
         * Notes a filled field that is not on the page: exempt where its exemption holds for the data,
         * else lost, in the situation it was lost in.
         *
         * @return whether it is exempt
         */
        private boolean leftOut(String name, String situation, Object data, Predicate<String> printed,
                                InvoiceProposalReading found) {
            Exemption exemption = InvoiceProposalDecisions.exemptionOf(document.name(), name);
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
