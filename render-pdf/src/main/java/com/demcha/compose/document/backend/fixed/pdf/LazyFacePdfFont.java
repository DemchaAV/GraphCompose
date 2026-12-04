package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.engine.render.pdf.PdfFont;
import org.apache.pdfbox.pdmodel.font.PDFont;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * A binary font family whose bold, italic and bold-italic faces are loaded the
 * first time a style selects them, rather than when the family is resolved.
 *
 * <p>A document drawn only in the regular face therefore loads no other face. The
 * regular face is loaded eagerly: it is the one every style falls back to, and
 * the one underline and strikethrough are set in.</p>
 *
 * <p>Every face is reached through its accessor &mdash;
 * {@link PdfFont#fontType} and every metric call select the face through
 * {@link #bold()}, {@link #italic()} and {@link #boldItalic()} &mdash; so the
 * placeholders handed to the superclass are never returned.</p>
 *
 * <p>A face that loads is loaded once per instance, also when two threads ask
 * for it at the same time. A load that throws stores nothing, so the next
 * request for that face tries again and throws again.</p>
 */
final class LazyFacePdfFont extends PdfFont {

    private final Face bold;
    private final Face italic;
    private final Face boldItalic;

    /**
     * Creates a family from its loaded regular face and the loaders of the others.
     *
     * @param regular    the regular face, already loaded
     * @param bold       loads the bold face
     * @param italic     loads the italic face
     * @param boldItalic loads the bold-italic face
     */
    LazyFacePdfFont(PDFont regular,
                    Supplier<? extends PDFont> bold,
                    Supplier<? extends PDFont> italic,
                    Supplier<? extends PDFont> boldItalic) {
        super(regular, regular, regular, regular);
        this.bold = new Face(bold);
        this.italic = new Face(italic);
        this.boldItalic = new Face(boldItalic);
    }

    @Override
    public PDFont bold() {
        return bold.get();
    }

    @Override
    public PDFont italic() {
        return italic.get();
    }

    @Override
    public PDFont boldItalic() {
        return boldItalic.get();
    }

    /** One face, loaded on the first {@link #get()} and kept. */
    private static final class Face {
        private final Supplier<? extends PDFont> loader;
        private volatile PDFont loaded;

        private Face(Supplier<? extends PDFont> loader) {
            this.loader = Objects.requireNonNull(loader, "loader");
        }

        private PDFont get() {
            PDFont face = loaded;
            if (face == null) {
                synchronized (this) {
                    face = loaded;
                    if (face == null) {
                        face = Objects.requireNonNull(loader.get(), "loaded face");
                        loaded = face;
                    }
                }
            }
            return face;
        }
    }
}
