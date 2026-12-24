package com.demcha.compose.document.api;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.backend.fixed.FixedLayoutBackend;
import com.demcha.compose.document.backend.fixed.pptx.PptxFixedLayoutBackend;
import com.demcha.compose.document.output.DocumentProtection;
import com.demcha.compose.document.style.DocumentInsets;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFPictureShape;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A protected session rendered to slides. The PPTX backend cannot apply a password, so it has to
 * say so; and the PDF it renders for the picture of a raster slide must not get one either, or
 * the picture could not be read back from it.
 */
class SessionProtectionInPptxTest {

    private static final int DPI = 96;
    private static final String USER_PASSWORD = "user-key";
    private static final String OWNER_PASSWORD = "owner-key";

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
