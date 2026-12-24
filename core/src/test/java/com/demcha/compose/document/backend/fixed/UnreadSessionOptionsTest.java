package com.demcha.compose.document.backend.fixed;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.demcha.compose.document.layout.LayoutCanvas;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.output.DocumentHeaderFooter;
import com.demcha.compose.document.output.DocumentHeaderFooterZone;
import com.demcha.compose.document.output.DocumentMetadata;
import com.demcha.compose.document.output.DocumentOutputOptions;
import com.demcha.compose.document.output.DocumentPageZone;
import com.demcha.compose.document.output.DocumentProtection;
import com.demcha.compose.document.output.DocumentViewerPreferences;
import com.demcha.compose.document.output.DocumentWatermark;
import com.demcha.compose.engine.components.style.Margin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the log says of the session's metadata, watermark, headers and footers, and viewer
 * preferences when a backend that does not read the session's options renders it: each is named
 * once in a process, for each backend class.
 */
class UnreadSessionOptionsTest {

    /** Stands in every value that holds text, and must never reach the log. */
    private static final String PRIVATE_TEXT = "private-text";
    private static final DocumentMetadata TITLE = DocumentMetadata.builder().title(PRIVATE_TEXT).build();
    private static final DocumentWatermark WATERMARK = DocumentWatermark.builder().text(PRIVATE_TEXT).build();
    private static final DocumentHeaderFooter HEADER = band(DocumentHeaderFooterZone.HEADER);
    private static final DocumentHeaderFooter FOOTER = band(DocumentHeaderFooterZone.FOOTER);
    private static final DocumentViewerPreferences OUTLINE = DocumentViewerPreferences.openOutline();

    enum Setting {
        METADATA("metadata", new DocumentOutputOptions(TITLE, null, null, null, List.of())),
        WATERMARKED("watermark", new DocumentOutputOptions(null, WATERMARK, null, null, List.of())),
        HEADERS_AND_FOOTERS("headers and footers",
                new DocumentOutputOptions(null, null, null, null, List.of(HEADER, HEADER, FOOTER, FOOTER))),
        ONE_HEADER("headers and footers", new DocumentOutputOptions(null, null, null, null, List.of(HEADER))),
        ONE_FOOTER("headers and footers", new DocumentOutputOptions(null, null, null, null, List.of(FOOTER))),
        VIEWER_PREFERENCES("viewer preferences", new DocumentOutputOptions(null, null, null, OUTLINE, List.of()));

        private final String words;
        private final DocumentOutputOptions options;

        Setting(String words, DocumentOutputOptions options) {
            this.words = words;
            this.options = options;
        }
    }

    private static final DocumentOutputOptions ALL =
            new DocumentOutputOptions(TITLE, WATERMARK, null, OUTLINE, List.of(HEADER, FOOTER));

    private final ListAppender<ILoggingEvent> log = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger(FixedLayoutBackend.class);

    @BeforeEach
    void captureTheLog() {
        UnreadSessionOptions.WARNED.clear();
        log.start();
        logger.addAppender(log);
    }

    @AfterEach
    void releaseTheLog() {
        logger.detachAppender(log);
        UnreadSessionOptions.WARNED.clear();
    }

    @ParameterizedTest
    @EnumSource(Setting.class)
    void aSettingIsNamedOnceHoweverOftenItIsRendered(Setting setting) throws Exception {
        PlainBackend backend = new PlainBackend("plain-backend");

        for (int render = 1; render <= 3; render++) {
            assertThat(render(backend, setting.options)).as("the backend's own result").isEqualTo("plain " + render);
        }

        assertThat(log.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage())
                    .contains("'plain-backend' is not given the " + setting.words + " set on the session")
                    .contains("writes only its own", "a backend it wraps", "set it there")
                    .doesNotContain(PRIVATE_TEXT);
        });
    }

    @Test
    void anotherSettingStillGetsItsOwnWarning() throws Exception {
        PlainBackend backend = new PlainBackend("plain-backend");

        render(backend, Setting.METADATA.options);
        assertThat(namedSettings()).containsExactly("metadata");
        render(backend, ALL);
        render(backend, ALL);

        assertThat(namedSettings())
                .containsExactly("metadata", "watermark", "headers and footers", "viewer preferences");
    }

    @Test
    void anotherBackendClassStillGetsItsOwnWarnings() throws Exception {
        render(new PlainBackend("plain-backend"), ALL);
        assertThat(log.list).hasSize(4);

        render(new OtherBackend(), ALL);
        assertThat(log.list).hasSize(8);
        assertThat(log.list.subList(4, 8))
                .allSatisfy(event -> assertThat(event.getFormattedMessage()).contains("'other-backend'"));
    }

    @Test
    void aBackendThatNamesItselfAnewEachTimeDoesNotFillTheLog() throws Exception {
        for (int instance = 1; instance <= 3; instance++) {
            render(new PlainBackend("backend-" + instance), Setting.METADATA.options);
        }

        assertThat(log.list).singleElement()
                .satisfies(event -> assertThat(event.getFormattedMessage()).contains("'backend-1'"));
        assertThat(UnreadSessionOptions.WARNED).hasSize(1);
    }

    @Test
    void pageZonesAreNotNamedSinceTheLayoutCarriesThem() throws Exception {
        DocumentPageZone zone = DocumentPageZone.footer(20, page -> null);

        render(new PlainBackend("plain-backend"),
                new DocumentOutputOptions(null, null, null, null, List.of(), List.of(zone)));
        render(new PlainBackend("plain-backend"), DocumentOutputOptions.EMPTY);

        assertThat(log.list).isEmpty();
    }

    @Test
    void theProtectionIsStillNamedOnEveryRender() throws Exception {
        DocumentOutputOptions options = new DocumentOutputOptions(
                TITLE, null, DocumentProtection.builder().userPassword("user-key").build(), null, List.of());

        for (int render = 1; render <= 3; render++) {
            render(new PlainBackend("plain-backend"), options);
        }

        assertThat(log.list).filteredOn(event -> event.getFormattedMessage().contains("protection")).hasSize(3);
        assertThat(namedSettings()).containsExactly("metadata");
    }

    @Test
    void rendersAtTheSameTimeGiveOneWarning() throws Exception {
        int threads = 8;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<String>> renders = new ArrayList<>();
            for (int thread = 0; thread < threads; thread++) {
                renders.add(pool.submit(() -> {
                    start.await();
                    return render(new PlainBackend("plain-backend"), ALL);
                }));
            }
            start.countDown();
            for (Future<String> render : renders) {
                assertThat(render.get(30, TimeUnit.SECONDS)).isEqualTo("plain 1");
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(namedSettings())
                .containsExactlyInAnyOrder("metadata", "watermark", "headers and footers", "viewer preferences");
    }

    /** The settings the log has named so far, in order. */
    private List<String> namedSettings() {
        return log.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .filter(message -> message.contains("is not given the "))
                .map(message -> message.replaceAll(".*is not given the (.*) set on the session.*", "$1"))
                .toList();
    }

    private static String render(FixedLayoutBackend<String> backend, DocumentOutputOptions options) throws Exception {
        LayoutCanvas canvas = LayoutCanvas.from(595, 842, Margin.of(36));
        return backend.render(new LayoutGraph(canvas, 1, List.of(), List.of()),
                new FixedLayoutRenderContext(canvas, List.of(), null, null), options);
    }

    private static DocumentHeaderFooter band(DocumentHeaderFooterZone zone) {
        return DocumentHeaderFooter.builder().zone(zone).centerText(PRIVATE_TEXT).build();
    }

    /** Implements only what the interface asks for, as a backend outside this repository does. */
    private static class PlainBackend implements FixedLayoutBackend<String> {

        private final String name;
        private int renders;

        PlainBackend(String name) {
            this.name = name;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public String render(LayoutGraph graph, FixedLayoutRenderContext context) {
            return "plain " + ++renders;
        }
    }

    private static final class OtherBackend extends PlainBackend {

        OtherBackend() {
            super("other-backend");
        }
    }
}
