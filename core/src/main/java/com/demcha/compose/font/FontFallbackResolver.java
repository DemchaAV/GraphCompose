package com.demcha.compose.font;

import com.demcha.compose.document.api.Beta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Picks, character by character, the family a piece of text is drawn in when its own
 * family has fallbacks.
 *
 * <p>A resolver holds the fallback chains of one document — each family mapped to the
 * families tried, in order, for a character it cannot draw — and a
 * {@link GlyphCoverage} that answers which face has which glyph. Obtain one from
 * {@link FontLibrary#fallbackResolver(GlyphCoverage)}, or build one directly with
 * {@link #of(Map, GlyphCoverage)}.</p>
 *
 * <h2>The rule</h2>
 * <ul>
 *   <li>A family is first resolved through {@link FontLibrary#resolveFamily(FontName)},
 *       so {@code DEFAULT} asks for {@code HELVETICA}'s chain and {@code HELVETICA_BOLD}
 *       for its family's.</li>
 *   <li>The family itself is asked first. When it covers the code point it is the
 *       answer; otherwise the first family of its chain that covers the code point is.
 *       </li>
 *   <li>Every family is asked about the same {@link FontFace} the text is set in. A
 *       chain is never walked in another face to find a glyph.</li>
 *   <li>A chain is not transitive: the chain of a fallback family is not consulted, so
 *       a chain cannot loop and a miss asks at most the family and each member once.</li>
 *   <li>When no family covers the code point, the answer is the text's own family —
 *       exactly the family that draws it when there is no chain at all, so a backend
 *       reports and substitutes a missing glyph as it does without fallbacks.</li>
 *   <li>A family with no chain, or an empty one, is the answer for every code point,
 *       and the coverage is never asked.</li>
 *   <li>A family named in a chain that the coverage does not know is skipped, because
 *       the coverage answers {@code false} for it.</li>
 * </ul>
 *
 * <p>Coverage answers are memoized per family, face and code point, in a map that
 * starts over when it reaches its cap, so a long document cannot grow it without
 * bound. A resolver is safe to share between threads.</p>
 *
 * <p><b>Experimental</b> — introduced with the fallback chain and may change in a
 * minor release while that contract settles; see {@code docs/api-stability.md}.</p>
 *
 * @since 2.6.0
 */
@Beta
public final class FontFallbackResolver {

    /**
     * Coverage answers kept before the memo starts over. One entry per family, face and
     * code point asked about: enough for every glyph of several scripts in four faces.
     */
    static final int MEMO_CAP = 65_536;

    // A memo key packs the code point (21 bits), the face and the family index into a
    // long; the face takes as many bits as FontFace has constants, so a new face can
    // never land on the family's bits.
    private static final int FACE_SHIFT = 21;
    private static final int FACE_BITS =
            Math.max(1, Integer.SIZE - Integer.numberOfLeadingZeros(FontFace.values().length - 1));
    private static final int FAMILY_SHIFT = FACE_SHIFT + FACE_BITS;

    private final Map<FontName, List<FontName>> chains;
    private final Map<FontName, Integer> familyIndex;
    private final GlyphCoverage coverage;
    private final int memoCap;
    private final Map<Long, Boolean> memo = new ConcurrentHashMap<>();

    private FontFallbackResolver(Map<FontName, List<FontName>> chains, GlyphCoverage coverage, int memoCap) {
        this.chains = chains;
        this.coverage = coverage;
        this.memoCap = memoCap;
        Map<FontName, Integer> index = new HashMap<>();
        for (Map.Entry<FontName, List<FontName>> entry : chains.entrySet()) {
            index.putIfAbsent(entry.getKey(), index.size());
            for (FontName fallback : entry.getValue()) {
                index.putIfAbsent(fallback, index.size());
            }
        }
        this.familyIndex = Map.copyOf(index);
    }

    /**
     * Creates a resolver over the given chains.
     *
     * <p>Each key and each chain member is resolved through
     * {@link FontLibrary#resolveFamily(FontName)}. A chain loses its duplicates (the
     * first occurrence stays) and any mention of its own family; a chain left empty is
     * dropped. The map is copied, so later changes to it do not reach the resolver.</p>
     *
     * @param chains each family mapped to the families tried after it, in order
     * @param coverage the backend's answer to which face draws which code point
     * @return a resolver over a copy of {@code chains}
     * @throws NullPointerException if {@code chains}, {@code coverage}, a key, a chain or
     *         a chain member is {@code null}
     * @throws IllegalArgumentException if two keys resolve to the same family
     * @since 2.6.0
     */
    public static FontFallbackResolver of(Map<FontName, List<FontName>> chains, GlyphCoverage coverage) {
        return of(chains, coverage, MEMO_CAP);
    }

    static FontFallbackResolver of(Map<FontName, List<FontName>> chains, GlyphCoverage coverage, int memoCap) {
        Objects.requireNonNull(chains, "chains");
        Objects.requireNonNull(coverage, "coverage");
        if (memoCap < 1) {
            throw new IllegalArgumentException("memoCap must be positive: " + memoCap);
        }
        Map<FontName, List<FontName>> normalized = new HashMap<>();
        Set<FontName> seen = new LinkedHashSet<>();
        for (Map.Entry<FontName, List<FontName>> entry : chains.entrySet()) {
            FontName family = FontLibrary.resolveFamily(Objects.requireNonNull(entry.getKey(), "family"));
            if (!seen.add(family)) {
                throw new IllegalArgumentException(
                        "Two chains resolve to the same family " + family.name() + ": " + entry.getKey().name());
            }
            List<FontName> chain = normalizeChain(family, entry.getValue());
            if (!chain.isEmpty()) {
                normalized.put(family, chain);
            }
        }
        return new FontFallbackResolver(Map.copyOf(normalized), coverage, memoCap);
    }

    /**
     * Returns whether {@code family} has a non-empty fallback chain in this resolver.
     *
     * <p>A caller that gets {@code false} can draw the whole text in the family without
     * splitting it.</p>
     *
     * @param family the text's family; {@code null} and {@code DEFAULT} mean {@code HELVETICA}
     * @return {@code true} when the family has at least one fallback
     * @since 2.6.0
     */
    public boolean hasFallbacks(FontName family) {
        return chains.containsKey(FontLibrary.resolveFamily(family));
    }

    /**
     * Returns the family that draws {@code codePoint} in text set in {@code family} and
     * {@code face}.
     *
     * @param family the text's family; {@code null} and {@code DEFAULT} mean {@code HELVETICA}
     * @param face the face the text is set in
     * @param codePoint a Unicode code point
     * @return the text's own family when it covers the code point, has no chain, or no
     *         family covers it; otherwise the first family of its chain that does
     * @throws NullPointerException if {@code face} is {@code null}
     * @throws IllegalArgumentException if {@code codePoint} is not a valid code point
     * @since 2.6.0
     */
    public FontName resolve(FontName family, FontFace face, int codePoint) {
        Objects.requireNonNull(face, "face");
        if (!Character.isValidCodePoint(codePoint)) {
            throw new IllegalArgumentException("Not a Unicode code point: " + codePoint);
        }
        FontName primary = FontLibrary.resolveFamily(family);
        List<FontName> chain = chains.get(primary);
        return chain == null ? primary : resolve(primary, chain, face, codePoint);
    }

    /**
     * Cuts {@code text} into runs that are each drawn in one family.
     *
     * <p>Each code point goes to the family {@link #resolve(FontName, FontFace, int)} names
     * for it, with one exception that keeps a run together: a space separator, a combining
     * mark (variation selectors among them), or a format character (a zero-width joiner, a
     * bidi control) stays in the run before it when that run's family covers it. Such
     * characters opening the text join its first run on the same condition. Text made of
     * nothing else is cut by the plain rule. So {@code "Latin العربية"} is two runs, not three,
     * and a base letter is never drawn in one font and its accent in another while the
     * base's font has the accent.</p>
     *
     * <p>Indexes are UTF-16 indexes into {@code text}; a surrogate pair is never cut.
     * Adjacent runs always name different families.</p>
     *
     * @param family the text's family; {@code null} and {@code DEFAULT} mean {@code HELVETICA}
     * @param face the face the text is set in
     * @param text the text to cut
     * @return the runs, in order, covering the whole text; empty for empty text; a single
     *         run in the text's own family, with no coverage asked, when it has no chain
     * @throws NullPointerException if {@code face} or {@code text} is {@code null}
     * @since 2.6.0
     */
    public List<Segment> split(FontName family, FontFace face, CharSequence text) {
        Objects.requireNonNull(face, "face");
        Objects.requireNonNull(text, "text");
        if (text.length() == 0) {
            return List.of();
        }
        FontName primary = FontLibrary.resolveFamily(family);
        List<FontName> chain = chains.get(primary);
        if (chain == null) {
            return List.of(new Segment(0, text.length(), primary));
        }
        List<Segment> segments = split(primary, chain, face, text, true);
        return segments.isEmpty() ? split(primary, chain, face, text, false) : segments;
    }

    /**
     * Coverage answers currently memoized; for tests of the cap.
     */
    int memoSize() {
        return memo.size();
    }

    private List<Segment> split(FontName primary,
                                List<FontName> chain,
                                FontFace face,
                                CharSequence text,
                                boolean sticky) {
        List<Segment> segments = new ArrayList<>();
        FontName current = null;
        int start = 0;
        int index = 0;
        int length = text.length();
        while (index < length) {
            int codePoint = Character.codePointAt(text, index);
            int next = index + Character.charCount(codePoint);
            if (sticky && isSticky(codePoint) && (current == null || covers(current, face, codePoint))) {
                index = next;
                continue;
            }
            FontName chosen = resolve(primary, chain, face, codePoint);
            if (current == null) {
                start = leadingRuns(primary, chain, face, text, index, chosen, segments);
                current = chosen;
            } else if (!chosen.equals(current)) {
                segments.add(new Segment(start, index, current));
                start = index;
                current = chosen;
            }
            index = next;
        }
        if (current != null) {
            segments.add(new Segment(start, length, current));
        }
        return Collections.unmodifiableList(segments);
    }

    /**
     * Places the sticky characters that open the text, before its first run in
     * {@code first}: each joins that run when {@code first} covers it and is resolved by
     * the plain rule otherwise. Adds every run that does not end in {@code first} and
     * returns where the run in {@code first} starts.
     */
    private int leadingRuns(FontName primary,
                            List<FontName> chain,
                            FontFace face,
                            CharSequence text,
                            int end,
                            FontName first,
                            List<Segment> segments) {
        FontName runFamily = null;
        int runStart = 0;
        int index = 0;
        while (index < end) {
            int codePoint = Character.codePointAt(text, index);
            FontName family = covers(first, face, codePoint) ? first : resolve(primary, chain, face, codePoint);
            if (runFamily == null) {
                runFamily = family;
            } else if (!family.equals(runFamily)) {
                segments.add(new Segment(runStart, index, runFamily));
                runStart = index;
                runFamily = family;
            }
            index += Character.charCount(codePoint);
        }
        if (runFamily == null || runFamily.equals(first)) {
            return runStart;
        }
        segments.add(new Segment(runStart, end, runFamily));
        return end;
    }

    private FontName resolve(FontName primary, List<FontName> chain, FontFace face, int codePoint) {
        if (covers(primary, face, codePoint)) {
            return primary;
        }
        for (FontName fallback : chain) {
            if (covers(fallback, face, codePoint)) {
                return fallback;
            }
        }
        return primary;
    }

    private boolean covers(FontName family, FontFace face, int codePoint) {
        long key = ((long) familyIndex.get(family) << FAMILY_SHIFT)
                | ((long) face.ordinal() << FACE_SHIFT)
                | codePoint;
        Boolean known = memo.get(key);
        if (known != null) {
            return known;
        }
        boolean answer = coverage.covers(family, face, codePoint);
        // Start over rather than evict: a few entries past the cap under contention are
        // cleared by the next check, and the answers are cheap to ask again.
        if (memo.size() >= memoCap) {
            memo.clear();
        }
        memo.put(key, answer);
        return answer;
    }

    static boolean isSticky(int codePoint) {
        switch (Character.getType(codePoint)) {
            case Character.SPACE_SEPARATOR:
            case Character.NON_SPACING_MARK:
            case Character.ENCLOSING_MARK:
            case Character.COMBINING_SPACING_MARK:
            case Character.FORMAT:
                return true;
            default:
                return false;
        }
    }

    /**
     * Returns {@code chain} as a resolver uses it: each member resolved through
     * {@link FontLibrary#resolveFamily(FontName)}, duplicates and {@code family} itself
     * removed, order kept.
     */
    static List<FontName> normalizeChain(FontName family, List<FontName> chain) {
        Objects.requireNonNull(chain, "chain");
        FontName self = FontLibrary.resolveFamily(family);
        Set<FontName> members = new LinkedHashSet<>();
        for (FontName member : chain) {
            FontName resolved = FontLibrary.resolveFamily(Objects.requireNonNull(member, "chain member"));
            if (!resolved.equals(self)) {
                members.add(resolved);
            }
        }
        return List.copyOf(members);
    }

    /**
     * A run of text drawn in one family.
     *
     * @param start UTF-16 index of the run's first char, inclusive
     * @param end UTF-16 index after the run's last char, exclusive
     * @param family the family that draws the run
     * @since 2.6.0
     */
    @Beta
    public record Segment(int start, int end, FontName family) {
        /**
         * Creates a validated run.
         *
         * @throws IllegalArgumentException if {@code start} is negative or {@code end}
         *         is not after it
         * @throws NullPointerException if {@code family} is {@code null}
         */
        public Segment {
            Objects.requireNonNull(family, "family");
            if (start < 0 || end <= start) {
                throw new IllegalArgumentException("Empty or negative segment [" + start + ", " + end + ")");
            }
        }
    }
}
