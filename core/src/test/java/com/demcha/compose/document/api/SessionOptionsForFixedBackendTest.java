package com.demcha.compose.document.api;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.demcha.compose.document.backend.fixed.FixedLayoutBackend;
import com.demcha.compose.document.backend.fixed.FixedLayoutRenderContext;
import com.demcha.compose.document.backend.fixed.FixedLayoutRenderer;
import com.demcha.compose.document.layout.DocumentGraph;
import com.demcha.compose.document.layout.LayoutCanvas;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.output.DocumentMetadata;
import com.demcha.compose.document.output.DocumentOutputOptions;
import com.demcha.compose.document.output.DocumentProtection;
import com.demcha.compose.engine.components.style.Margin;
import com.demcha.compose.font.FontFamilyDefinition;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What {@code session.render(backend)} hands a backend of the caller's own, and what is said when
 * that backend leaves the session's protection out.
 */
class SessionOptionsForFixedBackendTest {

    private static final String USER_PASSWORD = "user-key";
    private static final String OWNER_PASSWORD = "owner-key";
    private static final Path OUTPUT_FILE = Path.of("report.out");

    private static final DocumentOutputOptions PROTECTED = options(null, DocumentProtection.builder()
            .userPassword(USER_PASSWORD)
            .ownerPassword(OWNER_PASSWORD)
            .build());
    private static final DocumentOutputOptions TITLED =
            options(DocumentMetadata.builder().title("Quarterly report").build(), null);

    private final ListAppender<ILoggingEvent> log = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger(FixedLayoutBackend.class);

    @BeforeEach
    void captureTheLog() {
        log.start();
        logger.addAppender(log);
    }

    @AfterEach
    void releaseTheLog() {
        logger.detachAppender(log);
    }

    @Test
    void aBackendThatDoesNotReadTheProtectionIsNamedOnEveryRender() throws Exception {
        PlainBackend backend = new PlainBackend();
        DocumentRenderingFacade session = session(PROTECTED);

        for (int render = 1; render <= 2; render++) {
            assertThat(session.render(backend, OUTPUT_FILE)).as("the backend's own result").isEqualTo("plain " + render);
            assertThat(log.list).as("warnings after render %d", render).hasSize(render);
        }

        assertThat(backend.context.outputFile()).as("the target it was given").isEqualTo(OUTPUT_FILE);
        assertThat(log.list).allSatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage())
                    .contains("'plain-backend'", "protection set on the session", "not applied")
                    .contains("pass the PDF backend itself to session.render(...)")
                    .contains("wraps the PDF one, set the protection on that one instead of on the session")
                    .doesNotContain(USER_PASSWORD, OWNER_PASSWORD);
        });
    }

    @Test
    void nothingIsSaidWhenThereIsNoProtectionToLeaveOut() throws Exception {
        assertThat(session(DocumentOutputOptions.EMPTY).render(new PlainBackend(), null)).isEqualTo("plain 1");
        assertThat(session(TITLED).render(new PlainBackend(), null)).isEqualTo("plain 1");

        assertThat(log.list).isEmpty();
    }

    @Test
    void aBackendThatReadsTheOptionsIsHandedThoseOfTheSession() throws Exception {
        for (DocumentOutputOptions set : List.of(PROTECTED, TITLED)) {
            ReadingBackend backend = new ReadingBackend();

            assertThat(session(set).render(backend, OUTPUT_FILE)).isEqualTo("with options");

            assertThat(backend.options).isSameAs(set);
            assertThat(backend.context.outputFile()).isEqualTo(OUTPUT_FILE);
        }
        assertThat(log.list).as("the backend answers for what it read").isEmpty();
    }

    @Test
    void aSessionWithoutOptionsRendersThroughThePublicMethod() throws Exception {
        ReadingBackend backend = new ReadingBackend();

        assertThat(session(DocumentOutputOptions.EMPTY).render(backend, OUTPUT_FILE)).isEqualTo("plain 1");

        assertThat(backend.options).isNull();
    }

    private static DocumentOutputOptions options(DocumentMetadata metadata, DocumentProtection protection) {
        return new DocumentOutputOptions(metadata, null, protection, List.of());
    }

    private static DocumentRenderingFacade session(DocumentOutputOptions options) {
        return new DocumentRenderingFacade(new FixedContext(options));
    }

    /** Implements only what the interface asks for, as a backend outside this repository does. */
    private static class PlainBackend implements FixedLayoutBackend<String> {

        FixedLayoutRenderContext context;
        private int renders;

        @Override
        public String name() {
            return "plain-backend";
        }

        @Override
        public String render(LayoutGraph graph, FixedLayoutRenderContext context) {
            this.context = context;
            return "plain " + ++renders;
        }
    }

    private static final class ReadingBackend extends PlainBackend {

        private DocumentOutputOptions options;

        @Override
        public String render(LayoutGraph graph, FixedLayoutRenderContext context, DocumentOutputOptions sessionOptions) {
            this.context = context;
            options = sessionOptions;
            return "with options";
        }
    }

    /** An open session with one empty page and the given options. */
    private record FixedContext(DocumentOutputOptions outputOptions) implements DocumentRenderingFacade.Context {

        private static final LayoutCanvas CANVAS = LayoutCanvas.from(595, 842, Margin.of(36));

        @Override
        public void ensureOpen() {
        }

        @Override
        public void ensureRenderable() {
        }

        @Override
        public String sessionId() {
            return "fixed";
        }

        @Override
        public long revision() {
            return 1;
        }

        @Override
        public int rootCount() {
            return 0;
        }

        @Override
        public LayoutCanvas canvas() {
            return CANVAS;
        }

        @Override
        public List<FontFamilyDefinition> customFontFamilies() {
            return List.of();
        }

        @Override
        public LayoutGraph layoutGraph() {
            return new LayoutGraph(CANVAS, 1, List.of(), List.of());
        }

        @Override
        public DocumentGraph documentGraph() {
            return new DocumentGraph(List.of());
        }

        @Override
        public FixedLayoutRenderer convenienceBackend(String format) {
            throw new UnsupportedOperationException("the session builds no backend in this test");
        }
    }
}
