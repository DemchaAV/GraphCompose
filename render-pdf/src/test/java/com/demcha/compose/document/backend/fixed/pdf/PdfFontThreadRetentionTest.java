package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.layout.payloads.ParagraphLine;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.font.DefaultFonts;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontName;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDCIDFontType2;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins what {@link PdfFontLoader} keeps per thread: a parsed font program is shared by
 * every thread, and a thread that has finished rendering keeps no font memory alive,
 * however many threads have rendered.
 *
 * <p>Every test renders on pool threads that stay alive until the test ends, as the
 * workers of a server do; the retention being guarded is what such a thread holds
 * after its renders are done.</p>
 */
class PdfFontThreadRetentionTest {

    private static final int THREADS = 6;

    private static final String LATIN = "Shipping label: Platform 9, office 52";
    private static final String ARABIC = "مرحبا بالعالم 123";
    private static final String KOREAN = "대한민국 서울특별시 209";

    private ExecutorService workers;

    @BeforeEach
    void startWorkers() {
        workers = Executors.newFixedThreadPool(THREADS);
    }

    @AfterEach
    void stopWorkers() throws InterruptedException {
        workers.shutdownNow();
        assertThat(workers.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void everyThreadMeasuresOverTheOneParsedProgramOfAFace() throws Exception {
        String latoRegular = regularSource(FontName.LATO);
        String amiriRegular = regularSource(FontName.AMIRI);

        List<TrueTypeFont[]> programs = onEveryWorker(() -> {
            try (DocumentSession session = session()) {
                session.toPdfBytes();
                PdfFontContext context = PdfFontLoader.MEASUREMENT_CONTEXT.get().get();
                return new TrueTypeFont[] {
                        program(context.fonts.get(latoRegular)),
                        program(context.fonts.get(amiriRegular))};
            }
        });

        assertThat(programs).hasSize(THREADS);
        for (TrueTypeFont[] perThread : programs) {
            assertThat(perThread[0])
                    .describedAs("the Lato program a thread measured with is the one shared program")
                    .isSameAs(PdfFontLoader.PARSED_FONT_CACHE.get(latoRegular))
                    .isNotNull();
            assertThat(perThread[1])
                    .describedAs("the Amiri program a thread measured with is the one shared program")
                    .isSameAs(PdfFontLoader.PARSED_FONT_CACHE.get(amiriRegular))
                    .isNotNull();
        }
    }

    @Test
    void threadsThatFinishedRenderingKeepNoMeasurementContextAlive() throws Exception {
        List<WeakReference<PdfFontContext>> contexts = onEveryWorker(() -> {
            try (DocumentSession session = session()) {
                session.toPdfBytes();
                // The open session holds fonts of the context, so the context is still there to observe.
                PdfFontContext context = PdfFontLoader.MEASUREMENT_CONTEXT.get().get();
                assertThat(context).isNotNull();
                assertThat(context.fonts).isNotEmpty();
                return new WeakReference<>(context);
            }
        });

        assertThat(contexts).hasSize(THREADS);
        assertThat(collectedWithin(contexts, 10_000))
                .describedAs("contexts still reachable once %d live threads finished rendering", THREADS)
                .isZero();
    }

    @Test
    void aSessionThatIsStillOpenKeepsItsContextAndGoesOnMeasuringWithIt() throws Exception {
        List<Object[]> results = onEveryWorker(() -> {
            DocumentSession session = session();
            lineWidths(session);
            WeakReference<PdfFontContext> context = new WeakReference<>(PdfFontLoader.MEASUREMENT_CONTEXT.get().get());
            return new Object[] {session, context};
        });
        DocumentSession held = (DocumentSession) results.get(0)[0];
        @SuppressWarnings("unchecked")
        WeakReference<PdfFontContext> heldContext = (WeakReference<PdfFontContext>) results.get(0)[1];
        List<WeakReference<PdfFontContext>> released = new ArrayList<>();
        for (int i = 1; i < results.size(); i++) {
            @SuppressWarnings("unchecked")
            WeakReference<PdfFontContext> context = (WeakReference<PdfFontContext>) results.get(i)[1];
            released.add(context);
            ((DocumentSession) results.get(i)[0]).close();
        }
        results.clear();

        try (held) {
            assertThat(collectedWithin(released, 10_000))
                    .describedAs("contexts still reachable once their sessions closed")
                    .isZero();
            assertThat(heldContext.get())
                    .describedAs("the context of the session still open")
                    .isNotNull();

            // New content makes the open session lay out again, on the test thread, with the fonts it holds.
            paragraph(held, FontName.LATO, DocumentTextDecoration.DEFAULT, LATIN + " (continued)");
            paragraph(held, FontName.AMIRI, DocumentTextDecoration.DEFAULT, ARABIC);
            List<Double> heldWidths = lineWidths(held);
            try (DocumentSession fresh = session()) {
                paragraph(fresh, FontName.LATO, DocumentTextDecoration.DEFAULT, LATIN + " (continued)");
                paragraph(fresh, FontName.AMIRI, DocumentTextDecoration.DEFAULT, ARABIC);
                assertThat(heldWidths).isEqualTo(lineWidths(fresh));
            }
            try (PDDocument pdf = Loader.loadPDF(held.toPdfBytes())) {
                assertThat(new PDFTextStripper().getText(pdf)).contains(LATIN + " (continued)").contains("209");
            }
        }
    }

    @Test
    void threadsThatNeedTheSameFaceAtOnceOpenAndParseItOnce() throws Exception {
        // Slow to open, so every thread asks for the face while the first is still reading it.
        CountingSource source = new CountingSource(bundledBytes("fonts/google/lato/Lato-Italic.ttf"),
                "single-flight-" + System.nanoTime(), 200);
        try {
            List<TrueTypeFont> programs = onEveryWorker(() -> {
                try (PDDocument document = new PDDocument()) {
                    return program(PdfFontLoader.loadFont(document, source));
                }
            });

            assertThat(source.opens.get()).describedAs("opens of a face %d threads asked for at once", THREADS)
                    .isEqualTo(1);
            assertThat(programs).hasSize(THREADS)
                    .allSatisfy(program -> assertThat(program).isSameAs(programs.get(0)));
        } finally {
            PdfFontLoader.RAW_FONT_CACHE.remove(source.description());
            PdfFontLoader.PARSED_FONT_CACHE.remove(source.description());
        }
    }

    @Test
    void concurrentRendersMeasureAndDrawWhatOneThreadDoes() throws Exception {
        List<Double> expectedWidths;
        String expectedText;
        try (DocumentSession session = session()) {
            expectedWidths = lineWidths(session);
            expectedText = text(session.toPdfBytes());
        }

        PdfFontLoader.PARSED_FONT_CACHE.clear();
        List<Object[]> results = onEveryWorker(() -> {
            try (DocumentSession session = session()) {
                return new Object[] {lineWidths(session), text(session.toPdfBytes())};
            }
        });

        assertThat(results).hasSize(THREADS).allSatisfy(result -> {
            assertThat(result[0]).isEqualTo(expectedWidths);
            assertThat(result[1]).isEqualTo(expectedText);
        });
    }

    /** Runs the task once on each worker thread and returns the results in order. */
    private <T> List<T> onEveryWorker(Callable<T> task) throws Exception {
        CyclicBarrier everyThread = new CyclicBarrier(THREADS);
        List<Future<T>> futures = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            // The barrier holds every worker until all have taken a task, so each thread runs exactly one.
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

    /** Collects until every referent is gone or the deadline passes; returns how many are left. */
    private static long collectedWithin(List<? extends WeakReference<?>> references, long millis)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
        long left = references.stream().filter(reference -> reference.get() != null).count();
        while (left > 0 && System.nanoTime() < deadline) {
            System.gc();
            Thread.sleep(20);
            left = references.stream().filter(reference -> reference.get() != null).count();
        }
        return left;
    }

    private static DocumentSession session() {
        DocumentSession session = GraphCompose.document()
                .pageSize(400, 400)
                .margin(DocumentInsets.of(20))
                .create();
        paragraph(session, FontName.LATO, DocumentTextDecoration.DEFAULT, LATIN);
        paragraph(session, FontName.LATO, DocumentTextDecoration.BOLD, LATIN);
        paragraph(session, FontName.AMIRI, DocumentTextDecoration.DEFAULT, ARABIC);
        paragraph(session, FontName.GOTHIC_A1, DocumentTextDecoration.DEFAULT, KOREAN);
        return session;
    }

    private static void paragraph(DocumentSession session, FontName name, DocumentTextDecoration decoration,
                                  String text) {
        session.pageFlow(flow -> flow.addParagraph(paragraph -> paragraph.text(text)
                .textStyle(DocumentTextStyle.builder().fontName(name).decoration(decoration).build())));
    }

    private static List<Double> lineWidths(DocumentSession session) {
        List<Double> widths = session.layoutGraph().fragments().stream()
                .map(fragment -> fragment.payload())
                .filter(ParagraphFragmentPayload.class::isInstance)
                .map(ParagraphFragmentPayload.class::cast)
                .flatMap(payload -> payload.lines().stream())
                .map(ParagraphLine::width)
                .toList();
        assertThat(widths).hasSizeGreaterThanOrEqualTo(4);
        return widths;
    }

    private static String text(byte[] pdf) throws Exception {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(document);
        }
    }

    private static TrueTypeFont program(PDType0Font font) throws Exception {
        assertThat(font).describedAs("the thread's measurement font").isNotNull();
        return ((PDCIDFontType2) font.getDescendantFont()).getTrueTypeFont();
    }

    private static byte[] bundledBytes(String resource) throws Exception {
        try (InputStream in = PdfFontThreadRetentionTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).describedAs(resource).isNotNull();
            return in.readAllBytes();
        }
    }

    /** An in-memory face that counts its opens and takes a while to open. */
    private record CountingSource(byte[] bytes, String description, long openMillis, AtomicInteger opens)
            implements FontFamilyDefinition.FontBinarySource {

        CountingSource(byte[] bytes, String description, long openMillis) {
            this(bytes, description, openMillis, new AtomicInteger());
        }

        @Override
        public InputStream openStream() {
            opens.incrementAndGet();
            try {
                Thread.sleep(openMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return new ByteArrayInputStream(bytes);
        }
    }

    private static String regularSource(FontName family) {
        return DefaultFonts.bundledFamilies().stream()
                .filter(definition -> definition.name().equals(family))
                .flatMap(definition -> definition.fontSourceSet().stream())
                .map(sources -> sources.regular().description())
                .findFirst()
                .orElseThrow();
    }
}
