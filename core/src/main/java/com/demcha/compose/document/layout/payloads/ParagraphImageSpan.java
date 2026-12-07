package com.demcha.compose.document.layout.payloads;

import com.demcha.compose.document.node.DocumentLinkTarget;
import com.demcha.compose.document.node.InlineImageAlignment;
import com.demcha.compose.engine.components.content.ImageData;

import java.util.Objects;

/**
 * Measured inline image span inside a paragraph line.
 *
 * @param imageData      engine image payload, ready for the PDF backend
 * @param width          target width in points
 * @param height         target height in points
 * @param alignment      vertical alignment relative to the surrounding text
 * @param baselineOffset extra vertical offset in points; positive moves up
 * @param linkTarget    optional link metadata
 * @param altText        the image's text description, carried from
 *                       {@link com.demcha.compose.document.node.InlineImageRun#altText()}
 *                       as the run holds it; {@code null} when the image has none
 *                       ({@code @since 2.6.0})
 */
public record ParagraphImageSpan(
        ImageData imageData,
        double width,
        double height,
        InlineImageAlignment alignment,
        double baselineOffset,
        DocumentLinkTarget linkTarget,
        String altText
) implements ParagraphSpan {
    /**
     * Validates and normalizes inline image span fields. The text description
     * is kept as given.
     */
    public ParagraphImageSpan {
        Objects.requireNonNull(imageData, "imageData");
        alignment = alignment == null ? InlineImageAlignment.CENTER : alignment;
    }

    /**
     * Creates an inline image span without a text description, the canonical
     * form before {@code altText} was added in 2.6.0.
     *
     * @param imageData      engine image payload, ready for the PDF backend
     * @param width          target width in points
     * @param height         target height in points
     * @param alignment      vertical alignment relative to the surrounding text
     * @param baselineOffset extra vertical offset in points; positive moves up
     * @param linkTarget     optional link metadata
     */
    public ParagraphImageSpan(ImageData imageData,
                              double width,
                              double height,
                              InlineImageAlignment alignment,
                              double baselineOffset,
                              DocumentLinkTarget linkTarget) {
        this(imageData, width, height, alignment, baselineOffset, linkTarget, null);
    }
}
