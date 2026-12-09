package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.font.FontFace;
import com.demcha.compose.font.FontFallbackResolver;
import com.demcha.compose.font.FontLibrary;
import com.demcha.compose.font.FontName;
import com.demcha.compose.font.GlyphCoverage;

import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Answers, before any text is cut, whether a family's own face draws every character of
 * a text.
 *
 * <p>When it does, the {@link FontFallbackResolver} would cut the text into one run in
 * that family: every character resolves to the family that covers it, and the characters
 * that stay with the run before them stay with that one run. So a caller that gets
 * {@code true} can measure or draw the text as if the family had no chain, without asking
 * the resolver about each character. Text in a family with a chain is mostly such text,
 * and asking this costs two bit tests per character once the face's answer for it is known.</p>
 *
 * <p>Answers are kept per family and face for the Basic Multilingual Plane; text holding a
 * supplementary character is answered {@code false}, which only sends it to the resolver.
 * Not safe to share between threads.</p>
 */
final class OwnFaceCoverage {

    private static final int FACES = FontFace.values().length;

    private final GlyphCoverage coverage;
    private final Map<FontName, Answers[]> answersByFamily = new HashMap<>();

    /**
     * Creates a cache over {@code coverage}.
     *
     * @param coverage the coverage the resolver cuts text by
     */
    OwnFaceCoverage(GlyphCoverage coverage) {
        this.coverage = Objects.requireNonNull(coverage, "coverage");
    }

    /**
     * Returns whether {@code face} of {@code family} draws every character of {@code text}.
     *
     * @param family the text's family; resolved as the resolver resolves it
     * @param face the face the text is set in
     * @param text the text
     * @return {@code true} when the family's own face covers every character
     */
    boolean drawsAll(FontName family, FontFace face, CharSequence text) {
        FontName own = FontLibrary.resolveFamily(family);
        Answers[] faces = answersByFamily.computeIfAbsent(own, key -> new Answers[FACES]);
        Answers answers = faces[face.ordinal()];
        if (answers == null) {
            answers = new Answers();
            faces[face.ordinal()] = answers;
        }
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (Character.isSurrogate(character)) {
                return false;
            }
            if (!answers.known.get(character)) {
                answers.known.set(character);
                if (coverage.covers(own, face, character)) {
                    answers.covered.set(character);
                }
            }
            if (!answers.covered.get(character)) {
                return false;
            }
        }
        return true;
    }

    /** The coverage answers known for one face, one bit per BMP code point. */
    private static final class Answers {
        private final BitSet known = new BitSet();
        private final BitSet covered = new BitSet();
    }
}
