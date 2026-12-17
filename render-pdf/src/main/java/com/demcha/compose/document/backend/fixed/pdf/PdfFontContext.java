package com.demcha.compose.document.backend.fixed.pdf;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The never-saved document that owns the measurement fonts of one thread, and the
 * cache of those fonts.
 *
 * <p>The layout pipeline reads glyph widths, vertical metrics and glyph coverage
 * from a real {@link PDType0Font}. Those answers come from the parsed font program
 * and do not depend on which document owns the font, so one reusable owner gives
 * byte-identical metrics to the per-render embed. Loading a subset-embedded font
 * stores nothing in the document &mdash; a font joins a document's subset set only
 * when a content stream of that document selects it, and nothing draws into this
 * one &mdash; and the document is never saved, so the subset is never built.</p>
 *
 * <p>The context <em>is</em> the document rather than holding one. Every font loaded
 * into it references its document, so a session that holds one of these fonts
 * keeps the whole context, cache included, reachable for as long as it holds the
 * font. {@link PdfFontLoader} keeps only a weak reference to a thread's context:
 * once nothing holds a font of it, a collection reclaims it, and a
 * thread that stays alive between renders keeps nothing of it. The document is
 * never closed, since a font a session still holds may need it; it lives in
 * memory only, so it holds no file or scratch handle.</p>
 *
 * <p>Like the thread-local caches it replaces, a context is filled only by the
 * thread it belongs to.</p>
 */
final class PdfFontContext extends PDDocument {

    /**
     * Measurement fonts by source description: an access-order LRU capped at
     * {@link PdfFontLoader#MAX_FONT_SOURCES}, so the faces a thread keeps using stay
     * cached while a stream of one-off custom faces passes through.
     *
     * <p>Evicting an entry takes no font away from anyone. A session keeps the
     * fonts its font library was handed for as long as it lives and goes on
     * measuring with them; an evicted font is reclaimed once no session holds it.
     * The next load of an evicted face makes a new font, which the document does
     * not retain either.</p>
     */
    final Map<String, PDType0Font> fonts = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, PDType0Font> eldest) {
            return size() > PdfFontLoader.MAX_FONT_SOURCES;
        }
    };

    PdfFontContext() {
    }
}
