package com.demcha.compose.document.layout.payloads;

import com.demcha.compose.document.image.DocumentImageFitMode;
import com.demcha.compose.document.node.DocumentBookmarkOptions;
import com.demcha.compose.document.node.DocumentLinkTarget;
import com.demcha.compose.engine.components.content.ImageData;

/**
 * PDF payload for a resolved image fragment.
 *
 * @param imageData       image source data
 * @param fitMode         image fit policy used inside the resolved fragment
 * @param linkTarget     optional fragment-level link metadata
 * @param bookmarkOptions optional fragment-level bookmark metadata
 * @param altText         the image's text description, carried from
 *                        {@link com.demcha.compose.document.node.ImageNode#altText()}
 *                        as the node holds it; {@code null} when the image has none
 *                        ({@code @since 2.6.0})
 */
public record ImageFragmentPayload(
        ImageData imageData,
        DocumentImageFitMode fitMode,
        DocumentLinkTarget linkTarget,
        DocumentBookmarkOptions bookmarkOptions,
        String altText
) implements PdfSemanticFragmentPayload {
    /**
     * Normalizes optional fit policy. The text description is kept as given.
     */
    public ImageFragmentPayload {
        fitMode = fitMode == null ? DocumentImageFitMode.STRETCH : fitMode;
    }

    /**
     * Creates an image payload without a text description, the canonical form
     * before {@code altText} was added in 2.6.0.
     *
     * @param imageData       image source data
     * @param fitMode         image fit policy used inside the resolved fragment
     * @param linkTarget      optional fragment-level link metadata
     * @param bookmarkOptions optional fragment-level bookmark metadata
     */
    public ImageFragmentPayload(ImageData imageData,
                                DocumentImageFitMode fitMode,
                                DocumentLinkTarget linkTarget,
                                DocumentBookmarkOptions bookmarkOptions) {
        this(imageData, fitMode, linkTarget, bookmarkOptions, null);
    }
}

