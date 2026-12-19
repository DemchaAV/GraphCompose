package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.font.FontFamilyDefinition.FontBinarySource;
import lombok.extern.slf4j.Slf4j;
import org.apache.fontbox.ttf.GlyphTable;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.fontbox.ttf.model.GsubData;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
final class PdfFontLoader {

    /**
     * Maximum number of parsed font programs kept in {@link #PARSED_FONT_CACHE}.
     * Real documents almost never use more than a handful of fonts; the cap
     * keeps a process that loads many distinct faces from accumulating parsed
     * programs, while leaving generous headroom for showcase examples.
     */
    static final int MAX_TTF_CACHE_ENTRIES = 32;

    /**
     * Maximum number of entries in {@link #RAW_FONT_CACHE} and in the font cache
     * of each {@link PdfFontContext}.
     *
     * <p>A single thread touches every distinct bundled face when it measures or
     * previews every family, and the bundled catalog fits under this bound with
     * room to spare, so a workload of bundled faces never evicts anything. The
     * bounds bite only once a process loads faces from many distinct custom
     * sources, such as one font file per tenant.</p>
     */
    static final int MAX_FONT_SOURCES = 256;

    /**
     * Font program bytes by source description, shared by every thread. An
     * access-order LRU capped at {@link #MAX_FONT_SOURCES}, read only when a face
     * has to be parsed: the first time, and again after {@link #PARSED_FONT_CACHE}
     * let it go.
     *
     * <p>Evicting an entry touches no face already in use: parsing copies the
     * bytes into the parsed face. The next parse of an evicted source reads it
     * again, so a source is expected to keep its content for as long as it keeps
     * its description.</p>
     */
    static final Map<String, byte[]> RAW_FONT_CACHE = Collections.synchronizedMap(
            new LinkedHashMap<String, byte[]>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
                    return size() > MAX_FONT_SOURCES;
                }
            });

    /**
     * The one script whose {@code GSUB} substitutions are decoration rather than
     * spelling. Everything else — the Indic scripts PDFBox shapes, above all — needs
     * its substitutions to render at all, and keeps them.
     */
    private static final String DECORATIVE_SUBSTITUTION_SCRIPT = "latn";

    /**
     * Parsed font programs by source description, shared by every thread. An
     * access-order LRU capped at {@link #MAX_TTF_CACHE_ENTRIES}.
     *
     * <p>A parsed program holds a full copy of the font's bytes and every table
     * read out of them, several times the size of the font file; for a CJK face,
     * megabytes. Kept per thread, as it once was, that cost was paid again by
     * every thread that ever loaded the face and stayed reachable for as long as
     * the thread lived. Shared, it is paid once per face.</p>
     *
     * <p>A parsed program is safe to share because, on the paths this backend
     * takes, nothing in it changes once it is published here (fontbox 3.0.8):</p>
     * <ul>
     *   <li>The parser reads every table it keeps (one listed past the end of the
     *       file is dropped), so the typed table getters hand out tables
     *       already read, and their contents &mdash; metrics, both directions of the
     *       character map, the substitution data &mdash; are never written again. The
     *       reads that still move the program's stream ({@code getTableBytes}, for the
     *       subsetter) hold the program's own lock, and {@code getOriginalData} opens
     *       a new stream on every call.</li>
     *   <li>What fontbox would otherwise write on first use where another thread
     *       reads it without a lock &mdash; the units per em, and the cache of
     *       loaded glyphs &mdash; is dealt with before publication by
     *       {@link #settleLazyState}, and a program it cannot settle is not
     *       published; the PostScript-name map it keeps behind a lock of its own.</li>
     *   <li>The substitution table's lookup caches are written only through the
     *       substituting character map PDFBox builds for vertical text
     *       ({@code PDType0Font.loadVertical}), which this backend never calls;
     *       substitution data handed to shaping is read-only.</li>
     *   <li>Saving a document subsets its fonts and closes their program, here the
     *       shared one; closing a program parsed from memory releases nothing
     *       (fontbox's {@code RandomAccessReadDataStream.close()} is empty), as it
     *       already had to be when each thread reused its own program across
     *       renders.</li>
     *   <li>The one change this loader makes to the answers a program gives, switching
     *       a face's substitutions off ({@link #keepLatinTextSpelled}), happens before
     *       publication.</li>
     * </ul>
     *
     * <p>What is not safe to share is a {@link PDType0Font}: each document, and each
     * thread's measurement context, makes its own over the shared program.</p>
     *
     * <p>Evicting an entry takes nothing from a font already loaded: the font keeps
     * its program. The next load of an evicted face parses it again, so a program is
     * shared by every thread only while its face stays among the most recently used;
     * a thread's measurement fonts keep the program they were loaded over.</p>
     */
    static final Map<String, TrueTypeFont> PARSED_FONT_CACHE = Collections.synchronizedMap(
            new LinkedHashMap<String, TrueTypeFont>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, TrueTypeFont> eldest) {
                    return size() > MAX_TTF_CACHE_ENTRIES;
                }
            });

    /**
     * Locks that let one thread parse a face while the others needing the same face
     * wait for its result, chosen by the hash of the source description. Without
     * them, threads that start rendering together would each parse, and briefly
     * hold, their own copy of a face that is about to be shared.
     *
     * <p>A lock is held while the source is read and parsed, so a face that hashes
     * to the same lock as one being loaded waits for that load as well, however slow
     * its source is to read; only a face's first load, or its first after eviction,
     * takes a lock at all.</p>
     */
    private static final Object[] PARSE_LOCKS = new Object[64];

    static {
        for (int i = 0; i < PARSE_LOCKS.length; i++) {
            PARSE_LOCKS[i] = new Object();
        }
    }

    /**
     * Each thread's measurement context, held weakly.
     *
     * <p>Every measurement font a session holds keeps its context reachable (see
     * {@link PdfFontContext}), so a thread reuses its context for as long as any
     * session uses one of its fonts, and between renders until a collection finds
     * no session using it. A thread that stays alive with no session using its
     * context keeps only this reference: retained font memory follows the sessions
     * in use, not the number of threads that ever measured text.</p>
     */
    static final ThreadLocal<WeakReference<PdfFontContext>> MEASUREMENT_CONTEXT = new ThreadLocal<>();

    private PdfFontLoader() {
    }

    /**
     * Loads a binary font and embeds a fresh subset into {@code document}. Used by
     * the render path, where the font program is written when the document is
     * saved.
     *
     * @param document the document that owns the font
     * @param source   the face to load; opened only when neither the parsed-font
     *                 nor the raw-byte cache holds it
     * @return a font owned by {@code document}
     * @throws IOException if the source has to be opened and cannot be opened or
     *                     closed
     */
    static PDType0Font loadFont(PDDocument document, FontBinarySource source) throws IOException {
        TrueTypeFont ttf = resolveTrueTypeFont(source);
        try {
            return PDType0Font.load(document, ttf, true);
        } catch (IOException e) {
            log.error("Unable to load font from {}", source.description(), e);
            throw new RuntimeException(e);
        }
    }

    /**
     * Loads a binary font for the <b>measurement</b> pipeline.
     *
     * <p>Unlike {@link #loadFont(PDDocument, FontBinarySource)} — which embeds a
     * fresh subset into the saved render document on every render — this returns a
     * {@link PDType0Font} cached in the current thread's {@link PdfFontContext}, a
     * reusable, never-saved measurement document. Width, vertical-metric and
     * glyph-coverage answers are derived from the parsed {@link TrueTypeFont} and are
     * therefore byte-identical to the render font, so layout geometry is unchanged;
     * the only difference is that the embed cost is paid once per context for each
     * face it keeps cached, instead of once per {@code DocumentSession}.</p>
     *
     * @param source the face to load; its description is the cache key, and it is
     *               opened only when the measurement-font, parsed-font and
     *               raw-byte caches all miss
     * @return a reusable measurement font for the current thread
     * @throws IOException if the source has to be opened and cannot be opened or
     *                     closed
     */
    static PDType0Font loadMeasurementFont(FontBinarySource source) throws IOException {
        String sourceDescription = source.description();
        PdfFontContext context = measurementContext();
        PDType0Font cached = context.fonts.get(sourceDescription);
        if (cached != null) {
            return cached;
        }

        TrueTypeFont ttf = resolveTrueTypeFont(source);
        try {
            PDType0Font measurementFont = PDType0Font.load(context, ttf, true);
            context.fonts.put(sourceDescription, measurementFont);
            return measurementFont;
        } catch (IOException e) {
            log.error("Unable to load measurement font from {}", sourceDescription, e);
            throw new RuntimeException(e);
        }
    }

    /**
     * Returns the current thread's measurement context, making a new one when the
     * thread has none or a collection has reclaimed it.
     */
    private static PdfFontContext measurementContext() {
        WeakReference<PdfFontContext> reference = MEASUREMENT_CONTEXT.get();
        PdfFontContext context = reference == null ? null : reference.get();
        if (context == null) {
            context = new PdfFontContext();
            MEASUREMENT_CONTEXT.set(new WeakReference<>(context));
        }
        return context;
    }

    /**
     * Resolves the parsed {@link TrueTypeFont} for a source, reusing the shared
     * parsed-font and raw byte caches. Shared by the render and measurement load
     * paths so both observe identical font programs.
     *
     * <p>Both caches are asked before the source is opened, so a face either cache
     * holds costs no stream (for a bundled face, a jar entry that would otherwise
     * be opened and closed unread). A face is parsed by one thread at a time: a
     * thread that finds another parsing it waits and takes that thread's result.</p>
     *
     * <p>A face whose program cannot be parsed, or cannot be settled for sharing,
     * throws {@link RuntimeException} around the {@link IOException} (an unchecked
     * failure comes out as it is) and leaves nothing in {@link #PARSED_FONT_CACHE}; the
     * next load parses it again, from the raw bytes while they stay cached.</p>
     */
    static TrueTypeFont resolveTrueTypeFont(FontBinarySource source) throws IOException {
        String sourceDescription = source.description();
        TrueTypeFont cached = PARSED_FONT_CACHE.get(sourceDescription);
        if (cached != null) {
            return cached;
        }
        synchronized (PARSE_LOCKS[Math.floorMod(sourceDescription.hashCode(), PARSE_LOCKS.length)]) {
            cached = PARSED_FONT_CACHE.get(sourceDescription);
            if (cached != null) {
                return cached;
            }
            byte[] bytes = rawFontBytes(source, sourceDescription);
            TrueTypeFont parsed;
            try {
                parsed = parseForSharing(bytes, sourceDescription);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
            PARSED_FONT_CACHE.put(sourceDescription, parsed);
            return parsed;
        }
    }

    /**
     * Parses a face and settles the program, so that what is returned may be shared.
     * A program that fails on the way is closed and never returned.
     *
     * @throws IOException if the face cannot be parsed, or its program cannot be
     *                     settled
     */
    private static TrueTypeFont parseForSharing(byte[] bytes, String sourceDescription) throws IOException {
        TrueTypeFont parsed = new TTFParser().parse(new RandomAccessReadBuffer(bytes));
        try {
            settleLazyState(parsed);
            keepLatinTextSpelled(parsed, sourceDescription);
            return parsed;
        } catch (IOException | RuntimeException e) {
            try {
                parsed.close();
            } catch (IOException closing) {
                e.addSuppressed(closing);
            }
            throw e;
        }
    }

    /**
     * Returns the cached bytes of a source, opening and reading it only on a miss.
     * The read happens outside the map's lock; the only caller holds the parse lock
     * of the source, so one source is not read by two threads at once.
     *
     * <p>A source that cannot be opened or closed throws {@link IOException}, which
     * the font factory reports against the family; one that opens but cannot be
     * read throws {@link RuntimeException}, as a font program that cannot be
     * parsed does.</p>
     *
     * @throws IOException if the source cannot be opened or closed
     */
    private static byte[] rawFontBytes(FontBinarySource source, String sourceDescription) throws IOException {
        byte[] cached = RAW_FONT_CACHE.get(sourceDescription);
        if (cached != null) {
            return cached;
        }
        byte[] read;
        try (InputStream stream = source.openStream()) {
            try {
                read = stream.readAllBytes();
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }
        byte[] stored = RAW_FONT_CACHE.putIfAbsent(sourceDescription, read);
        return stored != null ? stored : read;
    }

    /**
     * Stops a Latin face from being drawn as ligatures, so the page says the letters
     * the author wrote.
     *
     * <p>PDFBox runs a font's {@code GSUB} substitutions itself: the moment a
     * {@link PDType0Font} that carries them is made current on a content stream, every
     * string shown through it is rewritten from characters into glyph identifiers, and
     * {@code ti}, {@code tf} and {@code ft} become one glyph each in most of the
     * bundled families. Nothing then records what that glyph <em>meant</em>. The
     * {@code ToUnicode} map a subset font carries is built by reading the font's
     * character map backwards, and a ligature is reachable from no character at all —
     * so the entry is simply absent, and a reader extracting the page loses both
     * letters: {@code Platform} comes back as {@code Pla orm}. It is invisible on
     * screen and fatal everywhere the text layer is what is actually read — search,
     * copy-and-paste, a screen reader, an applicant tracking system parsing a CV.</p>
     *
     * <p>The substitution was never the engine's decision. Layout measures a string
     * with {@code getStringWidth}, which knows nothing of ligatures, so a line drawn
     * with them is a little narrower than the box measured for it; the DOCX and PPTX
     * backends do not substitute either. Turning it off is what makes the PDF draw the
     * text this engine actually laid out, and it is the whole fix: with no
     * substitution the glyphs come from the character map, and the map back to
     * Unicode is complete by construction.</p>
     *
     * <p>What is silenced for a Latin face is the whole of its {@code GSUB}, not the
     * ligature features alone: PDFBox applies {@code ccmp}, {@code liga} and
     * {@code clig} together and offers no way to keep one without the others. In the
     * bundled families that costs nothing — their Latin {@code ccmp} leaves both
     * decomposed combining sequences and precomposed letters drawn exactly as before,
     * and only the ligature pairs change.</p>
     *
     * <p>Only Latin is silenced. PDFBox also shapes Devanagari, Bengali and Gujarati
     * through the same mechanism, and there the substitutions are how the script
     * renders rather than a flourish on top of it — a face whose active script is one
     * of those keeps them.</p>
     *
     * <p>A face whose substitutions cannot be read has them switched off too, whatever
     * its script. PDFBox asks for them when it loads the face and would fail the load;
     * and fontbox would read the table again on every request, from the stream the
     * program's threads share. Switched off, the table is not asked for again, and the
     * face draws each character with the glyph its character map names. With fontbox
     * 3.0.8 no face gets here: a substitution table listed past the end of the file is
     * dropped as if the face had none, and one that fails to read fails the parse.</p>
     *
     * @param ttf               a freshly parsed face
     * @param sourceDescription the face's identity, for logging
     */
    private static void keepLatinTextSpelled(TrueTypeFont ttf, String sourceDescription) {
        try {
            GsubData substitutions = ttf.getGsubData();
            if (substitutions != GsubData.NO_DATA_FOUND
                    && DECORATIVE_SUBSTITUTION_SCRIPT.equals(substitutions.getActiveScriptName())) {
                ttf.setEnableGsub(false);
            }
        } catch (IOException e) {
            ttf.setEnableGsub(false);
            log.warn("Unable to read the substitution table of {}; its text is drawn without substitutions",
                    sourceDescription, e);
        }
    }

    /**
     * Settles, before a program is shared, what fontbox would otherwise write into it
     * on first use without a lock, so that no thread writes to a published program.
     *
     * <p>The units per em is a value the program caches in a plain field on first
     * use; working it out here means no thread writes it after publication, though
     * any thread would write the same value. (The glyph count is already filled
     * while parsing.)</p>
     *
     * <p>The glyph table caches up to a hundred loaded glyphs of a face with fewer
     * than 5000: it fills the cache under a lock but reads it without one, so a glyph
     * one thread loads can be seen half-built by another. Glyph outlines are read
     * from a shared program &mdash; the DOCX backend reads the ink bounds of the
     * glyphs it sets, and PDFBox's font descriptor reads {@code H} and {@code x} for a
     * face whose {@code OS/2} table predates cap and x heights &mdash; so the cache is
     * switched off, as fontbox already leaves it for larger faces: every load then
     * builds the glyph under the lock and hands it to its caller alone. It goes first,
     * so no later step can fail with the cache still on.</p>
     *
     * <p>Nothing here changes an answer the program gives: the units per em is the
     * value fontbox would have worked out, and a glyph loaded again is the same
     * glyph.</p>
     *
     * @param ttf a freshly parsed face, not yet published
     * @throws IOException if the {@code glyf} or {@code head} table cannot be read; the
     *                     program must then not be shared. With fontbox 3.0.8 the parse
     *                     has already read both
     */
    private static void settleLazyState(TrueTypeFont ttf) throws IOException {
        GlyphTable glyphs = ttf.getGlyph();
        if (glyphs != null) {
            glyphs.setGlyphs(null);
        }
        ttf.getUnitsPerEm();
    }
}
