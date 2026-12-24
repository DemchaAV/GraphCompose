package com.demcha.compose.document.backend.fixed.pdf;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.MultiSectionDocument;
import com.demcha.compose.document.backend.fixed.FixedLayoutRenderContext;
import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.output.DocumentHeaderFooter;
import com.demcha.compose.document.output.DocumentMetadata;
import com.demcha.compose.document.output.DocumentPageZone;
import com.demcha.compose.document.output.DocumentProtection;
import com.demcha.compose.document.output.DocumentViewerPreferences;
import com.demcha.compose.document.output.DocumentWatermark;
import com.demcha.compose.document.style.DocumentInsets;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unlike the protection, the metadata, watermark, headers and footers, and viewer preferences are
 * read from one place only: the backend in {@code session.render(backend)}, the sections in
 * {@code GraphCompose.documents()}. One that is set in the other place alone is left out of the
 * PDF, and the log names it once in a process.
 */
class PdfProtectionAndOtherSettingsTest {

    /** Stands in every value that holds text, and must never reach the log. */
    private static final String PRIVATE_TEXT = "private-text";
    private static final String ZONE_TEXT = "Zone text";
    private static final Set<Setting> NONE = Set.of();
    private static final Set<Setting> ALL = Set.of(Setting.values());

    enum Setting {
        METADATA("metadata") {
            @Override
            void onSession(DocumentSession session, String text) {
                session.metadata(DocumentMetadata.builder().title(text).build());
            }

            @Override
            void onBackend(PdfFixedLayoutBackend.Builder backend, String text) {
                backend.metadata(PdfOutputOptionsTranslator.toPdf(DocumentMetadata.builder().title(text).build()));
            }
        },
        WATERMARK("watermark") {
            @Override
            void onSession(DocumentSession session, String text) {
                session.watermark(DocumentWatermark.builder().text(text).build());
            }

            @Override
            void onBackend(PdfFixedLayoutBackend.Builder backend, String text) {
                backend.watermark(PdfOutputOptionsTranslator.toPdf(DocumentWatermark.builder().text(text).build()));
            }
        },
        HEADERS_AND_FOOTERS("headers and footers") {
            @Override
            void onSession(DocumentSession session, String text) {
                session.header(band(text)).header(band(text)).footer(band(text)).footer(band(text));
            }

            @Override
            void onBackend(PdfFixedLayoutBackend.Builder backend, String text) {
                backend.header(PdfOutputOptionsTranslator.toPdf(band(text)))
                        .header(PdfOutputOptionsTranslator.toPdf(band(text)))
                        .footer(PdfOutputOptionsTranslator.toPdf(band(text)))
                        .footer(PdfOutputOptionsTranslator.toPdf(band(text)));
            }
        },
        VIEWER_PREFERENCES("viewer preferences") {
            @Override
            void onSession(DocumentSession session, String text) {
                session.viewerPreferences(DocumentViewerPreferences.openOutline());
            }

            @Override
            void onBackend(PdfFixedLayoutBackend.Builder backend, String text) {
                backend.viewerPreferences(PdfOutputOptionsTranslator.toPdf(DocumentViewerPreferences.openOutline()));
            }
        };

        private final String words;

        Setting(String words) {
            this.words = words;
        }

        abstract void onSession(DocumentSession session, String text);

        abstract void onBackend(PdfFixedLayoutBackend.Builder backend, String text);

        private static DocumentHeaderFooter band(String text) {
            return DocumentHeaderFooter.builder().centerText(text).build();
        }
    }

    /** A call that is given a backend, with settings in the place it reads and in the one it does not. */
    enum Call {
        SESSION_RENDER("set on the session", "render.pdf.session-setting.left-out", "Set it on the backend.") {
            @Override
            byte[] write(Set<Setting> read, Set<Setting> unread) throws Exception {
                try (DocumentSession session = session(unread, PRIVATE_TEXT)) {
                    return session.render(backend(read, "Read"));
                }
            }
        },
        DOCUMENTS("set on the PDF backend", "render.pdf.backend-setting.left-out", "Set it on the sections.") {
            @Override
            byte[] write(Set<Setting> read, Set<Setting> unread) throws Exception {
                return writeSections(read, NONE, unread);
            }
        };

        private final String place;
        private final String code;
        private final String advice;

        Call(String place, String code, String advice) {
            this.place = place;
            this.code = code;
            this.advice = advice;
        }

        abstract byte[] write(Set<Setting> read, Set<Setting> unread) throws Exception;
    }

    static Stream<Arguments> everySettingInEveryCall() {
        return Arrays.stream(Call.values())
                .flatMap(call -> Arrays.stream(Setting.values()).map(setting -> Arguments.of(call, setting)));
    }

    /** Off in this module's test configuration. */
    private final Logger render = (Logger) LoggerFactory.getLogger("com.demcha.compose.engine.render");
    /** Captures the warnings of every library logger that is on, not only of the one above. */
    private final Logger library = (Logger) LoggerFactory.getLogger("com.demcha.compose");
    private final ListAppender<ILoggingEvent> log = new ListAppender<>();
    private Level renderLevel;

    @TempDir
    Path folder;

    @BeforeEach
    void captureTheLog() {
        PdfFixedLayoutBackend.WARNED_LEFT_OUT.clear();
        renderLevel = render.getLevel();
        render.setLevel(Level.WARN);
        log.start();
        library.addAppender(log);
    }

    @AfterEach
    void releaseTheLog() {
        library.detachAppender(log);
        render.setLevel(renderLevel);
        PdfFixedLayoutBackend.WARNED_LEFT_OUT.clear();
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("everySettingInEveryCall")
    void aSettingInTheOtherPlaceIsLeftOutAndNamedOnce(Call call, Setting setting) throws Exception {
        byte[] without = call.write(NONE, NONE);
        assertThat(log.list).as("nothing is set").isEmpty();

        for (int render = 1; render <= 3; render++) {
            assertThat(call.write(NONE, Set.of(setting))).as("the PDF without the setting").isEqualTo(without);
        }

        assertThat(log.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage())
                    .startsWith(call.code)
                    .contains("written without the " + setting.words + " " + call.place, call.advice)
                    .doesNotContain(PRIVATE_TEXT);
        });
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("everySettingInEveryCall")
    void aSettingInBothPlacesIsReadFromOneAndNotNamed(Call call, Setting setting) throws Exception {
        byte[] expected = call.write(Set.of(setting), NONE);
        assertThat(expected).as("the setting is written").isNotEqualTo(call.write(NONE, NONE));

        assertThat(call.write(Set.of(setting), Set.of(setting))).as("the PDF of the place that is read")
                .isEqualTo(expected);

        assertThat(log.list).isEmpty();
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("everySettingInEveryCall")
    void aSettingInOnePlaceDoesNotStandForTheOthers(Call call, Setting setting) throws Exception {
        call.write(Set.of(setting), ALL);

        assertThat(namedSettings()).containsExactlyInAnyOrderElementsOf(
                ALL.stream().filter(other -> other != setting).map(other -> other.words).toList());
    }

    @ParameterizedTest
    @EnumSource(Call.class)
    void theNextSettingStillGetsItsOwnWarning(Call call) throws Exception {
        call.write(NONE, Set.of(Setting.METADATA));
        assertThat(namedSettings()).containsExactly("metadata");

        call.write(NONE, ALL);
        call.write(NONE, ALL);

        assertThat(namedSettings())
                .containsExactly("metadata", "watermark", "headers and footers", "viewer preferences");
    }

    @ParameterizedTest
    @EnumSource(Setting.class)
    void aSettingOfALaterSectionCountsAsRead(Setting setting) throws Exception {
        writeSections(NONE, Set.of(setting), Set.of(setting));

        assertThat(log.list).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(Setting.class)
    void neitherCallSilencesTheOther(Setting setting) throws Exception {
        for (Call call : List.of(Call.SESSION_RENDER, Call.DOCUMENTS, Call.SESSION_RENDER, Call.DOCUMENTS)) {
            call.write(NONE, Set.of(setting));
        }

        assertThat(log.list).extracting(ILoggingEvent::getFormattedMessage).satisfiesExactly(
                first -> assertThat(first).contains(setting.words + " " + Call.SESSION_RENDER.place),
                second -> assertThat(second).contains(setting.words + " " + Call.DOCUMENTS.place));
    }

    @Test
    void aPageZoneIsDrawnByEveryCallAndNotNamed() throws Exception {
        try (DocumentSession session = session(NONE, PRIVATE_TEXT)) {
            addZone(session);
            assertThat(text(session.render(backend(NONE, "Read")))).contains(ZONE_TEXT);
        }
        DocumentSession section = session(NONE, PRIVATE_TEXT);
        addZone(section);
        try (MultiSectionDocument document = GraphCompose.documents().section(section).create()) {
            assertThat(text(document.toPdfBytes(backend(NONE, "Read")))).contains(ZONE_TEXT);
        }

        assertThat(log.list).isEmpty();
    }

    @Test
    void callsThatTakeNoBackendWriteEverySettingAndNameNone() throws Exception {
        try (DocumentSession session = session(ALL, PRIVATE_TEXT)) {
            assertThat(text(session.toPdfBytes())).contains(PRIVATE_TEXT);
            session.writePdf(new ByteArrayOutputStream());
            session.buildPdf(folder.resolve("session.pdf"));
            session.toImages(36);
        }
        try (MultiSectionDocument document = GraphCompose.documents().section(session(ALL, PRIVATE_TEXT)).create()) {
            assertThat(text(document.toPdfBytes())).contains(PRIVATE_TEXT);
            document.writePdf(new ByteArrayOutputStream());
            document.buildPdf(folder.resolve("document.pdf"));
        }

        assertThat(log.list).isEmpty();
    }

    @Test
    void aBackendCalledWithoutTheSessionKnowsOfNothingLeftOut() throws Exception {
        try (DocumentSession session = session(ALL, PRIVATE_TEXT)) {
            backend(NONE, "Read").render(session.layoutGraph(),
                    new FixedLayoutRenderContext(session.canvas(), List.of(), null, null));
            backend(NONE, "Read").write(session.layoutGraph(),
                    new FixedLayoutRenderContext(session.canvas(), List.of(), null, new ByteArrayOutputStream()));
        }

        assertThat(log.list).isEmpty();
    }

    @Test
    void aRefusedRenderNamesNothingAndTheNextOneDoes() throws Exception {
        PdfFixedLayoutBackend weaker = PdfFixedLayoutBackend.builder()
                .protect(PdfOutputOptionsTranslator.toPdf(protection("other-key")))
                .build();
        try (DocumentSession session = session(ALL, PRIVATE_TEXT)) {
            session.protect(protection("user-key"));
            assertThatThrownBy(() -> session.render(weaker)).isInstanceOf(IllegalStateException.class);
            assertThat(log.list).as("after the refused session.render").isEmpty();

            session.render(backend(NONE, "Read"));
            assertThat(namedSettings()).hasSize(ALL.size());
        }
        log.list.clear();

        DocumentSession first = session(NONE, PRIVATE_TEXT).protect(protection("user-key"));
        DocumentSession second = session(NONE, PRIVATE_TEXT).protect(protection("other-key"));
        try (MultiSectionDocument document = GraphCompose.documents().section(first).section(second).create()) {
            assertThatThrownBy(() -> document.toPdfBytes(backend(ALL, PRIVATE_TEXT)))
                    .isInstanceOf(IllegalStateException.class);
            assertThat(log.list).as("after the refused document").isEmpty();

            second.protect(null);
            document.toPdfBytes(backend(ALL, PRIVATE_TEXT));
            assertThat(namedSettings()).hasSize(ALL.size());
        }
    }

    @Test
    void aFileThatCouldNotBeWrittenNamesNothingAndTheNextOneDoes() throws Exception {
        try (DocumentSession session = session(ALL, PRIVATE_TEXT)) {
            Path nowhere = folder.resolve("no-such-folder").resolve("session.pdf");
            assertThatThrownBy(() -> session.render(backend(NONE, "Read"), nowhere)).isInstanceOf(IOException.class);
            assertThat(log.list).filteredOn(event -> event.getLevel() == Level.WARN).as("after the failed render").isEmpty();

            session.render(backend(NONE, "Read"));
            assertThat(namedSettings()).hasSize(ALL.size());
        }
        log.list.clear();

        try (MultiSectionDocument document = GraphCompose.documents().section(session(NONE, PRIVATE_TEXT)).create()) {
            OutputStream broken = new OutputStream() {
                @Override
                public void write(int b) throws IOException {
                    throw new IOException("the stream is closed");
                }
            };
            assertThatThrownBy(() -> document.writePdf(backend(ALL, PRIVATE_TEXT), broken)).hasMessageContaining("the stream is closed");
            assertThat(log.list).filteredOn(event -> event.getLevel() == Level.WARN).as("after the failed document").isEmpty();

            document.writePdf(backend(ALL, PRIVATE_TEXT), new ByteArrayOutputStream());
            assertThat(namedSettings()).hasSize(ALL.size());
        }
    }

    @ParameterizedTest
    @EnumSource(Call.class)
    void aProtectionWithoutAPasswordIsStillNamedForEveryFile(Call call) throws Exception {
        PdfFixedLayoutBackend.Builder backend = PdfFixedLayoutBackend.builder();
        for (int file = 1; file <= 3; file++) {
            if (call == Call.SESSION_RENDER) {
                try (DocumentSession session = session(Set.of(Setting.METADATA), PRIVATE_TEXT)) {
                    session.protect(protection(null)).render(backend.build());
                }
            } else {
                DocumentSession section = session(NONE, PRIVATE_TEXT).protect(protection(null));
                try (MultiSectionDocument document = GraphCompose.documents().section(section).create()) {
                    document.toPdfBytes(backend(Set.of(Setting.METADATA), PRIVATE_TEXT));
                }
            }
        }

        assertThat(namedSettings()).containsExactly("metadata");
        assertThat(log.list).filteredOn(event -> event.getFormattedMessage().contains("opens for anyone")).hasSize(3);
    }

    /** The settings the log has named so far, in order. */
    private List<String> namedSettings() {
        return log.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .filter(message -> message.contains("written without the "))
                .map(message -> message.replaceAll(".*written without the (.*?) set on the .*", "$1"))
                .toList();
    }

    private static byte[] writeSections(Set<Setting> first, Set<Setting> second, Set<Setting> onBackend)
            throws Exception {
        try (MultiSectionDocument document = GraphCompose.documents()
                .section(session(first, "Read"))
                .section(session(second, "Read"))
                .create()) {
            return document.toPdfBytes(backend(onBackend, PRIVATE_TEXT));
        }
    }

    private static DocumentSession session(Set<Setting> settings, String text) {
        DocumentSession session = GraphCompose.document()
                .pageSize(300, 200)
                .margin(DocumentInsets.of(40))
                .create();
        session.pageFlow(page -> page.addParagraph("Quarterly report"));
        settings.forEach(setting -> setting.onSession(session, text));
        return session;
    }

    /** Deterministic, so that two PDFs with the same settings are the same bytes. */
    private static PdfFixedLayoutBackend backend(Set<Setting> settings, String text) {
        PdfFixedLayoutBackend.Builder builder = PdfFixedLayoutBackend.builder().deterministic(true);
        settings.forEach(setting -> setting.onBackend(builder, text));
        return builder.build();
    }

    private static void addZone(DocumentSession session) {
        session.chrome().zone(DocumentPageZone.footer(20, page -> new ParagraphBuilder().text(ZONE_TEXT).build()));
    }

    private static DocumentProtection protection(String userPassword) {
        return DocumentProtection.builder().userPassword(userPassword).build();
    }

    private static String text(byte[] pdf) throws Exception {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(document);
        }
    }
}
