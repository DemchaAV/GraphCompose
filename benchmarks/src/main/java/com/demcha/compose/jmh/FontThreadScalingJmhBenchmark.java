package com.demcha.compose.jmh;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.font.FontName;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.concurrent.TimeUnit;

/**
 * Strict JMH benchmark for rendering one document in several scripts on many
 * threads at once: Latin (Lato, regular and bold), Arabic (Amiri, regular and
 * bold) and Korean (Gothic A1, regular and bold) &mdash; six bundled binary faces,
 * two of them CJK.
 *
 * <p>Each invocation builds and renders the whole document, so the score
 * includes session creation, measurement and the PDF write, with every face
 * resolved through the PDF backend's font caches. Run it at several thread
 * counts to see how those caches scale: whatever a thread has to load or parse
 * for itself shows up as lost throughput when the thread count grows.</p>
 *
 * <pre>
 *   ./mvnw -f benchmarks/pom.xml clean package -DskipTests
 *   java -jar benchmarks/target/benchmarks.jar FontThreadScaling -t 1
 *   java -jar benchmarks/target/benchmarks.jar FontThreadScaling -t 8
 * </pre>
 */
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@State(Scope.Benchmark)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(1)
public class FontThreadScalingJmhBenchmark extends QuietJmhBenchmark {

    private static final String LATIN = "Shipping label for Platform 9, office 52: fragile, keep upright.";
    private static final String ARABIC =
            "مرحبا بالعالم شحنة رقم 123";
    private static final String KOREAN =
            "대한민국 서울특별시 종로구 세종대로 209";

    /**
     * Benchmark state constructor.
     */
    public FontThreadScalingJmhBenchmark() {
    }

    /**
     * Renders the six-face document.
     *
     * @return the PDF size, so the render cannot be optimised away
     * @throws Exception if the render fails
     */
    @Benchmark
    public int mixedScriptDocument() throws Exception {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(595, 842)
                .margin(DocumentInsets.of(36))
                .create()) {
            for (int block = 0; block < 3; block++) {
                paragraph(session, FontName.LATO, DocumentTextDecoration.DEFAULT, LATIN);
                paragraph(session, FontName.LATO, DocumentTextDecoration.BOLD, LATIN);
                paragraph(session, FontName.AMIRI, DocumentTextDecoration.DEFAULT, ARABIC);
                paragraph(session, FontName.AMIRI, DocumentTextDecoration.BOLD, ARABIC);
                paragraph(session, FontName.GOTHIC_A1, DocumentTextDecoration.DEFAULT, KOREAN);
                paragraph(session, FontName.GOTHIC_A1, DocumentTextDecoration.BOLD, KOREAN);
            }
            return session.toPdfBytes().length;
        }
    }

    private static void paragraph(DocumentSession session, FontName family, DocumentTextDecoration decoration,
                                  String text) {
        session.pageFlow(flow -> flow.addParagraph(paragraph -> paragraph.text(text)
                .textStyle(DocumentTextStyle.builder().fontName(family).decoration(decoration).size(11).build())));
    }
}
