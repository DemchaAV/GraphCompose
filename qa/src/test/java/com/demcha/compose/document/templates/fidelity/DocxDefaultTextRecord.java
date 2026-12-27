package com.demcha.compose.document.templates.fidelity;

import com.demcha.compose.document.templates.fidelity.DocxSectionReading.WithoutACharacter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The record of a known defect: in a document of several sections, what holds no character and
 * states no size of its own is set in a size that depends on the other sections.
 *
 * <p>The export chooses the document's default text from the text of all its sections, the one most
 * characters are set in. A run with text states whatever differs from it. The mark of an empty
 * paragraph, and the run that carries a drawing or a break, state nothing and take whatever the
 * default is. This class does not say that this is right. It says where it happens among the kinds
 * of {@link DocxSectionKinds}, so that it cannot spread unseen, and cannot be mended without
 * the record being taken away.</p>
 *
 * <p>How far it moves a line is calculated from the file, and not measured in an editor. Most of
 * these paragraphs have lines of an exact height, which no size moves. Two do not: the empty
 * paragraph below a table that ends its section, and the line of a page break that ends its section
 * or the document. Their lines are as tall as the default text is, and grow or shrink with it. The
 * first is the last of its section, and the second the last of its page, so no text stands below
 * either on the same page.</p>
 *
 * <p>Seen in Word only, with 2pt and with 4pt of room on the page and 14pt text against 10pt: an
 * almost full page before a page break got a blank page after it when another section made the
 * default text larger, because the line of the break no longer fitted. A break with something after
 * it in its section has a line of an exact height now, and no size moves it. One whose paragraph
 * also holds a bookmark or a drawing keeps the tall line, and none of the kinds has one.</p>
 *
 * <p>The same default reaches two more places, as the exporter's source has it; none of the kinds comes
 * to them. Its size says how much room the last page needs below a closing table for an ordinary
 * paragraph: with less, the paragraph is a point tall and the report has a note of it. And a run of
 * nothing but a tab, in a page zone or between two texts of a stack set on one line, states no size.</p>
 *
 * <p>What is recorded of a kind is what it is, never which pairs it is in: whose text it holds and
 * how much ({@link Text}), and how many marks and runs without a character it leaves to the default.
 * The default two kinds come to together follows from their text alone ({@link #defaultOf}), and a
 * pair differs from the same section behind a paragraph where that default is another one and the
 * second kind leaves something to it. None of it is read from a file when a test runs;
 * {@link #broken} holds the files to it.</p>
 */
final class DocxDefaultTextRecord {

    /** Whose text a kind holds, and how much of it. */
    enum Text {
        /** None: a drawing, a rule, a gap, a break. */
        NONE,
        /** In the default style of the API, fewer characters than the timeline's titles have. */
        LITTLE,
        /** In the default style of the API, more characters than the timeline's titles have. */
        MUCH,
        /** The timeline's titles, which have a style of their own. */
        TITLES,
        /** One long paragraph in a style of its own, more characters than any kind has. No kind is this. */
        LONG
    }

    /** What the document sets a text in that states nothing. */
    enum Default {
        /** No text at all to choose from: the file states nothing, and the editor takes its own. */
        NONE(DocxSectionReading.unstated()),
        /** The default style of the API. */
        BODY(DocxSectionReading.textOf("Helvetica", 28, "000000")),
        /** The style of a timeline's title. */
        TITLE(DocxSectionReading.textOf("Helvetica", 22, "222632")),
        /** The style of {@link DocxSectionKinds#longParagraph()}. */
        LONG(DocxSectionReading.textOf("Courier", 18, "7A2810"));

        private final Map<String, String> formatting;

        Default(Map<String, String> formatting) {
            this.formatting = formatting;
        }
    }

    /**
     * A kind of section, by what the default text has to do with it.
     *
     * @param text  the text it holds
     * @param marks how many paragraphs without a character leave their mark's size to the default
     * @param runs  how many runs without a character leave their size to it
     * @param exact how many of those marks and runs stand in a paragraph whose lines have an exact
     *              height, which no size moves
     */
    record Kind(Text text, int marks, int runs, int exact) {

        boolean leavesSomething() {
            return marks + runs > 0;
        }
    }

    /** What {@link DocxSectionKinds#longParagraph()} is. It stands before the kinds and is none of them. */
    static final Kind LONG_PARAGRAPH = new Kind(Text.LONG, 0, 0, 0);

    /** What every mark and run counted in a {@link Kind} leaves to the default: all it could state. */
    private static final Set<String> LEFT_TO_THE_DEFAULT =
            Collections.unmodifiableSet(new TreeSet<>(DocxSectionReading.unstated().keySet()));

    /** What each message starts with, for whoever reads it in a red pair and has not seen this class. */
    static final String NAME = "DocxDefaultTextRecord: ";

    private static final Map<String, Kind> KINDS = kinds();

    private DocxDefaultTextRecord() {
    }

    private static Map<String, Kind> kinds() {
        Map<String, Kind> kinds = new LinkedHashMap<>();
        // Text and nothing else: every run and mark holds a character.
        kinds.put("paragraph", new Kind(Text.LITTLE, 0, 0, 0));
        kinds.put("spaced paragraph", new Kind(Text.LITTLE, 0, 0, 0));
        kinds.put("pulled paragraph", new Kind(Text.LITTLE, 0, 0, 0));
        kinds.put("heading", new Kind(Text.LITTLE, 0, 0, 0));
        // Written as a table, which a section cannot end with: an empty paragraph stands below it.
        kinds.put("table", new Kind(Text.LITTLE, 1, 0, 0));
        kinds.put("panel", new Kind(Text.LITTLE, 1, 0, 0));
        kinds.put("container", new Kind(Text.LITTLE, 1, 0, 0));
        kinds.put("row", new Kind(Text.MUCH, 1, 0, 0));
        // No text: a paragraph that carries the drawing, holds the gap or breaks the page.
        // All but the page break, which ends its section here, are held to a line of an exact height.
        kinds.put("stack of shapes", new Kind(Text.NONE, 1, 1, 2));
        kinds.put("page break", new Kind(Text.NONE, 1, 1, 0));
        kinds.put("spacer", new Kind(Text.NONE, 1, 1, 2));
        kinds.put("shape", new Kind(Text.NONE, 1, 1, 2));
        kinds.put("line", new Kind(Text.NONE, 1, 0, 1));
        kinds.put("stack of shapes on the next page", new Kind(Text.NONE, 2, 2, 4));
        // Its rail and its markers stand in cells without text, on lines of an exact height, and it
        // is a table itself: the empty paragraph below it is the one mark that is not.
        kinds.put("timeline", new Kind(Text.TITLES, 8, 3, 10));
        // More text than a timeline, as the row above: whatever kind stands before them, their own is
        // the default, and only the long paragraph gives them another. Three of them open with a
        // spacer or a page break.
        kinds.put("list", new Kind(Text.MUCH, 0, 0, 0));
        kinds.put("stack", new Kind(Text.MUCH, 0, 0, 0));
        kinds.put("canvas", new Kind(Text.MUCH, 0, 0, 0));
        kinds.put("kept block on the next page", new Kind(Text.MUCH, 1, 1, 2));
        kinds.put("stack on the next page", new Kind(Text.MUCH, 1, 1, 2));
        kinds.put("canvas after a page break", new Kind(Text.MUCH, 1, 1, 2));
        return kinds;
    }

    /** The kinds something is recorded of. */
    static Set<String> recorded() {
        return Collections.unmodifiableSet(KINDS.keySet());
    }

    /** The record of a kind; a kind nobody has recorded is refused. */
    static Kind of(String kind) {
        Kind recorded = KINDS.get(kind);
        if (recorded == null) {
            throw new IllegalStateException(NAME + "nothing is recorded of the kind \"" + kind + "\": say what text "
                                            + "it holds and what it leaves to the document's default text");
        }
        return recorded;
    }

    /** The default text of a document of two kinds: the one most of their characters are set in. */
    static Default defaultOf(Text first, Text second) {
        if (first == Text.LONG || second == Text.LONG) {
            return Default.LONG;
        }
        if (first == Text.MUCH || second == Text.MUCH) {
            return Default.BODY;
        }
        if (first == Text.TITLES || second == Text.TITLES) {
            return Default.TITLE;
        }
        return first == Text.NONE && second == Text.NONE ? Default.NONE : Default.BODY;
    }

    /** Whether the record has the second kind differ behind the first from itself behind a paragraph. */
    static boolean differs(Kind first, Kind second, Kind paragraph) {
        return second.leavesSomething() && changesTheDefault(first, second, paragraph);
    }

    /**
     * Whether the second kind's text is written otherwise behind the first than behind a paragraph,
     * and set the same: a run states only what the default text does not, so behind another default
     * it states another part of what it is set in. This is no defect; a text that did not would take
     * the other default's look.
     */
    static boolean isWrittenOtherwise(Kind first, Kind second, Kind paragraph) {
        return second.text() != Text.NONE && changesTheDefault(first, second, paragraph);
    }

    private static boolean changesTheDefault(Kind first, Kind second, Kind paragraph) {
        return defaultOf(first.text(), second.text()) != defaultOf(paragraph.text(), second.text());
    }

    /**
     * Where a section does not match the record: each line one way it does not, none where it does.
     *
     * @param first     the kind that stands before it
     * @param second    its own kind
     * @param paragraph the kind it stands behind in {@code before}
     * @param before    the section behind that one
     * @param now       the section behind {@code first}
     */
    static List<String> broken(Kind first, Kind second, Kind paragraph, DocxSectionReading before,
                               DocxSectionReading now) {
        List<String> broken = new ArrayList<>();
        Map<String, String> expected = defaultOf(first.text(), second.text()).formatting;
        if (!now.defaultText().equals(expected)) {
            broken.add(NAME + "the document's default text is " + now.defaultText() + ", recorded is " + expected);
        }
        for (WithoutACharacter held : now.withoutACharacter()) {
            for (String property : held.leaves()) {
                if (!held.formatting().get(property).equals(expected.get(property))) {
                    broken.add(NAME + held.place() + " takes its " + property + " from elsewhere than the default: "
                               + held.formatting().get(property) + ", recorded is " + expected.get(property));
                }
            }
        }
        List<WithoutACharacter> leaving = now.withoutACharacter().stream().filter(WithoutACharacter::leavesItsSize)
                .toList();
        for (WithoutACharacter held : leaving) {
            if (!held.leaves().equals(LEFT_TO_THE_DEFAULT)) {
                broken.add(NAME + held.place() + " leaves " + held.leaves() + " to the default, recorded is "
                           + LEFT_TO_THE_DEFAULT);
            }
        }
        int marks = (int) leaving.stream().filter(WithoutACharacter::mark).count();
        Kind seen = new Kind(second.text(), marks, leaving.size() - marks,
                (int) leaving.stream().filter(WithoutACharacter::exact).count());
        if (!seen.equals(second)) {
            broken.add(NAME + "without a character and without a size of their own are " + seen + ", recorded is "
                       + second);
        }
        boolean differs = !before.withoutACharacter().equals(now.withoutACharacter());
        if (differs != differs(first, second, paragraph)) {
            broken.add(NAME + (differs
                    ? "what holds no character is set otherwise than behind a paragraph, which is not recorded: "
                      + before.withoutACharacter() + " became " + now.withoutACharacter()
                    : "what holds no character is set as behind a paragraph, where the record has it differ; where the "
                      + "exporter was mended, the record goes"));
        }
        return broken;
    }
}
