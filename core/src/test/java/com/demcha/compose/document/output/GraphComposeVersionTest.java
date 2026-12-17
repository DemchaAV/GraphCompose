package com.demcha.compose.document.output;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins how {@link GraphComposeVersion} names the producer: the bundled version
 * when one is readable, the bare product name otherwise.
 */
class GraphComposeVersionTest {

    private static InputStream descriptor(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.ISO_8859_1));
    }

    @Test
    void namesTheVersionTheDescriptorCarries() {
        assertThat(GraphComposeVersion.producerFrom(descriptor("version=2.6.1\n")))
                .isEqualTo("GraphCompose 2.6.1");
        assertThat(GraphComposeVersion.producerFrom(descriptor("# comment\nversion=2.7.0-SNAPSHOT\n")))
                .isEqualTo("GraphCompose 2.7.0-SNAPSHOT");
    }

    @Test
    void trimsSurroundingWhitespaceFromTheVersion() {
        assertThat(GraphComposeVersion.producerFrom(descriptor("version =  2.6.1  \n")))
                .isEqualTo("GraphCompose 2.6.1");
    }

    @Test
    void missingResourceFallsBackToTheBareName() {
        assertThat(GraphComposeVersion.producerFrom(null)).isEqualTo("GraphCompose");
    }

    @Test
    void descriptorWithoutAVersionEntryFallsBackToTheBareName() {
        assertThat(GraphComposeVersion.producerFrom(descriptor("name=GraphCompose\n")))
                .isEqualTo("GraphCompose");
        assertThat(GraphComposeVersion.producerFrom(descriptor("")))
                .isEqualTo("GraphCompose");
    }

    @Test
    void blankVersionFallsBackToTheBareName() {
        assertThat(GraphComposeVersion.producerFrom(descriptor("version=\n")))
                .isEqualTo("GraphCompose");
        assertThat(GraphComposeVersion.producerFrom(descriptor("version=   \n")))
                .isEqualTo("GraphCompose");
    }

    @Test
    void unfilteredPlaceholderFallsBackToTheBareName() {
        assertThat(GraphComposeVersion.producerFrom(descriptor("version=${project.version}\n")))
                .isEqualTo("GraphCompose");
    }

    @Test
    void streamThatFailsToReadFallsBackToTheBareName() {
        InputStream failing = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("unreadable");
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                throw new IOException("unreadable");
            }
        };

        assertThat(GraphComposeVersion.producerFrom(failing)).isEqualTo("GraphCompose");
    }

    @Test
    void streamThatFailsUncheckedFallsBackToTheBareName() {
        InputStream failing = new InputStream() {
            @Override
            public int read() {
                throw new IllegalStateException("unreadable");
            }

            @Override
            public int read(byte[] b, int off, int len) {
                throw new IllegalStateException("unreadable");
            }
        };

        assertThat(GraphComposeVersion.producerFrom(failing)).isEqualTo("GraphCompose");
    }

    @Test
    void malformedDescriptorFallsBackToTheBareName() {
        assertThat(GraphComposeVersion.producerFrom(descriptor("version=\\uZZZZ\n")))
                .isEqualTo("GraphCompose");
    }

    @Test
    void closesTheDescriptorItRead() {
        AtomicBoolean closed = new AtomicBoolean();
        InputStream tracked = new ByteArrayInputStream(
                "version=2.6.1\n".getBytes(StandardCharsets.ISO_8859_1)) {
            @Override
            public void close() throws IOException {
                closed.set(true);
                super.close();
            }
        };

        GraphComposeVersion.producerFrom(tracked);

        assertThat(closed).isTrue();
    }

    @Test
    void bundledDescriptorCarriesTheBuildVersion() throws IOException {
        Properties bundled = new Properties();
        try (InputStream in = GraphComposeVersion.class.getResourceAsStream(GraphComposeVersion.RESOURCE)) {
            assertThat(in).as("bundled %s", GraphComposeVersion.RESOURCE).isNotNull();
            bundled.load(in);
        }
        String version = bundled.getProperty("version");

        assertThat(version).matches("\\d+\\.\\d+\\.\\d+(-[A-Za-z0-9.]+)?");
        assertThat(GraphComposeVersion.producer()).isEqualTo("GraphCompose " + version);
    }
}
