package com.demcha.compose.font;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pins where a fallback chain lives: on a {@link FontFamilyDefinition}, from its builder or
 * a copy, and in a {@link FontLibrary}, which hands the chains to a resolver.
 */
class FontFallbackChainTest {

    private static final FontName BRAND = FontName.of("Brand Sans");
    private static final FontName ARABIC = FontName.of("Arabic Only");
    private static final FontName EMOJI = FontName.of("Emoji Only");

    private ListAppender<ILoggingEvent> appender;
    private ch.qos.logback.classic.Logger logger;

    @BeforeEach
    void captureWarnings() {
        FontLibrary.WARNED_FACE_ALIASES.clear();
        logger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(FontLibrary.class);
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.WARN);
    }

    @AfterEach
    void releaseAppender() {
        logger.detachAppender(appender);
        FontLibrary.WARNED_FACE_ALIASES.clear();
    }

    private static FontFamilyDefinition.Builder brand() {
        return FontFamilyDefinition.files(BRAND, Path.of("brand-regular.ttf"));
    }

    @Test
    void aDefinitionHasNoChainByDefault() {
        assertThat(brand().build().fallbacks()).isEmpty();
        assertThat(DefaultFonts.bundledFamilies()).allSatisfy(family -> assertThat(family.fallbacks()).isEmpty());
    }

    @Test
    void theBuilderAppendsInOrder() {
        FontFamilyDefinition definition = brand().fallback(ARABIC).fallback(EMOJI).build();

        assertThat(definition.fallbacks()).containsExactly(ARABIC, EMOJI);
    }

    @Test
    void theChainIsNormalized() {
        FontFamilyDefinition definition = brand()
                .fallback(ARABIC)
                .fallback(BRAND)
                .fallback(FontName.DEFAULT)
                .fallback(FontName.HELVETICA_BOLD)
                .fallback(ARABIC)
                .build();

        assertThat(definition.fallbacks()).containsExactly(ARABIC, FontName.HELVETICA);
    }

    @Test
    void theChainIsUnmodifiable() {
        FontFamilyDefinition definition = brand().fallback(ARABIC).build();

        assertThatThrownBy(() -> definition.fallbacks().add(EMOJI))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void theBuilderRefusesANullFamily() {
        assertThatThrownBy(() -> brand().fallback(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void withFallbacksCopiesEverythingElse() {
        FontFamilyDefinition original = brand().wordFamily("Brand Word").boldPath(Path.of("brand-bold.ttf")).build();

        FontFamilyDefinition copy = original.withFallbacks(List.of(ARABIC));

        assertThat(copy).isNotSameAs(original);
        assertThat(copy.fallbacks()).containsExactly(ARABIC);
        assertThat(original.fallbacks()).isEmpty();
        assertThat(copy.name()).isEqualTo(original.name());
        assertThat(copy.wordFamily()).isEqualTo("Brand Word");
        assertThat(copy.fontSourceSet()).isEqualTo(original.fontSourceSet());
        assertThat(copy.standard14Family()).isEmpty();
    }

    @Test
    void withFallbacksGivesAShippedFamilyAChain() {
        FontFamilyDefinition helvetica = DefaultFonts.standardFamilies().stream()
                .filter(family -> family.name().equals(FontName.HELVETICA))
                .findFirst()
                .orElseThrow();

        FontFamilyDefinition copy = helvetica.withFallbacks(List.of(ARABIC, EMOJI));

        assertThat(copy.fallbacks()).containsExactly(ARABIC, EMOJI);
        assertThat(copy.standard14Family()).isEqualTo(helvetica.standard14Family());
        assertThat(copy.wordFamily()).isEqualTo(helvetica.wordFamily());
    }

    @Test
    void withFallbacksReplacesAndAnEmptyChainRemoves() {
        FontFamilyDefinition definition = brand().fallback(ARABIC).build();

        assertThat(definition.withFallbacks(List.of(EMOJI)).fallbacks()).containsExactly(EMOJI);
        assertThat(definition.withFallbacks(List.of()).fallbacks()).isEmpty();
    }

    @Test
    void withFallbacksRefusesNulls() {
        FontFamilyDefinition definition = brand().build();
        List<FontName> withNull = new ArrayList<>();
        withNull.add(null);

        assertThatThrownBy(() -> definition.withFallbacks(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> definition.withFallbacks(withNull)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void withFallbacksCopiesTheList() {
        List<FontName> chain = new ArrayList<>(List.of(ARABIC));
        FontFamilyDefinition definition = brand().build().withFallbacks(chain);

        chain.add(EMOJI);

        assertThat(definition.fallbacks()).containsExactly(ARABIC);
    }

    @Test
    void aLibraryKnowsNoChainUntilOneIsRegistered() {
        FontLibrary library = new FontLibrary();

        assertThat(library.fallbacksOf(BRAND)).isEmpty();
        assertThat(library.fallbacksOf(null)).isEmpty();
    }

    @Test
    void aLibraryStoresReplacesAndRemovesAChain() {
        FontLibrary library = new FontLibrary();

        library.registerFallbacks(BRAND, List.of(ARABIC, EMOJI, ARABIC, BRAND));
        assertThat(library.fallbacksOf(BRAND)).containsExactly(ARABIC, EMOJI);

        library.registerFallbacks(BRAND, List.of(EMOJI));
        assertThat(library.fallbacksOf(BRAND)).containsExactly(EMOJI);

        library.registerFallbacks(BRAND, List.of());
        assertThat(library.fallbacksOf(BRAND)).isEmpty();
    }

    @Test
    void aLibraryResolvesFamiliesSilently() {
        FontLibrary library = new FontLibrary();

        library.registerFallbacks(FontName.HELVETICA_BOLD, List.of(ARABIC));

        assertThat(library.fallbacksOf(FontName.HELVETICA)).containsExactly(ARABIC);
        assertThat(library.fallbacksOf(FontName.DEFAULT)).containsExactly(ARABIC);
        assertThat(library.fallbacksOf(null)).containsExactly(ARABIC);
        assertThat(library.fallbacksOf(FontName.HELVETICA_OBLIQUE)).containsExactly(ARABIC);
        assertThat(appender.list).isEmpty();
    }

    @Test
    void aChainRegistersNoFont() {
        FontLibrary library = new FontLibrary();

        library.registerFallbacks(BRAND, List.of(ARABIC));

        assertThat(library.availableFonts()).isEmpty();
    }

    @Test
    void aLibraryRefusesNulls() {
        FontLibrary library = new FontLibrary();
        List<FontName> withNull = new ArrayList<>();
        withNull.add(null);

        assertThatThrownBy(() -> library.registerFallbacks(null, List.of(ARABIC)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> library.registerFallbacks(BRAND, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> library.registerFallbacks(BRAND, withNull))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> library.fallbackResolver(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void theStoredChainIsUnmodifiable() {
        FontLibrary library = new FontLibrary();
        library.registerFallbacks(BRAND, List.of(ARABIC));

        assertThatThrownBy(() -> library.fallbacksOf(BRAND).add(EMOJI))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void theLibraryHandsItsChainsToAResolverAsOfTheCall() {
        FontLibrary library = new FontLibrary();
        library.registerFallbacks(BRAND, List.of(ARABIC));
        GlyphCoverage coverage = (family, face, codePoint) -> family.equals(ARABIC) || family.equals(EMOJI);

        FontFallbackResolver resolver = library.fallbackResolver(coverage);
        library.registerFallbacks(BRAND, List.of(EMOJI));
        library.registerFallbacks(ARABIC, List.of(EMOJI));

        assertThat(resolver.resolve(BRAND, FontFace.REGULAR, 0x0627)).isEqualTo(ARABIC);
        assertThat(resolver.hasFallbacks(ARABIC)).isFalse();
        assertThat(library.fallbackResolver(coverage).resolve(BRAND, FontFace.REGULAR, 0x0627)).isEqualTo(EMOJI);
    }

    @Test
    void aDefinitionsChainReachesTheResolverThroughTheLibrary() {
        FontFamilyDefinition definition = brand().fallback(ARABIC).build();
        FontLibrary library = new FontLibrary();
        library.registerFallbacks(definition.name(), definition.fallbacks());
        GlyphCoverage coverage = (family, face, codePoint) ->
                family.equals(BRAND) ? codePoint < 0x80 : family.equals(ARABIC);

        assertThat(library.fallbackResolver(coverage).split(BRAND, FontFace.ITALIC, "ok ا"))
                .containsExactly(
                        new FontFallbackResolver.Segment(0, 3, BRAND),
                        new FontFallbackResolver.Segment(3, 4, ARABIC));
    }
}
