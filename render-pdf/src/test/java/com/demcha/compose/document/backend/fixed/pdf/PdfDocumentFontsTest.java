package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.engine.components.content.text.TextDecoration;
import com.demcha.compose.engine.render.pdf.PdfFont;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontFamilyDefinition.FontBinarySource;
import com.demcha.compose.font.FontLibrary;
import com.demcha.compose.font.FontName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pins which requests of one render library get the same font: all that name one file, and no
 * others.
 *
 * <p>{@link PdfFontLoader} keeps bytes and parsed programs by description for the whole JVM and
 * makes a new font on every load. So two requests that are not shared come back as two objects
 * even when the loader answers both from its caches, and that is what these tests compare. Where
 * a cached program would stand in for a source that was never opened, the test drops it from the
 * caches first.</p>
 */
class PdfDocumentFontsTest {

    private static final String LATO = "fonts/google/lato/Lato-Regular.ttf";
    private static final String PT_SERIF = "fonts/google/ptserif/PT_Serif-Web-Regular.ttf";

    @TempDir
    Path directory;

    @Test
    void everyStyleOfAFamilyWithOneFileIsOneFont() throws Exception {
        FontFamilyDefinition family = FontFamilyDefinition.files("One", copy(LATO, "one")).build();
        try (PDDocument document = new PDDocument()) {
            FontLibrary library = PdfFontLibraryFactory.library(document, List.of(family));

            PDFont regular = face(library, "One", TextDecoration.DEFAULT);
            assertThat(face(library, "One", TextDecoration.BOLD)).isSameAs(regular);
            assertThat(face(library, "One", TextDecoration.ITALIC)).isSameAs(regular);
            assertThat(face(library, "One", TextDecoration.BOLD_ITALIC)).isSameAs(regular);
        }
    }

    @Test
    void familiesShareTheFontOfOneFileAndKeepTwoFilesApart() throws Exception {
        // Both files are called Face.ttf and hold the same bytes; only their folders differ.
        Path file = copy(LATO, "first");
        Path copyOfTheFile = copy(LATO, "second");
        try (PDDocument document = new PDDocument()) {
            FontLibrary library = PdfFontLibraryFactory.library(document, List.of(
                    FontFamilyDefinition.files("One", file).build(),
                    FontFamilyDefinition.files("Two", file).build(),
                    FontFamilyDefinition.files("Copy", copyOfTheFile).build()));

            PDFont one = face(library, "One", TextDecoration.DEFAULT);
            assertThat(face(library, "Two", TextDecoration.DEFAULT)).isSameAs(one);
            assertThat(face(library, "Copy", TextDecoration.DEFAULT)).isNotSameAs(one);
        }
    }

    @Test
    void aFileAndAClassPathResourceWithOneDescriptionAreTwoFonts() throws Exception {
        Path file = copy(LATO, "both");
        String description = file.toAbsolutePath().toString();
        FontFamilyDefinition fromFile = FontFamilyDefinition.files("File", file).build();
        FontFamilyDefinition fromClassPath = FontFamilyDefinition.classpath("Resource", description).build();
        assertThat(source(fromFile).description()).isEqualTo(source(fromClassPath).description());

        try (PDDocument document = new PDDocument()) {
            FontLibrary library = PdfFontLibraryFactory.library(document, List.of(fromFile, fromClassPath));
            assertThat(face(library, "File", TextDecoration.DEFAULT)).isNotNull();

            // There is no such resource. The loader would hide that behind the file's cached program.
            forget(description);
            assertThatThrownBy(() -> face(library, "Resource", TextDecoration.DEFAULT),
                    "the resource is looked up, not answered with the file's font")
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageStartingWith("Classpath font resource not found");
        }
    }

    @Test
    void twoSourcesWithOneDescriptionAreDrawnEachWithItsOwnFont() throws Exception {
        String description = "one-description-" + System.nanoTime();
        try (PDDocument document = new PDDocument()) {
            PdfDocumentFonts fonts = new PdfDocumentFonts(document);
            PDFont lato = fonts.load(new InMemorySource(bytes(LATO), description));
            forget(description);
            PDFont ptSerif = fonts.load(new InMemorySource(bytes(PT_SERIF), description));

            assertThat(lato.getName()).endsWith("Lato-Regular");
            assertThat(ptSerif.getName()).endsWith("PTSerif-Regular");
        } finally {
            forget(description);
        }
    }

    @Test
    void equalSourcesWithTwoDescriptionsAreTwoFonts() throws Exception {
        // Windows paths are equal whatever the case of their letters, and the loader reads a
        // face for each spelling: in a case-sensitive folder these are two files.
        String upper = "FACE-" + System.nanoTime();
        String lower = upper.toLowerCase(Locale.ROOT);
        byte[] program = bytes(LATO);
        CaseBlindSource first = new CaseBlindSource(program, upper);
        CaseBlindSource second = new CaseBlindSource(program, lower);
        assertThat(first).isEqualTo(second);
        try (PDDocument document = new PDDocument()) {
            PdfDocumentFonts fonts = new PdfDocumentFonts(document);

            PDFont font = fonts.load(first);
            assertThat(fonts.load(second)).isNotSameAs(font);
            assertThat(fonts.load(first)).isSameAs(font);
        } finally {
            forget(upper);
            forget(lower);
        }
    }

    @Test
    void theFontsAreHeldPerLibrarySoTwoDocumentsShareNone() throws Exception {
        List<FontFamilyDefinition> families =
                List.of(FontFamilyDefinition.files("One", copy(LATO, "one")).build());
        try (PDDocument first = new PDDocument(); PDDocument second = new PDDocument()) {
            PDFont inFirst = face(PdfFontLibraryFactory.library(first, families), "One", TextDecoration.BOLD);
            PDFont inSecond = face(PdfFontLibraryFactory.library(second, families), "One", TextDecoration.BOLD);

            assertThat(inSecond).isNotSameAs(inFirst);
        }
    }

    @Test
    void aFailedLoadIsNotKeptAndNamesTheFamilyThatAsked() throws Exception {
        Path file = directory.resolve("late.ttf");
        try (PDDocument document = new PDDocument()) {
            FontLibrary library = PdfFontLibraryFactory.library(document, List.of(
                    FontFamilyDefinition.files("First Asker", file).build(),
                    FontFamilyDefinition.files("Second Asker", file).build()));

            for (String family : List.of("First Asker", "Second Asker")) {
                assertThatThrownBy(() -> face(library, family, TextDecoration.DEFAULT))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("Unable to register PDF font family " + FontName.of(family))
                        .hasCauseInstanceOf(NoSuchFileException.class);
            }

            Files.write(file, bytes(LATO));
            PDFont loaded = face(library, "First Asker", TextDecoration.DEFAULT);
            assertThat(loaded.getName()).endsWith("Lato-Regular");
            assertThat(face(library, "Second Asker", TextDecoration.DEFAULT)).isSameAs(loaded);
        }
    }

    @Test
    void twoThreadsAskingForTwoStylesOfOneFileGetOneFont() throws Exception {
        Path regular = copy(LATO, "regular");
        Path shared = copy(LATO, "shared");
        try (PDDocument document = new PDDocument()) {
            FontLibrary library = PdfFontLibraryFactory.library(document, List.of(
                    FontFamilyDefinition.files("One", regular).boldPath(shared).italicPath(shared).build()));
            PdfFont family = library.getFont(FontName.of("One"), PdfFont.class).orElseThrow();
            FutureTask<PDFont> bold = new FutureTask<>(family::bold);
            FutureTask<PDFont> italic = new FutureTask<>(family::italic);
            Thread boldThread = daemon(bold);
            Thread italicThread = daemon(italic);

            // While this thread holds the loader's cache no load can finish, so both threads
            // are inside their first request before either has a font to share.
            synchronized (PdfFontLoader.PARSED_FONT_CACHE) {
                boldThread.start();
                italicThread.start();
                awaitBlocked(boldThread);
                awaitBlocked(italicThread);
            }

            assertThat(bold.get(30, TimeUnit.SECONDS)).isSameAs(italic.get(30, TimeUnit.SECONDS));
        }
    }

    @Test
    void theMeasurementLibraryStillHandsOutTheThreadsMeasurementFonts() throws Exception {
        FontFamilyDefinition family = FontFamilyDefinition.files("One", copy(LATO, "one")).build();
        FontLibrary first = PdfFontLibraryFactory.measurementLibrary(List.of(family));
        FontLibrary second = PdfFontLibraryFactory.measurementLibrary(List.of(family));

        PDFont measured = face(first, "One", TextDecoration.BOLD);

        assertThat(measured).isSameAs(PdfFontLoader.loadMeasurementFont(source(family)));
        assertThat(face(second, "One", TextDecoration.DEFAULT)).isSameAs(measured);
    }

    private static PDFont face(FontLibrary library, String family, TextDecoration style) {
        return library.getFont(FontName.of(family), PdfFont.class).orElseThrow().fontType(style);
    }

    private static FontBinarySource source(FontFamilyDefinition family) {
        return family.fontSourceSet().orElseThrow().regular();
    }

    private static void forget(String description) {
        PdfFontLoader.RAW_FONT_CACHE.remove(description);
        PdfFontLoader.PARSED_FONT_CACHE.remove(description);
    }

    private static Thread daemon(FutureTask<PDFont> task) {
        Thread thread = new Thread(task);
        thread.setDaemon(true);
        return thread;
    }

    private static void awaitBlocked(Thread thread) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (thread.getState() != Thread.State.BLOCKED) {
            assertThat(System.nanoTime()).describedAs("%s waits for the load", thread).isLessThan(deadline);
            Thread.sleep(1);
        }
    }

    /** Copies a bundled face to {@code Face.ttf} in a folder of its own. */
    private Path copy(String resource, String folder) throws Exception {
        Path file = Files.createDirectories(directory.resolve(folder)).resolve("Face.ttf");
        return Files.write(file, bytes(resource));
    }

    private static byte[] bytes(String resource) throws Exception {
        try (InputStream in = PdfDocumentFontsTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).describedAs(resource).isNotNull();
            return in.readAllBytes();
        }
    }

    private record InMemorySource(byte[] bytes, String description) implements FontBinarySource {
        @Override
        public InputStream openStream() {
            return new ByteArrayInputStream(bytes);
        }
    }

    /** A source that is equal to another when their descriptions differ in letter case only. */
    private record CaseBlindSource(byte[] bytes, String description) implements FontBinarySource {
        @Override
        public InputStream openStream() {
            return new ByteArrayInputStream(bytes);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof CaseBlindSource source && description.equalsIgnoreCase(source.description);
        }

        @Override
        public int hashCode() {
            return description.toLowerCase(Locale.ROOT).hashCode();
        }
    }
}
