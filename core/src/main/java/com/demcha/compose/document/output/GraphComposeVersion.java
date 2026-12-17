package com.demcha.compose.document.output;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Names the GraphCompose build that produced a document, as
 * {@code "GraphCompose <version>"} — the value meant for a rendered document's
 * default producer.
 *
 * <p>The version comes from {@code graphcompose-version.properties} next to
 * this class, whose {@code version} entry Maven filtering fills with the
 * project version when core is built. It is read once, on first use, and never
 * from anywhere else: no network, no clock, so two renders by the same build
 * name the same producer.</p>
 *
 * <p>When no version can be read the name stands alone as
 * {@code "GraphCompose"}: the resource is missing, cannot be parsed, has no
 * {@code version} entry, the entry is blank, or it still holds an unresolved
 * {@code ${...}} token because the classes were compiled without Maven
 * filtering (an IDE build). A release number is never written into the
 * source as a fallback.</p>
 */
final class GraphComposeVersion {

    /** The product name, and the whole producer when no version is known. */
    static final String NAME = "GraphCompose";

    /** The descriptor's name, resolved against this class's package. */
    static final String RESOURCE = "graphcompose-version.properties";

    private static final String PRODUCER = producerFrom(
            GraphComposeVersion.class.getResourceAsStream(RESOURCE));

    private GraphComposeVersion() {
    }

    /**
     * Returns the producer name for this build, read once from the bundled
     * descriptor.
     *
     * @return {@code "GraphCompose <version>"}, or {@code "GraphCompose"} when
     *         no usable version is bundled
     */
    static String producer() {
        return PRODUCER;
    }

    /**
     * Reads a version descriptor and names the producer it describes.
     *
     * <p>The stream is closed before this method returns. A {@code null} stream
     * stands for a missing resource.</p>
     *
     * @param descriptor the descriptor's content, or {@code null} when it is absent
     * @return {@code "GraphCompose <version>"}, or {@code "GraphCompose"} when
     *         the descriptor gives no usable version
     */
    static String producerFrom(InputStream descriptor) {
        if (descriptor == null) {
            return NAME;
        }
        Properties properties = new Properties();
        try (InputStream in = descriptor) {
            properties.load(in);
        } catch (IOException | RuntimeException unreadable) {
            // Properties.load rejects a malformed unicode escape with IllegalArgumentException.
            // Any failure here falls back: it runs in class initialisation, and a throw there
            // would make the class unusable for the rest of the JVM's life.
            return NAME;
        }
        String version = properties.getProperty("version");
        if (version == null || version.isBlank()) {
            return NAME;
        }
        String trimmed = version.trim();
        if (trimmed.contains("${")) {
            return NAME;
        }
        return NAME + " " + trimmed;
    }
}
