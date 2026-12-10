package com.demcha.compose.font;

import com.demcha.compose.document.api.Beta;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;

/**
 * Describes a reusable font family in backend-neutral terms.
 *
 * <p>A definition records the logical family name plus either a standard-font
 * descriptor or binary font sources. Backends materialize those descriptors into
 * their own concrete font objects during measurement or rendering.</p>
 */
public final class FontFamilyDefinition {

    private final FontName name;
    private final String wordFamily;
    private final Standard14Family standard14Family;
    private final FontSourceSet fontSourceSet;
    private final List<FontName> fallbacks;

    private FontFamilyDefinition(FontName name,
                                 String wordFamily,
                                 Standard14Family standard14Family,
                                 FontSourceSet fontSourceSet,
                                 List<FontName> fallbacks) {
        this.name = Objects.requireNonNull(name, "name");
        this.wordFamily = Objects.requireNonNull(wordFamily, "wordFamily");
        this.standard14Family = standard14Family;
        this.fontSourceSet = fontSourceSet;
        this.fallbacks = FontFallbackResolver.normalizeChain(name, fallbacks);
        if ((standard14Family == null) == (fontSourceSet == null)) {
            throw new IllegalArgumentException("Exactly one font descriptor must be provided.");
        }
    }

    /**
     * Returns the logical font family name.
     *
     * @return logical family
     */
    public FontName name() {
        return name;
    }

    /**
     * Returns the family name used by Word-style backends.
     *
     * @return word family name
     */
    public String wordFamily() {
        return wordFamily;
    }

    /**
     * Returns the standard 14 PDF font descriptor when this family maps to a
     * built-in font.
     *
     * @return optional standard font descriptor
     */
    public Optional<Standard14Family> standard14Family() {
        return Optional.ofNullable(standard14Family);
    }

    /**
     * Returns binary font sources when this family is backed by font files or
     * classpath resources.
     *
     * @return optional font sources
     */
    public Optional<FontSourceSet> fontSourceSet() {
        return Optional.ofNullable(fontSourceSet);
    }

    /**
     * Returns the families tried, in order, for a character this family cannot draw.
     *
     * <p>Each member is resolved through {@link FontLibrary#resolveFamily(FontName)}; the
     * chain holds no duplicates and never this family itself. A family's chain is not
     * transitive: the chains of its members are not consulted. A character no member
     * covers is drawn in this family, as it is with no chain. The chain is walked in the
     * face the text is set in; see {@link FontFallbackResolver} for the full rule.</p>
     *
     * <p><b>Experimental</b> — see {@code docs/api-stability.md}. Layout measures
     * text through the chain; the PDF backend draws each run of a paragraph, a
     * highlight chip or a table cell in the family the chain gives it, and the DOCX
     * export writes each run in that family. All three cut text at whitespace first
     * and resolve each stretch on its own, so a space this family draws stays in this
     * family also between two words a fallback family draws. The PDF backend does not
     * consult the chain for the text of a repeating header or footer, and the PPTX
     * backend consults none: in both, a character the family cannot draw is still
     * replaced with {@code '?'}.</p>
     *
     * @return the chain, unmodifiable; empty by default
     * @since 2.6.0
     */
    @Beta
    public List<FontName> fallbacks() {
        return fallbacks;
    }

    /**
     * Returns a copy of this definition with {@code chain} as its fallback chain.
     *
     * <p>The way to give a chain to a definition the library ships, such as a
     * {@link DefaultFonts#bundledFamilies() bundled family} or a standard-14 one:
     * register the copy in its place. The chain replaces the current one; an empty chain
     * removes it. Members are normalized as {@link #fallbacks()} describes.</p>
     *
     * <p><b>Experimental</b> — see {@code docs/api-stability.md}. Which backends
     * consult the chain is listed under {@link #fallbacks()}.</p>
     *
     * @param chain the families tried after this one, in order
     * @return a definition identical to this one in every other respect
     * @throws NullPointerException if {@code chain} or a member is {@code null}
     * @since 2.6.0
     */
    @Beta
    public FontFamilyDefinition withFallbacks(List<FontName> chain) {
        return new FontFamilyDefinition(name, wordFamily, standard14Family, fontSourceSet,
                Objects.requireNonNull(chain, "chain"));
    }

    /**
     * Creates a standard 14 font family descriptor.
     *
     * @param name logical family name
     * @param regular standard regular face identifier
     * @param bold standard bold face identifier
     * @param italic standard italic face identifier
     * @param boldItalic standard bold-italic face identifier
     * @return font family descriptor
     */
    public static FontFamilyDefinition standard14(FontName name,
                                                  String regular,
                                                  String bold,
                                                  String italic,
                                                  String boldItalic) {
        return new FontFamilyDefinition(
                name,
                name.name(),
                new Standard14Family(regular, bold, italic, boldItalic),
                null,
                List.of());
    }

    /**
     * Starts a classpath-backed custom font family definition.
     *
     * @param name logical family name
     * @param regularResource classpath resource for the regular face
     * @return custom font builder
     */
    public static Builder classpath(FontName name, String regularResource) {
        return new Builder(name, new ClasspathFontSource(regularResource));
    }

    /**
     * Starts a classpath-backed custom font family definition.
     *
     * @param name logical family name
     * @param regularResource classpath resource for the regular face
     * @return custom font builder
     */
    public static Builder classpath(String name, String regularResource) {
        return classpath(FontName.of(name), regularResource);
    }

    /**
     * Starts a file-backed custom font family definition.
     *
     * @param name logical family name
     * @param regularPath regular font file
     * @return custom font builder
     */
    public static Builder files(FontName name, Path regularPath) {
        return new Builder(name, new FileFontSource(regularPath));
    }

    /**
     * Starts a file-backed custom font family definition.
     *
     * @param name logical family name
     * @param regularPath regular font file
     * @return custom font builder
     */
    public static Builder files(String name, Path regularPath) {
        return files(FontName.of(name), regularPath);
    }

    /**
     * Backend-neutral descriptor for a standard 14 font family.
     *
     * @param regular regular face identifier
     * @param bold bold face identifier
     * @param italic italic face identifier
     * @param boldItalic bold-italic face identifier
     */
    public record Standard14Family(String regular, String bold, String italic, String boldItalic) {
        /**
         * Creates a validated standard font descriptor.
         */
        public Standard14Family {
            Objects.requireNonNull(regular, "regular");
            Objects.requireNonNull(bold, "bold");
            Objects.requireNonNull(italic, "italic");
            Objects.requireNonNull(boldItalic, "boldItalic");
        }
    }

    /**
     * Backend-neutral binary sources for a four-face font family.
     *
     * @param regular regular face source
     * @param bold bold face source
     * @param italic italic face source
     * @param boldItalic bold-italic face source
     */
    public record FontSourceSet(FontBinarySource regular,
                                FontBinarySource bold,
                                FontBinarySource italic,
                                FontBinarySource boldItalic) {
        /**
         * Creates a validated source set.
         */
        public FontSourceSet {
            Objects.requireNonNull(regular, "regular");
            Objects.requireNonNull(bold, "bold");
            Objects.requireNonNull(italic, "italic");
            Objects.requireNonNull(boldItalic, "boldItalic");
        }
    }

    /**
     * Backend-neutral binary font source.
     */
    public interface FontBinarySource {
        /**
         * Opens a new stream for the font data.
         *
         * @return input stream owned by the caller
         * @throws IOException if the source cannot be opened
         */
        InputStream openStream() throws IOException;

        /**
         * Describes this source for diagnostics and cache keys.
         *
         * @return source description
         */
        String description();
    }

    /**
     * Builder for file- or classpath-backed custom font families.
     */
    public static final class Builder {
        private final FontName name;
        private final FontBinarySource regular;
        private FontBinarySource bold;
        private FontBinarySource italic;
        private FontBinarySource boldItalic;
        private String wordFamily;
        private final List<FontName> fallbacks = new ArrayList<>();

        private Builder(FontName name, FontBinarySource regular) {
            this.name = Objects.requireNonNull(name, "name");
            this.regular = Objects.requireNonNull(regular, "regular");
            this.wordFamily = name.name();
        }

        /**
         * Sets the Word-style family name.
         *
         * @param wordFamily word family name
         * @return this builder
         */
        public Builder wordFamily(String wordFamily) {
            this.wordFamily = Objects.requireNonNull(wordFamily, "wordFamily").trim();
            return this;
        }

        /**
         * Sets the bold face from a classpath resource.
         *
         * @param resourcePath resource path
         * @return this builder
         */
        public Builder boldResource(String resourcePath) {
            this.bold = new ClasspathFontSource(resourcePath);
            return this;
        }

        /**
         * Sets the italic face from a classpath resource.
         *
         * @param resourcePath resource path
         * @return this builder
         */
        public Builder italicResource(String resourcePath) {
            this.italic = new ClasspathFontSource(resourcePath);
            return this;
        }

        /**
         * Sets the bold-italic face from a classpath resource.
         *
         * @param resourcePath resource path
         * @return this builder
         */
        public Builder boldItalicResource(String resourcePath) {
            this.boldItalic = new ClasspathFontSource(resourcePath);
            return this;
        }

        /**
         * Sets the bold face from a file path.
         *
         * @param path font file path
         * @return this builder
         */
        public Builder boldPath(Path path) {
            this.bold = new FileFontSource(path);
            return this;
        }

        /**
         * Sets the italic face from a file path.
         *
         * @param path font file path
         * @return this builder
         */
        public Builder italicPath(Path path) {
            this.italic = new FileFontSource(path);
            return this;
        }

        /**
         * Sets the bold-italic face from a file path.
         *
         * @param path font file path
         * @return this builder
         */
        public Builder boldItalicPath(Path path) {
            this.boldItalic = new FileFontSource(path);
            return this;
        }

        /**
         * Appends {@code next} to the families tried for a character this family cannot
         * draw. Call it once per family, in the order they are tried; the built chain is
         * normalized as {@link FontFamilyDefinition#fallbacks()} describes.
         *
         * <p><b>Experimental</b> — see {@code docs/api-stability.md}. Which backends
         * consult the chain is listed under {@link FontFamilyDefinition#fallbacks()}.</p>
         *
         * @param next the family tried after those already added
         * @return this builder
         * @throws NullPointerException if {@code next} is {@code null}
         * @since 2.6.0
         */
        @Beta
        public Builder fallback(FontName next) {
            fallbacks.add(Objects.requireNonNull(next, "next"));
            return this;
        }

        /**
         * Builds an immutable custom font family definition.
         *
         * @return font family definition
         */
        public FontFamilyDefinition build() {
            FontBinarySource resolvedBold = bold != null ? bold : regular;
            FontBinarySource resolvedItalic = italic != null ? italic : regular;
            FontBinarySource resolvedBoldItalic = boldItalic != null
                    ? boldItalic
                    : (bold != null ? bold : (italic != null ? italic : regular));

            return new FontFamilyDefinition(
                    name,
                    wordFamily,
                    null,
                    new FontSourceSet(regular, resolvedBold, resolvedItalic, resolvedBoldItalic),
                    fallbacks);
        }
    }

    record ClasspathFontSource(String resourcePath) implements FontBinarySource {
        ClasspathFontSource {
            Objects.requireNonNull(resourcePath, "resourcePath");
        }

        @Override
        public InputStream openStream() {
            String normalizedPath = resourcePath.startsWith("/") ? resourcePath : "/" + resourcePath;
            InputStream inputStream = FontFamilyDefinition.class.getResourceAsStream(normalizedPath);
            if (inputStream == null) {
                throw new IllegalArgumentException(missingResourceMessage(normalizedPath));
            }
            return inputStream;
        }

        /**
         * Descriptor the fonts artifact ships, naming its own version.
         *
         * <p>Reading the version off the artifact is what lets this class say something
         * true about a consumer's setup without knowing anything about the artifact's
         * history. The alternative it replaced was a map from family folder to the
         * version that introduced it — five entries and growing, kept in step by hand,
         * in a class that otherwise knows nothing about which fonts exist.</p>
         *
         * <p>Its absence does not mean the artifact is absent. The descriptor itself only
         * ships from 1.1.0, so every consumer of the one release published before it has
         * the fonts and no descriptor — which is why presence is asked separately below.</p>
         */
        private static final String FONTS_ARTIFACT_DESCRIPTOR = "/fonts/graph-compose-fonts.properties";

        /**
         * A face that has shipped in every release of the font artifact, used to answer
         * whether the artifact is on the classpath <em>at all</em>.
         *
         * <p>The descriptor cannot answer that. It is newer than the artifact, so a
         * missing descriptor is ambiguous — no artifact, or one that predates the
         * descriptor — and those two need opposite advice: add the dependency, or upgrade
         * the one you have. Reading the version and detecting presence are two questions,
         * and only the second can be asked of a release that shipped before either
         * mechanism existed.</p>
         */
        private static final String LONG_STANDING_FACE = "/fonts/google/lato/Lato-Regular.ttf";

        /** The fonts artifact's version, or {@code null} when it is not on the classpath. */
        private static final String BUNDLED_FONTS_VERSION = readBundledFontsVersion();

        private static String readBundledFontsVersion() {
            try (InputStream descriptor =
                         FontFamilyDefinition.class.getResourceAsStream(FONTS_ARTIFACT_DESCRIPTOR)) {
                if (descriptor == null) {
                    return null;
                }
                Properties properties = new Properties();
                properties.load(descriptor);
                String version = properties.getProperty("version");
                return version == null || version.isBlank() ? null : version.trim();
            } catch (IOException e) {
                return null;
            }
        }

        /**
         * Builds the not-found message for a bundled font resource.
         *
         * <p>Three setups produce a missing bundled font and each needs different advice.
         * The artifact may not be on the classpath at all — the fonts moved out of the
         * core jar in v1.8.0, and a build that never added the new dependency reaches
         * here. It may be present and older than the family being asked for, in which
         * case telling the reader to add a dependency they already have is the one answer
         * guaranteed not to help. And it may be present, older, and old enough to predate
         * the descriptor that would have named its version — the state every consumer of
         * the one release published before that descriptor is in.</p>
         *
         * <p>So presence and version are asked separately. A long-standing face answers
         * the first for any release ever published; the descriptor answers the second for
         * those new enough to carry it, and the message quotes the version the consumer
         * actually has rather than the version that introduced the family — the fact that
         * identifies the problem, and one that needs no list to stay true.</p>
         */
        static String missingResourceMessage(String normalizedPath,
                                             String bundledFontsVersion,
                                             boolean fontArtifactPresent) {
            if (!normalizedPath.startsWith("/fonts/google/")) {
                return "Classpath font resource not found: " + normalizedPath;
            }
            if (!fontArtifactPresent) {
                return "Bundled font resource not found: " + normalizedPath
                        + ". The bundled Google fonts ship in a separate artifact since v1.8.0 — "
                        + "add the dependency io.github.demchaav:graph-compose-fonts (or the "
                        + "io.github.demchaav:graph-compose-bundle aggregate) to your build to use "
                        + "them, or register your own font with FontFamilyDefinition. "
                        + "See https://github.com/DemchaAV/GraphCompose/blob/main/docs/migration/v1.8.0-fonts.md";
            }
            String which = bundledFontsVersion == null
                    ? "predates 1.1.0"
                    : "is " + bundledFontsVersion;
            return "Bundled font resource not found: " + normalizedPath
                    + ". The io.github.demchaav:graph-compose-fonts on your classpath "
                    + which + " and does not carry it — upgrade that dependency "
                    + "(or the io.github.demchaav:graph-compose-bundle aggregate) to a version "
                    + "that does, or register your own font with FontFamilyDefinition.";
        }

        private static String missingResourceMessage(String normalizedPath) {
            return missingResourceMessage(normalizedPath, BUNDLED_FONTS_VERSION,
                    FontFamilyDefinition.class.getResource(LONG_STANDING_FACE) != null);
        }

        @Override
        public String description() {
            return resourcePath;
        }
    }

    private record FileFontSource(Path path) implements FontBinarySource {
        private FileFontSource {
            Objects.requireNonNull(path, "path");
        }

        @Override
        public InputStream openStream() throws IOException {
            return Files.newInputStream(path);
        }

        @Override
        public String description() {
            return path.toAbsolutePath().toString();
        }
    }
}
