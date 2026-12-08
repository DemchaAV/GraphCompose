package com.demcha.compose.font;

import com.demcha.compose.font.FontFallbackResolver.Segment;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pins the per-character rule of {@link FontFallbackResolver}: own family first, then the
 * chain in order, in the same face, never transitively, and the own family when nobody
 * covers the code point.
 */
class FontFallbackResolverTest {

    private static final FontName LATIN = FontName.of("Latin Only");
    private static final FontName ARABIC = FontName.of("Arabic Only");
    private static final FontName EMOJI = FontName.of("Emoji Only");
    private static final FontName UNKNOWN = FontName.of("Not Registered");

    /**
     * A fake backend: each family draws a fixed set of code points in every face, and
     * every question it is asked is recorded.
     */
    private static final class FakeCoverage implements GlyphCoverage {
        final Map<FontName, java.util.function.IntPredicate> fonts = new HashMap<>();
        final List<String> asked = new ArrayList<>();
        final AtomicInteger calls = new AtomicInteger();

        FakeCoverage family(FontName family, java.util.function.IntPredicate draws) {
            fonts.put(family, draws);
            return this;
        }

        @Override
        public synchronized boolean covers(FontName family, FontFace face, int codePoint) {
            calls.incrementAndGet();
            asked.add(family.name() + "/" + face + "/" + Integer.toHexString(codePoint));
            java.util.function.IntPredicate draws = fonts.get(family);
            return draws != null && draws.test(codePoint);
        }
    }

    private static boolean latin(int cp) {
        return cp < 0x0250 || cp == 0x0301;
    }

    private static boolean arabic(int cp) {
        return cp == ' ' || (cp >= 0x0600 && cp <= 0x06FF);
    }

    private static boolean emoji(int cp) {
        return cp >= 0x1F300 || cp == 0x200D || cp == 0xFE0F;
    }

    private static FakeCoverage threeScripts() {
        return new FakeCoverage()
                .family(LATIN, FontFallbackResolverTest::latin)
                .family(ARABIC, FontFallbackResolverTest::arabic)
                .family(EMOJI, FontFallbackResolverTest::emoji);
    }

    private static FontFallbackResolver latinWithChain(GlyphCoverage coverage) {
        return FontFallbackResolver.of(Map.of(LATIN, List.of(ARABIC, EMOJI)), coverage);
    }

    @Test
    void ownFamilyWinsWhenItCoversTheCodePoint() {
        FakeCoverage coverage = threeScripts();

        assertThat(latinWithChain(coverage).resolve(LATIN, FontFace.REGULAR, 'A')).isEqualTo(LATIN);
        assertThat(coverage.asked).containsExactly("Latin Only/REGULAR/41");
    }

    @Test
    void theFirstFallbackThatCoversTheCodePointWins() {
        FakeCoverage coverage = threeScripts();
        FontFallbackResolver resolver = latinWithChain(coverage);

        assertThat(resolver.resolve(LATIN, FontFace.REGULAR, 0x0627)).isEqualTo(ARABIC);
        assertThat(resolver.resolve(LATIN, FontFace.REGULAR, 0x1F600)).isEqualTo(EMOJI);
    }

    @Test
    void theChainIsTriedInOrder() {
        FakeCoverage coverage = new FakeCoverage()
                .family(ARABIC, cp -> true)
                .family(EMOJI, cp -> true);

        assertThat(latinWithChain(coverage).resolve(LATIN, FontFace.REGULAR, 0x0627)).isEqualTo(ARABIC);
        assertThat(FontFallbackResolver.of(Map.of(LATIN, List.of(EMOJI, ARABIC)), coverage)
                .resolve(LATIN, FontFace.REGULAR, 0x0627)).isEqualTo(EMOJI);
    }

    @Test
    void noFamilyCoversTheCodePointSoTheOwnFamilyDrawsItAsToday() {
        FakeCoverage coverage = threeScripts();

        assertThat(latinWithChain(coverage).resolve(LATIN, FontFace.BOLD, 0x4E2D)).isEqualTo(LATIN);
        assertThat(coverage.asked).containsExactly(
                "Latin Only/BOLD/4e2d", "Arabic Only/BOLD/4e2d", "Emoji Only/BOLD/4e2d");
    }

    @Test
    void everyFamilyIsAskedInTheFaceTheTextIsSetIn() {
        FakeCoverage coverage = threeScripts();

        latinWithChain(coverage).resolve(LATIN, FontFace.BOLD_ITALIC, 0x1F600);

        assertThat(coverage.asked).allMatch(question -> question.contains("/BOLD_ITALIC/"));
    }

    @Test
    void aFamilyWithNoChainNeverAsksTheCoverage() {
        FakeCoverage coverage = threeScripts();
        FontFallbackResolver resolver = latinWithChain(coverage);

        assertThat(resolver.hasFallbacks(ARABIC)).isFalse();
        assertThat(resolver.resolve(ARABIC, FontFace.REGULAR, 'A')).isEqualTo(ARABIC);
        assertThat(resolver.split(ARABIC, FontFace.REGULAR, "Abc"))
                .containsExactly(new Segment(0, 3, ARABIC));
        assertThat(coverage.calls).hasValue(0);
    }

    @Test
    void anEmptyChainIsNoChain() {
        FakeCoverage coverage = threeScripts();
        FontFallbackResolver resolver = FontFallbackResolver.of(Map.of(LATIN, List.of()), coverage);

        assertThat(resolver.hasFallbacks(LATIN)).isFalse();
        assertThat(resolver.resolve(LATIN, FontFace.REGULAR, 0x0627)).isEqualTo(LATIN);
        assertThat(coverage.calls).hasValue(0);
    }

    @Test
    void theChainIsNotTransitive() {
        FakeCoverage coverage = threeScripts();
        FontFallbackResolver resolver = FontFallbackResolver.of(
                Map.of(LATIN, List.of(ARABIC), ARABIC, List.of(EMOJI)), coverage);

        assertThat(resolver.resolve(LATIN, FontFace.REGULAR, 0x1F600)).isEqualTo(LATIN);
        assertThat(coverage.asked).noneMatch(question -> question.startsWith("Emoji Only"));
    }

    @Test
    void chainsThatPointAtEachOtherDoNotLoop() {
        FakeCoverage coverage = threeScripts();
        FontFallbackResolver resolver = FontFallbackResolver.of(
                Map.of(LATIN, List.of(ARABIC), ARABIC, List.of(LATIN)), coverage);

        assertThat(resolver.resolve(LATIN, FontFace.REGULAR, 0x1F600)).isEqualTo(LATIN);
        assertThat(resolver.resolve(ARABIC, FontFace.REGULAR, 0x1F600)).isEqualTo(ARABIC);
    }

    @Test
    void aFamilyTheCoverageDoesNotKnowIsSkipped() {
        FakeCoverage coverage = threeScripts();
        FontFallbackResolver resolver = FontFallbackResolver.of(Map.of(LATIN, List.of(UNKNOWN, ARABIC)), coverage);

        assertThat(resolver.resolve(LATIN, FontFace.REGULAR, 0x0627)).isEqualTo(ARABIC);
    }

    @Test
    void familiesAreResolvedLikeTheLibraryResolvesThem() {
        FakeCoverage coverage = new FakeCoverage()
                .family(FontName.HELVETICA, cp -> cp < 0x80)
                .family(ARABIC, FontFallbackResolverTest::arabic);
        FontFallbackResolver resolver = FontFallbackResolver.of(
                Map.of(FontName.DEFAULT, List.of(ARABIC)), coverage);

        assertThat(resolver.hasFallbacks(FontName.HELVETICA)).isTrue();
        assertThat(resolver.hasFallbacks(FontName.HELVETICA_BOLD)).isTrue();
        assertThat(resolver.hasFallbacks(null)).isTrue();
        assertThat(resolver.resolve(FontName.HELVETICA_BOLD, FontFace.BOLD, 0x0627)).isEqualTo(ARABIC);
        assertThat(resolver.resolve(null, FontFace.REGULAR, 'A')).isEqualTo(FontName.HELVETICA);
    }

    @Test
    void twoKeysForTheSameFamilyAreRefused() {
        Map<FontName, List<FontName>> chains = new HashMap<>();
        chains.put(FontName.HELVETICA, List.of(ARABIC));
        chains.put(FontName.HELVETICA_BOLD, List.of(EMOJI));

        assertThatThrownBy(() -> FontFallbackResolver.of(chains, threeScripts()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Helvetica");
    }

    @Test
    void theChainsAreCopied() {
        Map<FontName, List<FontName>> chains = new HashMap<>();
        List<FontName> chain = new ArrayList<>(List.of(ARABIC));
        chains.put(LATIN, chain);
        FontFallbackResolver resolver = FontFallbackResolver.of(chains, threeScripts());

        chain.set(0, EMOJI);
        chains.put(ARABIC, List.of(EMOJI));

        assertThat(resolver.resolve(LATIN, FontFace.REGULAR, 0x0627)).isEqualTo(ARABIC);
        assertThat(resolver.hasFallbacks(ARABIC)).isFalse();
    }

    @Test
    void nullsAreRefused() {
        FakeCoverage coverage = threeScripts();
        FontFallbackResolver resolver = latinWithChain(coverage);
        Map<FontName, List<FontName>> nullKey = new HashMap<>();
        nullKey.put(null, List.of(ARABIC));
        Map<FontName, List<FontName>> nullChain = new HashMap<>();
        nullChain.put(LATIN, null);
        List<FontName> nullMember = new ArrayList<>();
        nullMember.add(null);

        assertThatThrownBy(() -> FontFallbackResolver.of(null, coverage)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> FontFallbackResolver.of(Map.of(), null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> FontFallbackResolver.of(nullKey, coverage)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> FontFallbackResolver.of(nullChain, coverage)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> FontFallbackResolver.of(Map.of(LATIN, nullMember), coverage))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> resolver.resolve(LATIN, null, 'A')).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> resolver.split(LATIN, null, "A")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> resolver.split(LATIN, FontFace.REGULAR, null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void anInvalidCodePointIsRefused() {
        FontFallbackResolver resolver = latinWithChain(threeScripts());

        assertThatThrownBy(() -> resolver.resolve(LATIN, FontFace.REGULAR, -1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> resolver.resolve(LATIN, FontFace.REGULAR, Character.MAX_CODE_POINT + 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void splitCutsTextIntoOneRunPerFamily() {
        FontFallbackResolver resolver = latinWithChain(threeScripts());
        String text = "abابcd";

        assertThat(resolver.split(LATIN, FontFace.REGULAR, text)).containsExactly(
                new Segment(0, 2, LATIN), new Segment(2, 4, ARABIC), new Segment(4, 6, LATIN));
    }

    @Test
    void aSpaceStaysInTheRunBeforeIt() {
        FontFallbackResolver resolver = latinWithChain(threeScripts());

        assertThat(resolver.split(LATIN, FontFace.REGULAR, "Latin اب"))
                .containsExactly(new Segment(0, 6, LATIN), new Segment(6, 8, ARABIC));
        assertThat(resolver.split(LATIN, FontFace.REGULAR, "ا ب"))
                .containsExactly(new Segment(0, 3, ARABIC));
    }

    @Test
    void aSpaceTheRunBeforeItCannotDrawIsResolvedOnItsOwn() {
        FontFallbackResolver resolver = latinWithChain(threeScripts());

        assertThat(resolver.split(LATIN, FontFace.REGULAR, "😀 a")).containsExactly(
                new Segment(0, 2, EMOJI), new Segment(2, 4, LATIN));
    }

    @Test
    void leadingSpacesJoinTheFirstRun() {
        FontFallbackResolver resolver = latinWithChain(threeScripts());

        assertThat(resolver.split(LATIN, FontFace.REGULAR, "  ا"))
                .containsExactly(new Segment(0, 3, ARABIC));
    }

    @Test
    void leadingCharactersTheFirstRunCannotDrawAreResolvedOnTheirOwn() {
        FakeCoverage coverage = new FakeCoverage()
                .family(LATIN, FontFallbackResolverTest::latin)
                .family(ARABIC, cp -> cp >= 0x0600 && cp <= 0x06FF);
        FontFallbackResolver resolver = FontFallbackResolver.of(Map.of(LATIN, List.of(ARABIC)), coverage);

        assertThat(resolver.split(LATIN, FontFace.REGULAR, " اب"))
                .containsExactly(new Segment(0, 1, LATIN), new Segment(1, 3, ARABIC));
        assertThat(resolver.split(LATIN, FontFace.REGULAR, " ًا"))
                .containsExactly(new Segment(0, 1, LATIN), new Segment(1, 3, ARABIC));
    }

    @Test
    void aLoneSurrogateIsResolvedLikeAnyCodePoint() {
        FontFallbackResolver resolver = latinWithChain(threeScripts());

        assertThat(resolver.split(LATIN, FontFace.REGULAR, "a\uD83Dا"))
                .containsExactly(new Segment(0, 2, LATIN), new Segment(2, 3, ARABIC));
    }

    @Test
    void textOfSpacesAloneIsCutByThePlainRule() {
        FontFallbackResolver resolver = latinWithChain(threeScripts());

        assertThat(resolver.split(LATIN, FontFace.REGULAR, "   "))
                .containsExactly(new Segment(0, 3, LATIN));
    }

    @Test
    void aCombiningMarkStaysWithItsBaseWhenTheBaseFamilyDrawsIt() {
        FontFallbackResolver resolver = latinWithChain(threeScripts());

        assertThat(resolver.split(LATIN, FontFace.REGULAR, "éx"))
                .containsExactly(new Segment(0, 3, LATIN));
    }

    @Test
    void aJoinedEmojiSequenceIsOneRunAndItsSurrogatesAreNeverCut() {
        FontFallbackResolver resolver = latinWithChain(threeScripts());
        String family = "👩‍👧";

        assertThat(resolver.split(LATIN, FontFace.REGULAR, "a" + family + "b")).containsExactly(
                new Segment(0, 1, LATIN), new Segment(1, 6, EMOJI), new Segment(6, 7, LATIN));
    }

    @Test
    void aSelectorTheBaseFamilyCannotDrawLeavesTheBaseInItsFamily() {
        // A text-default symbol the text's family draws, followed by the emoji
        // presentation selector only the emoji family draws: the base stays, the
        // selector moves (the limit ADR 0019 records).
        FakeCoverage coverage = new FakeCoverage()
                .family(LATIN, cp -> latin(cp) || cp == 0x2764)
                .family(ARABIC, FontFallbackResolverTest::arabic)
                .family(EMOJI, FontFallbackResolverTest::emoji);

        assertThat(latinWithChain(coverage).split(LATIN, FontFace.REGULAR, "❤️")).containsExactly(
                new Segment(0, 1, LATIN), new Segment(1, 2, EMOJI));
    }

    @Test
    void runsCoverTheWholeTextAndNeighboursDiffer() {
        FontFallbackResolver resolver = latinWithChain(threeScripts());
        String text = " a ا 😀️ b́ 中 ";

        List<Segment> segments = resolver.split(LATIN, FontFace.REGULAR, text);

        assertThat(segments.get(0).start()).isZero();
        assertThat(segments.get(segments.size() - 1).end()).isEqualTo(text.length());
        for (int i = 1; i < segments.size(); i++) {
            assertThat(segments.get(i).start()).isEqualTo(segments.get(i - 1).end());
            assertThat(segments.get(i).family()).isNotEqualTo(segments.get(i - 1).family());
        }
    }

    @Test
    void emptyTextHasNoRuns() {
        assertThat(latinWithChain(threeScripts()).split(LATIN, FontFace.REGULAR, "")).isEmpty();
    }

    @Test
    void theRunsAreUnmodifiable() {
        List<Segment> segments = latinWithChain(threeScripts()).split(LATIN, FontFace.REGULAR, "aا");

        assertThatThrownBy(() -> segments.add(new Segment(0, 1, LATIN)))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void stickyCharactersAreSpacesMarksAndFormatCharacters() {
        assertThat(FontFallbackResolver.isSticky(' ')).isTrue();
        assertThat(FontFallbackResolver.isSticky(0x00A0)).isTrue();
        assertThat(FontFallbackResolver.isSticky(0x0301)).isTrue();
        assertThat(FontFallbackResolver.isSticky(0x200D)).isTrue();
        assertThat(FontFallbackResolver.isSticky(0x200F)).isTrue();
        assertThat(FontFallbackResolver.isSticky(0xFE0F)).isTrue();
        assertThat(FontFallbackResolver.isSticky('a')).isFalse();
        assertThat(FontFallbackResolver.isSticky('1')).isFalse();
        assertThat(FontFallbackResolver.isSticky('.')).isFalse();
        assertThat(FontFallbackResolver.isSticky('\n')).isFalse();
        assertThat(FontFallbackResolver.isSticky(0x0627)).isFalse();
    }

    @Test
    void aRepeatedQuestionIsAnsweredFromTheMemo() {
        FakeCoverage coverage = threeScripts();
        FontFallbackResolver resolver = latinWithChain(coverage);

        resolver.resolve(LATIN, FontFace.REGULAR, 0x0627);
        int afterFirst = coverage.calls.get();
        resolver.resolve(LATIN, FontFace.REGULAR, 0x0627);
        resolver.split(LATIN, FontFace.REGULAR, "ااا");

        assertThat(afterFirst).isEqualTo(2);
        assertThat(coverage.calls).hasValue(afterFirst);
    }

    @Test
    void theMemoKeysOnTheFace() {
        FakeCoverage coverage = threeScripts();
        FontFallbackResolver resolver = latinWithChain(coverage);

        resolver.resolve(LATIN, FontFace.REGULAR, 'A');
        resolver.resolve(LATIN, FontFace.ITALIC, 'A');

        assertThat(coverage.asked).containsExactly("Latin Only/REGULAR/41", "Latin Only/ITALIC/41");
    }

    @Test
    void everyFaceOfEveryFamilyHasItsOwnMemoEntry() {
        FakeCoverage coverage = threeScripts();
        FontFallbackResolver resolver = latinWithChain(coverage);

        for (FontFace face : FontFace.values()) {
            assertThat(resolver.resolve(LATIN, face, 0x0627)).isEqualTo(ARABIC);
        }
        for (FontFace face : FontFace.values()) {
            assertThat(resolver.resolve(LATIN, face, 0x0627)).isEqualTo(ARABIC);
        }

        assertThat(coverage.asked).hasSize(2 * FontFace.values().length).doesNotHaveDuplicates();
    }

    @Test
    void theMemoStartsOverAtItsCapAndStillAnswersCorrectly() {
        FakeCoverage coverage = threeScripts();
        FontFallbackResolver resolver = FontFallbackResolver.of(Map.of(LATIN, List.of(ARABIC)), coverage, 8);

        for (int cp = 0x0600; cp < 0x0640; cp++) {
            assertThat(resolver.resolve(LATIN, FontFace.REGULAR, cp)).isEqualTo(ARABIC);
            assertThat(resolver.memoSize()).isLessThanOrEqualTo(8);
        }
        assertThat(resolver.memoSize()).isPositive();
        assertThat(FontFallbackResolver.MEMO_CAP).isEqualTo(65_536);
    }

    @Test
    void aNonPositiveMemoCapIsRefused() {
        assertThatThrownBy(() -> FontFallbackResolver.of(Map.of(), threeScripts(), 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void concurrentCallersGetTheSameAnswers() {
        FontFallbackResolver resolver = FontFallbackResolver.of(
                Map.of(LATIN, List.of(ARABIC, EMOJI)), threeScripts(), 64);

        Set<FontName> answers = IntStream.range(0, 20_000).parallel()
                .mapToObj(i -> resolver.resolve(LATIN, FontFace.REGULAR, 0x0600 + (i % 512)))
                .collect(java.util.stream.Collectors.toSet());

        assertThat(answers).containsExactlyInAnyOrder(ARABIC, LATIN);
        assertThat(resolver.memoSize()).isLessThanOrEqualTo(64 + Runtime.getRuntime().availableProcessors());
    }

    @Test
    void aSegmentIsNeverEmptyNegativeOrNameless() {
        assertThatThrownBy(() -> new Segment(-1, 1, LATIN)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Segment(2, 2, LATIN)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Segment(3, 2, LATIN)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Segment(0, 1, null)).isInstanceOf(NullPointerException.class);
    }
}
