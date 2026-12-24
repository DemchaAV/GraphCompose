package com.demcha.compose.document.api;

import com.demcha.compose.document.backend.fixed.BackendProviders;
import com.demcha.compose.document.backend.fixed.FixedLayoutRenderer;
import com.demcha.compose.document.backend.fixed.SectionUnit;
import com.demcha.compose.document.backend.semantic.SemanticBackend;
import com.demcha.compose.document.backend.semantic.SemanticBackendProviders;
import com.demcha.compose.document.backend.semantic.SemanticSection;
import com.demcha.compose.document.exceptions.DocumentRenderingException;
import com.demcha.compose.document.output.DocumentDebugOptions;
import com.demcha.compose.document.output.DocumentOutputOptions;
import com.demcha.compose.document.snapshot.LayoutSnapshot;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * A single PDF assembled from several independent {@link DocumentSession}
 * sections, each with its own page size, margins, fonts, and chrome (header /
 * footer / page numbering / watermark).
 *
 * <p>The same sections also export as one editable Word document, through
 * {@link #toDocxBytes()}, {@link #writeDocx(OutputStream)}, {@link #buildDocx(Path)} or
 * any semantic backend given to {@link #export(SemanticBackend)}: each section becomes a
 * section of the Word document, with its own page, margins, and the header and footer its
 * page zones describe.</p>
 *
 * <p>The sections are concatenated <em>inside the engine</em> — there is no
 * external PDF merge — so anchors, internal links, and the bookmark outline
 * resolve across section boundaries against the combined document. This lets a
 * full-bleed cover (one page size) sit in front of a margined body (another
 * page size) with continuous, clickable navigation, which a single
 * {@link DocumentSession} cannot express because its geometry is document-wide.</p>
 *
 * <p>Per-section page numbering follows each section's own footer configuration:
 * the {@code {page}} / {@code {pages}} tokens count from that section's first
 * page, so a roman-numbered front matter can precede an arabic-numbered body.
 * Anchor names must be unique across sections; a collision keeps the last
 * section's anchor (and logs a warning). Custom font families are merged across
 * sections by name; if two sections define the same family differently, the first
 * definition wins.</p>
 *
 * <p>A PDF has one set of metadata and one protection. The metadata is that of the
 * first section that declares any. The protection is also the first one a section
 * declares, or the one set on the PDF backend you pass in when no section has any.
 * It is never weaker than what another section or that backend asks for: if it leaves
 * out or changes a password, grants a permission the other denies, or has a shorter
 * key, the PDF methods throw an {@link IllegalStateException} and write nothing. A
 * permission or key length that was not set counts with its default.</p>
 *
 * <p>This document owns its sections: {@link #close()} closes every section.
 * Build it with {@link com.demcha.compose.GraphCompose#documents()}.</p>
 *
 * <p><b>Thread-safety:</b> single-threaded, like {@link DocumentSession}.</p>
 *
 * @author Artem Demchyshyn
 * @since 1.9.0
 */
public final class MultiSectionDocument implements AutoCloseable {

    private final Path defaultOutputFile;
    private final List<DocumentSession> sections;
    private final FixedLayoutRenderer backend =
            BackendProviders.fixedLayout("pdf").create(DocumentOutputOptions.EMPTY, DocumentDebugOptions.none());
    private boolean closed;

    MultiSectionDocument(Path defaultOutputFile, List<DocumentSession> sections) {
        this.defaultOutputFile = defaultOutputFile;
        this.sections = List.copyOf(sections);
    }

    /**
     * Renders the combined multi-section document to PDF bytes with the default
     * backend.
     *
     * @return rendered PDF bytes
     * @throws IllegalStateException      if the first protection a section declares is weaker than
     *                                    another section's
     * @throws DocumentRenderingException if rendering fails
     */
    public byte[] toPdfBytes() throws DocumentRenderingException {
        return toPdfBytes(backend);
    }

    /**
     * Renders the combined multi-section document to PDF bytes with the supplied
     * backend — the multi-section counterpart of
     * {@link DocumentSession#render(com.demcha.compose.document.backend.fixed.FixedLayoutBackend)}.
     * Use this to apply backend-level options to the combined document, e.g.
     * {@code PdfFixedLayoutBackend.builder().deterministic(true).build()} for
     * reproducible output.
     *
     * <p>A protection set on a PDF backend applies when no section has one. When a section
     * has one, the first section's applies, and it must not be weaker than another section's
     * or the backend's.</p>
     *
     * <p>The metadata, watermark, headers, footers and viewer preferences are those of the
     * sections, even when some are set on a PDF backend. One that is set there and on no section
     * is left out, and the log names it once in a process.</p>
     *
     * @param backend the configured section-capable backend to render with
     * @return rendered PDF bytes
     * @throws IllegalStateException      if the protection that applies is weaker than one set
     *                                    on another section or on the backend
     * @throws DocumentRenderingException if rendering fails
     * @since 2.0.0
     */
    public byte[] toPdfBytes(FixedLayoutRenderer backend) throws DocumentRenderingException {
        Objects.requireNonNull(backend, "backend");
        return render("render PDF bytes", () -> backend.renderSections(renderUnits()));
    }

    /**
     * Streams the combined document to the caller-owned stream (not closed here)
     * with the default backend.
     *
     * @param output destination stream that receives the rendered PDF bytes
     * @throws IllegalStateException      if the first protection a section declares is weaker than
     *                                    another section's; nothing is written then
     * @throws DocumentRenderingException if rendering fails
     */
    public void writePdf(OutputStream output) throws DocumentRenderingException {
        writePdf(backend, output);
    }

    /**
     * Streams the combined document to the caller-owned stream (not closed here)
     * with the supplied backend. See {@link #toPdfBytes(FixedLayoutRenderer)} for
     * when to pass a configured backend, and for its protection and other settings.
     *
     * @param backend the configured section-capable backend to render with
     * @param output  destination stream that receives the rendered PDF bytes
     * @throws IllegalStateException      if the protection that applies is weaker than one set
     *                                    on another section or on the backend; nothing is written then
     * @throws DocumentRenderingException if rendering fails
     * @since 2.0.0
     */
    public void writePdf(FixedLayoutRenderer backend, OutputStream output) throws DocumentRenderingException {
        Objects.requireNonNull(backend, "backend");
        Objects.requireNonNull(output, "output");
        render("write PDF to stream", () -> {
            backend.writeSections(renderUnits(), output);
            return null;
        });
    }

    /**
     * Builds the combined document into the default output file configured on the
     * builder.
     *
     * @throws IllegalStateException      if no default output file was configured, or if the first
     *                                    protection a section declares is weaker than another
     *                                    section's; the file is not touched then
     * @throws DocumentRenderingException if rendering fails
     */
    public void buildPdf() throws DocumentRenderingException {
        ensureOpen();
        if (defaultOutputFile == null) {
            throw new IllegalStateException(
                    "No default output file was configured for this multi-section document.");
        }
        buildPdf(defaultOutputFile);
    }

    /**
     * Builds the combined document into the supplied output file.
     *
     * @param outputFile destination PDF path
     * @throws IllegalStateException      if the first protection a section declares is weaker than
     *                                    another section's; the file is not touched then
     * @throws DocumentRenderingException if rendering fails
     */
    public void buildPdf(Path outputFile) throws DocumentRenderingException {
        Objects.requireNonNull(outputFile, "outputFile");
        render("build PDF at '" + outputFile + "'", () -> {
            AtomicFileOutput.write(outputFile, output -> backend.writeSections(renderUnits(), output));
            return null;
        });
    }

    /**
     * Exports the sections as one document through a semantic backend — the
     * multi-section counterpart of {@link DocumentSession#export(SemanticBackend)}.
     *
     * <p>Each section is handed over as its own graph and context, with its resolved layout
     * when the backend asks for one, and the backend writes them into one document through
     * {@link SemanticBackend#exportSections(List)}. A backend that cannot combine sections
     * refuses more than one.</p>
     *
     * <p><b>Experimental</b> ({@code @Beta}) — see {@code docs/api-stability.md}.</p>
     *
     * @param backend the semantic backend to export through
     * @param <R>     backend-specific result type
     * @return the backend's result for the whole document
     * @throws Exception if the export fails
     * @since 2.5.0
     */
    @Beta
    public <R> R export(SemanticBackend<R> backend) throws Exception {
        Objects.requireNonNull(backend, "backend");
        ensureOpen();
        List<SemanticSection> units = new java.util.ArrayList<>(sections.size());
        for (DocumentSession section : sections) {
            units.add(section.toSemanticSection(backend));
        }
        return backend.exportSections(units);
    }

    /**
     * Exports the sections as one editable Word document and returns the bytes: each
     * section becomes a Word section with its own page size, margins, and the header and
     * footer its page zones describe.
     *
     * <p>Requires {@code io.github.demchaav:graph-compose-render-docx} on the classpath;
     * without it the export fails with a
     * {@link com.demcha.compose.document.exceptions.MissingBackendException} naming the
     * artifact.</p>
     *
     * <p><b>Experimental</b> ({@code @Beta}) — see {@code docs/api-stability.md}.</p>
     *
     * @return the exported .docx bytes
     * @throws DocumentRenderingException if the export fails
     * @since 2.5.0
     */
    @Beta
    public byte[] toDocxBytes() throws DocumentRenderingException {
        return render("export DOCX bytes", this::docxBytes);
    }

    /**
     * Streams the Word export to a stream the caller owns and keeps open. The export is
     * produced in full before anything is written, because a half-written {@code .docx} is
     * not a shorter document but an unreadable file.
     *
     * <p><b>Experimental</b> ({@code @Beta}) — see {@code docs/api-stability.md}.</p>
     *
     * @param output destination stream that receives the exported bytes
     * @throws DocumentRenderingException if the export fails
     * @since 2.5.0
     */
    @Beta
    public void writeDocx(OutputStream output) throws DocumentRenderingException {
        Objects.requireNonNull(output, "output");
        render("write DOCX to stream", () -> {
            output.write(docxBytes());
            output.flush();
            return null;
        });
    }

    /**
     * Exports the sections into the supplied file, replacing it only once the whole export
     * succeeded.
     *
     * <p><b>Experimental</b> ({@code @Beta}) — see {@code docs/api-stability.md}.</p>
     *
     * @param outputFile destination .docx path
     * @throws DocumentRenderingException if the export fails
     * @since 2.5.0
     */
    @Beta
    public void buildDocx(Path outputFile) throws DocumentRenderingException {
        Objects.requireNonNull(outputFile, "outputFile");
        render("build DOCX at '" + outputFile + "'", () -> {
            byte[] bytes = docxBytes();
            AtomicFileOutput.write(outputFile, output -> output.write(bytes));
            return null;
        });
    }

    private byte[] docxBytes() throws Exception {
        return export(SemanticBackendProviders.forFormat("docx").create());
    }

    /**
     * Returns one {@link LayoutSnapshot} per section, in document order, for
     * layout regression testing.
     *
     * @return per-section layout snapshots
     */
    public List<LayoutSnapshot> sectionSnapshots() {
        ensureOpen();
        return sections.stream().map(DocumentSession::layoutSnapshot).toList();
    }

    /**
     * Closes every section. Idempotent; the first failure is rethrown after all
     * sections have been attempted.
     */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        RuntimeException failure = null;
        for (DocumentSession section : sections) {
            try {
                section.close();
            } catch (RuntimeException ex) {
                if (failure == null) {
                    failure = ex;
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private List<SectionUnit> renderUnits() {
        ensureOpen();
        return sections.stream().map(DocumentSession::toSectionRenderUnit).toList();
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("This multi-section document has been closed.");
        }
    }

    private static <R> R render(String action, RenderingBody<R> body) throws DocumentRenderingException {
        try {
            return body.run();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new DocumentRenderingException("Failed to " + action + ": " + e.getMessage(), e);
        }
    }

    @FunctionalInterface
    private interface RenderingBody<R> {
        R run() throws Exception;
    }
}
