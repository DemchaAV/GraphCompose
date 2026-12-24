package com.demcha.compose.jmh;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.font.DefaultFonts;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontFamilyDefinition.FontBinarySource;
import com.demcha.compose.font.FontFamilyDefinition.FontSourceSet;
import com.demcha.compose.font.FontName;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

/**
 * Strict JMH benchmark for a process that draws its documents in more bundled
 * faces than the PDF backend's parsed-font cache holds.
 *
 * <p>Each invocation builds and renders one document of six Latin lines, each in
 * a face of its own. Successive documents take their faces from a rotation of
 * {@link #faces} distinct bundled faces. The cache keeps the 32 parsed font
 * programs used last ({@code PdfFontLoader.MAX_TTF_CACHE_ENTRIES}), for all threads
 * together, so 33 is the size to watch: one face more than the cache holds.</p>
 *
 * <p>How the documents walk through the rotation decides what that one face
 * costs, so it is a parameter, {@link #order}:</p>
 * <ul>
 *   <li>{@code CYCLIC}: each document takes the next six faces and starts again
 *       at the end of the rotation. This is the worst order for a cache that drops
 *       the face used longest ago: at 32 faces nothing is parsed again, at 33 the
 *       face dropped is always the one needed next, and one thread parses all six
 *       faces of every document.</li>
 *   <li>{@code RANDOM}: each document takes six different faces at random, the same
 *       six for the same document number in every run. The larger the rotation, the
 *       more often the cache misses: rarely at 33 faces, for most faces at 130.</li>
 * </ul>
 *
 * <p>All threads take their documents from one sequence, as the workers of a server
 * do. On several threads the documents overlap, and a face one thread parsed serves
 * the others, so the worst case of {@code CYCLIC} at 33 faces needs {@code -t 1}: on
 * 8 threads about one load in seven parses.</p>
 *
 * <p>The rotation lists the regular face of every family first, then the bold,
 * italic and bold-italic ones. Up to 35 faces it is regular faces only, and a
 * document loads exactly the six it draws. Past that a document also loads the
 * regular face of each family it draws in another style, because a family always
 * loads its regular face. The faces differ in size: 32 and 33 differ by one face
 * and can be compared with each other, any other size only with itself on another
 * version.</p>
 *
 * <p>Give a large rotation enough heap. The fonts a thread measures text with keep
 * their parsed programs, also those the cache has dropped, so with more than 32
 * faces each thread ends up holding copies of its own. Once each of 8 threads has
 * drawn all 130 faces, that is about 1.4 GB. A smaller heap fails with an
 * {@code OutOfMemoryError} in a long run, and one that only just fits spends the
 * score on garbage collection.</p>
 *
 * <pre>
 *   ./mvnw -f benchmarks/pom.xml clean package -DskipTests
 *   java -jar benchmarks/target/benchmarks.jar FontFaceRotation -p faces=32,33 -t 1
 *   java -jar benchmarks/target/benchmarks.jar FontFaceRotation -p order=RANDOM -t 8 -jvmArgsAppend -Xmx4g
 * </pre>
 */
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@State(Scope.Benchmark)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(1)
public class FontFaceRotationJmhBenchmark extends QuietJmhBenchmark {

    static final int FACES_PER_DOCUMENT = 6;
    static final String TEXT = "Shipping label for Platform 9, office 52: fragile, keep upright.";

    /** How successive documents take their faces from the rotation. */
    public enum Order {
        /** The next six faces, starting again at the end of the rotation. */
        CYCLIC,
        /** Six different faces at random, fixed by the document's number. */
        RANDOM
    }

    /** Number of distinct faces the documents take turns with. */
    @Param({"6", "32", "33", "64", "130"})
    public int faces;

    /** How successive documents take their faces from the rotation. */
    @Param({"CYCLIC", "RANDOM"})
    public Order order;

    private final AtomicLong documents = new AtomicLong();
    private List<Face> rotation;

    /**
     * Benchmark state constructor.
     */
    public FontFaceRotationJmhBenchmark() {
    }

    /**
     * Chooses the faces of the rotation.
     */
    @Setup
    public void chooseFaces() {
        rotation = rotation(faces);
    }

    /**
     * Renders the next document of the sequence.
     *
     * @return the PDF size, so the render cannot be optimised away
     * @throws Exception if the render fails
     */
    @Benchmark
    public int nextDocument() throws Exception {
        return render(facesOf(documents.getAndIncrement(), rotation, order)).length;
    }

    /**
     * One bundled face: the style that selects it, and the font file behind it.
     */
    record Face(FontName family, DocumentTextDecoration decoration, FontBinarySource source) {
    }

    /**
     * Returns the first {@code count} distinct bundled faces: every family's regular
     * face, then the bold, italic and bold-italic ones. A style a family has no file
     * of its own for is left out, since it is drawn with a face already listed.
     */
    static List<Face> rotation(int count) {
        Map<String, Face> distinct = new LinkedHashMap<>();
        addStyle(distinct, DocumentTextDecoration.DEFAULT, FontSourceSet::regular);
        addStyle(distinct, DocumentTextDecoration.BOLD, FontSourceSet::bold);
        addStyle(distinct, DocumentTextDecoration.ITALIC, FontSourceSet::italic);
        addStyle(distinct, DocumentTextDecoration.BOLD_ITALIC, FontSourceSet::boldItalic);
        if (count < FACES_PER_DOCUMENT || count > distinct.size()) {
            throw new IllegalArgumentException("faces must be between " + FACES_PER_DOCUMENT + " and "
                    + distinct.size() + ", the number of bundled faces, but was " + count);
        }
        return List.copyOf(new ArrayList<>(distinct.values()).subList(0, count));
    }

    private static void addStyle(Map<String, Face> distinct, DocumentTextDecoration decoration,
                                 Function<FontSourceSet, FontBinarySource> style) {
        for (FontFamilyDefinition family : DefaultFonts.googleFamilies()) {
            FontBinarySource source = style.apply(family.fontSourceSet().orElseThrow());
            distinct.putIfAbsent(source.description(), new Face(family.name(), decoration, source));
        }
    }

    /**
     * Returns the six different faces that the document with this number draws.
     */
    static List<Face> facesOf(long document, List<Face> rotation, Order order) {
        int size = rotation.size();
        if (order == Order.RANDOM) {
            return new SplittableRandom(document).ints(0, size).distinct().limit(FACES_PER_DOCUMENT)
                    .mapToObj(rotation::get).toList();
        }
        List<Face> drawn = new ArrayList<>(FACES_PER_DOCUMENT);
        for (int line = 0; line < FACES_PER_DOCUMENT; line++) {
            drawn.add(rotation.get((int) ((document * FACES_PER_DOCUMENT + line) % size)));
        }
        return drawn;
    }

    /**
     * Renders one document with a line of text in each of the faces.
     */
    static byte[] render(List<Face> drawn) throws Exception {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(595, 842)
                .margin(DocumentInsets.of(36))
                .create()) {
            for (Face face : drawn) {
                session.pageFlow(flow -> flow.addParagraph(paragraph -> paragraph.text(TEXT)
                        .textStyle(DocumentTextStyle.builder().fontName(face.family())
                                .decoration(face.decoration()).size(11).build())));
            }
            return session.toPdfBytes();
        }
    }
}
