package com.demcha.compose.testing.visual;

import com.demcha.compose.document.api.DocumentSession;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Drives the harness over small PDFs drawn with PDFBox, so every page renders to a
 * known solid colour. Baselines are written under a temporary directory only. The
 * approve switch is set explicitly for every test, which also keeps the environment
 * variable fallback from deciding the mode.
 */
class PdfVisualRegressionTest {

    private static final float PAGE_WIDTH = 20f;
    private static final float PAGE_HEIGHT = 10f;

    @TempDir
    Path tempDir;

    private String previousApprove;

    @BeforeEach
    void compareMode() {
        previousApprove = System.getProperty(PdfVisualRegression.APPROVE_PROPERTY);
        System.setProperty(PdfVisualRegression.APPROVE_PROPERTY, "false");
    }

    @AfterEach
    void restoreApproveProperty() {
        if (previousApprove == null) {
            System.clearProperty(PdfVisualRegression.APPROVE_PROPERTY);
        } else {
            System.setProperty(PdfVisualRegression.APPROVE_PROPERTY, previousApprove);
        }
    }

    @Test
    void renderPagesRendersOneImagePerPageAtTheDefaultScale() throws IOException {
        List<BufferedImage> pages = PdfVisualRegression.standard()
                .renderPages(pdf(Color.RED, Color.BLUE));

        assertThat(pages).hasSize(2);
        assertThat(pages.get(0).getWidth()).isEqualTo(20);
        assertThat(pages.get(0).getHeight()).isEqualTo(10);
        assertThat(pages.get(0).getRGB(10, 5)).isEqualTo(Color.RED.getRGB());
        assertThat(pages.get(1).getRGB(10, 5)).isEqualTo(Color.BLUE.getRGB());
    }

    @Test
    void renderScaleMultipliesThePixelSize() throws IOException {
        List<BufferedImage> pages = PdfVisualRegression.standard()
                .renderScale(2.0f)
                .renderPages(pdf(Color.RED));

        assertThat(pages.get(0).getWidth()).isEqualTo(40);
        assertThat(pages.get(0).getHeight()).isEqualTo(20);
    }

    @Test
    void approveModeWritesEveryPageAsABaselineWithoutComparing() throws IOException {
        Path root = tempDir.resolve("not").resolve("yet").resolve("there");
        byte[] pdf = pdf(Color.RED, Color.BLUE);

        approve(() -> harness(root).assertMatchesBaseline("doc", pdf));

        assertThat(root.resolve("doc-page-0.png")).isRegularFile();
        assertThat(root.resolve("doc-page-1.png")).isRegularFile();
        assertThat(ImageIO.read(root.resolve("doc-page-0.png").toFile()).getRGB(10, 5))
                .isEqualTo(Color.RED.getRGB());
        assertThat(ImageIO.read(root.resolve("doc-page-1.png").toFile()).getRGB(10, 5))
                .isEqualTo(Color.BLUE.getRGB());
        assertThat(files(root)).containsExactlyInAnyOrder("doc-page-0.png", "doc-page-1.png");
    }

    @Test
    void approveModeOverwritesADifferentBaseline() throws IOException {
        Path root = tempDir.resolve("baselines");
        approve(() -> harness(root).assertMatchesBaseline("doc", pdf(Color.RED)));

        approve(() -> harness(root).assertMatchesBaseline("doc", pdf(Color.GREEN)));

        assertThat(ImageIO.read(root.resolve("doc-page-0.png").toFile()).getRGB(10, 5))
                .isEqualTo(Color.GREEN.getRGB());
    }

    @Test
    void anApprovedBaselinePassesAndWritesNoSidecars() throws IOException {
        Path root = tempDir.resolve("baselines");
        byte[] pdf = pdf(Color.RED, Color.BLUE);
        approve(() -> harness(root).assertMatchesBaseline("doc", pdf));

        harness(root).assertMatchesBaseline("doc", pdf);

        assertThat(files(root)).containsExactlyInAnyOrder("doc-page-0.png", "doc-page-1.png");
    }

    @Test
    void aMissingBaselineFailsAndWritesTheRenderBesideIt() throws IOException {
        Path root = tempDir.resolve("baselines");

        assertThatThrownBy(() -> harness(root).assertMatchesBaseline("doc", pdf(Color.RED)))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("Missing baseline " + root.resolve("doc-page-0.png"))
                .hasMessageContaining("-D" + PdfVisualRegression.APPROVE_PROPERTY + "=true");

        assertThat(root.resolve("doc-page-0.png")).doesNotExist();
        assertThat(ImageIO.read(root.resolve("doc-page-0.actual.png").toFile()).getRGB(10, 5))
                .isEqualTo(Color.RED.getRGB());
    }

    @Test
    void everyFailingPageIsReportedInOneError() throws IOException {
        Path root = tempDir.resolve("baselines");
        approve(() -> harness(root).assertMatchesBaseline("doc", pdf(Color.RED)));

        assertThatThrownBy(() -> harness(root).assertMatchesBaseline("doc", pdf(Color.BLUE, Color.GREEN)))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("Visual diff over budget for " + root.resolve("doc-page-0.png"))
                .hasMessageContaining("Missing baseline " + root.resolve("doc-page-1.png"));
    }

    @Test
    void aDifferentPageFailsWithTheActualAndTheDiffWrittenAndTheBaselineKept() throws IOException {
        Path root = tempDir.resolve("baselines");
        approve(() -> harness(root).assertMatchesBaseline("doc", pdf(Color.RED)));
        byte[] baselineBytes = Files.readAllBytes(root.resolve("doc-page-0.png"));

        assertThatThrownBy(() -> harness(root).assertMatchesBaseline("doc", pdf(Color.BLUE)))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("Visual diff over budget")
                .hasMessageContaining("size=20x10 mismatched=200/200 maxDelta=255")
                .hasMessageContaining("actual=" + root.resolve("doc-page-0.actual.png"))
                .hasMessageContaining("diff=" + root.resolve("doc-page-0.diff.png"));

        assertThat(Files.readAllBytes(root.resolve("doc-page-0.png"))).isEqualTo(baselineBytes);
        assertThat(ImageIO.read(root.resolve("doc-page-0.actual.png").toFile()).getRGB(10, 5))
                .isEqualTo(Color.BLUE.getRGB());
        assertThat(ImageIO.read(root.resolve("doc-page-0.diff.png").toFile()).getRGB(10, 5))
                .isEqualTo(Color.RED.getRGB());
    }

    @Test
    void aPageOfAnotherSizeFailsWithoutADiffImage() throws IOException {
        Path root = tempDir.resolve("baselines");
        Files.createDirectories(root);
        writePng(solid(21, 10, Color.RED), root.resolve("doc-page-0.png"));

        assertThatThrownBy(() -> harness(root).assertMatchesBaseline("doc", pdf(Color.RED)))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("21x10 vs 20x10");

        assertThat(root.resolve("doc-page-0.actual.png")).isRegularFile();
        assertThat(root.resolve("doc-page-0.diff.png")).doesNotExist();
    }

    @Test
    void theDefaultToleranceAcceptsADeltaOfSix() throws IOException {
        Path root = tempDir.resolve("baselines");
        byte[] pdf = pdf(new Color(100, 120, 140));
        writeShiftedBaseline(pdf, root, 6, 1);

        harness(root).assertMatchesBaseline("doc", pdf);
    }

    @Test
    void theDefaultToleranceAndBudgetRefuseOnePixelSevenOff() throws IOException {
        Path root = tempDir.resolve("baselines");
        byte[] pdf = pdf(new Color(100, 120, 140));
        writeShiftedBaseline(pdf, root, 7, 1);

        assertThatThrownBy(() -> harness(root).assertMatchesBaseline("doc", pdf))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("mismatched=1/200 maxDelta=7");
    }

    @Test
    void aLowerToleranceRefusesWhatTheDefaultAccepts() throws IOException {
        Path root = tempDir.resolve("baselines");
        byte[] pdf = pdf(new Color(100, 120, 140));
        writeShiftedBaseline(pdf, root, 6, 1);

        assertThatThrownBy(() -> harness(root).perPixelTolerance(5).assertMatchesBaseline("doc", pdf))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("mismatched=1/200 maxDelta=6");
    }

    @Test
    void theBudgetAllowsExactlyThatManyMismatchedPixels() throws IOException {
        Path root = tempDir.resolve("baselines");
        byte[] pdf = pdf(new Color(100, 120, 140));
        writeShiftedBaseline(pdf, root, 50, 3);

        harness(root).mismatchedPixelBudget(3).assertMatchesBaseline("doc", pdf);
        assertThatThrownBy(() -> harness(root).mismatchedPixelBudget(2).assertMatchesBaseline("doc", pdf))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("mismatched=3/200 maxDelta=50");
    }

    @Test
    void settersReturnACopyAndLeaveTheOriginalUnchanged() throws IOException {
        Path root = tempDir.resolve("baselines");
        byte[] pdf = pdf(new Color(100, 120, 140));
        writeShiftedBaseline(pdf, root, 50, 1);
        PdfVisualRegression original = harness(root);

        original.mismatchedPixelBudget(1).perPixelTolerance(255).renderScale(2.0f);

        assertThatThrownBy(() -> original.assertMatchesBaseline("doc", pdf))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("mismatched=1/200 maxDelta=50");
    }

    @Test
    void invalidSettingsAreRefused() {
        PdfVisualRegression harness = PdfVisualRegression.standard();

        assertThatThrownBy(() -> harness.renderScale(0f))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("renderScale must be > 0");
        assertThatThrownBy(() -> harness.renderScale(-1f))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> harness.perPixelTolerance(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("perPixelTolerance must be 0..255, got -1");
        assertThatThrownBy(() -> harness.perPixelTolerance(256))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("perPixelTolerance must be 0..255, got 256");
        assertThatThrownBy(() -> harness.mismatchedPixelBudget(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("mismatchedPixelBudget cannot be negative");
        assertThatThrownBy(() -> harness.baselineRoot(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("baselineRoot");
    }

    @Test
    void nullArgumentsAreRefused() {
        PdfVisualRegression harness = harness(tempDir);

        assertThatThrownBy(() -> harness.assertMatchesBaseline(null, new byte[0]))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("baselineName");
        assertThatThrownBy(() -> harness.assertMatchesBaseline("doc", (byte[]) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("pdfBytes");
        assertThatThrownBy(() -> harness.assertMatchesBaseline("doc", (DocumentSession) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("session");
        assertThatThrownBy(() -> harness.renderPages((byte[]) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("pdfBytes");
        assertThatThrownBy(() -> harness.renderPages((DocumentSession) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("session");
    }

    private static PdfVisualRegression harness(Path root) {
        return PdfVisualRegression.standard().baselineRoot(root);
    }

    /** Runs {@code action} in approve mode; the per-test hook puts compare mode back. */
    private static void approve(IoAction action) throws IOException {
        System.setProperty(PdfVisualRegression.APPROVE_PROPERTY, "true");
        try {
            action.run();
        } finally {
            System.setProperty(PdfVisualRegression.APPROVE_PROPERTY, "false");
        }
    }

    /**
     * Writes page 0 of {@code pdf} as the baseline, with the red channel of the first
     * {@code pixels} pixels of the top row moved up by {@code delta}.
     */
    private static void writeShiftedBaseline(byte[] pdf, Path root, int delta, int pixels) throws IOException {
        BufferedImage baseline = PdfVisualRegression.standard().renderPages(pdf).get(0);
        for (int x = 0; x < pixels; x++) {
            Color color = new Color(baseline.getRGB(x, 0));
            baseline.setRGB(x, 0, new Color(color.getRed() + delta, color.getGreen(), color.getBlue()).getRGB());
        }
        Files.createDirectories(root);
        writePng(baseline, root.resolve("doc-page-0.png"));
    }

    private static byte[] pdf(Color... pageColors) throws IOException {
        try (PDDocument document = new PDDocument();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (Color color : pageColors) {
                PDPage page = new PDPage(new PDRectangle(PAGE_WIDTH, PAGE_HEIGHT));
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    content.setNonStrokingColor(color);
                    content.addRect(0, 0, PAGE_WIDTH, PAGE_HEIGHT);
                    content.fill();
                }
            }
            document.save(out);
            return out.toByteArray();
        }
    }

    private static BufferedImage solid(int width, int height, Color color) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, color.getRGB());
            }
        }
        return image;
    }

    private static void writePng(BufferedImage image, Path target) throws IOException {
        assertThat(ImageIO.write(image, "png", target.toFile())).isTrue();
    }

    private static List<String> files(Path root) throws IOException {
        try (Stream<Path> listing = Files.list(root)) {
            return listing.map(path -> path.getFileName().toString()).toList();
        }
    }

    @FunctionalInterface
    private interface IoAction {
        void run() throws IOException;
    }
}
