package com.demcha.compose.testing;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.ConsoleAppender;
import ch.qos.logback.core.FileAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins this module's {@code logback-test.xml}: it is the only one on the test classpath
 * and configures the root logger, which it keeps at WARN, writing to the console only. Without
 * it Logback falls back to DEBUG on the console.
 */
class TestLoggingConfigurationTest {

    private static final String CONFIG = "logback-test.xml";

    @Test
    void thisModulesFileIsTheOnlyTestConfigurationAndConfiguresTheRoot() throws IOException {
        List<URL> configs = Collections.list(getClass().getClassLoader().getResources(CONFIG));
        URL testClasses = getClass().getProtectionDomain().getCodeSource().getLocation();

        assertThat(configs).singleElement()
                .hasToString(testClasses + CONFIG);
        assertThat(logger(org.slf4j.Logger.ROOT_LOGGER_NAME).getAppender("CONSOLE"))
                .as("the appender %s declares", CONFIG)
                .isInstanceOf(ConsoleAppender.class);
    }

    @Test
    void theRootWarnsToTheConsoleOnly() {
        Logger root = logger(org.slf4j.Logger.ROOT_LOGGER_NAME);

        assertThat(root.getLevel()).isEqualTo(Level.WARN);
        assertThat(appendersOf(root)).isNotEmpty().allMatch(ConsoleAppender.class::isInstance);
        assertThat(logger("com.demcha.compose").getEffectiveLevel()).isEqualTo(Level.WARN);
    }

    @Test
    void noLoggerWritesToAFile() {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();

        for (Logger logger : context.getLoggerList()) {
            assertThat(appendersOf(logger)).as(logger.getName()).noneMatch(FileAppender.class::isInstance);
        }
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
