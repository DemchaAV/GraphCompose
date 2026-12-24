package com.demcha.compose.document.api;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.backend.fixed.FixedLayoutBackend;
import com.demcha.compose.document.backend.fixed.pptx.PptxFixedLayoutBackend;
import com.demcha.compose.document.output.DocumentHeaderFooter;
import com.demcha.compose.document.output.DocumentMetadata;
import com.demcha.compose.document.output.DocumentProtection;
import com.demcha.compose.document.output.DocumentViewerPreferences;
import com.demcha.compose.document.output.DocumentWatermark;
import com.demcha.compose.document.style.DocumentInsets;
import org.apache.poi.sl.extractor.SlideShowExtractor;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFPictureShape;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFTextParagraph;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A protected session rendered to slides. The PPTX backend cannot apply a password, so it has to
 * say so; and the PDF it renders for the picture of a raster slide must not get one either, or
 * the picture could not be read back from it. The session's other settings do not reach a PPTX
 * backend the caller builds either, and the log names each of them once.
 */
class SessionProtectionInPptxTest {

    private static final int DPI = 96;
    private static final String USER_PASSWORD = "user-key";
    private static final String OWNER_PASSWORD = "owner-key";
    private static final String PRIVATE_TEXT = "private-text";

    private final ListAppender<ILoggingEvent> log = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger(FixedLayoutBackend.class);

    @TempDir
    Path folder;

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
    void aRasterSlideIsDrawnAndTheMissingProtectionIsLogged() throws Exception {
        byte[] unprotected = pictureOnTheSlide(null, folder.resolve("open.pptx"));
        assertThat(log.list).as("nothing to warn about").isEmpty();

        byte[] picture = pictureOnTheSlide(DocumentProtection.builder()
                .userPassword(USER_PASSWORD)
                .ownerPassword(OWNER_PASSWORD)
                .build(), folder.resolve("protected.pptx"));

        assertThat(picture).as("the picture of the page").isEqualTo(unprotected);
        assertThat(log.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage())
                    .contains("'" + new PptxFixedLayoutBackend().name() + "'", "protection")
                    .doesNotContain(USER_PASSWORD, OWNER_PASSWORD);
        });
    }

    @Test
    void theSettingsASlideDeckIsNotGivenAreLoggedOnceEach() throws Exception {
        forgetWhatWasLogged();
        try (DocumentSession session = GraphCompose.document()
                .pageSize(300, 120)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.pageFlow(page -> page.addParagraph("Quarterly report"));
            session.metadata(DocumentMetadata.builder().title(PRIVATE_TEXT).build())
                    .watermark(DocumentWatermark.builder().text(PRIVATE_TEXT).build())
                    .header(DocumentHeaderFooter.builder().centerText(PRIVATE_TEXT).build())
                    .footer(DocumentHeaderFooter.builder().centerText(PRIVATE_TEXT).build())
                    .viewerPreferences(DocumentViewerPreferences.openOutline());

            assertThat(textOf(session.toPptxBytes())).as("the session's own export").contains(PRIVATE_TEXT);
            session.writePptx(new ByteArrayOutputStream());
            session.buildPptx(folder.resolve("built.pptx"));
            assertThat(log.list).as("the session hands its settings over").isEmpty();

            for (int render = 1; render <= 2; render++) {
                assertThat(textOf(session.render(new PptxFixedLayoutBackend(), null)))
                        .contains("Quarterly report")
                        .doesNotContain(PRIVATE_TEXT);
            }
        } finally {
            forgetWhatWasLogged();
        }

        String backend = "Backend '" + new PptxFixedLayoutBackend().name() + "' is not given the ";
        assertThat(log.list).extracting(ILoggingEvent::getFormattedMessage).satisfiesExactly(
                first -> assertThat(first).startsWith(backend + "metadata set on the session"),
                second -> assertThat(second).startsWith(backend + "watermark set on the session"),
                third -> assertThat(third).startsWith(backend + "headers and footers set on the session"),
                fourth -> assertThat(fourth).startsWith(backend + "viewer preferences set on the session"));
        assertThat(log.list).noneMatch(event -> event.getFormattedMessage().contains(PRIVATE_TEXT));
    }

    /** Another test of this module may have rendered slides from a session with the same settings. */
    private static void forgetWhatWasLogged() throws Exception {
        Field logged = Class.forName("com.demcha.compose.document.backend.fixed.UnreadSessionOptions")
                .getDeclaredField("WARNED");
        logged.setAccessible(true);
        ((Set<?>) logged.get(null)).clear();
    }

    /** The title of the deck and the text of its slides. */
    private static String textOf(byte[] pptx) throws Exception {
        try (XMLSlideShow show = new XMLSlideShow(new ByteArrayInputStream(pptx));
             SlideShowExtractor<XSLFShape, XSLFTextParagraph> text = new SlideShowExtractor<>(show)) {
            return show.getProperties().getCoreProperties().getTitle() + "\n" + text.getText();
        }
    }

    private static byte[] pictureOnTheSlide(DocumentProtection protection, Path file) throws Exception {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(300, 120)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.pageFlow(page -> page.addParagraph("Quarterly report"));
            session.protect(protection);
            session.render(PptxFixedLayoutBackend.builder().rasterSlides(DPI).build(), file);
        }
        try (InputStream written = Files.newInputStream(file); XMLSlideShow show = new XMLSlideShow(written)) {
            assertThat(show.getSlides()).hasSize(1);
            assertThat(show.getSlides().get(0).getShapes()).singleElement().isInstanceOf(XSLFPictureShape.class);
            return ((XSLFPictureShape) show.getSlides().get(0).getShapes().get(0)).getPictureData().getData();
        }
    }
}
