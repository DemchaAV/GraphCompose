package com.demcha.compose.engine.render.pdf;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntPredicate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the bounds on the glyph sanitizer's process-wide memory.
 *
 * <p>The coverage memo, the warned {@code (font, code point)} pairs and the degraded
 * fonts are JVM-wide, and a workload that brings its own fonts — one per tenant, say —
 * keeps adding to all three. Each is capped; a full one starts over. Starting over may
 * cost a repeated {@code encode} probe or a repeated warning, never a different
 * sanitized string, and a document that stays under the caps still sees exactly one
 * warning per {@code (font, code point)} and one per degraded font.</p>
 */
class GlyphFallbackLoggerBoundsTest {

    /** First supplementary code point: clear of surrogates, controls and Arabic forms. */
    private static final int SUPPLEMENTARY = 0x10000;
    /** Arabic isolated alef, a presentation form whose base letter is U+0627. */
    private static final int ISOLATED_ALEF = 0xFE8D;

    private ch.qos.logback.classic.Logger logger;
    private Level levelBefore;
    private boolean additiveBefore;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void reset() {
        GlyphFallbackLogger.resetForTesting();
        logger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(
                "com.demcha.compose.engine.render.pdf.glyph-fallback");
        levelBefore = logger.getLevel();
        additiveBefore = logger.isAdditive();
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void restore() {
        logger.detachAppender(appender);
        logger.setLevel(levelBefore);
        logger.setAdditive(additiveBefore);
        GlyphFallbackLogger.resetForTesting();
    }

    @Test
    void manyFontsKeepTheCoverageMemoAndTheDegradedFontsWithinTheFontCap() {
        int fonts = GlyphFallbackLogger.MAX_FONTS * 3;
        for (int index = 0; index < fonts; index++) {
            // One unencodable glyph and one presentation form per font: every font
            // adds a coverage memo, a warned pair and a degraded-font entry.
            ProbeFont font = new ProbeFont("Tenant-" + index, isPresentationForm().or(cp -> cp == 0x25CF));
            String text = "a●" + new String(Character.toChars(ISOLATED_ALEF));

            assertThat(GlyphFallbackLogger.sanitize(font, text)).isEqualTo("a?ا");
            assertThat(GlyphFallbackLogger.ENCODABLE_BY_FONT.size())
                    .isLessThanOrEqualTo(GlyphFallbackLogger.MAX_FONTS);
            assertThat(GlyphFallbackLogger.DEGRADED_FONTS.size())
                    .isLessThanOrEqualTo(GlyphFallbackLogger.MAX_FONTS);
        }
        assertThat(GlyphFallbackLogger.ENCODABLE_BY_FONT).isNotEmpty();
        assertThat(GlyphFallbackLogger.DEGRADED_FONTS).isNotEmpty();
    }

    @Test
    void oneFontWithManyCodePointsKeepsItsMemoWithinTheCodePointCap() {
        ProbeFont font = new ProbeFont("Wide", cp -> false);
        // A chunk one past the cap: the step that would overflow is checked.
        int chunk = GlyphFallbackLogger.MAX_CODE_POINTS_PER_FONT + 1;
        int codePoints = chunk * 3;
        for (int first = 0; first < codePoints; first += chunk) {
            String text = distinctCodePoints(SUPPLEMENTARY + first, chunk);

            assertThat(GlyphFallbackLogger.sanitize(font, text)).isEqualTo(text);
            Map<Integer, Boolean> coverage = GlyphFallbackLogger.ENCODABLE_BY_FONT.get("Wide");
            assertThat(coverage).isNotNull();
            assertThat(coverage.size())
                    .isPositive()
                    .isLessThanOrEqualTo(GlyphFallbackLogger.MAX_CODE_POINTS_PER_FONT);
        }
        assertThat(font.probes())
                .describedAs("each distinct code point is probed once on the way through")
                .isEqualTo(codePoints);
    }

    @Test
    void manyMissingGlyphsKeepTheWarnedPairsWithinTheirCap() {
        ProbeFont font = new ProbeFont("Blank", cp -> cp >= SUPPLEMENTARY);
        // A chunk one past the cap: the step that would overflow is checked.
        int chunk = GlyphFallbackLogger.MAX_REPORTED_GLYPHS + 1;
        for (int first = 0; first < 2 * chunk; first += chunk) {
            String text = distinctCodePoints(SUPPLEMENTARY + first, chunk);

            assertThat(GlyphFallbackLogger.sanitize(font, text)).isEqualTo("?".repeat(chunk));
            assertThat(GlyphFallbackLogger.SEEN.size())
                    .isPositive()
                    .isLessThanOrEqualTo(GlyphFallbackLogger.MAX_REPORTED_GLYPHS);
        }
    }

    @Test
    void aDocumentUnderTheCapsWarnsOncePerFontAndCodePoint() {
        logger.setLevel(Level.WARN);
        logger.setAdditive(false);
        ProbeFont first = new ProbeFont("First", cp -> cp == 0x25CF || cp == 0x25C6);
        ProbeFont second = new ProbeFont("Second", cp -> cp == 0x25CF);

        for (int pass = 0; pass < 3; pass++) {
            // Measurement and each render pass sanitize the same strings again.
            assertThat(GlyphFallbackLogger.sanitize(first, "a●b●◆")).isEqualTo("a?b??");
            assertThat(GlyphFallbackLogger.sanitize(second, "●●")).isEqualTo("??");
        }

        assertThat(messages("glyph.missing"))
                .containsExactlyInAnyOrder(
                        "glyph.missing font=First codePoint=U+25CF replaced='?'",
                        "glyph.missing font=First codePoint=U+25C6 replaced='?'",
                        "glyph.missing font=Second codePoint=U+25CF replaced='?'");
    }

    @Test
    void aFontWithoutPresentationFormsIsReportedOnceWhateverFormsTheDocumentUses() {
        logger.setLevel(Level.WARN);
        logger.setAdditive(false);
        ProbeFont gsubOnly = new ProbeFont("GsubOnly", isPresentationForm());

        for (int pass = 0; pass < 3; pass++) {
            assertThat(GlyphFallbackLogger.sanitize(gsubOnly, "ﺍﻻ")).isEqualTo("الا");
        }

        assertThat(messages("glyph.degraded")).hasSize(1);
        assertThat(messages("glyph.missing")).isEmpty();
    }

    @Test
    void aFontAlreadyInAFullMemoIsServedFromItWithoutStartingOver() {
        ProbeFont resident = new ProbeFont("Resident", cp -> cp == 0x25CF);
        GlyphFallbackLogger.sanitize(resident, "r●");
        for (int index = 1; index < GlyphFallbackLogger.MAX_FONTS; index++) {
            GlyphFallbackLogger.sanitize(new ProbeFont("Filler-" + index, cp -> false), "z");
        }
        assertThat(GlyphFallbackLogger.ENCODABLE_BY_FONT).hasSize(GlyphFallbackLogger.MAX_FONTS);
        int probesBefore = resident.probes();

        assertThat(GlyphFallbackLogger.sanitize(resident, "r●")).isEqualTo("r?");

        assertThat(resident.probes())
                .describedAs("a hit on a full memo is a hit, not a reason to empty it")
                .isEqualTo(probesBefore);
        assertThat(GlyphFallbackLogger.ENCODABLE_BY_FONT).hasSize(GlyphFallbackLogger.MAX_FONTS);
    }

    @Test
    void aPairAlreadyWarnedAboutInAFullSetIsNotWarnedAboutAgain() {
        logger.setLevel(Level.WARN);
        logger.setAdditive(false);
        // Keys a real font name never packs to: a code point above U+10FFFF.
        for (long filler = 0; filler < GlyphFallbackLogger.MAX_REPORTED_GLYPHS - 1; filler++) {
            GlyphFallbackLogger.SEEN.add((filler << 32) | 0x7FFF_FFFFL);
        }
        ProbeFont font = new ProbeFont("Late", cp -> cp == 0x25CF);

        GlyphFallbackLogger.sanitize(font, "●");
        assertThat(GlyphFallbackLogger.SEEN).hasSize(GlyphFallbackLogger.MAX_REPORTED_GLYPHS);
        GlyphFallbackLogger.sanitize(font, "●");

        assertThat(messages("glyph.missing")).hasSize(1);
        assertThat(GlyphFallbackLogger.SEEN).hasSize(GlyphFallbackLogger.MAX_REPORTED_GLYPHS);
    }

    @Test
    void aFontAlreadyReportedAsDegradedInAFullSetIsNotReportedAgain() {
        logger.setLevel(Level.WARN);
        logger.setAdditive(false);
        for (int filler = 0; filler < GlyphFallbackLogger.MAX_FONTS - 1; filler++) {
            GlyphFallbackLogger.DEGRADED_FONTS.add("Degraded-" + filler);
        }
        ProbeFont gsubOnly = new ProbeFont("GsubOnlyLate", isPresentationForm());

        GlyphFallbackLogger.sanitize(gsubOnly, "ﺍ");
        assertThat(GlyphFallbackLogger.DEGRADED_FONTS).hasSize(GlyphFallbackLogger.MAX_FONTS);
        GlyphFallbackLogger.sanitize(gsubOnly, "ﺍ");

        assertThat(messages("glyph.degraded")).hasSize(1);
        assertThat(GlyphFallbackLogger.DEGRADED_FONTS).hasSize(GlyphFallbackLogger.MAX_FONTS);
    }

    @Test
    void aFontPushedOutOfTheMemoSanitizesToTheSameStringWhenItComesBack() {
        ProbeFont returning = new ProbeFont("Returning", cp -> cp == 0x25CF);
        String text = "x●y";
        String before = GlyphFallbackLogger.sanitize(returning, text);
        int probesBefore = returning.probes();

        for (int index = 0; index <= GlyphFallbackLogger.MAX_FONTS; index++) {
            GlyphFallbackLogger.sanitize(new ProbeFont("Filler-" + index, cp -> false), "z");
        }
        assertThat(GlyphFallbackLogger.ENCODABLE_BY_FONT).doesNotContainKey("Returning");

        assertThat(GlyphFallbackLogger.sanitize(returning, text)).isEqualTo(before).isEqualTo("x?y");
        assertThat(returning.probes() - probesBefore)
                .describedAs("leaving the memo costs a fresh probe of its glyphs, nothing more")
                .isEqualTo(probesBefore);
    }

    @Test
    @Timeout(60)
    void concurrentSanitizingOfManyFontsStaysCorrectAndBounded() throws Exception {
        int threads = 8;
        int fontsPerThread = GlyphFallbackLogger.MAX_FONTS;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Callable<Boolean>> tasks = new ArrayList<>();
            for (int thread = 0; thread < threads; thread++) {
                int lane = thread;
                tasks.add(() -> {
                    boolean allCorrect = true;
                    for (int index = 0; index < fontsPerThread; index++) {
                        ProbeFont font = new ProbeFont("Lane-" + lane + "-" + index, cp -> cp == 0x25CF);
                        // Shared fonts too, so threads meet on the same memo entries.
                        ProbeFont shared = new ProbeFont("Shared-" + (index % 4), cp -> cp == 0x25CF);
                        allCorrect &= "ab?c".equals(GlyphFallbackLogger.sanitize(font, "ab●c"));
                        allCorrect &= "?d".equals(GlyphFallbackLogger.sanitize(shared, "●d"));
                    }
                    return allCorrect;
                });
            }
            for (Future<Boolean> result : pool.invokeAll(tasks)) {
                assertThat(result.get()).isTrue();
            }
        } finally {
            pool.shutdownNow();
        }
        // A full memo starts over without a lock, so threads racing the check may each
        // add one entry past the cap before the next check clears it.
        assertThat(GlyphFallbackLogger.ENCODABLE_BY_FONT.size())
                .isLessThanOrEqualTo(GlyphFallbackLogger.MAX_FONTS + threads);
    }

    private List<String> messages(String prefix) {
        return appender.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .filter(message -> message.startsWith(prefix))
                .toList();
    }

    private static String distinctCodePoints(int first, int count) {
        StringBuilder text = new StringBuilder(count * 2);
        for (int index = 0; index < count; index++) {
            text.appendCodePoint(first + index);
        }
        return text.toString();
    }

    private static IntPredicate isPresentationForm() {
        return cp -> cp >= 0xFE70 && cp <= 0xFEFC;
    }

    /**
     * A font with a chosen name and a chosen set of missing code points, counting how
     * often the sanitizer probes it. {@code encode(int)} is the per-code-point hook the
     * sanitizer reaches through {@code encode(String)}.
     */
    private static final class ProbeFont extends PDType1Font {
        private final String name;
        private final IntPredicate missing;
        private int probes;

        ProbeFont(String name, IntPredicate missing) {
            super(Standard14Fonts.FontName.HELVETICA);
            this.name = name;
            this.missing = missing;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        protected byte[] encode(int codePoint) {
            synchronized (this) {
                probes++;
            }
            if (missing.test(codePoint)) {
                throw new IllegalArgumentException("no glyph for U+" + Integer.toHexString(codePoint));
            }
            return new byte[]{1};
        }

        synchronized int probes() {
            return probes;
        }
    }
}
