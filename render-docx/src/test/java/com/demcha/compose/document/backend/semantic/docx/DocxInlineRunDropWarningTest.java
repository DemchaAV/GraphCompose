package com.demcha.compose.document.backend.semantic.docx;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.style.DocumentInsets;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Covers the signal for inline runs the DOCX export cannot carry.
 *
 * <p>{@code ParagraphNode.inlineTextRuns()} keeps text and highlight chips but
 * drops image / shape / SVG runs by contract, so a paragraph's icons vanish
 * from the DOCX while its text survives. Block-level drops already warn once
 * per node kind; without the inline mirror the only observable difference
 * between "rendered" and "lost" was opening the file. The warning is the
 * whole of what makes the inline drop visible, which makes it worth a test.</p>
 *
 * <p>Every inline run the model has is written now — pictures, SVG icons and shapes as
 * pictures (see {@code DocxInlinePictureTest} and {@code DocxInlineShapeTest}) — so the
 * warning is what a run kind added later, and not taught to this export, would raise.</p>
 */
class DocxInlineRunDropWarningTest {

    private ListAppender<ILoggingEvent> appender;
    private ch.qos.logback.classic.Logger logger;
    private Level restoreLevel;
    private boolean restoreAdditive;

    /**
     * Sets the level this test reads at, rather than inheriting whatever the test
     * logging configuration gives this logger: above WARN, every "nothing was dropped"
     * assertion below would pass without proving anything. A canary warning shaped
     * like the export's own, logged through the same logger and found by the same
     * filter before each test, proves the capture would see one. While attached the
     * events go to the capture only, not to the console as well.
     */
    @BeforeEach
    void captureWarnings() {
        logger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(DocxSemanticBackend.class);
        restoreLevel = logger.getLevel();
        restoreAdditive = logger.isAdditive();
        logger.setLevel(Level.WARN);
        logger.setAdditive(false);
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        String canary = "DocxSemanticBackend: dropping inline 'canary' run(s)";
        logger.warn(canary);
        assertThat(inlineDropWarnings())
                .as("the capture receives WARN, so an absent warning is a real absence")
                .containsExactly(canary);
        appender.list.clear();
    }

    @AfterEach
    void releaseAppender() {
        logger.detachAppender(appender);
        appender.stop();
        logger.setLevel(restoreLevel);
        logger.setAdditive(restoreAdditive);
    }

    private List<String> inlineDropWarnings() {
        return appender.list.stream()
                .filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage)
                .filter(message -> message.contains("dropping inline"))
                .toList();
    }

    @Test
    void everyKindOfInlineRunReachesWordAndNoneIsDropped() throws Exception {
        com.demcha.compose.document.style.DocumentColor ink = com.demcha.compose.document.style.DocumentColor.rgb(255, 0, 0);
        com.demcha.compose.document.svg.SvgIcon icon = com.demcha.compose.document.svg.SvgIcon.parse(
                "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'><circle cx='12' cy='12' r='10'/></svg>");
        byte[] docx;
        try (DocumentSession document = GraphCompose.document()
                .pageSize(400, 200)
                .margin(DocumentInsets.of(20))
                .create()) {
            document.pageFlow(page -> page.addParagraph(p -> p
                    .inlineText("before ")
                    .dot(6, ink)
                    .inlineText(" middle ")
                    .arrow(8, com.demcha.compose.document.style.ShapeOutline.Direction.RIGHT, ink)
                    .inlineSvgIcon(icon, 10)
                    .inlineText(" after")));
            docx = document.export(new DocxSemanticBackend());
        }

        assertThat(inlineDropWarnings()).isEmpty();
        try (XWPFDocument opened = new XWPFDocument(new ByteArrayInputStream(docx))) {
            assertThat(opened.getParagraphs().get(0).getText())
                    .contains("before").contains("middle").contains("after");
            assertThat(opened.getAllPictures()).as("the dot, the arrow and the icon").hasSize(3);
        }
    }

    @Test
    void textOnlyParagraphsStayQuiet() throws Exception {
        try (DocumentSession document = GraphCompose.document()
                .pageSize(400, 200)
                .margin(DocumentInsets.of(20))
                .create()) {
            document.pageFlow(page -> page.addParagraph("plain text only"));
            document.export(new DocxSemanticBackend());
        }

        assertThat(inlineDropWarnings()).isEmpty();
    }
}
