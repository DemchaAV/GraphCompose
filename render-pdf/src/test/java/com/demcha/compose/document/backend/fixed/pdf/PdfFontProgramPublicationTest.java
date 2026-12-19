package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.font.DefaultFonts;
import com.demcha.compose.font.FontFamilyDefinition.FontBinarySource;
import org.apache.fontbox.ttf.GlyphTable;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TTFTable;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.fontbox.ttf.model.GsubData;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.RandomAccessRead;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedConstruction;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pins which parsed font programs {@link PdfFontLoader} shares between threads: only one
 * whose lazily written state is settled, so that no thread writes to it afterwards.
 *
 * <p>fontbox 3.0.8 reads every table it keeps while it parses, so a program it returns has
 * nothing left for settling to fail on, and no font file reaches these failures. The tests
 * put one table of a parsed program back to unread, at an offset no stream can seek to, and
 * have the loader's parser return that program.</p>
 */
class PdfFontProgramPublicationTest {

    private static final String FACE_RESOURCE = "fonts/google/lato/Lato-Regular.ttf";

    private final InMemorySource source =
            new InMemorySource(resourceBytes(FACE_RESOURCE), "publication-" + System.nanoTime());

    @AfterEach
    void forgetTheSource() {
        PdfFontLoader.RAW_FONT_CACHE.remove(source.description());
        PdfFontLoader.PARSED_FONT_CACHE.remove(source.description());
        PdfFontLoader.MEASUREMENT_CONTEXT.remove();
    }

    @ParameterizedTest
    @ValueSource(strings = {"head", "glyf"})
    void aProgramThatCannotBeSettledFailsTheLoadAndIsNotShared(String unreadableTable) throws Exception {
        TrueTypeFont unsettled = programWithUnreadable(unreadableTable);

        try (MockedConstruction<TTFParser> parser = parserReturning(unsettled)) {
            assertThatThrownBy(() -> PdfFontLoader.loadMeasurementFont(source))
                    .isInstanceOf(RuntimeException.class)
                    .hasCauseInstanceOf(IOException.class);
            assertThat(parser.constructed()).describedAs("the loader parsed the face once").hasSize(1);
        }

        assertThat(PdfFontLoader.PARSED_FONT_CACHE)
                .describedAs("programs shared by every thread")
                .doesNotContainKey(source.description());
        verify(unsettled).close();

        PDType0Font loadedAgain = PdfFontLoader.loadMeasurementFont(source);
        assertThat(loadedAgain.getStringWidth("Again")).isPositive();
        assertThat(PdfFontLoader.PARSED_FONT_CACHE.get(source.description()))
                .describedAs("the next load parses the face again and shares that program")
                .isNotNull()
                .isNotSameAs(unsettled);
    }

    @Test
    void anUncheckedFailureClosesTheProgramAndKeepsItsCauseWhenClosingFailsToo() throws Exception {
        TrueTypeFont unsettled = spy(new TTFParser().parse(new RandomAccessReadBuffer(source.bytes())));
        IllegalStateException failure = new IllegalStateException("settling failed");
        IOException closing = new IOException("closing failed");
        doThrow(failure).when(unsettled).getUnitsPerEm();
        doThrow(closing).when(unsettled).close();

        try (MockedConstruction<TTFParser> parser = parserReturning(unsettled)) {
            assertThatThrownBy(() -> PdfFontLoader.resolveTrueTypeFont(source))
                    .isSameAs(failure)
                    .hasSuppressedException(closing);
        }

        assertThat(PdfFontLoader.PARSED_FONT_CACHE).doesNotContainKey(source.description());
    }

    @Test
    void theGlyphCacheIsOffBeforeTheStepsThatCanFail() throws Exception {
        TrueTypeFont unsettled = programWithUnreadable("head");
        assertThat(glyphCache(unsettled)).describedAs("fontbox caches the glyphs of a face this small").isNotNull();

        try (MockedConstruction<TTFParser> parser = parserReturning(unsettled)) {
            assertThatThrownBy(() -> PdfFontLoader.resolveTrueTypeFont(source)).isInstanceOf(RuntimeException.class);
        }

        assertThat(glyphCache(unsettled)).isNull();
    }

    @Test
    void aFaceWhoseSubstitutionTableCannotBeReadIsSharedWithSubstitutionOff() throws Exception {
        TrueTypeFont program = programWithUnreadable("GSUB");
        // PDFBox reads the substitutions as well, so left on they would fail the load.
        assertThatThrownBy(program::getGsubData).isInstanceOf(IOException.class);

        try (PDDocument document = new PDDocument()) {
            PDType0Font font;
            try (MockedConstruction<TTFParser> parser = parserReturning(program)) {
                font = PdfFontLoader.loadFont(document, source);
            }
            assertThat(font.getGsubData()).isSameAs(GsubData.NO_DATA_FOUND);
            assertThat(PdfFontLoader.PARSED_FONT_CACHE.get(source.description())).isSameAs(program);
            assertThat(program.isEnableGsub()).isFalse();
            assertThat(glyphCache(program)).isNull();
            verify(program, never()).close();

            assertThat(textOf(drawn(document, font, "Platform office")))
                    .describedAs("the face draws, and its letters stay readable")
                    .isEqualTo("Platform office");
        }
        // An attempt to read the table again would have thrown: it still points nowhere.
        assertThat(program.getTableMap().get("GSUB").getInitialized()).isFalse();
    }

    @Test
    void parsingABundledFaceLeavesNoTableForSettlingToRead() throws Exception {
        List<FontBinarySource> faces = DefaultFonts.bundledFamilies().stream()
                .flatMap(definition -> definition.fontSourceSet().stream())
                .flatMap(sources -> Stream.of(sources.regular(), sources.bold(), sources.italic(), sources.boldItalic()))
                .distinct()
                .toList();
        // Derived from the catalog: an empty derivation would pass without looking at a face.
        assertThat(faces).hasSizeGreaterThan(100);

        for (FontBinarySource face : faces) {
            TrueTypeFont program;
            try (InputStream in = face.openStream()) {
                program = new TTFParser().parse(new RandomAccessReadBuffer(in.readAllBytes()));
            }
            assertThat(program.getTableMap()).describedAs(face.description()).containsKeys("head", "glyf");
            for (String tag : List.of("head", "glyf", "GSUB")) {
                TTFTable table = program.getTableMap().get(tag);
                if (table != null) {
                    assertThat(table.getInitialized()).describedAs("%s of %s", tag, face.description()).isTrue();
                }
            }
        }
    }

    private static byte[] drawn(PDDocument document, PDType0Font font, String text) throws IOException {
        PDPage page = new PDPage();
        document.addPage(page);
        try (PDPageContentStream content = new PDPageContentStream(document, page)) {
            content.beginText();
            content.setFont(font, 12);
            content.newLineAtOffset(72, 600);
            content.showText(text);
            content.endText();
        }
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        document.save(pdf);
        return pdf.toByteArray();
    }

    private static String textOf(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(document).strip();
        }
    }

    /** A parsed program, watched for {@code close()}, one of whose tables fails whenever it is asked for. */
    private TrueTypeFont programWithUnreadable(String tag) throws Exception {
        TrueTypeFont program = spy(new TTFParser().parse(new RandomAccessReadBuffer(source.bytes())));
        TTFTable table = program.getTableMap().get(tag);
        assertThat(table).describedAs("table %s", tag).isNotNull();
        field(TTFTable.class, "initialized").setBoolean(table, false);
        field(TTFTable.class, "offset").setLong(table, -1L);
        return program;
    }

    /** Makes the parser the loader constructs on this thread return {@code program}. */
    private static MockedConstruction<TTFParser> parserReturning(TrueTypeFont program) {
        return mockConstruction(TTFParser.class,
                (parser, context) -> when(parser.parse(any(RandomAccessRead.class))).thenReturn(program));
    }

    private static Object glyphCache(TrueTypeFont program) throws Exception {
        return field(GlyphTable.class, "glyphs").get(program.getGlyph());
    }

    private static Field field(Class<?> owner, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static byte[] resourceBytes(String resource) {
        try (InputStream in = PdfFontProgramPublicationTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).describedAs(resource).isNotNull();
            return in.readAllBytes();
        } catch (IOException e) {
            throw new AssertionError(resource, e);
        }
    }

    /** An in-memory face. */
    private record InMemorySource(byte[] bytes, String description) implements FontBinarySource {
        @Override
        public InputStream openStream() {
            return new ByteArrayInputStream(bytes);
        }
    }
}
