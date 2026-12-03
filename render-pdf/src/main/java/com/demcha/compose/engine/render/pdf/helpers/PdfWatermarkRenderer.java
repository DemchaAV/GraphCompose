package com.demcha.compose.engine.render.pdf.helpers;

import com.demcha.compose.document.api.Internal;
import com.demcha.compose.engine.components.content.watermark.WatermarkConfig;
import com.demcha.compose.engine.components.content.watermark.WatermarkPosition;
import com.demcha.compose.engine.render.pdf.GlyphFallbackLogger;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.util.Matrix;

import java.io.IOException;
import java.nio.file.Files;

/**
 * PDF-specific helper that renders a watermark on every page of a document.
 *
 * <p>This is a post-processing helper called after all content has been rendered.
 * It draws no node of its own — watermarks are document-level concerns.</p>
 *
 * @author Artem Demchyshyn
 */
@Internal
@Slf4j
public final class PdfWatermarkRenderer {

    private PdfWatermarkRenderer() {
        // static helper
    }

    /**
     * Applies the given watermark configuration to every page in the document.
     *
     * @param doc    the target PDF document
     * @param config the watermark configuration
     * @throws IOException if writing to the content stream fails
     */
    public static void apply(PDDocument doc, WatermarkConfig config) throws IOException {
        if (doc == null) return;
        apply(doc, config, 0, doc.getNumberOfPages());
    }

    /**
     * Applies the given watermark configuration to one contiguous window of
     * pages. This is the multi-section entry point: each section's watermark is
     * confined to that section's pages, which can have a different page size from
     * the rest of the combined document.
     *
     * <p>The image, opacity state and font are built once per call and shared by
     * every page of the window, so each call embeds one copy of them.</p>
     *
     * @param doc              the target PDF document
     * @param config           the watermark configuration
     * @param basePageOffset   zero-based index of the window's first page
     * @param sectionPageCount number of pages in the window
     * @throws IOException if writing to the content stream fails
     */
    public static void apply(PDDocument doc, WatermarkConfig config, int basePageOffset, int sectionPageCount)
            throws IOException {
        if (config == null || sectionPageCount <= 0) return;

        // The opacity state, the font and the image are built once and drawn on
        // every page of the window. Each page's resources then name the same
        // objects, so the saved PDF holds one copy of each rather than one per page.
        PDExtendedGraphicsState gState = new PDExtendedGraphicsState();
        gState.setNonStrokingAlphaConstant(config.getOpacity());
        gState.setStrokingAlphaConstant(config.getOpacity());

        PDFont font = null;
        String text = null;
        PDImageXObject image = null;
        if (config.isTextBased()) {
            font = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            // Watermark text may carry user copyright / brand symbols outside
            // WinAnsi coverage. Watermarks render via a raw PDFont, so they go
            // straight to GlyphFallbackLogger.sanitize for the paragraph policy.
            text = GlyphFallbackLogger.sanitize(font, config.getText());
        } else if (config.isImageBased()) {
            image = createImage(doc, config);
        }

        // Watermark behind content uses PREPEND mode, above uses APPEND
        PDPageContentStream.AppendMode mode = switch (config.getLayer()) {
            case BEHIND_CONTENT -> PDPageContentStream.AppendMode.PREPEND;
            case ABOVE_CONTENT -> PDPageContentStream.AppendMode.APPEND;
        };

        for (int local = 0; local < sectionPageCount; local++) {
            int i = basePageOffset + local;
            PDPage page = doc.getPage(i);
            PDRectangle mediaBox = page.getMediaBox();

            try (PDPageContentStream cs = new PDPageContentStream(doc, page, mode, true, true)) {
                // PDFBox's resetContext only isolates APPEND streams; a
                // PREPEND stream shares its graphics state with the page
                // content that follows, so without this q/Q pair the
                // watermark opacity bleeds into the entire page.
                cs.saveGraphicsState();
                cs.setGraphicsStateParameters(gState);

                if (font != null) {
                    renderTextWatermark(cs, config, font, text, mediaBox);
                } else if (image != null) {
                    renderImageWatermark(cs, config, image, mediaBox);
                }

                cs.restoreGraphicsState();
            }
        }
    }

    private static PDImageXObject createImage(PDDocument doc, WatermarkConfig config) throws IOException {
        byte[] bytes = config.getImagePath() != null
                ? Files.readAllBytes(config.getImagePath())
                : config.getImageBytes();
        return PDImageXObject.createFromByteArray(doc, bytes, "watermark");
    }

    private static void renderTextWatermark(PDPageContentStream cs,
                                            WatermarkConfig config,
                                            PDFont font,
                                            String text,
                                            PDRectangle mediaBox) throws IOException {
        float fontSize = config.getFontSize();
        float textWidth = font.getStringWidth(text) / 1000f * fontSize;
        float textHeight = fontSize;

        cs.setNonStrokingColor(config.getColor());

        if (config.getPosition() == WatermarkPosition.TILE) {
            renderTiledText(cs, font, fontSize, text, textWidth, textHeight, config.getRotation(), mediaBox);
        } else {
            float[] pos = resolvePosition(config.getPosition(), mediaBox, textWidth, textHeight);
            float cx = pos[0];
            float cy = pos[1];

            cs.beginText();
            cs.setFont(font, fontSize);
            Matrix matrix = Matrix.getRotateInstance(
                    Math.toRadians(config.getRotation()), cx, cy);
            cs.setTextMatrix(matrix);
            cs.showText(text);
            cs.endText();
        }
    }

    private static void renderTiledText(PDPageContentStream cs,
                                        PDFont font, float fontSize,
                                        String text,
                                        float textWidth, float textHeight,
                                        float rotation,
                                        PDRectangle mediaBox) throws IOException {
        float spacingX = textWidth + 80;
        float spacingY = textHeight + 120;

        for (float y = -mediaBox.getHeight(); y < mediaBox.getHeight() * 2; y += spacingY) {
            for (float x = -mediaBox.getWidth(); x < mediaBox.getWidth() * 2; x += spacingX) {
                cs.beginText();
                cs.setFont(font, fontSize);
                Matrix matrix = Matrix.getRotateInstance(Math.toRadians(rotation), x, y);
                cs.setTextMatrix(matrix);
                cs.showText(text);
                cs.endText();
            }
        }
    }

    private static void renderImageWatermark(PDPageContentStream cs,
                                             WatermarkConfig config,
                                             PDImageXObject image,
                                             PDRectangle mediaBox) throws IOException {
        float imgW = image.getWidth();
        float imgH = image.getHeight();

        if (config.getPosition() == WatermarkPosition.TILE) {
            float spacingX = imgW + 60;
            float spacingY = imgH + 60;
            for (float y = 0; y < mediaBox.getHeight(); y += spacingY) {
                for (float x = 0; x < mediaBox.getWidth(); x += spacingX) {
                    cs.drawImage(image, x, y, imgW, imgH);
                }
            }
        } else {
            float[] pos = resolvePosition(config.getPosition(), mediaBox, imgW, imgH);
            cs.drawImage(image, pos[0], pos[1], imgW, imgH);
        }
    }

    private static float[] resolvePosition(WatermarkPosition position,
                                           PDRectangle mediaBox,
                                           float objWidth, float objHeight) {
        float pageW = mediaBox.getWidth();
        float pageH = mediaBox.getHeight();

        return switch (position) {
            case CENTER -> new float[]{(pageW - objWidth) / 2f, (pageH - objHeight) / 2f};
            case TOP_LEFT -> new float[]{20, pageH - objHeight - 20};
            case TOP_RIGHT -> new float[]{pageW - objWidth - 20, pageH - objHeight - 20};
            case BOTTOM_LEFT -> new float[]{20, 20};
            case BOTTOM_RIGHT -> new float[]{pageW - objWidth - 20, 20};
            case TILE -> new float[]{0, 0}; // handled separately
        };
    }
}
