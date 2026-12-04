package com.demcha.compose.jmh;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentPageSize;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.node.DocumentLinkOptions;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.style.DocumentTextStyle;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.Blackhole;

import java.util.concurrent.TimeUnit;

/**
 * Strict JMH micro-benchmark: a long document of inline-run paragraphs, laid
 * out alone and rendered to PDF.
 *
 * <p>An inline-run paragraph ({@code inlineText}, {@code addRich}) wraps word by
 * word, so its lines are built from one token per word and one per space, and
 * how many spans reach the backend decides how many show-text operations, link
 * annotations and runs the render writes. {@code shape=single} is one style per
 * paragraph, so a whole line can be one span; {@code shape=mixed} alternates
 * regular, bold and linked runs, so a line is a few spans and a quarter of the
 * text is links.</p>
 *
 * <pre>
 *   ./mvnw -f benchmarks/pom.xml clean package -DskipTests
 *   java -jar benchmarks/target/benchmarks.jar RichTextSpan -prof gc
 * </pre>
 *
 * <p>{@code -prof gc} adds the bytes allocated per operation, which hold steady
 * from run to run where the timings on a busy machine do not.</p>
 *
 * @author Artem Demchyshyn
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@State(Scope.Benchmark)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(1)
public class RichTextSpanJmhBenchmark extends QuietJmhBenchmark {

    private static final String SENTENCE =
            "The quick brown fox jumps over the lazy dog while the engine wraps every word of this line. ";

    private static final DocumentTextStyle BOLD = DocumentTextStyle.builder()
            .decoration(DocumentTextDecoration.BOLD)
            .build();

    /** Run structure of every paragraph: {@code single} or {@code mixed}. */
    @Param({"single", "mixed"})
    public String shape;

    /** Number of paragraphs in the document. */
    @Param({"200"})
    public int paragraphs;

    /**
     * Lays the document out without rendering it.
     *
     * @param blackhole JMH sink
     */
    @Benchmark
    public void layout(Blackhole blackhole) {
        try (DocumentSession document = build()) {
            blackhole.consume(document.layoutGraph());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Lays the document out and renders it to PDF bytes.
     *
     * @param blackhole JMH sink
     * @throws Exception if rendering fails
     */
    @Benchmark
    public void renderPdf(Blackhole blackhole) throws Exception {
        try (DocumentSession document = build()) {
            blackhole.consume(document.toPdfBytes());
        }
    }

    private DocumentSession build() {
        DocumentSession document = GraphCompose.document()
                .pageSize(DocumentPageSize.A4)
                .margin(DocumentInsets.of(36))
                .create();
        boolean mixed = "mixed".equals(shape);
        document.pageFlow(flow -> {
            flow.name("RichTextSpans").spacing(6);
            for (int index = 0; index < paragraphs; index++) {
                flow.addParagraph(paragraph -> {
                    if (mixed) {
                        paragraph.inlineText(SENTENCE)
                                .inlineText(SENTENCE, BOLD)
                                .inlineLink(SENTENCE, new DocumentLinkOptions("https://example.com"))
                                .inlineText(SENTENCE);
                    } else {
                        paragraph.inlineText(SENTENCE + SENTENCE + SENTENCE + SENTENCE);
                    }
                });
            }
        });
        return document;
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
