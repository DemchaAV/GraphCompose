package com.demcha.compose.jmh;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentPageSize;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.backend.fixed.pptx.PptxFixedLayoutBackend;
import com.demcha.compose.document.dsl.ImageBuilder;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.ShapeContainerBuilder;
import com.demcha.compose.document.image.DocumentImageData;
import com.demcha.compose.document.image.DocumentImageFitMode;
import com.demcha.compose.document.style.ClipPolicy;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.document.table.DocumentTableStyle;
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
import org.openjdk.jmh.infra.Blackhole;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * What a PPTX render of one slide costs, next to the PDF render of the same document.
 *
 * <p>Each document is rendered through the session the way a caller does, so the measurement
 * includes building the document and laying it out. The PDF render of each is measured beside
 * it, so the numbers read as a ratio to a cost that is already understood rather than as
 * absolutes on one machine. Three shapes of slide:</p>
 *
 * <ul>
 *   <li>{@code small} — an invoice: three paragraphs and a table with a bold total row, set in
 *   the family {@link #font} names;</li>
 *   <li>{@code clip} — ten circular avatars, each a picture cut to its circle
 *   ({@link ClipPolicy#CLIP_PATH}), which a PPTX slide cannot express as a vector clip;</li>
 *   <li>{@code unclipped} — the same ten avatars with nothing cut
 *   ({@link ClipPolicy#OVERFLOW_VISIBLE}), so the difference to {@code clip} is what the
 *   clipping costs.</li>
 * </ul>
 *
 * <p>The embedding A/B on one slide:
 * {@code java -jar benchmarks.jar PptxRenderJmhBenchmark -p shape=small -p font=Helvetica,Lato}.
 * The clipping A/B: {@code -p shape=clip,unclipped -p font=Helvetica}.</p>
 *
 * <p>Run with allocation profiling for the memory half: add {@code -prof gc}.</p>
 *
 * @author Artem Demchyshyn
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@State(Scope.Benchmark)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(1)
public class PptxRenderJmhBenchmark extends QuietJmhBenchmark {

    private static final int AVATARS = 10;
    private static final double AVATAR = 56;

    @Param({"small", "clip", "unclipped"})
    public String shape;

    /**
     * The family every line of text is set in.
     *
     * <p>{@code Helvetica} is one of the standard PDF fonts: the PDF render loads no font program
     * for it and the PPTX render embeds none. {@code Lato} is a bundled family: the layout loads its
     * program to measure the text, and the PPTX render reads each face the text uses for where
     * PowerPoint seats its first baseline and embeds it in the deck. The two rows of one shape
     * differ in nothing else, so the {@code pptx} difference beside the {@code pdf} difference
     * separates what the face costs the PPTX render from what loading it costs the layout both
     * share. {@code clip} and {@code unclipped} set no text, so their two rows measure the same
     * document.</p>
     */
    @Param({"Helvetica", "Lato"})
    public String font;

    private List<byte[]> avatars;
    private DocumentTextStyle text;
    private DocumentTableStyle cells;

    @Setup
    public void prepare() throws IOException {
        avatars = new ArrayList<>(AVATARS);
        for (int index = 0; index < AVATARS; index++) {
            avatars.add(avatar(index));
        }
        FontName family = switch (font) {
            case "Helvetica" -> FontName.HELVETICA;
            case "Lato" -> FontName.LATO;
            default -> throw new IllegalArgumentException("Unknown font: " + font);
        };
        text = DocumentTextStyle.builder().fontName(family).build();
        cells = DocumentTableStyle.builder().textStyle(text).build();
    }

    @Benchmark
    public void pptx(Blackhole blackhole) throws Exception {
        try (DocumentSession session = session()) {
            blackhole.consume(session.render(new PptxFixedLayoutBackend()));
        }
    }

    @Benchmark
    public void pdf(Blackhole blackhole) throws Exception {
        try (DocumentSession session = session()) {
            blackhole.consume(session.toPdfBytes());
        }
    }

    private DocumentSession session() {
        DocumentSession session = GraphCompose.document()
                .pageSize(DocumentPageSize.A4)
                .margin(DocumentInsets.of(36))
                .create();
        session.pageFlow(content()::accept);
        return session;
    }

    private Consumer<PageFlowBuilder> content() {
        return switch (shape) {
            case "small" -> flow -> flow
                    .addParagraph("Invoice INV-2026-0147", text)
                    .addParagraph("Billed to Northwind Traders, 12 Harbour Road.", text)
                    .addTable(t -> t.autoColumns(3)
                            .defaultCellStyle(cells)
                            .header("Item", "Qty", "Amount")
                            .row("Platform subscription", "12", "1 440.00")
                            .row("Priority support", "12", "720.00")
                            .totalRow(DocumentTableStyle.builder()
                                    .textStyle(DocumentTextStyle.builder()
                                            .fontName(text.fontName())
                                            .decoration(DocumentTextDecoration.BOLD)
                                            .build())
                                    .fillColor(DocumentColor.rgb(240, 240, 245))
                                    .build(), "Total", "", "2 160.00"))
                    .addParagraph("Payment is due within thirty days of the invoice date.", text);
            case "clip" -> avatars(ClipPolicy.CLIP_PATH);
            case "unclipped" -> avatars(ClipPolicy.OVERFLOW_VISIBLE);
            default -> throw new IllegalArgumentException("Unknown shape: " + shape);
        };
    }

    private Consumer<PageFlowBuilder> avatars(ClipPolicy clip) {
        return flow -> {
            for (byte[] picture : avatars) {
                flow.add(new ShapeContainerBuilder()
                        .circle(AVATAR)
                        .clipPolicy(clip)
                        .center(new ImageBuilder()
                                .source(DocumentImageData.fromBytes(picture))
                                .size(AVATAR, AVATAR)
                                .fitMode(DocumentImageFitMode.COVER)
                                .build())
                        .build());
            }
        };
    }

    /** A square picture of its own colours, so no two avatars share one image part. */
    private static byte[] avatar(int index) throws IOException {
        BufferedImage picture = new BufferedImage(160, 160, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = picture.createGraphics();
        float hue = index / (float) AVATARS;
        graphics.setPaint(new GradientPaint(0, 0, Color.getHSBColor(hue, 0.6f, 0.9f),
                160, 160, Color.getHSBColor(hue, 0.8f, 0.4f)));
        graphics.fillRect(0, 0, 160, 160);
        graphics.dispose();
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(picture, "png", png);
        return png.toByteArray();
    }

    public static void main(String[] args) throws Exception {
        org.openjdk.jmh.Main.main(args);
    }
}
