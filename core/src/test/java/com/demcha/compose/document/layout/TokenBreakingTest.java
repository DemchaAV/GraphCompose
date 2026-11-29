package com.demcha.compose.document.layout;

import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.engine.components.geometry.ContentSize;
import com.demcha.compose.engine.measurement.TextMeasurementSystem;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Direct unit coverage for {@link TokenBreaking} — soft-seam segmentation, greedy
 * packing, and the character-level fallback — driven by a deterministic
 * fixed-width measurement so the assertions do not depend on real font metrics.
 */
class TokenBreakingTest {

    private static final TextStyle STYLE = TextStyle.DEFAULT_STYLE;
    /** Each character is exactly 1.0 wide, so a token's width equals its length. */
    private static final TextMeasurementSystem UNIT = new FixedWidthMeasurement(1.0);
    /** U+1F600, one code point in two UTF-16 units: two wide under {@link #UNIT}. */
    private static final String EMOJI = "😀";

    // ── softBreakSegments (pure, no measurement) ────────────────────────────

    @Test
    void softBreakSegmentsSplitsAfterEachSeamKeepingTheDelimiter() {
        assertThat(TokenBreaking.softBreakSegments("org.junit.jupiter:junit-jupiter:5.10.2"))
                .containsExactly("org.", "junit.", "jupiter:", "junit-", "jupiter:", "5.", "10.", "2");
    }

    @Test
    void softBreakSegmentsWithNoSeamReturnsTheWholeToken() {
        assertThat(TokenBreaking.softBreakSegments("abcdefgh")).containsExactly("abcdefgh");
    }

    @Test
    void softBreakSegmentsHandlesLeadingAndTrailingDelimiters() {
        assertThat(TokenBreaking.softBreakSegments("/a/b")).containsExactly("/", "a/", "b");
        assertThat(TokenBreaking.softBreakSegments("...")).containsExactly(".", ".", ".");
        // The concatenation of the segments always reconstructs the input.
        assertThat(String.join("", TokenBreaking.softBreakSegments("a.b:c/d-e"))).isEqualTo("a.b:c/d-e");
    }

    @Test
    void softBreakSegmentsOnNullOrEmptyIsEmpty() {
        assertThat(TokenBreaking.softBreakSegments(null)).isEmpty();
        assertThat(TokenBreaking.softBreakSegments("")).isEmpty();
    }

    // ── fitCharacters ───────────────────────────────────────────────────────

    @Test
    void fitCharactersReturnsTheLongestFittingPrefix() {
        assertThat(TokenBreaking.fitCharacters("abcdefgh", STYLE, 3.0, UNIT)).isEqualTo(3);
    }

    @Test
    void fitCharactersReturnsAtLeastOneCharBelowGlyphWidth() {
        assertThat(TokenBreaking.fitCharacters("abc", STYLE, 0.4, UNIT)).isEqualTo(1);
    }

    /**
     * Under the unit measurement a character outside the Basic Multilingual Plane is two
     * UTF-16 units, so two wide: a width of 2 fits "a" and half the emoji after it.
     */
    @Test
    void fitCharactersNeverEndsBetweenTheHalvesOfASurrogatePair() {
        assertThat(TokenBreaking.fitCharacters("a" + EMOJI + "b", STYLE, 2.0, UNIT)).isEqualTo(1);
        assertThat(TokenBreaking.fitCharacters("a" + EMOJI + "b", STYLE, 3.0, UNIT)).isEqualTo(3);
    }

    @Test
    void fitCharactersForcedMinimumIsTheWholeFirstCodePoint() {
        assertThat(TokenBreaking.fitCharacters(EMOJI + "abc", STYLE, 0.4, UNIT)).isEqualTo(2);
        assertThat(TokenBreaking.fitCharacters(EMOJI, STYLE, 0.4, UNIT)).isEqualTo(2);
    }

    /**
     * Probes that land between the halves of a pair — the very first unit of the text
     * among them — are measured at the boundary before it, and the search still finds
     * the last whole-emoji boundary that fits: 2 for one emoji in a width of 2, 4 for
     * two in a width of 5.
     */
    @Test
    void fitCharactersFindsTheLongestFittingPrefixAroundAPair() {
        assertThat(TokenBreaking.fitCharacters(EMOJI + "abc", STYLE, 2.0, UNIT)).isEqualTo(2);
        assertThat(TokenBreaking.fitCharacters(EMOJI + EMOJI + EMOJI, STYLE, 5.0, UNIT)).isEqualTo(4);
    }

    @Test
    void fitCharactersOnAnEmptyTextIsZero() {
        assertThat(TokenBreaking.fitCharacters("", STYLE, 3.0, UNIT)).isZero();
    }

    // ── splitLongToken (char-level) ─────────────────────────────────────────

    @Test
    void splitLongTokenBreaksIntoFittingChunks() {
        assertThat(TokenBreaking.splitLongToken("abcdefgh", STYLE, 3.0, UNIT))
                .containsExactly("abc", "def", "gh");
    }

    @Test
    void splitLongTokenBelowOneGlyphGivesEachEmojiAPieceOfItsOwn() {
        assertThat(TokenBreaking.splitLongToken(EMOJI.repeat(3), STYLE, 0.4, UNIT))
                .containsExactly(EMOJI, EMOJI, EMOJI);
    }

    /**
     * Every width from 1 to 8 units ends a piece at every offset the token has, the
     * middle of each pair included.
     */
    @Test
    void splitLongTokenKeepsEverySurrogatePairWhole() {
        String token = ("a" + EMOJI + "bc" + EMOJI + EMOJI + "d").repeat(3);
        for (double width = 1.0; width <= 8.0; width += 1.0) {
            List<String> pieces = TokenBreaking.splitLongToken(token, STYLE, width, UNIT);
            double budget = width;
            assertThat(String.join("", pieces)).as("width %s", budget).isEqualTo(token);
            assertThat(pieces).as("width %s", budget).allSatisfy(TokenBreakingTest::assertWholeCodePoints);
        }
    }

    @Test
    void breakLongTokenKeepsAPairWholeInASegmentPastASeam() {
        List<String> pieces = TokenBreaking.breakLongToken("ab." + EMOJI + EMOJI + EMOJI, STYLE, 3.0, UNIT);

        assertThat(pieces).containsExactly("ab.", EMOJI, EMOJI, EMOJI);
    }

    // ── breakLongToken (seam-aware, char-split fallback) ────────────────────

    @Test
    void breakLongTokenWithoutSeamsMatchesSplitLongToken() {
        List<String> viaBreak = TokenBreaking.breakLongToken("abcdefgh", STYLE, 3.0, UNIT);
        List<String> viaSplit = TokenBreaking.splitLongToken("abcdefgh", STYLE, 3.0, UNIT);
        assertThat(viaBreak).isEqualTo(viaSplit).containsExactly("abc", "def", "gh");
    }

    @Test
    void breakLongTokenReturnsTheWholeTokenWhenItAlreadyFits() {
        // A no-seam token that fits the budget is returned as a single piece.
        assertThat(TokenBreaking.breakLongToken("abc", STYLE, 10.0, UNIT)).containsExactly("abc");
    }

    @Test
    void breakLongTokenPacksSegmentsAtSeams() {
        // "org." + "junit." fill width 10 exactly; "jupiter" starts a new piece.
        assertThat(TokenBreaking.breakLongToken("org.junit.jupiter", STYLE, 10.0, UNIT))
                .containsExactly("org.junit.", "jupiter");
    }

    @Test
    void breakLongTokenCharSplitsAnOverWideSegment() {
        // "verylongsegment." (16) exceeds width 5, so it char-splits; the tail seeds
        // the piece that the following short "x" segment then joins.
        assertThat(TokenBreaking.breakLongToken("verylongsegment.x", STYLE, 5.0, UNIT))
                .containsExactly("veryl", "ongse", "gment", ".x");
    }

    @Test
    void breakLongTokenEveryPieceFitsAndReconstructsTheInput() {
        for (String token : List.of(
                "org.junit.jupiter:junit-jupiter:5.10.2",
                "https://repo1.maven.org/maven2/",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")) {
            for (double width : new double[] {1.0, 4.0, 7.0, 12.0}) {
                List<String> pieces = TokenBreaking.breakLongToken(token, STYLE, width, UNIT);
                assertThat(String.join("", pieces))
                        .as("pieces reconstruct the token at width %s", width).isEqualTo(token);
                assertThat(pieces).allSatisfy(piece ->
                        assertThat((double) piece.length())
                                .as("each piece fits width %s", width)
                                .isLessThanOrEqualTo(width + 1e-6));
            }
        }
    }

    @Test
    void breakLongTokenEmptyOrNullReturnsEmpty() {
        assertThat(TokenBreaking.breakLongToken("", STYLE, 5.0, UNIT)).isEmpty();
        assertThat(TokenBreaking.breakLongToken(null, STYLE, 5.0, UNIT)).isEmpty();
    }

    private static void assertWholeCodePoints(String piece) {
        assertThat(piece).isNotEmpty();
        assertThat(Character.isLowSurrogate(piece.charAt(0)))
                .as("\"%s\" starts with the second half of a pair", piece).isFalse();
        assertThat(Character.isHighSurrogate(piece.charAt(piece.length() - 1)))
                .as("\"%s\" ends with the first half of a pair", piece).isFalse();
    }

}
