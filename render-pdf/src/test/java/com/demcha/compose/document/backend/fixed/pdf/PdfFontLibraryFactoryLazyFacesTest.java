package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.engine.components.content.text.TextDecoration;
import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.engine.render.pdf.PdfFont;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontName;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Color;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pins when a binary font family opens and loads its faces: the regular face
 * when the family is first resolved, every other face only when a style first
 * selects it, and no face at all once the thread's caches hold it.
 *
 * <p>The family tests build a custom family from four distinct copies of the
 * Lato faces and then delete the files a document must not open: opening a
 * deleted file fails the render, so a document that renders proves the face
 * was never opened.</p>
 */
class PdfFontLibraryFactoryLazyFacesTest {

    private static final String LATO = "fonts/google/lato/";

    @Test
    void regularOnlyDocumentOpensAndEmbedsOnlyTheRegularFace(@TempDir Path dir) throws Exception {
        Faces faces = Faces.copyLato(dir);
        Files.delete(faces.bold());
        Files.delete(faces.italic());
        Files.delete(faces.boldItalic());

        byte[] pdf = render(faces, plain("Regular text only"));

        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(new PDFTextStripper().getText(document)).contains("Regular text only");
            assertThat(fontNames(document.getPage(0)))
                    .singleElement()
                    .satisfies(name -> assertThat(name).endsWith("Lato-Regular"));
        }
        assertThat(PdfFontLoader.RAW_FONT_CACHE)
                .containsKey(faces.description(faces.regular()))
                .doesNotContainKeys(
                        faces.description(faces.bold()),
                        faces.description(faces.italic()),
                        faces.description(faces.boldItalic()));
    }

    @Test
    void boldTextLoadsTheBoldFaceOnFirstUseAndLeavesTheItalicFacesUnopened(@TempDir Path dir) throws Exception {
        Faces faces = Faces.copyLato(dir);
        Files.delete(faces.italic());
        Files.delete(faces.boldItalic());

        byte[] pdf = render(faces, plain("Body text"), styled("Bold heading", DocumentTextDecoration.BOLD));

        try (PDDocument document = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(document);
            assertThat(text).contains("Body text").contains("Bold heading");
            assertThat(fontNames(document.getPage(0)))
                    .hasSize(2)
                    .anySatisfy(name -> assertThat(name).endsWith("Lato-Regular"))
                    .anySatisfy(name -> assertThat(name).endsWith("Lato-Bold"));
        }
    }

    @Test
    void everyFaceStillRendersWhenTheDocumentUsesAllFour(@TempDir Path dir) throws Exception {
        Faces faces = Faces.copyLato(dir);

        byte[] pdf = render(faces,
                plain("Regular line"),
                styled("Bold line", DocumentTextDecoration.BOLD),
                styled("Italic line", DocumentTextDecoration.ITALIC),
                styled("Bold italic line", DocumentTextDecoration.BOLD_ITALIC));

        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(new PDFTextStripper().getText(document))
                    .contains("Regular line", "Bold line", "Italic line", "Bold italic line");
            assertThat(fontNames(document.getPage(0)))
                    .hasSize(4)
                    .anySatisfy(name -> assertThat(name).endsWith("Lato-Regular"))
                    .anySatisfy(name -> assertThat(name).endsWith("Lato-Bold"))
                    .anySatisfy(name -> assertThat(name).endsWith("Lato-Italic"))
                    .anySatisfy(name -> assertThat(name).endsWith("Lato-BoldItalic"));
        }
    }

    @Test
    void aMissingFaceStillFailsTheDocumentThatSelectsIt(@TempDir Path dir) throws Exception {
        Faces faces = Faces.copyLato(dir);
        Files.delete(faces.bold());

        assertThatThrownBy(() -> render(faces, plain("Body text"), styled("Bold heading", DocumentTextDecoration.BOLD)))
                .satisfies(failure -> assertThat(causes(failure))
                        .anySatisfy(cause -> assertThat(cause)
                                .isInstanceOf(IllegalStateException.class)
                                .hasMessageStartingWith("Unable to register PDF font family " + faces.name()))
                        .anySatisfy(cause -> assertThat(cause).isInstanceOf(NoSuchFileException.class)));
    }

    @Test
    void warmCachesOpenNoSourceForTheNextDocument(@TempDir Path dir) throws Exception {
        Faces faces = Faces.copyLato(dir);
        render(faces, plain("First document"), styled("Bold", DocumentTextDecoration.BOLD));

        Files.delete(faces.regular());
        Files.delete(faces.bold());

        byte[] pdf = render(faces, plain("Second document"), styled("Bold again", DocumentTextDecoration.BOLD));
        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(new PDFTextStripper().getText(document)).contains("Second document").contains("Bold again");
            assertThat(fontNames(document.getPage(0))).hasSize(2);
        }
    }

    @Test
    void loaderOpensASourceOnceAndThenServesBothPathsFromItsCaches() throws Exception {
        CountingSource source = new CountingSource(bytes(LATO + "Lato-Regular.ttf"),
                "counting-source-" + System.nanoTime());

        try (PDDocument first = new PDDocument(); PDDocument second = new PDDocument()) {
            PdfFontLoader.loadFont(first, source);
            assertThat(source.opens.get()).describedAs("opens after the first load").isEqualTo(1);

            PdfFontLoader.loadFont(second, source);
            PdfFontLoader.loadMeasurementFont(source);
            PdfFontLoader.loadMeasurementFont(source);
            assertThat(source.opens.get()).describedAs("opens once every cache holds the face").isEqualTo(1);
        } finally {
            // The thread's parsed-font cache keeps the entry; it is private and bounded at 32.
            PdfFontLoader.RAW_FONT_CACHE.remove(source.description());
            PdfFontLoader.THREAD_LOCAL_MEASUREMENT_FONT_CACHE.get().remove(source.description());
        }
    }

    @Test
    void lazyFamilySelectsEachFaceByDecorationAndKeepsTheRegularFaceForTheRest() {
        PDFont regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        PDFont bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        PDFont italic = new PDType1Font(Standard14Fonts.FontName.HELVETICA_OBLIQUE);
        PDFont boldItalic = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD_OBLIQUE);
        AtomicInteger loads = new AtomicInteger();

        PdfFont font = new LazyFacePdfFont(regular,
                () -> counted(loads, bold),
                () -> counted(loads, italic),
                () -> counted(loads, boldItalic));

        assertThat(font.fontType(TextDecoration.DEFAULT)).isSameAs(regular);
        assertThat(font.underline()).isSameAs(regular);
        assertThat(font.strikethrough()).isSameAs(regular);
        assertThat(loads.get()).describedAs("the regular face and its variants load nothing").isZero();

        assertThat(font.fontType(TextDecoration.BOLD)).isSameAs(bold);
        assertThat(font.fontType(TextDecoration.ITALIC)).isSameAs(italic);
        assertThat(font.fontType(TextDecoration.BOLD_ITALIC)).isSameAs(boldItalic);
        assertThat(font.bold()).isSameAs(bold);
        assertThat(loads.get()).describedAs("each face loads once").isEqualTo(3);
    }

    @Test
    void aFailedFaceLoadStoresNothingAndTheNextRequestTriesAgain() {
        PDFont regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        PDFont bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        AtomicInteger attempts = new AtomicInteger();
        PdfFont font = new LazyFacePdfFont(regular,
                () -> {
                    if (attempts.incrementAndGet() == 1) {
                        throw new IllegalStateException("first attempt");
                    }
                    return bold;
                },
                () -> regular,
                () -> regular);

        assertThatThrownBy(font::bold).isInstanceOf(IllegalStateException.class).hasMessage("first attempt");
        assertThat(font.bold()).isSameAs(bold);
        assertThat(font.bold()).isSameAs(bold);
        assertThat(attempts.get()).isEqualTo(2);
    }

    @Test
    void aFaceThatCannotLoadFailsTheWidthMeasurementInsteadOfMeasuringZero() {
        PDFont regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        PdfFont font = new LazyFacePdfFont(regular,
                () -> {
                    throw new IllegalStateException("no bold face");
                },
                () -> regular,
                () -> regular);
        TextStyle bold = new TextStyle(FontName.HELVETICA, 11.0, TextDecoration.BOLD, Color.BLACK);
        TextStyle plain = new TextStyle(FontName.HELVETICA, 11.0, TextDecoration.DEFAULT, Color.BLACK);

        assertThat(font.getTextWidth(plain, "Plain")).isPositive();
        assertThatThrownBy(() -> font.getTextWidth(bold, "Bold"))
                .isInstanceOf(IllegalStateException.class).hasMessage("no bold face");
        assertThatThrownBy(() -> font.getTextWidthNoSanitize(bold, "Bold"))
                .isInstanceOf(IllegalStateException.class).hasMessage("no bold face");
    }

    @Test
    void aFaceAskedForByManyThreadsAtOnceLoadsOnce() throws Exception {
        PDFont regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        AtomicInteger loads = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        PdfFont font = new LazyFacePdfFont(regular,
                () -> {
                    loads.incrementAndGet();
                    // Hold the first loader long enough for every other thread to arrive.
                    sleepQuietly(50);
                    return new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
                },
                () -> regular,
                () -> regular);

        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<PDFont>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return font.bold();
                }));
            }
            start.countDown();
            PDFont first = results.get(0).get(10, TimeUnit.SECONDS);
            for (Future<PDFont> result : results) {
                assertThat(result.get(10, TimeUnit.SECONDS)).isSameAs(first);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(loads.get()).isEqualTo(1);
    }

    private static List<Throwable> causes(Throwable failure) {
        List<Throwable> chain = new ArrayList<>();
        for (Throwable cause = failure; cause != null && !chain.contains(cause); cause = cause.getCause()) {
            chain.add(cause);
        }
        return chain;
    }

    private static PDFont counted(AtomicInteger loads, PDFont face) {
        loads.incrementAndGet();
        return face;
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private record Paragraph(String text, DocumentTextDecoration decoration) {
    }

    private static Paragraph plain(String text) {
        return new Paragraph(text, DocumentTextDecoration.DEFAULT);
    }

    private static Paragraph styled(String text, DocumentTextDecoration decoration) {
        return new Paragraph(text, decoration);
    }

    private static byte[] render(Faces faces, Paragraph... paragraphs) throws Exception {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(400, 300)
                .margin(DocumentInsets.of(20))
                .registerFontFamily(faces.family())
                .create()) {
            for (Paragraph paragraph : paragraphs) {
                DocumentTextStyle style = DocumentTextStyle.builder()
                        .fontName(faces.name())
                        .decoration(paragraph.decoration())
                        .build();
                session.pageFlow(flow -> flow.addParagraph(p -> p.text(paragraph.text()).textStyle(style)));
            }
            return session.toPdfBytes();
        }
    }

    private static List<String> fontNames(PDPage page) throws Exception {
        List<String> names = new ArrayList<>();
        for (COSName fontName : page.getResources().getFontNames()) {
            names.add(page.getResources().getFont(fontName).getName());
        }
        return names;
    }

    private static byte[] bytes(String resource) throws Exception {
        try (InputStream in = PdfFontLibraryFactoryLazyFacesTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).describedAs(resource).isNotNull();
            return in.readAllBytes();
        }
    }

    /** Four distinct files holding the Lato faces, registered as one custom family. */
    private record Faces(FontName name, Path regular, Path bold, Path italic, Path boldItalic) {

        static Faces copyLato(Path dir) throws Exception {
            // Distinct paths per test: the loader's caches are keyed by path and outlive a test.
            FontName name = FontName.of("LazyLato-" + dir.getFileName());
            return new Faces(name,
                    copy(dir, "Lato-Regular.ttf"),
                    copy(dir, "Lato-Bold.ttf"),
                    copy(dir, "Lato-Italic.ttf"),
                    copy(dir, "Lato-BoldItalic.ttf"));
        }

        private static Path copy(Path dir, String face) throws Exception {
            Path file = dir.resolve(face);
            Files.write(file, bytes(LATO + face));
            return file;
        }

        FontFamilyDefinition family() {
            return FontFamilyDefinition.files(name, regular)
                    .boldPath(bold)
                    .italicPath(italic)
                    .boldItalicPath(boldItalic)
                    .build();
        }

        String description(Path face) {
            return face.toAbsolutePath().toString();
        }
    }

    /** An in-memory face that counts how often it is opened. */
    private static final class CountingSource implements FontFamilyDefinition.FontBinarySource {
        private final byte[] bytes;
        private final String description;
        private final AtomicInteger opens = new AtomicInteger();

        CountingSource(byte[] bytes, String description) {
            this.bytes = bytes;
            this.description = description;
        }

        @Override
        public InputStream openStream() {
            opens.incrementAndGet();
            return new ByteArrayInputStream(bytes);
        }

        @Override
        public String description() {
            return description;
        }
    }
}
