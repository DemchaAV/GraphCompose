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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
final class PdfFontLoader {

    /**
     * Maximum number of parsed TrueType font instances kept in the per-thread
     * cache. Real documents almost never use more than a handful of fonts;
     * the cap protects long-lived servlet/worker threads from unbounded
     * accumulation while leaving generous headroom for showcase examples.
     */
    private static final int MAX_TTF_CACHE_ENTRIES = 32;

    /**
     * Maximum number of entries in {@link #RAW_FONT_CACHE} and in each thread's
     * {@link #THREAD_LOCAL_MEASUREMENT_FONT_CACHE}.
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
     * access-order LRU capped at {@link #MAX_FONT_SOURCES}, read only when a
     * thread has to parse a face it does not hold.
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
     * Per-thread access-order LRU. ThreadLocal already confines the map to one
     * thread, so we do not need an external synchronization wrapper. The cap
     * + eldest-eviction prevents the accumulation observed when a single
     * worker thread renders documents that pull from many font families over
     * its lifetime.
     */
    private static final ThreadLocal<Map<String, TrueTypeFont>> THREAD_LOCAL_TTF_CACHE = ThreadLocal
            .withInitial(() -> new LinkedHashMap<String, TrueTypeFont>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, TrueTypeFont> eldest) {
                    return size() > MAX_TTF_CACHE_ENTRIES;
                }
            });

    /**
     * Per-thread, never-saved document that owns measurement-only embedded fonts.
     *
     * <p>The layout pipeline reads glyph widths, vertical metrics and glyph
     * coverage from a real {@link PDType0Font}. Those answers are derived from the
     * parsed {@link TrueTypeFont} (advance widths, descriptor tables, cmap) and do
     * not depend on which document owns the font, so a single reusable owner per
     * thread produces byte-identical metrics to the per-render embed. The document
     * is never saved, so the deferred subset build never runs.</p>
     *
     * <p>Loading a subset-embedded font stores nothing in the document — a font
     * joins the document's subset set only when a content stream of that document
     * selects it, and nothing draws into this one — so the document does not grow
     * with the faces loaded into it. It is never closed: every measurement font
     * references it, including fonts a session still holds after they left
     * {@link #THREAD_LOCAL_MEASUREMENT_FONT_CACHE}. It lives in memory only, so
     * staying open holds no file or scratch handle.</p>
     */
    static final ThreadLocal<PDDocument> THREAD_LOCAL_MEASUREMENT_DOCUMENT =
            ThreadLocal.withInitial(PDDocument::new);

    /**
     * Per-thread cache of measurement-only fonts keyed by source description,
     * loaded into {@link #THREAD_LOCAL_MEASUREMENT_DOCUMENT}. An access-order LRU
     * capped at {@link #MAX_FONT_SOURCES}, so the faces a thread keeps using stay
     * cached while a stream of one-off custom faces passes through.
     *
     * <p>Evicting an entry takes no font away from anyone. A session keeps the
     * fonts its font library was handed for as long as it lives and goes on
     * measuring with them; an evicted font is reclaimed once no session holds it.
     * The next load of an evicted face makes a new font, which the document does
     * not retain either.</p>
     */
    static final ThreadLocal<Map<String, PDType0Font>> THREAD_LOCAL_MEASUREMENT_FONT_CACHE = ThreadLocal
            .withInitial(() -> new LinkedHashMap<String, PDType0Font>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, PDType0Font> eldest) {
                    return size() > MAX_FONT_SOURCES;
                }
            });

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
     * per-thread cached {@link PDType0Font} bound to a reusable, never-saved
     * measurement document. Width, vertical-metric and glyph-coverage answers are
     * derived from the parsed {@link TrueTypeFont} and are therefore byte-identical
     * to the render font, so layout geometry is unchanged; the only difference is
     * that the embed cost is paid once per thread for each face it keeps cached,
     * instead of once per {@code DocumentSession}.</p>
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
        Map<String, PDType0Font> measurementFonts = THREAD_LOCAL_MEASUREMENT_FONT_CACHE.get();
        PDType0Font cached = measurementFonts.get(sourceDescription);
        if (cached != null) {
            return cached;
        }

        TrueTypeFont ttf = resolveTrueTypeFont(source);
        try {
            PDType0Font measurementFont = PDType0Font.load(THREAD_LOCAL_MEASUREMENT_DOCUMENT.get(), ttf, true);
            measurementFonts.put(sourceDescription, measurementFont);
            return measurementFont;
        } catch (IOException e) {
            log.error("Unable to load measurement font from {}", sourceDescription, e);
            throw new RuntimeException(e);
        }
    }

    /**
     * Resolves the parsed {@link TrueTypeFont} for a source, reusing the per-thread
     * parsed-font cache and the shared raw byte cache. Shared by the render and
     * measurement load paths so both observe identical font programs.
     *
     * <p>Both caches are asked before the source is opened, so a face either cache
     * holds costs no stream (for a bundled face, a jar entry that would otherwise
     * be opened and closed unread).</p>
     */
    private static TrueTypeFont resolveTrueTypeFont(FontBinarySource source) throws IOException {
        String sourceDescription = source.description();
        Map<String, TrueTypeFont> parsedFonts = THREAD_LOCAL_TTF_CACHE.get();
        TrueTypeFont cached = parsedFonts.get(sourceDescription);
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
        parsedFonts.put(sourceDescription, parsed);
        return parsed;
    }

    /**
     * Returns the cached bytes of a source, opening and reading it only on a miss.
     * The read happens outside the map's lock; when two threads race on one
     * source, the first array stored wins and both parse from it.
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
