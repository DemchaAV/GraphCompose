package com.demcha.compose.document.regression.split;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.style.DocumentInsets;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A word too wide for its column is cut into pieces a character at a time, and a
 * character outside the Basic Multilingual Plane — an emoji, a historic script, a
 * mathematical letter — is two UTF-16 units. A cut between them left a line ending in
 * half a character and the next line starting with the other half, neither of which
 * any font can draw.
 */
class SurrogatePairLineBreakTest {

    private static final String GRINNING_FACE = "😀";

    /**
     * A 4pt column is narrower than any one glyph, so every piece is the forced minimum
     * of one character.
     */
    @Test
    void aColumnNarrowerThanOneGlyphPutsEachWholeEmojiOnItsOwnLine() {
        String emojis = GRINNING_FACE.repeat(10);

        List<String> lines = lineTexts(44, emojis);

        assertThat(lines).allSatisfy(SurrogatePairLineBreakTest::assertNoLoneSurrogate);
        assertThat(String.join("", lines)).isEqualTo(emojis);
        assertThat(lines).containsOnly(GRINNING_FACE).hasSize(10);
    }

    /**
     * A column a few glyphs wide fits several characters a line, so the cut is wherever
     * the width runs out. Every column from 1 to 40pt is tried; in each, the lines hold
     * whole characters only and join back into the word. (Where a binary-search probe
     * would end between the halves of a pair is pinned by {@code TokenBreakingTest},
     * under a measurement that gives each half a width of its own.)
     */
    @Test
    void aWordOfMixedLettersAndEmojiIsNeverCutInsideAnEmoji() {
        String word = ("a" + GRINNING_FACE + "bc" + GRINNING_FACE + GRINNING_FACE + "d").repeat(4);

        for (int column = 1; column <= 40; column++) {
            List<String> lines = lineTexts(40 + column, word);

            int width = column;
            assertThat(lines).as("column %dpt", width)
                    .allSatisfy(SurrogatePairLineBreakTest::assertNoLoneSurrogate);
            assertThat(String.join("", lines)).as("column %dpt", width).isEqualTo(word);
        }
    }

    private static List<String> lineTexts(double pageWidth, String text) {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(pageWidth, 600)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.pageFlow(flow -> flow.addParagraph(p -> p.text(text)));
            LayoutGraph graph = session.layoutGraph();
            List<String> lines = new ArrayList<>();
            for (PlacedFragment fragment : graph.fragments()) {
                if (fragment.payload() instanceof ParagraphFragmentPayload paragraph) {
                    paragraph.lines().forEach(line -> lines.add(line.text()));
                }
            }
            return lines;
        }
    }

    private static void assertNoLoneSurrogate(String line) {
        for (int index = 0; index < line.length(); index++) {
            char unit = line.charAt(index);
            if (Character.isHighSurrogate(unit)) {
                assertThat(index + 1 < line.length() && Character.isLowSurrogate(line.charAt(index + 1)))
                        .as("high surrogate at %d of \"%s\" has its low half", index, line)
                        .isTrue();
                index++;
            } else {
                assertThat(Character.isLowSurrogate(unit))
                        .as("low surrogate at %d of \"%s\" without its high half", index, line)
                        .isFalse();
            }
        }
    }
}
