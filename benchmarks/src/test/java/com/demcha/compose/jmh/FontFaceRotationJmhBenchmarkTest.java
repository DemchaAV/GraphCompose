package com.demcha.compose.jmh;

import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.jmh.FontFaceRotationJmhBenchmark.Face;
import com.demcha.compose.jmh.FontFaceRotationJmhBenchmark.Order;
import org.apache.fontbox.ttf.CmapLookup;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.openjdk.jmh.annotations.Param;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static com.demcha.compose.jmh.FontFaceRotationJmhBenchmark.FACES_PER_DOCUMENT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * The benchmark's score means something only if a run draws from exactly the asked
 * number of different font programs, and if every one of them is really drawn.
 *
 * <p>The numbers 35 (families) and 130 (faces) are the bundled catalogue's: a family
 * added to it changes them here and in the benchmark's list of sizes.</p>
 */
class FontFaceRotationJmhBenchmarkTest {

    @Test
    void everyListedSizeGivesThatManyDifferentFaces() throws Exception {
        for (int count : listedSizes()) {
            assertThat(FontFaceRotationJmhBenchmark.rotation(count))
                    .hasSize(count)
                    .extracting(face -> face.source().description())
                    .doesNotHaveDuplicates();
        }
    }

    @Test
    void theSizesIncludeWhatTheParsedCacheHoldsAndOneMore() throws Exception {
        // The loader is package-private in the PDF backend; its limit is what the sizes are chosen around.
        Field limit = Class.forName("com.demcha.compose.document.backend.fixed.pdf.PdfFontLoader")
                .getDeclaredField("MAX_TTF_CACHE_ENTRIES");
        limit.setAccessible(true);

        assertThat(listedSizes()).contains(limit.getInt(null), limit.getInt(null) + 1);
    }

    @Test
    void aLargerRotationOnlyAddsFaces() {
        assertThat(FontFaceRotationJmhBenchmark.rotation(33).subList(0, 32))
                .isEqualTo(FontFaceRotationJmhBenchmark.rotation(32));
    }

    @Test
    void theRegularFacesComeFirst() {
        List<Face> rotation = FontFaceRotationJmhBenchmark.rotation(36);

        // A regular face loads alone; any other brings its family's regular face with it.
        assertThat(rotation.subList(0, 35)).extracting(Face::decoration)
                .containsOnly(DocumentTextDecoration.DEFAULT);
        assertThat(rotation.get(35).decoration()).isEqualTo(DocumentTextDecoration.BOLD);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, FACES_PER_DOCUMENT - 1, 131})
    void aSizeThatCannotBeDrawnIsRefused(int count) {
        assertThatIllegalArgumentException().isThrownBy(() -> FontFaceRotationJmhBenchmark.rotation(count))
                .withMessageContaining("was " + count);
    }

    @Test
    void cyclicDocumentsTakeTheNextFacesAndStartAgain() {
        List<Face> rotation = FontFaceRotationJmhBenchmark.rotation(33);

        List<Face> drawn = new ArrayList<>();
        for (long document = 0; document < 11; document++) {
            drawn.addAll(FontFaceRotationJmhBenchmark.facesOf(document, rotation, Order.CYCLIC));
        }

        List<Face> twice = new ArrayList<>(rotation);
        twice.addAll(rotation);
        assertThat(drawn).isEqualTo(twice);
    }

    @Test
    void randomDocumentsRepeatByNumberAndReachEveryFace() {
        List<Face> rotation = FontFaceRotationJmhBenchmark.rotation(33);

        Set<Face> reached = new HashSet<>();
        Set<List<Face>> documents = new HashSet<>();
        for (long document = 0; document < 200; document++) {
            List<Face> drawn = FontFaceRotationJmhBenchmark.facesOf(document, rotation, Order.RANDOM);
            assertThat(FontFaceRotationJmhBenchmark.facesOf(document, rotation, Order.RANDOM)).isEqualTo(drawn);
            reached.addAll(drawn);
            documents.add(drawn);
        }

        assertThat(reached).containsExactlyInAnyOrderElementsOf(rotation);
        assertThat(documents).hasSizeGreaterThan(190);
    }

    @ParameterizedTest
    @EnumSource(Order.class)
    void aDocumentNeverTakesAFaceTwice(Order order) throws Exception {
        for (int size : listedSizes()) {
            List<Face> rotation = FontFaceRotationJmhBenchmark.rotation(size);
            for (long document = 0; document < 200; document++) {
                assertThat(FontFaceRotationJmhBenchmark.facesOf(document, rotation, order))
                        .hasSize(FACES_PER_DOCUMENT)
                        .doesNotHaveDuplicates();
            }
        }
    }

    @Test
    void everyFaceHasItsOwnGlyphForEveryCharacterOfTheText() throws Exception {
        for (Face face : FontFaceRotationJmhBenchmark.rotation(130)) {
            try (TrueTypeFont program = parse(face)) {
                CmapLookup characters = program.getUnicodeCmapLookup();
                assertThat(FontFaceRotationJmhBenchmark.TEXT.codePoints()
                        .filter(character -> characters.getGlyphId(character) == 0)
                        .mapToObj(Character::toString))
                        .as("characters missing from %s", face.source().description())
                        .isEmpty();
            }
        }
    }

    @Test
    void aDocumentEmbedsExactlyTheFacesItWasGiven() throws Exception {
        List<Face> rotation = FontFaceRotationJmhBenchmark.rotation(130);
        // 22 documents of six: every face once, and the first two again.
        for (long document = 0; document < 22; document++) {
            List<Face> drawn = FontFaceRotationJmhBenchmark.facesOf(document, rotation, Order.CYCLIC);
            List<String> expected = new ArrayList<>();
            for (Face face : drawn) {
                try (TrueTypeFont program = parse(face)) {
                    expected.add(program.getName());
                }
            }

            assertThat(embeddedFonts(FontFaceRotationJmhBenchmark.render(drawn)))
                    .as("fonts of document %d", document)
                    .containsExactlyInAnyOrderElementsOf(expected);
        }
    }

    @ParameterizedTest
    @CsvSource({"33, CYCLIC", "33, RANDOM", "64, CYCLIC", "64, RANDOM"})
    void theBenchmarkDrawsTheNextDocumentOfItsSequenceOnEveryCall(int faces, Order order) throws Exception {
        FontFaceRotationJmhBenchmark benchmark = new FontFaceRotationJmhBenchmark();
        benchmark.faces = faces;
        benchmark.order = order;
        benchmark.chooseFaces();
        List<Face> rotation = FontFaceRotationJmhBenchmark.rotation(faces);

        // In the cyclic order the sixth document is the first whose faces differ between the two sizes.
        List<Integer> sizes = new ArrayList<>();
        List<Integer> expected = new ArrayList<>();
        for (long document = 0; document < 6; document++) {
            sizes.add(benchmark.nextDocument());
            expected.add(FontFaceRotationJmhBenchmark.render(
                    FontFaceRotationJmhBenchmark.facesOf(document, rotation, order)).length);
        }

        assertThat(sizes).isEqualTo(expected);
        assertThat(new HashSet<>(sizes)).as("documents in other faces differ in size").hasSize(6);
    }

    private static List<Integer> listedSizes() throws Exception {
        return Stream.of(FontFaceRotationJmhBenchmark.class.getField("faces").getAnnotation(Param.class).value())
                .map(Integer::valueOf).toList();
    }

    private static TrueTypeFont parse(Face face) throws Exception {
        try (InputStream stream = face.source().openStream()) {
            return new TTFParser().parse(new RandomAccessReadBuffer(stream.readAllBytes()));
        }
    }

    /** Names of the fonts in the PDF, without the prefix that marks a subset. */
    private static List<String> embeddedFonts(byte[] pdf) throws Exception {
        List<String> names = new ArrayList<>();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            for (PDPage page : document.getPages()) {
                PDResources resources = page.getResources();
                for (COSName name : resources.getFontNames()) {
                    names.add(resources.getFont(name).getName().replaceFirst("^[A-Z]{6}\\+", ""));
                }
            }
        }
        return names;
    }
}
