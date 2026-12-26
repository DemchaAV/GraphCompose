package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvEntry;
import com.demcha.compose.document.templates.cv.data.CvSection;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import com.demcha.compose.document.templates.cv.data.ParagraphSection;
import com.demcha.compose.document.templates.cv.data.RowStyle;
import com.demcha.compose.document.templates.cv.data.RowsSection;
import com.demcha.compose.document.templates.cv.data.SkillsSection;
import com.demcha.compose.document.templates.cv.data.Slot;
import com.demcha.compose.document.templates.data.FieldSurvey.Task;
import com.demcha.compose.document.templates.data.PresetDocument.Refused;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Which sections of a CV reach the page: every kind the presets know and one they do not, under its
 * English, its Russian and its French title, in each of the shapes a section may have.
 *
 * <p>A section is a title and a content, each with a mark of its own that is looked for in the drawn PDF.
 * What is found is compared with {@link CvLetterReceiptRotaDecisions#SECTIONS} both ways, by preset, shape
 * and title. A CV looks for its sections by their titles and takes the first that fits, so the sections of
 * one shape are drawn together, those that were printed are taken away, and the rest is drawn again, until
 * a document prints nothing more of them. A document that is refused is drawn once for each of its
 * sections. The sections that are lost are drawn once more, to see whether a heading in the preset's own words,
 * or a picture, is left of them.</p>
 *
 * <p>What this does not see: sections of two shapes in one document, other than in the presets' own
 * samples, which {@link CvLetterReceiptRotaFieldsTest} draws; a section that is printed only beside another
 * of its shape; two sections of a kind other than experience; the slots other than the main one with
 * anything but one {@code EntriesSection} named Experience, the one section each is tried with; the order
 * of the sections; the titles that are not among those tried; whether the content's font has the letters
 * of its language: the content is a Latin mark under every title; a rule or a panel that is left where a section is
 * lost; and which words of the preset's own stand there: {@link OwnContentTest} names those over the sections of the
 * presets' samples, and no others.</p>
 */
class CvSectionsTest {

    /** What became of a section, as {@link CvLetterReceiptRotaDecisions#SECTIONS} writes it. */
    private enum Outcome {
        PRINTED("%s"), NO_TITLE("(%s)"), NO_CONTENT("[%s]"), OWN_HEADING("{%s}"), REFUSED("!%s");

        private final String written;

        Outcome(String written) {
            this.written = written;
        }

        static Outcome of(String word) {
            return switch (word.charAt(0)) {
                case '(' -> NO_TITLE;
                case '[' -> NO_CONTENT;
                case '{' -> OWN_HEADING;
                case '!' -> REFUSED;
                default -> PRINTED;
            };
        }
    }

    /** What is known of a preset's sections of one shape. */
    private record Found(Map<String, Outcome> outcomes, Set<String> titlesWithoutLetters, Set<String> messages) {
    }

    /** A section to draw, its title and its content each with a mark of its own. */
    private record Tried(String title, int number) {

        String titleMark() {
            return FieldSurvey.textMark(2 * number);
        }

        String contentMark() {
            return FieldSurvey.textMark(2 * number + 1);
        }

        CvSection as(Class<?> shape) {
            return section(shape, title + " " + titleMark(), contentMark());
        }

        /** Whether the section's content is in a document's text: a title with nothing under it is no section. */
        boolean isTold(String text) {
            return text.contains(contentMark());
        }

        /** What a document's text says of the section, null where it says nothing. */
        Outcome in(String text) {
            boolean titled = text.contains(titleMark());
            return text.contains(contentMark()) ? titled ? Outcome.PRINTED : Outcome.NO_TITLE
                    : titled ? Outcome.NO_CONTENT : null;
        }
    }

    private static final List<List<String>> KINDS = CvLetterReceiptRotaDecisions.TITLES.lines()
            .map(line -> cells(line, "\\|")).toList();
    private static final List<String> TITLES = KINDS.stream().flatMap(List::stream).distinct().toList();
    private static final List<String> RUSSIAN = KINDS.stream().map(kind -> kind.get(1)).toList();

    /** The shapes a section may have, by the class's simple name: a new one is tried without being named here. */
    private static final Map<String, Class<?>> SHAPES = Stream.of(CvSection.class.getPermittedSubclasses())
            .collect(Collectors.toMap(Class::getSimpleName, shape -> shape));

    private static List<PresetDocument> cvs;
    private static final Map<String, Found> FOUND = new LinkedHashMap<>();

    @BeforeAll
    static void drawEverySection() {
        cvs = CvLetterReceiptRotaFieldsTest.documents().values().stream()
                .filter(preset -> preset.data() instanceof CvDocument).toList();
        List<Task<Found>> tasks = new ArrayList<>();
        for (PresetDocument cv : cvs) {
            SHAPES.forEach((name, shape) -> tasks.add(new Task<>(cv.name() + " " + name, () -> read(cv, shape))));
        }
        List<Found> read = PresetDocument.withRefusalsUnlogged(
                () -> FieldSurvey.onThreads(Runtime.getRuntime().availableProcessors(), tasks));
        for (int i = 0; i < read.size(); i++) {
            FOUND.put(tasks.get(i).about(), read.get(i));
        }
    }

    @Test
    void theSectionsPrintedAreTheListedOnes() {
        Set<String> found = new TreeSet<>();
        FOUND.forEach((where, what) -> what.outcomes().forEach((title, outcome) ->
                found.add(where + " " + outcome.written.formatted(title))));

        InvoiceProposalFieldsTest.assertSame(found, listed(),
                "a section that CvLetterReceiptRotaDecisions.SECTIONS says is lost, or is printed otherwise. "
                        + "Where a preset was mended, write the title there",
                "a section that CvLetterReceiptRotaDecisions.SECTIONS says is printed, and that is lost or printed "
                        + "otherwise: the author fills it and the reader never gets it. Print it");
    }

    @Test
    void whatASectionIsRefusedForIsListed() {
        assertThat(FOUND.values().stream().flatMap(what -> what.messages().stream()))
                .describedAs("what a CV says when it refuses a section, against CvLetterReceiptRotaDecisions.SECTION_REFUSAL")
                .isNotEmpty().allSatisfy(message -> assertThat(message).contains(CvLetterReceiptRotaDecisions.SECTION_REFUSAL));
    }

    @Test
    void aTitleIsPrintedInItsOwnLettersUnlessTheHeadingFontHasNone() {
        Set<String> found = new TreeSet<>();
        FOUND.forEach((where, what) -> what.titlesWithoutLetters().forEach(title -> found.add(where + " " + title)));
        Set<String> listed = new TreeSet<>();
        for (String cv : CvLetterReceiptRotaDecisions.NO_RUSSIAN_IN_HEADINGS) {
            SHAPES.keySet().forEach(shape -> RUSSIAN.forEach(title -> listed.add(cv + " " + shape + " " + title)));
        }

        InvoiceProposalFieldsTest.assertSame(found, listed,
                "a heading whose letters are not on the page. Set it in a font that has them; a gap that is known stands in "
                        + "CvLetterReceiptRotaDecisions.NO_RUSSIAN_IN_HEADINGS",
                "a listed heading that has its letters now. Take the preset off "
                        + "CvLetterReceiptRotaDecisions.NO_RUSSIAN_IN_HEADINGS");
    }

    @Test
    void theSecondSectionOfAKindIsPrintedOrListed() throws Refused {
        Tried first = new Tried("Experience", 0);
        Tried second = new Tried("Experience", 1);
        Set<String> lost = new TreeSet<>();
        for (PresetDocument cv : cvs) {
            String text = cv.text(document(cv, Slot.MAIN, List.of(first.as(EntriesSection.class), second.as(EntriesSection.class))));
            assertThat(first.isTold(text)).describedAs("%s prints the first of two sections named Experience", cv.name()).isTrue();
            if (!second.isTold(text)) {
                lost.add(cv.name());
            }
        }

        InvoiceProposalFieldsTest.assertSame(lost, Set.copyOf(CvLetterReceiptRotaDecisions.ONE_SECTION_OF_A_KIND),
                "prints one section named Experience and loses the next. Print both; a loss that is known stands in "
                        + "CvLetterReceiptRotaDecisions.ONE_SECTION_OF_A_KIND",
                "a listed loss that is mended. Take the preset off CvLetterReceiptRotaDecisions.ONE_SECTION_OF_A_KIND");
    }

    @Test
    void aSectionInAnotherSlotIsPrintedOrListed() throws Refused {
        Tried section = new Tried("Experience", 0);
        Set<String> dropped = new TreeSet<>();
        for (PresetDocument cv : cvs) {
            for (Slot slot : Slot.values()) {
                if (!section.isTold(cv.text(document(cv, slot, List.of(section.as(EntriesSection.class)))))) {
                    dropped.add(cv.name() + " " + slot);
                }
            }
        }
        Set<String> listed = CvLetterReceiptRotaDecisions.MAIN_SLOT_ONLY.stream()
                .flatMap(cv -> Stream.of(Slot.values()).filter(slot -> slot != Slot.MAIN).map(slot -> cv + " " + slot))
                .collect(Collectors.toSet());

        InvoiceProposalFieldsTest.assertSame(dropped, listed,
                "prints nothing of a section in this slot, and is not in CvLetterReceiptRotaDecisions.MAIN_SLOT_ONLY",
                "prints a section in this slot. Take the preset off CvLetterReceiptRotaDecisions.MAIN_SLOT_ONLY");
    }

    /** The table of the printed sections, an entry for each preset, shape and title. */
    private static Set<String> listed() {
        List<List<String>> table = CvLetterReceiptRotaDecisions.SECTIONS.lines().map(line -> cells(line, "\\|")).toList();
        List<String> shapes = table.get(0).subList(1, table.get(0).size());
        assertThat(shapes).describedAs("the columns of CvLetterReceiptRotaDecisions.SECTIONS, against the shapes a section may have")
                .containsExactlyInAnyOrderElementsOf(SHAPES.keySet());
        assertThat(table.stream().skip(1).map(row -> row.get(0)))
                .describedAs("the rows of CvLetterReceiptRotaDecisions.SECTIONS, against the CVs")
                .containsExactlyInAnyOrderElementsOf(cvs.stream().map(PresetDocument::name).toList());
        Set<String> listed = new TreeSet<>();
        for (List<String> row : table.subList(1, table.size())) {
            for (int column = 0; column < shapes.size(); column++) {
                String where = row.get(0) + " " + shapes.get(column) + " ";
                Map<String, String> words = new LinkedHashMap<>();
                for (String word : cells(row.get(column + 1), ",")) {
                    if (word.equals("any")) {
                        TITLES.forEach(title -> words.put(title, title));
                    } else if (!word.isEmpty()) {
                        String title = word.replaceAll("[()\\[\\]{}!]", "");
                        assertThat(TITLES).describedAs("%sin CvLetterReceiptRotaDecisions.SECTIONS, against TITLES", where)
                                .contains(title);
                        words.put(title, Outcome.of(word).written.formatted(title));
                    }
                }
                words.values().forEach(word -> listed.add(where + word));
            }
        }
        return listed;
    }

    /** Draws a CV's sections of one shape, under every title, until no document prints another of them. */
    private static Found read(PresetDocument cv, Class<?> shape) {
        Found found = new Found(new LinkedHashMap<>(), new TreeSet<>(), new TreeSet<>());
        List<Tried> left = new ArrayList<>();
        TITLES.forEach(title -> left.add(new Tried(title, left.size())));
        while (!left.isEmpty()) {
            int before = left.size();
            try {
                look(cv, shape, left, found);
            } catch (Refused together) {
                for (Tried alone : left) {
                    try {
                        look(cv, shape, List.of(alone), found);
                    } catch (Refused refused) {
                        found.outcomes().put(alone.title(), Outcome.REFUSED);
                        found.messages().add(refused.getMessage());
                    }
                }
                left.removeIf(section -> found.outcomes().containsKey(section.title()));
                break;
            }
            left.removeIf(section -> found.outcomes().containsKey(section.title()));
            if (left.size() == before) {
                break;
            }
        }
        lookForHeadings(cv, shape, left, found);
        return found;
    }

    /**
     * Notes the lost sections of which a text or a picture is left all the same: it has no mark of the section, so it
     * is the preset's own. Where all of them together leave the page of a CV with no section, none of them does.
     */
    private static void lookForHeadings(PresetDocument cv, Class<?> shape, List<Tried> lost, Found found) {
        try {
            PageContent none = cv.content(document(cv, Slot.MAIN, List.of()));
            if (lost.isEmpty() || cv.content(document(cv, Slot.MAIN, as(shape, lost))).equals(none)) {
                return;
            }
            for (Tried alone : lost) {
                if (!cv.content(document(cv, Slot.MAIN, as(shape, List.of(alone)))).equals(none)) {
                    found.outcomes().put(alone.title(), Outcome.OWN_HEADING);
                }
            }
        } catch (Refused refused) {
            throw new IllegalStateException(cv.name() + " refuses sections it drew before", refused);
        }
    }

    private static List<CvSection> as(Class<?> shape, Collection<Tried> sections) {
        return sections.stream().map(section -> section.as(shape)).toList();
    }

    private static void look(PresetDocument cv, Class<?> shape, Collection<Tried> sections, Found found) throws Refused {
        String text = cv.text(document(cv, Slot.MAIN, as(shape, sections)));
        for (Tried section : sections) {
            Outcome outcome = section.in(text);
            if (outcome != null) {
                found.outcomes().put(section.title(), outcome);
                if (text.contains(section.titleMark())
                        && !text.contains(PresetDocument.asRead(section.title() + section.titleMark()))) {
                    found.titlesWithoutLetters().add(section.title());
                }
            }
        }
    }

    /** The CV's own author with these sections and no other. */
    private static CvDocument document(PresetDocument cv, Slot slot, List<CvSection> sections) {
        CvDocument.Builder document = CvDocument.builder().identity(((CvDocument) cv.data()).identity());
        sections.forEach(section -> document.section(slot, section));
        return document.build();
    }

    /**
     * A section of the shape, with the content where every preset that prints the shape prints it. The
     * brackets in the row are for SidebarPortrait, which takes a row for a language by them.
     */
    private static CvSection section(Class<?> shape, String title, String content) {
        Map<Class<?>, Function<String, CvSection>> made = Map.of(
                ParagraphSection.class, text -> new ParagraphSection(title, text),
                RowsSection.class, text -> RowsSection.builder(title, RowStyle.PLAIN).row(text, "Body (more)").build(),
                EntriesSection.class, text -> new EntriesSection(title, List.of(new CvEntry(text, "Subtitle", "2024", "Body"))),
                SkillsSection.class, text -> SkillsSection.builder(title).group("Group", text).build());
        if (!made.containsKey(shape)) {
            throw new IllegalArgumentException("a section can be a " + shape.getSimpleName() + ", which no section is made of "
                    + "here: say in CvSectionsTest.section how it is filled, and give it a column in "
                    + "CvLetterReceiptRotaDecisions.SECTIONS");
        }
        return made.get(shape).apply(content);
    }

    private static List<String> cells(String line, String separator) {
        return Stream.of(line.split(separator, -1)).map(String::strip).toList();
    }
}
