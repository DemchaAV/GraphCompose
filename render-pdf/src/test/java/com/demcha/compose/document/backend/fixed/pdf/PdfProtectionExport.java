package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.MultiSectionDocument;
import com.demcha.compose.document.backend.fixed.FixedLayoutRenderContext;
import com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.Protection;
import com.demcha.compose.document.node.TextDirection;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentLetterSpacing;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.font.FontName;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * One open document that can be exported along one path, with a protection set in each of the
 * places the path has: the session or the first section, the second section, the backend.
 */
final class PdfProtectionExport implements AutoCloseable {

    private final ExportPath path;
    private final Path defaultFile;
    private final Path otherFile;
    private final PdfFixedLayoutBackend backend;
    private final DocumentSession session;
    private final MultiSectionDocument document;

    PdfProtectionExport(Path folder, ExportPath path, Text text,
                        Protection first, Protection later, Protection onBackend) {
        this.path = path;
        defaultFile = folder.resolve("default.pdf");
        otherFile = folder.resolve("other.pdf");
        backend = PdfFixedLayoutBackend.builder()
                .protect(onBackend == null ? null : onBackend.forBackend())
                .build();
        session = session(text, first);
        document = path.kind.combinesSections
                ? GraphCompose.documents(defaultFile).section(session).section(session(text, later)).create()
                : null;
    }

    private DocumentSession session(Text text, Protection protection) {
        DocumentSession created = GraphCompose.document(defaultFile)
                .pageSize(300, 120)
                .margin(DocumentInsets.of(20))
                .create();
        if (protection != null) {
            created.protect(protection.forSession());
        }
        return text.author(created);
    }

    /** Exports the document. The files are removed first, so one left from before is never read. */
    byte[] write() throws Exception {
        Files.deleteIfExists(defaultFile);
        Files.deleteIfExists(otherFile);
        return path.writer.write(this);
    }

    @Override
    public void close() {
        if (document != null) {
            document.close();
        } else {
            session.close();
        }
    }

    /** Who builds the backend, and who hands it the document. */
    enum Kind {
        /** The session builds the backend from its own settings. */
        SESSION(false, false),
        /** The caller builds the backend, the session renders through it. */
        RENDER(true, false),
        /** The caller builds the backend and calls it with the session's layout. */
        BACKEND_ALONE(true, false),
        /** Two sections in one file, through the document's own backend. */
        DOCUMENTS(false, true),
        /** Two sections in one file, through a backend the caller built. */
        DOCUMENTS_WITH_BACKEND(true, true);

        final boolean takesBackend;
        final boolean combinesSections;

        Kind(boolean takesBackend, boolean combinesSections) {
            this.takesBackend = takesBackend;
            this.combinesSections = combinesSections;
        }
    }

    enum ExportPath {
        TO_PDF_BYTES("session.toPdfBytes()", Kind.SESSION, export -> export.session.toPdfBytes()),
        WRITE_PDF("session.writePdf(stream)", Kind.SESSION,
                export -> streamed(stream -> export.session.writePdf(stream))),
        BUILD_PDF("session.buildPdf()", Kind.SESSION, export -> {
            export.session.buildPdf();
            return Files.readAllBytes(export.defaultFile);
        }),
        BUILD_PDF_TO_FILE("session.buildPdf(file)", Kind.SESSION, export -> {
            export.session.buildPdf(export.otherFile);
            return Files.readAllBytes(export.otherFile);
        }),

        RENDER_TO_BYTES("session.render(backend, null)", Kind.RENDER,
                export -> export.session.render(export.backend, null)),
        RENDER_TO_DEFAULT_FILE("session.render(backend)", Kind.RENDER,
                export -> alsoInFile(export.session.render(export.backend), export.defaultFile)),
        RENDER_TO_FILE("session.render(backend, file)", Kind.RENDER,
                export -> alsoInFile(export.session.render(export.backend, export.otherFile), export.otherFile)),

        BACKEND_RENDER("backend.render(graph)", Kind.BACKEND_ALONE,
                export -> export.backend.render(export.session.layoutGraph(), export.context(null, null))),
        BACKEND_WRITE("backend.write(graph, stream)", Kind.BACKEND_ALONE,
                export -> streamed(stream -> export.writeThroughBackend(null, stream))),
        BACKEND_WRITE_TO_FILE("backend.write(graph, stream and file)", Kind.BACKEND_ALONE,
                export -> alsoInFile(
                        streamed(stream -> export.writeThroughBackend(export.otherFile, stream)), export.otherFile)),

        DOCUMENTS_TO_BYTES("documents().toPdfBytes()", Kind.DOCUMENTS, export -> export.document.toPdfBytes()),
        DOCUMENTS_WRITE("documents().writePdf(stream)", Kind.DOCUMENTS,
                export -> streamed(stream -> export.document.writePdf(stream))),
        DOCUMENTS_BUILD("documents().buildPdf()", Kind.DOCUMENTS, export -> {
            export.document.buildPdf();
            return Files.readAllBytes(export.defaultFile);
        }),
        DOCUMENTS_BUILD_TO_FILE("documents().buildPdf(file)", Kind.DOCUMENTS, export -> {
            export.document.buildPdf(export.otherFile);
            return Files.readAllBytes(export.otherFile);
        }),

        DOCUMENTS_BACKEND_TO_BYTES("documents().toPdfBytes(backend)", Kind.DOCUMENTS_WITH_BACKEND,
                export -> export.document.toPdfBytes(export.backend)),
        DOCUMENTS_BACKEND_WRITE("documents().writePdf(backend, stream)", Kind.DOCUMENTS_WITH_BACKEND,
                export -> streamed(stream -> export.document.writePdf(export.backend, stream))),

        TO_IMAGES("session.toImages(dpi)", Kind.SESSION, true, export -> pixels(export.session.toImages(72))),
        BACKEND_TO_IMAGES("backend.renderToImages(graph)", Kind.BACKEND_ALONE, true,
                export -> pixels(export.backend.renderToImages(
                        export.session.layoutGraph(), export.context(null, null), 72, false, -1)));

        final String label;
        final Kind kind;
        /** The path makes pictures, and answers with their pixels instead of a file. */
        final boolean pictures;
        private final Writer writer;

        ExportPath(String label, Kind kind, Writer writer) {
            this(label, kind, false, writer);
        }

        ExportPath(String label, Kind kind, boolean pictures, Writer writer) {
            this.label = label;
            this.kind = kind;
            this.pictures = pictures;
            this.writer = writer;
        }

        private static byte[] streamed(StreamWriter writer) throws Exception {
            ByteArrayOutputStream stream = new ByteArrayOutputStream();
            writer.write(stream);
            return stream.toByteArray();
        }

        /** For a call that answers and writes a file as well: both have to be the same document. */
        private static byte[] alsoInFile(byte[] answered, Path file) throws IOException {
            assertThat(Arrays.equals(answered, Files.readAllBytes(file))).as("the file is what was answered").isTrue();
            return answered;
        }

        private static byte[] pixels(List<BufferedImage> pages) throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            for (BufferedImage page : pages) {
                for (int rgb : page.getRGB(0, 0, page.getWidth(), page.getHeight(), null, 0, page.getWidth())) {
                    out.writeInt(rgb);
                }
            }
            return bytes.toByteArray();
        }
    }

    private void writeThroughBackend(Path file, ByteArrayOutputStream stream) throws Exception {
        backend.write(session.layoutGraph(), context(file, stream));
    }

    private FixedLayoutRenderContext context(Path file, ByteArrayOutputStream stream) {
        return new FixedLayoutRenderContext(session.canvas(), List.of(), file, stream);
    }

    enum Text {
        PLAIN("plain text", "Quarterly report", DocumentTextStyle.DEFAULT),
        /** Saved twice: the glyph maps of shaped text are corrected between the saves. */
        ARABIC("Arabic", "مرحبا بالعالم",
                DocumentTextStyle.builder().fontName(FontName.AMIRI).size(16).build()),
        /** Saved twice: the letter-spaced font is completed between the saves. */
        LETTER_SPACED("letter-spaced", "QUARTERLY REPORT",
                LetterSpacedPdf.style(true, 10, DocumentLetterSpacing.points(1.8)));

        final String label;
        final String content;
        private final DocumentTextStyle style;

        Text(String label, String content, DocumentTextStyle style) {
            this.label = label;
            this.content = content;
            this.style = style;
        }

        private DocumentSession author(DocumentSession session) {
            session.pageFlow(page -> page.addParagraph(p -> p.text(content)
                    .direction(this == ARABIC ? TextDirection.RTL : TextDirection.LTR)
                    .textStyle(style)));
            return session;
        }
    }

    @FunctionalInterface
    private interface Writer {
        byte[] write(PdfProtectionExport export) throws Exception;
    }

    @FunctionalInterface
    private interface StreamWriter {
        void write(ByteArrayOutputStream stream) throws Exception;
    }
}
