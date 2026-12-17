package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.font.FontFamilyDefinition.FontBinarySource;
import lombok.extern.slf4j.Slf4j;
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
     * <p>A parsed program is safe to share. The parser reads every table the font
     * lists while it parses, so afterwards the table getters hand out tables that
     * are already read and never move the program's shared stream; the reads that
     * still use that stream ({@code getTableBytes}) hold the program's own lock.
     * The glyph table copies its bytes into a stream of its own and loads glyphs
     * under a lock on it, and {@code getOriginalData}, which the subsetter reads
     * glyphs through, opens a new stream over the bytes on every call. The one
     * change this loader makes to a program, switching a Latin face's substitutions
     * off, happens before the program is published here.</p>
     *
     * <p>Besides values it works out once and caches, PDFBox changes a parsed
     * program after parsing in two ways. It enables vertical substitutions for
     * {@code PDType0Font.loadVertical}, which this backend does not call. And
     * subsetting a font when its document is saved closes the font's program, here
     * the shared one; that is harmless only because closing a program parsed from
     * memory releases nothing (fontbox's {@code RandomAccessReadDataStream.close()}
     * is empty), as it already had to be when each thread reused its own program
     * across renders. PDFBox shares parsed programs between threads in the same
     * way in its own font cache.</p>
     *
     * <p>What is not safe to share is a {@link PDType0Font}: each document, and each
     * thread's measurement context, makes its own over the shared program.</p>
     *
     * <p>Evicting an entry takes nothing from a font already loaded: the font keeps
     * its program. The next load of an evicted face parses it again.</p>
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
     * to the same lock as one being loaded waits for that load as well; only a
     * face's first load, or its first after eviction, takes a lock at all.</p>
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
     */
    private static TrueTypeFont resolveTrueTypeFont(FontBinarySource source) throws IOException {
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
                parsed = new TTFParser().parse(new RandomAccessReadBuffer(bytes));
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
            keepLatinTextSpelled(parsed, sourceDescription);
            PARSED_FONT_CACHE.put(sourceDescription, parsed);
            return parsed;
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
            // A face whose substitution table cannot be read is still a usable face:
            // PDFBox will reach the same conclusion and substitute nothing.
            log.debug("Unable to read the substitution table of {}", sourceDescription, e);
        }
    }
}
