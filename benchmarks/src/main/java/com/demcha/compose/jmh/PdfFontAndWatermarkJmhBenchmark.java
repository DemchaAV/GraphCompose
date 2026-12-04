package com.demcha.compose.jmh;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.output.DocumentWatermark;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.font.FontName;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.Blackhole;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Strict JMH micro-benchmark for PDF document-level costs: costs that scale
 * with the page count, such as the watermark the PDF post-processor draws on
 * every page, and costs a document pays once.
 *
 * <p>Every case renders through {@link #render(int, DocumentTextStyle, Consumer)},
 * which builds a small text document of the given page count in the given body
 * style and lets the case configure the session first, so a new case is one
 * {@code @Benchmark} method.</p>
 *
 * <p>{@link #imageWatermark50Pages} renders 50 pages under one image watermark
 * (a ~10 KB PNG, seeded noise so it does not compress away). {@link #setUp}
 * prints the size of the PDF it produces, since that size is the cost the case
 * exists to watch: a watermark embedded per page grows it with the page count.</p>
 *
 * <p>{@link #oneLineLato} and {@link #oneLineHelvetica} render the same one-line
 * page in a bundled binary family and in a standard-14 one. Their difference is
 * the per-document cost of a binary family once the JVM is warm; run them with
 * {@code -bm ss} and many forks for the cost of the first document instead.</p>
 *
 * <pre>
 *   ./mvnw -f benchmarks/pom.xml clean package -DskipTests
 *   java -jar benchmarks/target/benchmarks.jar PdfFontAndWatermark
 * </pre>
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@State(Scope.Benchmark)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(1)
public class PdfFontAndWatermarkJmhBenchmark extends QuietJmhBenchmark {

    private static final int WATERMARK_PAGES = 50;

    private static final DocumentTextStyle HELVETICA = DocumentTextStyle.builder()
            .fontName(FontName.HELVETICA)
            .build();

    private static final DocumentTextStyle LATO = DocumentTextStyle.builder()
            .fontName(FontName.LATO)
            .build();

    private DocumentWatermark imageWatermark;

    /**
     * Builds the watermark once and prints the size of the PDF the watermark
     * case produces.
     *
     * @throws Exception if the sample render fails
     */
    @Setup
    public void setUp() throws Exception {
        imageWatermark = DocumentWatermark.builder()
                .imageBytes(noisePng(56, 56, 42L))
                .opacity(0.3f)
                .build();
        byte[] sample = render(WATERMARK_PAGES, DocumentTextStyle.DEFAULT,
                session -> session.watermark(imageWatermark));
        System.out.println("[PdfFontAndWatermark] imageWatermark50Pages PDF bytes: " + sample.length);
    }

    /**
     * Renders a 50-page document under one image watermark to PDF bytes.
     *
     * @param blackhole JMH sink
     * @throws Exception if rendering fails
     */
    @Benchmark
    public void imageWatermark50Pages(Blackhole blackhole) throws Exception {
        blackhole.consume(render(WATERMARK_PAGES, DocumentTextStyle.DEFAULT,
                session -> session.watermark(imageWatermark)));
    }

    /**
     * Renders a one-line, one-page document in Helvetica, a standard-14 face that
     * embeds nothing: the baseline for {@link #oneLineLato}.
     *
     * @param blackhole JMH sink
     * @throws Exception if rendering fails
     */
    @Benchmark
    public void oneLineHelvetica(Blackhole blackhole) throws Exception {
        blackhole.consume(render(1, HELVETICA, session -> { }));
    }

    /**
     * Renders the same one-line, one-page document in Lato, a bundled binary
     * family whose regular face is subset and embedded into the PDF. The
     * difference to {@link #oneLineHelvetica} is what a document pays for using
     * a binary family.
     *
     * @param blackhole JMH sink
     * @throws Exception if rendering fails
     */
    @Benchmark
    public void oneLineLato(Blackhole blackhole) throws Exception {
        blackhole.consume(render(1, LATO, session -> { }));
    }

    /**
     * Renders a document of {@code pages} pages, one short paragraph each in
     * {@code bodyStyle}, after {@code configure} has set the session up.
     *
     * @param pages     page count, at least one
     * @param bodyStyle text style of every paragraph, for example one that names
     *                  the font family a case measures
     * @param configure session set-up the case measures (watermark, ...)
     * @return the PDF bytes
     * @throws Exception if rendering fails
     */
    private static byte[] render(int pages, DocumentTextStyle bodyStyle, Consumer<DocumentSession> configure)
            throws Exception {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(300, 400)
                .margin(DocumentInsets.of(24))
                .create()) {
            configure.accept(session);
            session.pageFlow(page -> {
                for (int i = 0; i < pages; i++) {
                    if (i > 0) {
                        int index = i;
                        page.addPageBreak(b -> b.name("break-" + index));
                    }
                    page.addParagraph("Page " + (i + 1), bodyStyle);
                }
            });
            return session.toPdfBytes();
        }
    }

    private static byte[] noisePng(int width, int height, long seed) {
        Random random = new Random(seed);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, random.nextInt(0x1000000));
            }
        }
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Runs the JMH harness over this benchmark.
     *
     * @param args JMH CLI arguments
     * @throws Exception if the JMH runner fails
     */
    public static void main(String[] args) throws Exception {
        org.openjdk.jmh.Main.main(args);
    }
}
