package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentLetterSpacing;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.font.DefaultFonts;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontFamilyDefinition.FontBinarySource;
import com.demcha.compose.font.FontName;
import org.apache.fontbox.ttf.CmapSubtable;
import org.apache.fontbox.ttf.GlyphTable;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.fontbox.ttf.model.Language;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.pdfparser.PDFStreamParser;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins that a parsed font program shared by every render thread gives each thread the
 * answers one thread alone gets.
 *
 * <p>{@link PdfFontLoader} parses a face once and hands the one program to every
 * thread, which is safe only while nothing in a published program changes. What fontbox
 * 3.0.8 would write on first use the loader settles or switches off before publishing,
 * and what it writes in its substitution caches it writes only for vertical text, which
 * this backend never draws. These tests drive many threads through the same programs,
 * check the result against a single thread, and pin those premises directly &mdash;
 * including the fontbox and PDFBox versions they were read from.</p>
 */
class PdfFontSharedProgramConcurrencyTest {

    private static final int THREADS = 8;

    /** Rounds alternate: an even round starts from freshly parsed programs, an odd one reuses them. */
    private static final int ROUNDS = 16;

    private static final FontName LEGACY_METRICS = FontName.of("Lato OS2 v1");

    private static final String LATIN = "Shipping label: Platform 9, office 52 — fifty-five final offers";
    private static final String ARABIC = "مرحبا بالعالم، شكرا لكم 123";
    private static final String KOREAN = "대한민국 서울특별시 종로구 209";
    private static final String DEVANAGARI = "नमस्ते दुनिया, धर्म क्षत्रिय श्री";
    private static final String HEIGHTS = "Height x HxH axe";

    @TempDir
    static Path fontDirectory;

    private static Path legacyMetricsFace;
    private static ExecutorService workers;

    @BeforeAll
    static void prepare() throws Exception {
        legacyMetricsFace = fontDirectory.resolve("Lato-OS2v1.ttf");
        Files.write(legacyMetricsFace, withOs2Version(bundledBytes("fonts/google/lato/Lato-Regular.ttf"), 1));
        workers = Executors.newFixedThreadPool(THREADS);
    }

    @AfterAll
    static void stopWorkers() throws InterruptedException {
        workers.shutdownNow();
        assertThat(workers.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void concurrentRendersOverSharedProgramsDrawWhatOneThreadDraws() throws Exception {
        forgetParsedPrograms();
        Rendered expected = render();
        assertThat(expected.glyphRuns()).hasSizeGreaterThanOrEqualTo(7);
        assertThat(PdfFontLoader.PARSED_FONT_CACHE.get(regularSource(FontName.POPPINS)).getGsubData().getLanguage())
                .describedAs("the Devanagari lines are shaped through the shared program's substitutions")
                .isEqualTo(Language.DEVANAGARI);

        for (int round = 0; round < ROUNDS; round++) {
            boolean freshPrograms = round % 2 == 0;
            if (freshPrograms) {
                forgetParsedPrograms();
            }
            List<Rendered> results = onEveryWorker(() -> {
                if (freshPrograms) {
                    // A new measurement context loads its fonts over the new programs, as the renders do.
                    PdfFontLoader.MEASUREMENT_CONTEXT.remove();
                }
                return render();
            });
            for (Rendered result : results) {
                String where = "round " + round + (freshPrograms ? " (fresh programs)" : " (reused programs)");
                assertThat(result.text()).describedAs("text layer, %s", where).isEqualTo(expected.text());
                assertThat(result.glyphRuns()).describedAs("glyph ids shown, %s", where)
                        .isEqualTo(expected.glyphRuns());
                assertThat(result.pdf()).describedAs("PDF bytes, %s", where).isEqualTo(expected.pdf());
            }
        }
    }

    @Test
    void sharedProgramsAnswerThroughTheirPlainCharacterMap() throws Exception {
        render();
        List<String> faces = List.of(
                regularSource(FontName.LATO), regularSource(FontName.AMIRI),
                regularSource(FontName.GOTHIC_A1), regularSource(FontName.POPPINS),
                legacyMetricsSource());
        for (String face : faces) {
            TrueTypeFont program = PdfFontLoader.PARSED_FONT_CACHE.get(face);
            assertThat(program).describedAs("shared program of %s", face).isNotNull();
            // A substituting map would read and write the substitution table's lookup caches on every thread.
            assertThat(program.getUnicodeCmapLookup())
                    .describedAs("character map of the shared program of %s", face)
                    .isInstanceOf(CmapSubtable.class);
        }
    }

    @Test
    void aProgramIsSettledBeforeAnyThreadIsHandedIt() throws Exception {
        InMemorySource source = new InMemorySource(bundledBytes("fonts/google/lato/Lato-Regular.ttf"),
                "settled-" + System.nanoTime());
        try {
            TrueTypeFont program = PdfFontLoader.resolveTrueTypeFont(source);

            // Fewer than 5000 glyphs: fontbox would cache loaded glyphs, filled under a lock and read without one.
            assertThat(program.getNumberOfGlyphs()).isLessThan(5000);
            // These fields are fontbox 3.0.8's; the version pin below makes an upgrade re-check them.
            assertThat(field(program.getGlyph(), GlyphTable.class, "glyphs"))
                    .describedAs("the glyph table's cache of loaded glyphs, on a shared program")
                    .isNull();
            assertThat(intField(program, TrueTypeFont.class, "unitsPerEm")).isEqualTo(program.getHeader().getUnitsPerEm());
            assertThat(intField(program, TrueTypeFont.class, "numberOfGlyphs"))
                    .isEqualTo(program.getMaximumProfile().getNumGlyphs());
        } finally {
            PdfFontLoader.RAW_FONT_CACHE.remove(source.description());
            PdfFontLoader.PARSED_FONT_CACHE.remove(source.description());
        }
    }

    @Test
    void concurrentGlyphOutlineReadsOverSharedProgramsGiveOneThreadsBounds() throws Exception {
        // The DOCX backend reads the ink bounds of the glyphs it sets through these measurement fonts.
        List<FontBinarySource> faces = List.of(
                regularFace(FontName.LATO), regularFace(FontName.POPPINS),
                regularFace(FontName.AMIRI), regularFace(FontName.GOTHIC_A1));
        String text = LATIN + HEIGHTS + "&@{}ÆŒßéñ" + DEVANAGARI + KOREAN + "ﺐﺑﺒﺒ";
        forgetParsedPrograms();
        PdfFontLoader.MEASUREMENT_CONTEXT.remove();
        List<String> expected = outlineBounds(faces, text);
        assertThat(expected).hasSizeGreaterThan(40);

        for (int round = 0; round < ROUNDS; round++) {
            forgetParsedPrograms();
            List<List<String>> results = onEveryWorker(() -> {
                PdfFontLoader.MEASUREMENT_CONTEXT.remove();
                return outlineBounds(faces, text);
            });
            for (List<String> result : results) {
                assertThat(result).describedAs("glyph outline bounds, round %d", round).isEqualTo(expected);
            }
        }
    }

    @Test
    void theSafetyOfSharingWasReadFromTheseVersions() {
        // PdfFontLoader.PARSED_FONT_CACHE documents why a shared program never changes, read from these
        // sources. Upgrading either library means reading them again before moving this pin. The pin guards
        // this build only: an application that overrides the PDFBox version runs on sources nobody read.
        assertThat(TrueTypeFont.class.getPackage().getImplementationVersion()).describedAs("fontbox").isEqualTo("3.0.8");
        assertThat(PDDocument.class.getPackage().getImplementationVersion()).describedAs("pdfbox").isEqualTo("3.0.8");
    }

    private record Rendered(byte[] pdf, String text, List<String> glyphRuns) {
    }

    private static Rendered render() throws Exception {
        byte[] pdf;
        try (DocumentSession session = GraphCompose.document()
                .pageSize(420, 600)
                .margin(DocumentInsets.of(20))
                .registerFontFamily(LEGACY_METRICS, legacyMetricsFace)
                .create()) {
            paragraph(session, FontName.LATO, DocumentTextDecoration.DEFAULT, DocumentLetterSpacing.NONE, LATIN);
            paragraph(session, FontName.LATO, DocumentTextDecoration.BOLD, DocumentLetterSpacing.NONE, LATIN);
            paragraph(session, FontName.LATO, DocumentTextDecoration.DEFAULT, DocumentLetterSpacing.points(1.5), LATIN);
            paragraph(session, FontName.AMIRI, DocumentTextDecoration.DEFAULT, DocumentLetterSpacing.NONE, ARABIC);
            paragraph(session, FontName.AMIRI, DocumentTextDecoration.BOLD, DocumentLetterSpacing.NONE, ARABIC);
            paragraph(session, FontName.GOTHIC_A1, DocumentTextDecoration.DEFAULT, DocumentLetterSpacing.NONE, KOREAN);
            paragraph(session, FontName.POPPINS, DocumentTextDecoration.DEFAULT, DocumentLetterSpacing.NONE, DEVANAGARI);
            paragraph(session, FontName.POPPINS, DocumentTextDecoration.DEFAULT, DocumentLetterSpacing.points(1.0),
                    "Tracked " + DEVANAGARI);
            paragraph(session, LEGACY_METRICS, DocumentTextDecoration.DEFAULT, DocumentLetterSpacing.NONE, HEIGHTS);
            pdf = session.render(PdfFixedLayoutBackend.builder().deterministic(true).build());
        }
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new Rendered(pdf, new PDFTextStripper().getText(document), glyphRuns(document));
        }
    }

    private static void paragraph(DocumentSession session, FontName name, DocumentTextDecoration decoration,
                                  DocumentLetterSpacing spacing, String text) {
        session.pageFlow(flow -> flow.addParagraph(paragraph -> paragraph.text(text)
                .textStyle(DocumentTextStyle.builder()
                        .fontName(name)
                        .decoration(decoration)
                        .letterSpacing(spacing)
                        .build())));
    }

    /** Each face's glyph outline bounds, character by character, as the DOCX backend reads them. */
    private static List<String> outlineBounds(List<FontBinarySource> faces, String text) throws Exception {
        List<String> bounds = new ArrayList<>();
        for (FontBinarySource face : faces) {
            PDType0Font font = PdfFontLoader.loadMeasurementFont(face);
            for (int codePoint : text.codePoints().toArray()) {
                String character = new String(Character.toChars(codePoint));
                if (Character.isWhitespace(codePoint)) {
                    continue;
                }
                byte[] encoded;
                try {
                    encoded = font.encode(character);
                } catch (IllegalArgumentException notInTheFace) {
                    continue;
                }
                int code = font.readCode(new ByteArrayInputStream(encoded));
                bounds.add(face.description() + " " + character + " " + font.getNormalizedPath(code).getBounds2D());
            }
        }
        return bounds;
    }

    /** Every string a page shows, as the font resource it is shown with and its codes in hex: glyph ids for a Type 0 face. */
    private static List<String> glyphRuns(PDDocument document) throws Exception {
        List<String> runs = new ArrayList<>();
        HexFormat hex = HexFormat.of();
        for (PDPage page : document.getPages()) {
            String font = "";
            List<COSBase> operands = new ArrayList<>();
            for (Object token : new PDFStreamParser(page).parse()) {
                if (!(token instanceof Operator operator)) {
                    operands.add((COSBase) token);
                    continue;
                }
                switch (operator.getName()) {
                    case "Tf" -> font = ((COSName) operands.get(0)).getName();
                    case "Tj", "'", "\"" -> runs.add(font + ":" + hex.formatHex(
                            ((COSString) operands.get(operands.size() - 1)).getBytes()));
                    case "TJ" -> {
                        StringBuilder run = new StringBuilder(font).append(':');
                        for (COSBase element : (COSArray) operands.get(0)) {
                            if (element instanceof COSString string) {
                                run.append(hex.formatHex(string.getBytes())).append(' ');
                            }
                        }
                        runs.add(run.toString());
                    }
                    default -> {
                    }
                }
                operands.clear();
            }
        }
        return runs;
    }

    /** Runs the task once on each worker thread, all starting together, and returns the results in order. */
    private static <T> List<T> onEveryWorker(Callable<T> task) throws Exception {
        CyclicBarrier everyThread = new CyclicBarrier(THREADS);
        List<Future<T>> futures = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            futures.add(workers.submit(() -> {
                everyThread.await(30, TimeUnit.SECONDS);
                return task.call();
            }));
        }
        List<T> results = new ArrayList<>();
        for (Future<T> future : futures) {
            results.add(future.get(120, TimeUnit.SECONDS));
        }
        return results;
    }

    private static void forgetParsedPrograms() {
        PdfFontLoader.PARSED_FONT_CACHE.clear();
    }

    /** A copy of a face whose {@code OS/2} table claims {@code version}, nothing else changed. */
    private static byte[] withOs2Version(byte[] face, int version) {
        ByteBuffer buffer = ByteBuffer.wrap(face.clone());
        int tables = buffer.getShort(4) & 0xFFFF;
        for (int i = 0; i < tables; i++) {
            int record = 12 + 16 * i;
            String tag = new String(face, record, 4, StandardCharsets.ISO_8859_1);
            if (tag.equals("OS/2")) {
                buffer.putShort(buffer.getInt(record + 8), (short) version);
                return buffer.array();
            }
        }
        throw new AssertionError("no OS/2 table");
    }

    private static int intField(Object target, Class<?> owner, String name) throws Exception {
        return (int) field(target, owner, name);
    }

    private static Object field(Object target, Class<?> owner, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static byte[] bundledBytes(String resource) throws Exception {
        try (InputStream in = PdfFontSharedProgramConcurrencyTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).describedAs(resource).isNotNull();
            return in.readAllBytes();
        }
    }

    private static String legacyMetricsSource() {
        return FontFamilyDefinition.files(LEGACY_METRICS, legacyMetricsFace).build()
                .fontSourceSet().orElseThrow().regular().description();
    }

    private static String regularSource(FontName family) {
        return regularFace(family).description();
    }

    private static FontBinarySource regularFace(FontName family) {
        return DefaultFonts.bundledFamilies().stream()
                .filter(definition -> definition.name().equals(family))
                .flatMap(definition -> definition.fontSourceSet().stream())
                .map(sources -> sources.regular())
                .findFirst()
                .orElseThrow();
    }

    /** An in-memory face. */
    private record InMemorySource(byte[] bytes, String description) implements FontBinarySource {
        @Override
        public InputStream openStream() {
            return new ByteArrayInputStream(bytes);
        }
    }
}
