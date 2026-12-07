package com.demcha.compose.document.node;

import com.demcha.compose.document.image.DocumentImageData;
import com.demcha.compose.document.image.DocumentImageFitMode;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTransform;

import java.util.Objects;

/**
 * Atomic semantic image node.
 *
 * @param name            node name used in snapshots and layout graph paths
 * @param imageData       semantic image payload
 * @param width           optional target width
 * @param height          optional target height
 * @param scale           optional uniform scale applied when width and height are omitted
 * @param fitMode         image fit policy used when drawing inside explicit bounds
 * @param linkTarget      optional node-level link target (external URI or internal anchor)
 * @param bookmarkOptions optional node-level bookmark metadata
 * @param padding         inner padding
 * @param margin          outer margin
 * @param transform       render-time affine transform; defaults to
 *                        {@link DocumentTransform#NONE}.
 * @param anchor          optional in-document navigation anchor name at the image's
 *                        top-left, or {@code null} for none
 * @param altText         optional text description of the image for readers that
 *                        cannot see it (alternative text); {@code null}, empty or
 *                        whitespace-only (as {@link Character#isWhitespace})
 *                        means no description and is stored as {@code null}, any
 *                        other value is stored stripped of leading and trailing
 *                        whitespace. Since 2.6.0.
 * @author Artem Demchyshyn
 */
public record ImageNode(
        String name,
        DocumentImageData imageData,
        Double width,
        Double height,
        Double scale,
        DocumentImageFitMode fitMode,
        DocumentLinkTarget linkTarget,
        DocumentBookmarkOptions bookmarkOptions,
        DocumentInsets padding,
        DocumentInsets margin,
        DocumentTransform transform,
        String anchor,
        String altText
) implements DocumentNode {
    /**
     * Normalizes spacing defaults, the anchor and the text description, and
     * validates explicit image dimensions. This canonical form, with the
     * trailing {@code altText}, is new in 2.6.0; the form without it stays as an
     * overload.
     *
     * @since 2.6.0
     */
    public ImageNode {
        name = name == null ? "" : name;
        imageData = Objects.requireNonNull(imageData, "imageData");
        padding = padding == null ? DocumentInsets.zero() : padding;
        margin = margin == null ? DocumentInsets.zero() : margin;
        fitMode = fitMode == null ? DocumentImageFitMode.STRETCH : fitMode;
        transform = transform == null ? DocumentTransform.NONE : transform;
        anchor = anchor == null || anchor.isBlank() ? null : anchor.trim();
        altText = altText == null || altText.isBlank() ? null : altText.strip();
        if (width != null && (width <= 0 || Double.isNaN(width) || Double.isInfinite(width))) {
            throw new IllegalArgumentException("width must be finite and positive when set: " + width);
        }
        if (height != null && (height <= 0 || Double.isNaN(height) || Double.isInfinite(height))) {
            throw new IllegalArgumentException("height must be finite and positive when set: " + height);
        }
        if (scale != null && (scale <= 0 || Double.isNaN(scale) || Double.isInfinite(scale))) {
            throw new IllegalArgumentException("scale must be finite and positive when set: " + scale);
        }
    }

    /**
     * Backward-compatible constructor matching the canonical form before
     * {@code altText} was added: the image carries no text description.
     *
     * @param name            node name used in snapshots and layout graph paths
     * @param imageData       semantic image payload
     * @param width           optional target width
     * @param height          optional target height
     * @param scale           optional uniform scale applied when width and height are omitted
     * @param fitMode         image fit policy used when drawing inside explicit bounds
     * @param linkTarget      optional node-level link target (external URI or internal anchor)
     * @param bookmarkOptions optional node-level bookmark metadata
     * @param padding         inner padding
     * @param margin          outer margin
     * @param transform       render-time affine transform
     * @param anchor          optional in-document navigation anchor name, or {@code null}
     */
    public ImageNode(String name,
                     DocumentImageData imageData,
                     Double width,
                     Double height,
                     Double scale,
                     DocumentImageFitMode fitMode,
                     DocumentLinkTarget linkTarget,
                     DocumentBookmarkOptions bookmarkOptions,
                     DocumentInsets padding,
                     DocumentInsets margin,
                     DocumentTransform transform,
                     String anchor) {
        this(name, imageData, width, height, scale, fitMode, linkTarget,
                bookmarkOptions, padding, margin, transform, anchor, null);
    }

    /**
     * Backwards-compatible canonical constructor taking external
     * {@link DocumentLinkOptions} (wrapped) and no navigation anchor.
     *
     * @param name            node name used in snapshots and layout graph paths
     * @param imageData       semantic image payload
     * @param width           optional target width
     * @param height          optional target height
     * @param scale           optional uniform scale applied when width and height are omitted
     * @param fitMode         image fit policy used when drawing inside explicit bounds
     * @param linkOptions     optional external link metadata
     * @param bookmarkOptions optional node-level bookmark metadata
     * @param padding         inner padding
     * @param margin          outer margin
     * @param transform       render-time affine transform
     */
    public ImageNode(String name,
                     DocumentImageData imageData,
                     Double width,
                     Double height,
                     Double scale,
                     DocumentImageFitMode fitMode,
                     DocumentLinkOptions linkOptions,
                     DocumentBookmarkOptions bookmarkOptions,
                     DocumentInsets padding,
                     DocumentInsets margin,
                     DocumentTransform transform) {
        this(name, imageData, width, height, scale, fitMode,
                linkOptions == null ? null : new ExternalLinkTarget(linkOptions),
                bookmarkOptions, padding, margin, transform, null, null);
    }

    /**
     * Backward-compatible convenience constructor without link/bookmark metadata.
     *
     * @param name      node name used in snapshots and layout graph paths
     * @param imageData semantic image payload
     * @param width     optional target width
     * @param height    optional target height
     * @param padding   inner padding
     * @param margin    outer margin
     */
    public ImageNode(String name,
                     DocumentImageData imageData,
                     Double width,
                     Double height,
                     DocumentInsets padding,
                     DocumentInsets margin) {
        this(name, imageData, width, height, null, DocumentImageFitMode.STRETCH, null, null, padding, margin, DocumentTransform.NONE);
    }

    /**
     * Backward-compatible convenience constructor without image fit options.
     *
     * @param name            node name used in snapshots and layout graph paths
     * @param imageData       semantic image payload
     * @param width           optional target width
     * @param height          optional target height
     * @param linkOptions     optional node-level link metadata
     * @param bookmarkOptions optional node-level bookmark metadata
     * @param padding         inner padding
     * @param margin          outer margin
     */
    public ImageNode(String name,
                     DocumentImageData imageData,
                     Double width,
                     Double height,
                     DocumentLinkOptions linkOptions,
                     DocumentBookmarkOptions bookmarkOptions,
                     DocumentInsets padding,
                     DocumentInsets margin) {
        this(name, imageData, width, height, null, DocumentImageFitMode.STRETCH, linkOptions, bookmarkOptions, padding, margin, DocumentTransform.NONE);
    }

    /**
     * Backward-compatible convenience constructor without transform — defaults
     * to {@link DocumentTransform#NONE}.
     *
     * @param name            node name used in snapshots and layout graph paths
     * @param imageData       semantic image payload
     * @param width           optional target width
     * @param height          optional target height
     * @param scale           optional uniform scale applied when width and height are omitted
     * @param fitMode         image fit policy used when drawing inside explicit bounds
     * @param linkOptions     optional node-level link metadata
     * @param bookmarkOptions optional node-level bookmark metadata
     * @param padding         inner padding
     * @param margin          outer margin
     */
    public ImageNode(String name,
                     DocumentImageData imageData,
                     Double width,
                     Double height,
                     Double scale,
                     DocumentImageFitMode fitMode,
                     DocumentLinkOptions linkOptions,
                     DocumentBookmarkOptions bookmarkOptions,
                     DocumentInsets padding,
                     DocumentInsets margin) {
        this(name, imageData, width, height, scale, fitMode, linkOptions, bookmarkOptions, padding, margin, DocumentTransform.NONE);
    }

}


