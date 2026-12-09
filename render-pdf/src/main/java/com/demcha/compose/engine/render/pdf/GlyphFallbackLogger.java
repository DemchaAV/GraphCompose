package com.demcha.compose.engine.render.pdf;

import com.demcha.compose.document.api.Internal;
import com.demcha.compose.engine.text.TextControlSanitizer;
import com.demcha.compose.engine.text.bidi.ArabicShaper;

import org.apache.pdfbox.pdmodel.font.PDFont;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Emits a single WARN per unique {@code (font, codePoint)} pair the PDF
 * glyph sanitizer had to substitute. Used by
 * {@link PdfFont#sanitizeByFont(PDFont, String)} so document authors see
 * exactly which characters were swapped for {@code '?'} during rendering
 * without flooding the log when the same character appears many times.
 *
 * <p>Deduplication is JVM-scoped via a {@link ConcurrentHashMap}-backed
 * set — a substitution is a property of the loaded font, and within one
 * process the same {@code (font, codePoint)} pair will always be missing,
 * so a single warning is the right cadence.</p>
 *
 * <p>Every structure here is capped, because a process that renders with
 * fonts it is handed — one per tenant, say — would otherwise grow them for
 * as long as it runs. A full structure starts over rather than evicting
 * entry by entry: the reads stay plain {@link ConcurrentHashMap} lookups,
 * with no lock on the measurement and render path, and no eviction scan —
 * removing the first entry an iterator finds empties the front of the
 * table, so each later removal scans further to find one. Starting over
 * costs a repeated {@code encode} probe, or a repeated warning, for what
 * was remembered before; for a font
 * whose name identifies its program, as the memo's key already assumes, it
 * never changes a sanitized string. While the process stays under the caps,
 * each pair is warned about once.</p>
 *
 * <p>Logger category: {@code com.demcha.compose.engine.render.pdf.glyph-fallback}.
 * Set to DEBUG in {@code logback-test.xml} to inspect every substitution
 * (not just first-of-kind) during a test run.</p>
 *
 * @author Artem Demchyshyn
 */
@Internal
public final class GlyphFallbackLogger {

    private static final Logger LOG = LoggerFactory.getLogger(
            "com.demcha.compose.engine.render.pdf.glyph-fallback");

    /**
     * Fonts the coverage memo and the degraded-font set hold at once: the
     * PDF font loader's per-source cap. Every bundled example together
     * sanitizes with 47 distinct fonts.
     */
    static final int MAX_FONTS = 256;

    /**
     * Code points the coverage memo holds per font. The bundled examples
     * reach at most 135 in one font (Arabic, with its presentation forms);
     * 4096 holds the 3,755 characters of the GB2312 first level, which
     * cover nearly all modern Chinese text, or the 2,136 jōyō kanji with
     * both kana. A font that goes past it starts over, which costs probes,
     * not output. Worst case, every font full: about a million entries,
     * some 60 MB.
     */
    static final int MAX_CODE_POINTS_PER_FONT = 4096;

    /**
     * Warned pairs remembered: sixteen fonts each missing a full font's
     * worth of code points, a few megabytes at most.
     */
    static final int MAX_REPORTED_GLYPHS = 16 * MAX_CODE_POINTS_PER_FONT;

    /**
     * Set of {@code (fontName, codePoint)} pairs already warned about.
     * Packed into a single {@code long}: upper 32 bits hold the font name
     * hash, lower 32 bits hold the code point. Collisions on font name
     * hash are possible but harmless — at worst one substitution is
     * silently coalesced with an unrelated font. Capped at
     * {@link #MAX_REPORTED_GLYPHS}.
     */
    static final Set<Long> SEEN = ConcurrentHashMap.newKeySet();

    /**
     * Fonts already reported as lacking the Arabic presentation forms. Separate from
     * {@link #SEEN} because this fact is per font, not per code point. Capped at
     * {@link #MAX_FONTS}.
     */
    static final Set<String> DEGRADED_FONTS = ConcurrentHashMap.newKeySet();

    /**
     * Per-font glyph-coverage memo: a font's PostScript base name to the set of
     * code points it can ({@code true}) or cannot ({@code false}) encode.
     *
     * <p>Glyph coverage is an immutable property of the loaded font program, so
     * the first {@link PDFont#encode(String)} result for a {@code (font, code
     * point)} pair holds for the lifetime of the process. Memoizing it turns the
     * heavy probe — which also throws an exception for every unencodable glyph —
     * into a map lookup, so {@code encode} runs once per <em>distinct</em>
     * {@code (font, code point)} instead of once per glyph occurrence on every
     * measurement and render pass. Two {@code PDType0Font} instances of the same
     * embedded font share a base name (the subset prefix is only added at save,
     * after sanitisation), so the measurement font and each render font reuse the
     * same memo. Capped at {@link #MAX_FONTS} fonts of
     * {@link #MAX_CODE_POINTS_PER_FONT} code points each.</p>
     */
    static final Map<String, Map<Integer, Boolean>> ENCODABLE_BY_FONT = new ConcurrentHashMap<>();

    private GlyphFallbackLogger() {
    }

    /**
     * Records a glyph substitution. Emits one WARN if the
     * {@code (font, codePoint)} pair has not been seen before, no-op
     * otherwise.
     *
     * @param font      the font that could not encode the code point;
     *                  {@code null} treated as {@code "<null>"}
     * @param codePoint the Unicode code point that was substituted
     */
    public static void report(PDFont font, int codePoint) {
        String fontName = fontKey(font);
        long key = ((long) fontName.hashCode() << 32) | (codePoint & 0xFFFFFFFFL);
        if (SEEN.contains(key)) {
            return;
        }
        startOverIfFull(SEEN, MAX_REPORTED_GLYPHS);
        if (SEEN.add(key)) {
            LOG.warn("glyph.missing font={} codePoint=U+{} replaced='?'",
                    fontName, String.format("%04X", codePoint));
        }
    }

    /**
     * Sanitises {@code text} against {@code font}, substituting every
     * code point the font cannot encode with {@code '?'} and reporting
     * each substitution through {@link #report(PDFont, int)}. Newlines
     * are dropped (the renderer handles line breaks at a higher layer);
     * spaces are preserved.
     *
     * <p>Static convenience for render helpers that hold a raw
     * {@link PDFont} (watermarks, header/footer chrome) and have no
     * {@code PdfFont} wrapper handy. {@link PdfFont#sanitizeByFont(PDFont, String)}
     * delegates here so both paths use the exact same substitution
     * policy and produce identical bytes.</p>
     *
     * @param font font to validate glyph coverage against
     * @param text raw text to sanitise; {@code null} returns empty
     * @return text containing only code points the font can encode
     */
    public static String sanitize(PDFont font, String text) {
        return sanitize(font, text, ControlPolicy.KEEP_NONE);
    }

    /**
     * Sanitizes for a consumer that shapes the text itself.
     *
     * <p>A PDF draws glyphs, so a zero-width formatting control has nothing to draw and
     * is dropped. A backend that emits <em>text</em> — PowerPoint receives characters and
     * runs its own shaper over them — is in the opposite position: the Arabic joining
     * controls are the author's instruction about which letters may connect, and dropping
     * them hands that shaper a word it will join back together. So the same substitution
     * policy applies, minus the removal of those two.</p>
     *
     * @param font font to validate glyph coverage against
     * @param text raw text to sanitise; {@code null} returns empty
     * @return text the font can encode, keeping the Arabic joining controls
     */
    public static String sanitizeKeepingJoiningControls(PDFont font, String text) {
        return sanitize(font, text, ControlPolicy.KEEP_JOINING);
    }

    /**
     * Sanitizes for a consumer that resolves the direction itself, as well as the shaping.
     *
     * <p>A table cell reaches PowerPoint as one frame holding a whole logical line,
     * precisely so that PowerPoint's own bidirectional algorithm runs over it. That makes
     * the direction marks and isolates part of its input, the same way the joining controls
     * are the shaper's: they are how an author says which way a neutral stretch of text
     * belongs. The paragraph path can drop them because the engine has already resolved the
     * order by the time a span is handed over; this path has not resolved anything.</p>
     *
     * @param font font to validate glyph coverage against
     * @param text raw text to sanitise; {@code null} returns empty
     * @return text the font can encode, keeping every formatting control
     * @since 2.2.0
     */
    public static String sanitizeKeepingFormattingControls(PDFont font, String text) {
        return sanitize(font, text, ControlPolicy.KEEP_ALL);
    }

    /** Which formatting controls a consumer still has to read. */
    private enum ControlPolicy {
        /** The engine read them all; a PDF draws glyphs and none of these draw. */
        KEEP_NONE,
        /** The consumer shapes the text, so the joining controls are its instruction. */
        KEEP_JOINING,
        /** The consumer also resolves the direction, so the bidi controls are too. */
        KEEP_ALL;

        boolean keeps(int codePoint) {
            return switch (this) {
                case KEEP_NONE -> false;
                case KEEP_JOINING -> TextControlSanitizer.isJoiningControl(codePoint);
                case KEEP_ALL -> TextControlSanitizer.isFormattingControl(codePoint);
            };
        }
    }

    private static String sanitize(PDFont font, String text, ControlPolicy policy) {
        if (text == null || text.isEmpty()) {
            return text == null ? "" : text;
        }
        Map<Integer, Boolean> coverage = coverageOf(font);
        StringBuilder sb = new StringBuilder(text.length());
        int length = text.length();
        for (int offset = 0; offset < length; ) {
            int codePoint = text.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (policy.keeps(codePoint)) {
                sb.appendCodePoint(codePoint);
                continue;
            }
            if (codePoint == '\n' || codePoint == '\r'
                    || TextControlSanitizer.isFormattingControl(codePoint)) {
                // A formatting character steers the layout and draws nothing —
                // bidirectional controls steer the direction, joining controls the
                // shaping — and this is the seam both measurement and drawing pass
                // through, so removing them here keeps the two reading one string.
                // Substituting either would put a visible '?' on the page and give a
                // zero-width character a width, which the wrapping already committed to
                // not having. Dropping it keeps measurement and rendering in step.
                continue;
            }
            if (isEncodable(font, coverage, codePoint)) {
                sb.appendCodePoint(codePoint);
            } else if (!appendBaseLetters(font, coverage, codePoint, sb)) {
                report(font, codePoint);
                sb.append('?');
            }
        }
        return sb.toString();
    }

    /**
     * Degrades an Arabic presentation form a font cannot encode to its base letters.
     *
     * <p>A font that shapes only through {@code GSUB} carries the letters but not the
     * forms. Substituting {@code '?'} would lose the text; the base letters render
     * unjoined but readable, which is the honest middle. Only fires when every base
     * letter is itself encodable — otherwise the ordinary substitution reports it.</p>
     */
    private static boolean appendBaseLetters(PDFont font,
                                             Map<Integer, Boolean> coverage,
                                             int codePoint,
                                             StringBuilder sb) {
        String base = ArabicShaper.baseLettersOf(codePoint);
        if (base == null) {
            return false;
        }
        for (int index = 0; index < base.length(); index++) {
            if (!isEncodable(font, coverage, base.charAt(index))) {
                return false;
            }
        }
        sb.append(base);
        String fontName = fontKey(font);
        // Keyed on the font alone rather than on (font, code point): a font that carries
        // no presentation forms carries none of them, so the second form says nothing the
        // first did not. Per-form keying turned one fact about the font into a warning for
        // every distinct letter the document happened to use.
        if (DEGRADED_FONTS.contains(fontName)) {
            return true;
        }
        startOverIfFull(DEGRADED_FONTS, MAX_FONTS);
        if (DEGRADED_FONTS.add(fontName)) {
            LOG.warn("glyph.degraded font={} joined forms unavailable, drawing base "
                            + "letters — Arabic renders unjoined in this font (first at "
                            + "U+{})",
                    fontName, String.format("%04X", codePoint));
        }
        return true;
    }

    /**
     * Returns whether {@code font} has a glyph for {@code codePoint}.
     *
     * <p>The probe {@link #sanitize(PDFont, String)} keeps or replaces a code point by,
     * through the same memo, so a caller choosing a font by this answer chooses one that
     * draws the code point rather than a {@code '?'}. An embedded font answers from its
     * {@code cmap}, a standard-14 font from its encoding.</p>
     *
     * @param font      the font to ask
     * @param codePoint a Unicode code point
     * @return {@code true} when the font can encode the code point
     * @since 2.6.0
     */
    public static boolean encodable(PDFont font, int codePoint) {
        return isEncodable(font, coverageOf(font), codePoint);
    }

    private static boolean isEncodable(PDFont font, Map<Integer, Boolean> coverage, int codePoint) {
        Boolean cached = coverage.get(codePoint);
        if (cached != null) {
            return cached;
        }
        boolean encodable = canEncode(font, codePoint);
        startOverIfFull(coverage.keySet(), MAX_CODE_POINTS_PER_FONT);
        coverage.put(codePoint, encodable);
        return encodable;
    }

    /** The font's coverage memo, making room for it when the memo holds the most fonts it may. */
    private static Map<Integer, Boolean> coverageOf(PDFont font) {
        String fontName = fontKey(font);
        Map<Integer, Boolean> coverage = ENCODABLE_BY_FONT.get(fontName);
        if (coverage != null) {
            return coverage;
        }
        startOverIfFull(ENCODABLE_BY_FONT.keySet(), MAX_FONTS);
        return ENCODABLE_BY_FONT.computeIfAbsent(fontName, key -> new ConcurrentHashMap<>());
    }

    /**
     * Empties {@code entries} when it holds {@code cap} of them, before a new one goes in.
     *
     * <p>Not atomic with that insert: threads that pass the check together may each add
     * one entry past the cap, which the next check after them clears. A thread still
     * holding a font's memo after it was dropped finishes its call on that map, which
     * nobody fetches again.</p>
     */
    private static void startOverIfFull(Set<?> entries, int cap) {
        if (entries.size() >= cap) {
            entries.clear();
        }
    }

    private static boolean canEncode(PDFont font, int codePoint) {
        try {
            font.encode(new String(Character.toChars(codePoint)));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String fontKey(PDFont font) {
        return font != null ? font.getName() : "<null>";
    }

    /**
     * Visible for tests. Clears the deduplication cache so a fresh test
     * can assert on the warn sequence without process restart.
     */
    static void resetForTesting() {
        SEEN.clear();
        DEGRADED_FONTS.clear();
        ENCODABLE_BY_FONT.clear();
    }
}
