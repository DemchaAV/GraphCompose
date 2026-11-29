package com.demcha.compose.engine.text.markdown;

import com.demcha.compose.engine.components.content.text.TextDataBody;
import com.demcha.compose.engine.components.content.text.TextDecoration;
import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.font.FontName;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * The face each piece of a paragraph read as markdown is set in: the paragraph's own, with the
 * emphasis around the piece added to it.
 *
 * <p>The marks themselves are read as CommonMark reads them — an underscore inside a word opens no
 * emphasis, an asterisk inside one does — and the paragraph's face is where every piece starts, so
 * a bold paragraph holding one of those marks stays bold.</p>
 */
class MarkDownParserTest {

    private static List<TextDataBody> read(String text, TextDecoration paragraph) {
        return new MarkDownParser().getBody(text,
                new TextStyle(FontName.HELVETICA, 12, paragraph, Color.BLACK));
    }

    /** The pieces as text and face, runs of one face side by side joined. */
    private static List<org.assertj.core.groups.Tuple> faces(String text, TextDecoration paragraph) {
        List<String> texts = new ArrayList<>();
        List<TextDecoration> decorations = new ArrayList<>();
        for (TextDataBody body : read(text, paragraph)) {
            int last = decorations.size() - 1;
            if (last >= 0 && decorations.get(last) == body.textStyle().decoration()) {
                texts.set(last, texts.get(last) + body.text());
            } else {
                texts.add(body.text());
                decorations.add(body.textStyle().decoration());
            }
        }
        List<org.assertj.core.groups.Tuple> pieces = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            pieces.add(tuple(texts.get(i), decorations.get(i)));
        }
        return pieces;
    }

    @Test
    void aBoldParagraphHoldingAnUnderscoreInsideAWordStaysBold() {
        // The underscore is text, as CommonMark has it, and the paragraph's face is kept: the
        // marks made the page read the text as markdown, and that is all they did.
        assertThat(faces("Senior snake_case_name", TextDecoration.BOLD))
                .containsExactly(tuple("Senior snake_case_name", TextDecoration.BOLD));
    }

    @Test
    void everyFaceOfAParagraphIsKeptOnTextWithNoEmphasis() {
        assertThat(faces("Zilla BOLD_ITALIC style", TextDecoration.BOLD_ITALIC))
                .containsExactly(tuple("Zilla BOLD_ITALIC style", TextDecoration.BOLD_ITALIC));
        assertThat(faces("an italic file_name", TextDecoration.ITALIC))
                .containsExactly(tuple("an italic file_name", TextDecoration.ITALIC));
        assertThat(faces("an underlined file_name", TextDecoration.UNDERLINE))
                .containsExactly(tuple("an underlined file_name", TextDecoration.UNDERLINE));
        assertThat(faces("a struck file_name", TextDecoration.STRIKETHROUGH))
                .containsExactly(tuple("a struck file_name", TextDecoration.STRIKETHROUGH));
    }

    @Test
    void aCodeSpanKeepsTheParagraphsFace() {
        assertThat(faces("run `make` now", TextDecoration.BOLD))
                .containsExactly(tuple("run make now", TextDecoration.BOLD));
    }

    @Test
    void emphasisAddsToTheParagraphsFace() {
        assertThat(faces("a *b* c", TextDecoration.BOLD))
                .containsExactly(tuple("a ", TextDecoration.BOLD), tuple("b", TextDecoration.BOLD_ITALIC),
                        tuple(" c", TextDecoration.BOLD));
        assertThat(faces("x **y** z", TextDecoration.ITALIC))
                .containsExactly(tuple("x ", TextDecoration.ITALIC), tuple("y", TextDecoration.BOLD_ITALIC),
                        tuple(" z", TextDecoration.ITALIC));
        assertThat(faces("x **y**", TextDecoration.BOLD))
                .as("emphasis a face already holds changes nothing")
                .containsExactly(tuple("x y", TextDecoration.BOLD));
    }

    @Test
    void anUnderlinedParagraphsEmphasisTakesTheEmphasisFaceAlone() {
        // A piece carries one decoration, and none is both underlined and italic: the emphasised
        // piece takes the emphasis, the rest of the paragraph keeps its underline.
        assertThat(faces("a_b *c* d", TextDecoration.UNDERLINE))
                .containsExactly(tuple("a_b ", TextDecoration.UNDERLINE), tuple("c", TextDecoration.ITALIC),
                        tuple(" d", TextDecoration.UNDERLINE));
        assertThat(faces("a **c**", TextDecoration.UNDERLINE))
                .containsExactly(tuple("a ", TextDecoration.UNDERLINE), tuple("c", TextDecoration.BOLD));
        assertThat(faces("a_b *c*", TextDecoration.STRIKETHROUGH))
                .containsExactly(tuple("a_b ", TextDecoration.STRIKETHROUGH), tuple("c", TextDecoration.ITALIC));
    }

    @Test
    void aHeadingLineIsBoldWhateverTheParagraphsFace() {
        // The one line the paragraph's face does not reach: a heading is set bold, as it always was.
        assertThat(faces("# Head_x", TextDecoration.ITALIC))
                .containsExactly(tuple("Head_x", TextDecoration.BOLD));
    }

    @Test
    void anOrderedListLineKeepsItsNumberInTheParagraphsFace() {
        // The parser reads "1. " as an ordered list item; its number is the text the author typed,
        // so it is set before the item's text in the paragraph's face, as the page sets a typed
        // "- " marker.
        assertThat(faces("1. a_b", TextDecoration.BOLD))
                .containsExactly(tuple("1. a_b", TextDecoration.BOLD));
        assertThat(faces("1. *b* c", TextDecoration.DEFAULT))
                .containsExactly(tuple("1. ", TextDecoration.DEFAULT), tuple("b", TextDecoration.ITALIC),
                        tuple(" c", TextDecoration.DEFAULT));
        assertThat(faces("1. *b*", TextDecoration.UNDERLINE))
                .as("an underlined paragraph's number is underlined, as its text outside emphasis is")
                .containsExactly(tuple("1. ", TextDecoration.UNDERLINE), tuple("b", TextDecoration.ITALIC));
    }

    @Test
    void anOrderedItemKeepsTheNumberAndDelimiterItWasTyped() {
        // The number is the characters typed before the item, whatever list the line is in: the
        // second item of a list keeps its 2, a list typed to start at 3 its 3, a ")" its ")".
        assertThat(texts("2. **b**")).isEqualTo("2. b");
        assertThat(texts("3) *c*")).isEqualTo("3) c");
        assertThat(texts("10. `x` y")).isEqualTo("10. x y");
        assertThat(texts("01.\t*z*")).as("a leading zero kept, a tab after the marker one space")
                .isEqualTo("01. z");
        // Numbers that do not run on are kept as typed too, even read together as one list (the
        // page hands the parser a line at a time; this shows the marker does not depend on it).
        assertThat(texts("1. *a*\n1. *b*")).isEqualTo("1. a1. b");
        assertThat(texts("> 4. *q*")).as("inside a quote").isEqualTo("4. q");
        assertThat(texts("1.")).as("an empty item keeps its number").isEqualTo("1. ");
    }

    @Test
    void theSpaceAfterANumberIsAPieceOfItsOwn() {
        // As after a typed "- ": a line that ends at its number drops the space when it is laid
        // out, which it does only for a piece of white space alone.
        assertThat(read("9.", TextDecoration.DEFAULT)).extracting(TextDataBody::text).containsExactly("9.", " ");
    }

    @Test
    void aBulletItemTakesNoMarkerFromTheParser() {
        // The page keeps a typed "-", "*" or "+" marker itself and hands the parser the rest of the
        // line; a bullet item the parser reads, as of a marker the page does not take off, is set
        // as its text alone, as it always was.
        assertThat(texts("- *a*")).isEqualTo("a");
        assertThat(texts("+ **b**")).isEqualTo("b");
    }

    @Test
    void numberedTextThatIsNoListIsTextAsTyped() {
        // No delimiter, or more digits than CommonMark reads as a list number: a paragraph.
        assertThat(texts("1 *a*")).isEqualTo("1 a");
        assertThat(texts("1234567890. *a*")).isEqualTo("1234567890. a");
    }

    private static String texts(String text) {
        StringBuilder joined = new StringBuilder();
        for (TextDataBody body : read(text, TextDecoration.DEFAULT)) {
            joined.append(body.text());
        }
        return joined.toString();
    }

    @Test
    void aStyleWithNoFaceReadsAsTheDefaultOne() {
        assertThat(faces("a_b *c*", null))
                .containsExactly(tuple("a_b ", TextDecoration.DEFAULT), tuple("c", TextDecoration.ITALIC));
    }

    @Test
    void aParagraphInTheDefaultFaceReadsItsMarksAsBefore() {
        // The paragraphs this change must leave alone: emphasis still emphasises, by either mark,
        // and an underscore inside a word is still text.
        assertThat(faces("_em_ and *em* and **s** snake_case", TextDecoration.DEFAULT))
                .containsExactly(tuple("em", TextDecoration.ITALIC), tuple(" and ", TextDecoration.DEFAULT),
                        tuple("em", TextDecoration.ITALIC), tuple(" and ", TextDecoration.DEFAULT),
                        tuple("s", TextDecoration.BOLD), tuple(" snake_case", TextDecoration.DEFAULT));
        assertThat(faces("a*b*c", TextDecoration.DEFAULT))
                .as("an asterisk inside a word does open emphasis")
                .containsExactly(tuple("a", TextDecoration.DEFAULT), tuple("b", TextDecoration.ITALIC),
                        tuple("c", TextDecoration.DEFAULT));
        assertThat(faces("a_b_c", TextDecoration.DEFAULT))
                .as("an underscore inside a word does not")
                .containsExactly(tuple("a_b_c", TextDecoration.DEFAULT));
    }
}
