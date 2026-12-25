package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.font.FontFamilyDefinition.FontBinarySource;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The binary fonts one render library has loaded into its PDF document, one per font file.
 *
 * <p>Every style and every family that names a file gets the same font, so the file is embedded
 * once: a family with only a regular file draws its bold and italic text with the font its
 * regular text uses. A font belongs to the document it was loaded into, so each render library
 * holds an instance of its own.</p>
 *
 * <p>Two sources are the same file when both the sources and their descriptions are equal, so one
 * file named by a relative and by an absolute path is loaded twice. By the description alone, a
 * class-path resource and a file with the same path would be one font; by the source alone, so
 * would two Windows paths that differ only in letter case, which {@link PdfFontLoader} keeps
 * apart. The parsed program is no key either: the loader may drop it between two loads, and the
 * fonts in a document would then depend on what other threads render.</p>
 */
final class PdfDocumentFonts {

    private final PDDocument document;
    private final Map<FontFile, PDType0Font> loaded = new HashMap<>();

    PdfDocumentFonts(PDDocument document) {
        this.document = Objects.requireNonNull(document, "document");
    }

    /**
     * Returns the document's font for a file, loading it on the first request. Threads that ask
     * for one file at the same time get one font. A load that throws stores nothing, so the
     * next request tries again.
     *
     * @param source the font file
     * @return the font owned by the document
     * @throws IOException if the source has to be opened and cannot be opened or closed
     */
    synchronized PDType0Font load(FontBinarySource source) throws IOException {
        FontFile file = new FontFile(source, source.description());
        PDType0Font font = loaded.get(file);
        if (font == null) {
            font = PdfFontLoader.loadFont(document, source);
            loaded.put(file, font);
        }
        return font;
    }

    private record FontFile(FontBinarySource source, String description) {
    }
}
