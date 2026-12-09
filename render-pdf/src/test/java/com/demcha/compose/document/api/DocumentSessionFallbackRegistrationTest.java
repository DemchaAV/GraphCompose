package com.demcha.compose.document.api;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.backend.fixed.BackendProviders;
import com.demcha.compose.document.backend.fixed.FontMetricsProvider;
import com.demcha.compose.document.backend.fixed.MeasurementResources;
import com.demcha.compose.engine.measurement.TextMeasurementSystem;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontLibrary;
import com.demcha.compose.font.FontName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pins when a document session checks its families' fallback chains, and that a failure
 * leaves it working: families register in any order, a chain naming a family never
 * registered is refused at the first layout or render with both names, and a refused
 * layout or a failed registration leaves the session as it was.
 */
class DocumentSessionFallbackRegistrationTest {

    private static final FontName BRAND = FontName.of("SessionFallbackBrand");
    private static final FontName SECOND_BRAND = FontName.of("SessionFallbackSecondBrand");
    private static final FontName MISSING = FontName.of("SessionFallbackMissing");
    private static final FontName UNLOADABLE = FontName.of("SessionFallbackUnloadable");

    @Test
    void aSessionRegistersAChainBeforeTheFamilyItNames() throws Exception {
        try (DocumentSession session = GraphCompose.document().create()) {
            session.registerFontFamily(lato(BRAND).fallback(SECOND_BRAND).build());
            session.registerFontFamily(lato(SECOND_BRAND).build());
            session.pageFlow(flow -> flow.addParagraph(paragraph -> paragraph.text("Text")));

            assertThat(session.layoutGraph().fragments()).isNotEmpty();
            assertThat(session.toPdfBytes()).isNotEmpty();
        }
    }

    @Test
    void aSessionRegistersAChainAfterTheFamilyItNames() throws Exception {
        try (DocumentSession session = GraphCompose.document().create()) {
            session.registerFontFamily(lato(SECOND_BRAND).build());
            session.registerFontFamily(lato(BRAND).fallback(SECOND_BRAND).build());
            session.pageFlow(flow -> flow.addParagraph(paragraph -> paragraph.text("Text")));

            assertThat(session.layoutGraph().fragments()).isNotEmpty();
            assertThat(session.toPdfBytes()).isNotEmpty();
        }
    }

    @Test
    void aBuilderRegistersFamiliesInAnyOrder() throws Exception {
        try (DocumentSession session = GraphCompose.document()
                .registerFontFamily(lato(BRAND).fallback(SECOND_BRAND).build())
                .registerFontFamily(lato(SECOND_BRAND).build())
                .create()) {
            session.pageFlow(flow -> flow.addParagraph(paragraph -> paragraph.text("Text")));

            assertThat(session.toPdfBytes()).isNotEmpty();
        }
    }

    @Test
    void aMemberNeverRegisteredIsRefusedAtTheFirstLayoutNamingBoth() throws Exception {
        try (DocumentSession session = GraphCompose.document()
                .registerFontFamily(lato(BRAND).fallback(FontName.AMIRI).fallback(MISSING).build())
                .create()) {
            session.pageFlow(flow -> flow.addParagraph(paragraph -> paragraph.text("Text")));

            assertThatThrownBy(session::layoutGraph)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining(BRAND.name())
                    .hasMessageContaining(MISSING.name());
        }
    }

    @Test
    void aMemberNeverRegisteredIsRefusedAtTheFirstRender() throws Exception {
        try (DocumentSession session = GraphCompose.document().create()) {
            session.registerFontFamily(lato(BRAND).fallback(MISSING).build());
            session.pageFlow(flow -> flow.addParagraph(paragraph -> paragraph.text("Text")));

            assertThatThrownBy(session::toPdfBytes)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining(BRAND.name())
                    .hasMessageContaining(MISSING.name());
        }
    }

    @Test
    void aSessionWhoseLayoutWasRefusedLaysOutOnceTheMemberIsRegistered() throws Exception {
        try (DocumentSession session = GraphCompose.document().create()) {
            session.registerFontFamily(lato(BRAND).fallback(MISSING).build());
            session.pageFlow(flow -> flow.addParagraph(paragraph -> paragraph.text("Text")));
            assertThatThrownBy(session::layoutGraph).isInstanceOf(IllegalArgumentException.class);

            session.registerFontFamily(lato(MISSING).build());

            assertThat(session.layoutGraph().fragments()).isNotEmpty();
            assertThat(session.toPdfBytes()).isNotEmpty();
        }
    }

    @Test
    void aRegistrationThatFailsLeavesTheSessionAsItWas() throws Exception {
        RecordingProvider provider = new RecordingProvider(BackendProviders.fontMetrics());
        FontMetricsProvider original = swapProvider(provider);
        try (DocumentSession session = GraphCompose.document().create()) {
            RecordingResources before = provider.opened.get(provider.opened.size() - 1);

            assertThatThrownBy(() -> session.registerFontFamily(lato(UNLOADABLE).build()))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(UNLOADABLE.name());
            assertThat(before.closed).as("the measurement in use stays open").isFalse();

            session.pageFlow(flow -> flow.addParagraph(paragraph -> paragraph.text("Text")));
            assertThat(session.layoutGraph().fragments()).isNotEmpty();

            session.registerFontFamily(lato(SECOND_BRAND).build());
            assertThat(provider.requested.get(provider.requested.size() - 1))
                    .as("the failed definition was not kept")
                    .extracting(FontFamilyDefinition::name)
                    .containsExactly(SECOND_BRAND);
            assertThat(before.closed).as("replaced once a rebuild succeeds").isTrue();
            assertThat(session.toPdfBytes()).isNotEmpty();
        } finally {
            swapProvider(original);
        }
    }

    private static FontMetricsProvider swapProvider(FontMetricsProvider provider) throws Exception {
        Field field = BackendProviders.class.getDeclaredField("fontMetrics");
        field.setAccessible(true);
        FontMetricsProvider previous = (FontMetricsProvider) field.get(null);
        field.set(null, provider);
        return previous;
    }

    private static FontFamilyDefinition.Builder lato(FontName name) {
        return FontFamilyDefinition.classpath(name, "fonts/google/lato/Lato-Regular.ttf");
    }

    /**
     * Delegates to the real provider, records what it was asked for and what it opened,
     * and fails to open any set holding {@link #UNLOADABLE}.
     */
    private static final class RecordingProvider implements FontMetricsProvider {
        private final FontMetricsProvider delegate;
        private final List<List<FontFamilyDefinition>> requested = new ArrayList<>();
        private final List<RecordingResources> opened = new ArrayList<>();

        RecordingProvider(FontMetricsProvider delegate) {
            this.delegate = delegate;
        }

        @Override
        public MeasurementResources openMeasurement(Collection<FontFamilyDefinition> customFontFamilies) {
            List<FontFamilyDefinition> families = List.copyOf(customFontFamilies);
            requested.add(families);
            for (FontFamilyDefinition family : families) {
                if (family.name().equals(UNLOADABLE)) {
                    throw new IllegalStateException("Unable to register PDF font family " + UNLOADABLE.name());
                }
            }
            RecordingResources resources = new RecordingResources(delegate.openMeasurement(families));
            opened.add(resources);
            return resources;
        }
    }

    private static final class RecordingResources implements MeasurementResources {
        private final MeasurementResources delegate;
        private boolean closed;

        RecordingResources(MeasurementResources delegate) {
            this.delegate = delegate;
        }

        @Override
        public FontLibrary fontLibrary() {
            return delegate.fontLibrary();
        }

        @Override
        public TextMeasurementSystem textMeasurementSystem() {
            return delegate.textMeasurementSystem();
        }

        @Override
        public void close() throws Exception {
            closed = true;
            delegate.close();
        }
    }
}
