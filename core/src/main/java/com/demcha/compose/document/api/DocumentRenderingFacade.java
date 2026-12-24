package com.demcha.compose.document.api;

import com.demcha.compose.document.backend.fixed.FixedLayoutBackend;
import com.demcha.compose.document.backend.fixed.FixedLayoutRenderContext;
import com.demcha.compose.document.backend.fixed.FixedLayoutRenderer;
import com.demcha.compose.document.backend.semantic.SemanticBackend;
import com.demcha.compose.document.backend.semantic.SemanticBackendProviders;
import com.demcha.compose.document.backend.semantic.SemanticExportContext;
import com.demcha.compose.document.backend.semantic.SemanticSection;
import com.demcha.compose.document.layout.DocumentGraph;
import com.demcha.compose.document.layout.LayoutCanvas;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.output.DocumentOutputOptions;
import com.demcha.compose.font.FontFamilyDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Encapsulates the rendering and export pipeline exposed by
 * {@link DocumentSession}. Pulled out of the session so the public facade
 * stays focused on authoring, configuration, and lifecycle.
 *
 * <p>The class is package-private and reads everything it needs through a
 * small {@link Context} interface that the session implements internally.
 * That keeps the rendering pipeline decoupled from authoring state without
 * inflating the constructor argument list.</p>
 *
 * @author Artem Demchyshyn
 */
final class DocumentRenderingFacade {
    private static final Logger LIFECYCLE_LOG = LoggerFactory.getLogger("com.demcha.compose.document.lifecycle");
    private static final Logger LOG = LoggerFactory.getLogger(DocumentRenderingFacade.class);

    /** Provider format keys for the fixed-layout convenience paths. */
    private static final String PDF = "pdf";
    private static final String PPTX = "pptx";

    private final Context context;

    DocumentRenderingFacade(Context context) {
        this.context = Objects.requireNonNull(context, "context");
    }

    private static long elapsedMillis(long startNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }

    <R> R render(FixedLayoutBackend<R> backend, Path outputFile) throws Exception {
        context.ensureOpen();
        Objects.requireNonNull(backend, "backend");
        long startNanos = System.nanoTime();
        LIFECYCLE_LOG.debug(
                "document.render.start sessionId={} backend={} revision={} roots={} outputConfigured={}",
                context.sessionId(),
                backend.name(),
                context.revision(),
                context.rootCount(),
                outputFile != null);
        try {
            LayoutGraph graph = context.layoutGraph();
            FixedLayoutRenderContext renderContext = new FixedLayoutRenderContext(
                    context.canvas(),
                    context.customFontFamilies(),
                    outputFile,
                    null);
            DocumentOutputOptions options = context.outputOptions();
            R result = options.hasAny()
                    ? backend.render(graph, renderContext, options)
                    : backend.render(graph, renderContext);
            LIFECYCLE_LOG.debug(
                    "document.render.end sessionId={} backend={} revision={} durationMs={}",
                    context.sessionId(),
                    backend.name(),
                    context.revision(),
                    elapsedMillis(startNanos));
            return result;
        } catch (Exception ex) {
            LIFECYCLE_LOG.error(
                    "document.render.failed sessionId={} backend={} revision={} errorType={}",
                    context.sessionId(),
                    backend.name(),
                    context.revision(),
                    ex.getClass().getSimpleName(),
                    ex);
            throw ex;
        }
    }

    <R> R export(SemanticBackend<R> backend, Path outputFile) throws Exception {
        SemanticSection section = semanticSection(backend, outputFile);
        return backend.export(section.graph(), section.context());
    }

    /**
     * What a semantic backend is handed for this session: its graph and the context to export
     * it with — on its own, or as one section of a multi-section document.
     */
    SemanticSection semanticSection(SemanticBackend<?> backend, Path outputFile) {
        context.ensureOpen();
        Objects.requireNonNull(backend, "backend");
        // Compiled only for a backend that asked: compiling runs measurement and
        // pagination over the whole document, which an export that ignores geometry has
        // no use for. It does not save the render-module dependency — the session already
        // needed a FontMetricsProvider to be constructed at all.
        // The graph, the canvas and the layout all come off the same session state, so a
        // backend given both is given a layout compiled from the graph beside it.
        CompiledLayout compiled = backend.requiresResolvedLayout() ? compiledLayout(backend) : CompiledLayout.NOT_ASKED;
        return new SemanticSection(context.documentGraph(),
                new SemanticExportContext(
                        context.canvas(),
                        context.customFontFamilies(),
                        outputFile,
                        context.outputOptions(),
                        compiled.layout(),
                        compiled.failure()));
    }

    /** The layout a backend asked for, or why there is none; neither when it did not ask. */
    private record CompiledLayout(LayoutGraph layout, String failure) {
        static final CompiledLayout NOT_ASKED = new CompiledLayout(null, null);
    }

    /**
     * Compiles the layout for a backend that asked for it, or hands it nothing.
     *
     * <p>A semantic export is defined over the authored tree, and some documents export
     * from it that the fixed-layout pipeline refuses — a list item made of inline runs
     * without the marker geometry that resolving one needs, for instance, exports as an
     * ordinary Word list item and cannot be laid out at all. Before a backend could ask
     * for the layout that difference never came up; letting the request turn such a
     * document from "exports" into "throws" would take something away that worked, in
     * exchange for a number the backend only wanted as an improvement.</p>
     *
     * <p>So the layout is offered rather than imposed: what compiles is handed over; when
     * compiling fails, the failure is logged once, its message (or its class name, when it
     * carries none) is handed to the backend, and
     * the export continues without a layout. {@code SemanticExportContext.layoutGraph()} is
     * nullable for exactly this, {@code layoutFailure()} says why it is missing so a backend's
     * own report can name the cause, and a backend that cannot proceed without a layout says
     * so through {@code requireLayoutGraph()}.</p>
     */
    private CompiledLayout compiledLayout(SemanticBackend<?> backend) {
        try {
            return new CompiledLayout(context.layoutGraph(), null);
        } catch (RuntimeException failure) {
            LOG.warn("Backend '{}' asked for the resolved layout and this document cannot be "
                     + "laid out ({}); exporting without it — measured geometry is unavailable, "
                     + "so the export falls back to what the document itself states",
                    backend.name(), failure.toString());
            return new CompiledLayout(null, reasonOf(failure));
        }
    }

    /** A failure's message, or its kind when it carries none. */
    private static String reasonOf(RuntimeException failure) {
        String message = failure.getMessage();
        return message == null || message.isBlank() ? failure.getClass().getName() : message;
    }

    byte[] toPdfBytes() throws Exception {
        return renderBytes(PDF);
    }

    void writePdf(OutputStream output) throws Exception {
        writeFixedLayout(PDF, output);
    }

    void buildPdf(Path outputFile) throws Exception {
        buildFixedLayout(PDF, outputFile);
    }

    /**
     * Exports through the semantic backend registered for {@code format}.
     *
     * <p>{@code ensureRenderable()} is deliberately not called: a semantic export is
     * defined over the authored tree, and a document the fixed-layout pipeline refuses can
     * still export from it. Refusing here would take that away for no gain.</p>
     */
    byte[] toSemanticBytes(String format) throws Exception {
        context.ensureOpen();
        long startNanos = System.nanoTime();
        LIFECYCLE_LOG.debug("document.{}.bytes.start sessionId={} revision={} roots={}",
                format, context.sessionId(), context.revision(), context.rootCount());
        try {
            byte[] bytes = export(SemanticBackendProviders.forFormat(format).create(), null);
            LIFECYCLE_LOG.debug(
                    "document.{}.bytes.end sessionId={} revision={} byteCount={} durationMs={}",
                    format, context.sessionId(), context.revision(), bytes.length,
                    elapsedMillis(startNanos));
            return bytes;
        } catch (Exception ex) {
            LIFECYCLE_LOG.error("document.{}.bytes.failed sessionId={} revision={} errorType={}",
                    format, context.sessionId(), context.revision(),
                    ex.getClass().getSimpleName(), ex);
            throw ex;
        }
    }

    /**
     * Writes the export to a stream the caller owns and keeps open.
     *
     * <p>The bytes are produced in full before any of them are written. The format is a ZIP
     * package whose directory is written last, so an export that fails part-way would
     * otherwise leave a truncated archive on a stream nobody can rewind.</p>
     */
    void writeSemantic(String format, OutputStream output) throws Exception {
        Objects.requireNonNull(output, "output");
        output.write(toSemanticBytes(format));
        output.flush();
    }

    /** Writes the export to a file, replacing it only once the whole export succeeded. */
    void buildSemantic(String format, Path outputFile) throws Exception {
        Path target = Objects.requireNonNull(outputFile, "outputFile");
        long startNanos = System.nanoTime();
        LIFECYCLE_LOG.debug("document.{}.build.start sessionId={} revision={} roots={}",
                format, context.sessionId(), context.revision(), context.rootCount());
        try {
            byte[] bytes = toSemanticBytes(format);
            AtomicFileOutput.write(target, output -> output.write(bytes));
            LIFECYCLE_LOG.debug("document.{}.build.end sessionId={} revision={} durationMs={}",
                    format, context.sessionId(), context.revision(), elapsedMillis(startNanos));
        } catch (Exception ex) {
            LIFECYCLE_LOG.error("document.{}.build.failed sessionId={} revision={} errorType={}",
                    format, context.sessionId(), context.revision(),
                    ex.getClass().getSimpleName(), ex);
            throw ex;
        }
    }

    byte[] toPptxBytes() throws Exception {
        return renderBytes(PPTX);
    }

    void writePptx(OutputStream output) throws Exception {
        writeFixedLayout(PPTX, output);
    }

    void buildPptx(Path outputFile) throws Exception {
        buildFixedLayout(PPTX, outputFile);
    }

    private byte[] renderBytes(String format) throws Exception {
        context.ensureOpen();
        long startNanos = System.nanoTime();
        LIFECYCLE_LOG.debug("document.{}.bytes.start sessionId={} revision={} roots={}",
                format, context.sessionId(), context.revision(), context.rootCount());
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            writeFixedLayout(format, output);
            byte[] bytes = output.toByteArray();
            LIFECYCLE_LOG.debug(
                    "document.{}.bytes.end sessionId={} revision={} byteCount={} durationMs={}",
                    format,
                    context.sessionId(),
                    context.revision(),
                    bytes.length,
                    elapsedMillis(startNanos));
            return bytes;
        } catch (Exception ex) {
            LIFECYCLE_LOG.error(
                    "document.{}.bytes.failed sessionId={} revision={} errorType={}",
                    format,
                    context.sessionId(),
                    context.revision(),
                    ex.getClass().getSimpleName(),
                    ex);
            throw ex;
        }
    }

    private void writeFixedLayout(String format, OutputStream output) throws Exception {
        context.ensureOpen();
        context.ensureRenderable();
        OutputStream target = Objects.requireNonNull(output, "output");
        long startNanos = System.nanoTime();
        LIFECYCLE_LOG.debug("document.{}.stream.start sessionId={} revision={} roots={}",
                format, context.sessionId(), context.revision(), context.rootCount());
        try {
            context.convenienceBackend(format).write(context.layoutGraph(), new FixedLayoutRenderContext(
                    context.canvas(),
                    context.customFontFamilies(),
                    null,
                    target));
            LIFECYCLE_LOG.debug(
                    "document.{}.stream.end sessionId={} revision={} durationMs={}",
                    format,
                    context.sessionId(),
                    context.revision(),
                    elapsedMillis(startNanos));
        } catch (Exception ex) {
            LIFECYCLE_LOG.error(
                    "document.{}.stream.failed sessionId={} revision={} errorType={}",
                    format,
                    context.sessionId(),
                    context.revision(),
                    ex.getClass().getSimpleName(),
                    ex);
            throw ex;
        }
    }

    private void buildFixedLayout(String format, Path outputFile) throws Exception {
        context.ensureOpen();
        context.ensureRenderable();
        Path target = Objects.requireNonNull(outputFile, "outputFile");
        long startNanos = System.nanoTime();
        LIFECYCLE_LOG.debug("document.{}.build.start sessionId={} revision={} roots={}",
                format, context.sessionId(), context.revision(), context.rootCount());
        try {
            AtomicFileOutput.write(target, output -> writeFixedLayout(format, output));
            LIFECYCLE_LOG.debug(
                    "document.{}.build.end sessionId={} revision={} durationMs={}",
                    format,
                    context.sessionId(),
                    context.revision(),
                    elapsedMillis(startNanos));
        } catch (Exception ex) {
            LIFECYCLE_LOG.error(
                    "document.{}.build.failed sessionId={} revision={} errorType={}",
                    format,
                    context.sessionId(),
                    context.revision(),
                    ex.getClass().getSimpleName(),
                    ex);
            throw ex;
        }
    }

    List<BufferedImage> renderImages(int dpi, boolean transparent, int pageIndex) throws Exception {
        context.ensureOpen();
        context.ensureRenderable();
        long startNanos = System.nanoTime();
        LIFECYCLE_LOG.debug("document.images.start sessionId={} revision={} roots={} dpi={} transparent={} pageIndex={}",
                context.sessionId(), context.revision(), context.rootCount(), dpi, transparent, pageIndex);
        try {
            List<BufferedImage> images = context.convenienceBackend(PDF).renderToImages(
                    context.layoutGraph(),
                    new FixedLayoutRenderContext(context.canvas(), context.customFontFamilies(), null, null),
                    dpi,
                    transparent,
                    pageIndex);
            LIFECYCLE_LOG.debug("document.images.end sessionId={} revision={} pageCount={} durationMs={}",
                    context.sessionId(), context.revision(), images.size(), elapsedMillis(startNanos));
            return images;
        } catch (Exception ex) {
            LIFECYCLE_LOG.error("document.images.failed sessionId={} revision={} errorType={}",
                    context.sessionId(), context.revision(), ex.getClass().getSimpleName(), ex);
            throw ex;
        }
    }

    /**
     * Context callbacks that the rendering facade reads from
     * {@link DocumentSession}. The session implements this interface so the
     * facade stays free of authoring state.
     */
    interface Context {
        void ensureOpen();

        void ensureRenderable();

        String sessionId();

        long revision();

        int rootCount();

        LayoutCanvas canvas();

        List<FontFamilyDefinition> customFontFamilies();

        LayoutGraph layoutGraph();

        DocumentGraph documentGraph();

        DocumentOutputOptions outputOptions();

        /**
         * Resolves the session-chrome-configured fixed-layout backend for the
         * given format key ({@code "pdf"}, {@code "pptx"}, ...).
         */
        FixedLayoutRenderer convenienceBackend(String format);
    }
}
