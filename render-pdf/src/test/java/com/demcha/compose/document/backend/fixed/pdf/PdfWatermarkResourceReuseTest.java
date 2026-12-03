package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.MultiSectionDocument;
import com.demcha.compose.document.output.DocumentWatermark;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.engine.components.content.watermark.WatermarkConfig;
import com.demcha.compose.engine.components.content.watermark.WatermarkLayer;
import com.demcha.compose.engine.components.content.watermark.WatermarkPosition;
import com.demcha.compose.engine.render.pdf.helpers.PdfWatermarkRenderer;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSObjectKey;
import org.apache.pdfbox.pdfparser.PDFStreamParser;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A watermark draws the same mark on every page, so the PDF should carry that
 * mark once: one image XObject, one opacity state and one font, named from every
 * page's resources. Embedding them per page grew a 50-page document with a
 * ~10 KB image watermark to fifty copies of the image.
 */
class PdfWatermarkResourceReuseTest {

    private static final int PAGES = 50;

    /** ~10 KB of seeded RGB noise: a PNG that does not compress away. */
    private static final byte[] PNG = noisePng(56, 56, 42L);

    @TempDir
    Path tempDir;

    enum ImageSource { PATH, BYTES }

    @ParameterizedTest
    @EnumSource(ImageSource.class)
    void imageWatermarkIsEmbeddedOnceAndDrawnOnEveryPage(ImageSource source) throws Exception {
        DocumentWatermark watermark = imageWatermark(source);
        byte[] onePage = render(1, watermark);
        byte[] fiftyPages = render(PAGES, watermark);

        try (PDDocument doc = Loader.loadPDF(fiftyPages)) {
            assertThat(imageObjects(doc)).as("image XObjects in the saved PDF").isEqualTo(1);
            Set<COSObjectKey> drawnImages = new HashSet<>();
            for (int i = 0; i < doc.getNumberOfPages(); i++) {
                PDPage page = doc.getPage(i);
                assertThat(drawOperators(page)).as("image draws on page %d", i + 1).isEqualTo(1);
                drawnImages.addAll(xObjectKeys(page.getResources()));
            }
            assertThat(drawnImages).as("image every page names").hasSize(1);
        }
        // One copy of the image: fifty pages cost a few times one page, not fifty.
        assertThat(fiftyPages.length)
                .as("50-page PDF (%d bytes) against the 1-page PDF (%d bytes)", fiftyPages.length, onePage.length)
                .isLessThan(4 * onePage.length);
    }

    @Test
    void textWatermarkSharesOneFontAndOneOpacityState() throws Exception {
        byte[] pdf = render(PAGES, DocumentWatermark.builder().text("DRAFT").opacity(0.2f).build());

        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertThat(countObjects(doc, d -> COSName.FONT.equals(d.getCOSName(COSName.TYPE))
                    && "Helvetica-Bold".equals(d.getNameAsString(COSName.BASE_FONT))))
                    .as("watermark font dictionaries").isEqualTo(1);
            assertThat(countObjects(doc, d -> COSName.EXT_G_STATE.equals(d.getCOSName(COSName.TYPE))))
                    .as("opacity states").isEqualTo(1);
            for (int i = 0; i < doc.getNumberOfPages(); i++) {
                PDResources resources = doc.getPage(i).getResources();
                assertThat(resources.getExtGStateNames()).as("opacity state on page %d", i + 1).hasSize(1);
                assertThat(textShowOperators(doc.getPage(i)))
                        .as("text draws on page %d (body + watermark)", i + 1).isEqualTo(2);
            }
        }
    }

    /**
     * The shared objects must draw exactly what a watermark applied to each page
     * on its own draws — that per-page application gives every page its own
     * image, font and opacity state, as the renderer did before it shared them.
     */
    @ParameterizedTest
    @EnumSource(Mark.class)
    void everyPageRendersAsIfWatermarkedOnItsOwn(Mark mark) throws Exception {
        int pages = 6;
        byte[] plain = render(pages, null);
        WatermarkConfig config = mark.config();

        byte[] shared;
        try (PDDocument doc = Loader.loadPDF(plain)) {
            PdfWatermarkRenderer.apply(doc, config);
            shared = save(doc);
        }
        byte[] perPage;
        try (PDDocument doc = Loader.loadPDF(plain)) {
            for (int i = 0; i < pages; i++) {
                PdfWatermarkRenderer.apply(doc, config, i, 1);
            }
            perPage = save(doc);
        }

        try (PDDocument expected = Loader.loadPDF(perPage); PDDocument actual = Loader.loadPDF(shared)) {
            PDFRenderer expectedRenderer = new PDFRenderer(expected);
            PDFRenderer actualRenderer = new PDFRenderer(actual);
            for (int i = 0; i < pages; i++) {
                BufferedImage want = expectedRenderer.renderImageWithDPI(i, 72);
                BufferedImage got = actualRenderer.renderImageWithDPI(i, 72);
                assertThat(differingPixels(want, got)).as("%s: differing pixels on page %d", mark, i + 1)
                        .isZero();
            }
        }
    }

    @Test
    void emptyWindowBuildsNothing() throws Exception {
        // The image is read when the window has a page to draw on, as before it
        // was shared: an empty window does not touch the file.
        WatermarkConfig missingImage = WatermarkConfig.builder()
                .imagePath(tempDir.resolve("does-not-exist.png"))
                .build();
        try (PDDocument doc = Loader.loadPDF(render(1, null))) {
            PdfWatermarkRenderer.apply(doc, missingImage, 0, 0);
            assertThat(doc.getPage(0).getResources().getXObjectNames()).isEmpty();
        }
    }

    @Test
    void sectionWatermarksStayInsideTheirWindows() throws Exception {
        DocumentWatermark image = DocumentWatermark.builder().imageBytes(PNG).opacity(0.3f).build();
        DocumentWatermark text = DocumentWatermark.builder().text("SECTION").opacity(0.25f).build();
        byte[] pdf;
        try (MultiSectionDocument document = GraphCompose.documents()
                .section(session(3, image))      // pages 1-3
                .section(session(2, null))       // pages 4-5
                .section(session(2, text))       // pages 6-7
                .section(session(2, image))      // pages 8-9
                .create()) {
            pdf = document.toPdfBytes();
        }

        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertThat(doc.getNumberOfPages()).isEqualTo(9);
            int[] imageDraws = new int[9];
            int[] opacityStates = new int[9];
            for (int i = 0; i < 9; i++) {
                imageDraws[i] = drawOperators(doc.getPage(i));
                opacityStates[i] = doc.getPage(i).getResources().getExtGStateNames().iterator().hasNext() ? 1 : 0;
            }
            assertThat(imageDraws).as("image draws per page").containsExactly(1, 1, 1, 0, 0, 0, 0, 1, 1);
            assertThat(opacityStates).as("watermark opacity per page").containsExactly(1, 1, 1, 0, 0, 1, 1, 1, 1);
            assertThat(textShowOperators(doc.getPage(5))).as("text watermark on page 6").isEqualTo(2);
            assertThat(textShowOperators(doc.getPage(6))).as("text watermark on page 7").isEqualTo(2);

            // Within a section every page names the same image.
            assertThat(xObjectKeys(doc, 0, 3)).as("first section's image").hasSize(1);
            assertThat(xObjectKeys(doc, 7, 9)).as("last section's image").hasSize(1);
            assertThat(imageObjects(doc)).as("image XObjects: at most one per watermarked section")
                    .isLessThanOrEqualTo(2);
        }
    }

    enum Mark {
        IMAGE_CENTER_BEHIND, IMAGE_TILE_ABOVE, TEXT_CENTER_BEHIND, TEXT_TILE_ABOVE;

        WatermarkConfig config() {
            WatermarkConfig.WatermarkConfigBuilder builder = WatermarkConfig.builder().opacity(0.35f);
            builder = name().startsWith("IMAGE") ? builder.imageBytes(PNG) : builder.text("Confidential ©");
            if (name().contains("TILE")) {
                builder.position(WatermarkPosition.TILE).fontSize(20f);
            }
            if (name().endsWith("ABOVE")) {
                builder.layer(WatermarkLayer.ABOVE_CONTENT);
            }
            return builder.build();
        }
    }

    private DocumentWatermark imageWatermark(ImageSource source) throws IOException {
        DocumentWatermark.DocumentWatermarkBuilder builder = DocumentWatermark.builder().opacity(0.3f);
        if (source == ImageSource.PATH) {
            Path png = tempDir.resolve("watermark.png");
            Files.write(png, PNG);
            return builder.imagePath(png).build();
        }
        return builder.imageBytes(PNG).build();
    }

    private static byte[] render(int pages, DocumentWatermark watermark) throws Exception {
        try (DocumentSession session = session(pages, watermark)) {
            return session.toPdfBytes();
        }
    }

    private static DocumentSession session(int pages, DocumentWatermark watermark) {
        DocumentSession session = GraphCompose.document()
                .pageSize(300, 400)
                .margin(DocumentInsets.of(24))
                .create();
        if (watermark != null) {
            session.watermark(watermark);
        }
        session.pageFlow(page -> {
            for (int i = 0; i < pages; i++) {
                if (i > 0) {
                    int index = i;
                    page.addPageBreak(b -> b.name("break-" + index));
                }
                page.addParagraph("Page " + (i + 1));
            }
        });
        return session;
    }

    private static byte[] save(PDDocument doc) throws IOException {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static int imageObjects(PDDocument doc) {
        return countObjects(doc, d -> COSName.IMAGE.equals(d.getCOSName(COSName.SUBTYPE)));
    }

    private static int countObjects(PDDocument doc, Predicate<COSDictionary> filter) {
        int count = 0;
        for (COSObjectKey key : doc.getDocument().getXrefTable().keySet()) {
            COSObject object = doc.getDocument().getObjectFromPool(key);
            COSBase base = object.getObject();
            if (base instanceof COSDictionary dictionary && filter.test(dictionary)) {
                count++;
            }
        }
        return count;
    }

    private static Set<COSObjectKey> xObjectKeys(PDDocument doc, int from, int to) {
        Set<COSObjectKey> keys = new HashSet<>();
        for (int i = from; i < to; i++) {
            keys.addAll(xObjectKeys(doc.getPage(i).getResources()));
        }
        return keys;
    }

    private static Set<COSObjectKey> xObjectKeys(PDResources resources) {
        Set<COSObjectKey> keys = new HashSet<>();
        COSDictionary xObjects = resources.getCOSObject().getCOSDictionary(COSName.XOBJECT);
        if (xObjects != null) {
            for (COSName name : xObjects.keySet()) {
                if (xObjects.getItem(name) instanceof COSObject reference) {
                    keys.add(reference.getKey());
                }
            }
        }
        return keys;
    }

    private static int drawOperators(PDPage page) throws IOException {
        return countOperators(page, "Do");
    }

    private static int textShowOperators(PDPage page) throws IOException {
        return countOperators(page, "Tj");
    }

    private static int countOperators(PDPage page, String operator) throws IOException {
        List<Object> tokens = new PDFStreamParser(page).parse();
        int count = 0;
        for (Object token : tokens) {
            if (token instanceof Operator op && operator.equals(op.getName())) {
                count++;
            }
        }
        return count;
    }

    private static long differingPixels(BufferedImage a, BufferedImage b) {
        assertThat(b.getWidth()).isEqualTo(a.getWidth());
        assertThat(b.getHeight()).isEqualTo(a.getHeight());
        long differing = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    differing++;
                }
            }
        }
        return differing;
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
}
