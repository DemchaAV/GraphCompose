package com.demcha.compose.document.backend.fixed.pdf;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.ConsoleAppender;
import ch.qos.logback.core.FileAppender;
import com.demcha.compose.engine.render.pdf.PdfFont;
import com.demcha.compose.engine.render.pdf.helpers.PdfWatermarkRenderer;
import com.demcha.compose.font.FontLibrary;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins this module's {@code logback-test.xml}: it, and not the {@code logback.xml} core's
 * test-jar carries, configures the test run; it writes to the console only; it silences the
 * loggers whose events the tests provoke on purpose, while the class loggers beneath the
 * render logger keep warning.
 */
class PdfTestLoggingConfigurationTest {

    @Test
    void theRootWarnsToTheConsoleOnly() {
        Logger root = logger(org.slf4j.Logger.ROOT_LOGGER_NAME);

        assertThat(root.getLevel()).isEqualTo(Level.WARN);
        assertThat(appendersOf(root)).isNotEmpty().allMatch(ConsoleAppender.class::isInstance);
    }

    @Test
    void noLoggerWritesToAFile() {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();

        for (Logger logger : context.getLoggerList()) {
            assertThat(appendersOf(logger)).as(logger.getName()).noneMatch(FileAppender.class::isInstance);
        }
    }

    @Test
    void theLoggersTheTestsProvokeOnPurposeAreSilenced() {
        assertThat(logger("com.demcha.compose.engine.render").getEffectiveLevel()).isEqualTo(Level.OFF);
        assertThat(logger("com.demcha.compose.engine.render.pdf.glyph-fallback").getEffectiveLevel())
                .isEqualTo(Level.OFF);
        assertThat(logger(FontLibrary.class.getName()).getEffectiveLevel()).isEqualTo(Level.OFF);
        assertThat(logger("com.demcha.compose.document.lifecycle").getEffectiveLevel()).isEqualTo(Level.OFF);
    }

    @Test
    void classLoggersBeneathTheRenderLoggerStillWarn() {
        assertThat(logger(PdfFont.class.getName()).getEffectiveLevel()).isEqualTo(Level.WARN);
        assertThat(logger(PdfWatermarkRenderer.class.getName()).getEffectiveLevel()).isEqualTo(Level.WARN);
    }

    private static Logger logger(String name) {
        return (Logger) LoggerFactory.getLogger(name);
    }

    private static List<Appender<ILoggingEvent>> appendersOf(Logger logger) {
        List<Appender<ILoggingEvent>> appenders = new ArrayList<>();
        for (Iterator<Appender<ILoggingEvent>> it = logger.iteratorForAppenders(); it.hasNext(); ) {
            appenders.add(it.next());
        }
        return appenders;
    }
}
