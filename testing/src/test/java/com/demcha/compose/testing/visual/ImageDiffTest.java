package com.demcha.compose.testing.visual;

import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.image.BufferedImage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImageDiffTest {

    private static final Color BASE = new Color(100, 120, 140);

    @Test
    void identicalImagesDoNotDiffer() {
        ImageDiff.Result result = ImageDiff.compare(filled(4, 3, BASE), filled(4, 3, BASE), 0);

        assertThat(result.differs()).isFalse();
        assertThat(result.mismatchedPixelCount()).isZero();
        assertThat(result.maxChannelDelta()).isZero();
        assertThat(result.summary()).isEqualTo("size=4x3 mismatched=0/12 maxDelta=0");
        assertThat(result.withinBudget(0)).isTrue();
    }

    @Test
    void matchingPixelsAreDrawnAsTheGreyOfTheExpectedPixel() {
        ImageDiff.Result result = ImageDiff.compare(filled(4, 3, BASE), filled(4, 3, BASE), 0);

        BufferedImage diff = result.diffImage();
        assertThat(diff).isNotNull();
        assertThat(diff.getWidth()).isEqualTo(4);
        assertThat(diff.getHeight()).isEqualTo(3);
        int grey = (100 + 120 + 140) / 3;
        assertThat(diff.getRGB(2, 1)).isEqualTo(new Color(grey, grey, grey).getRGB());
    }

    @Test
    void onePixelOverTheToleranceIsCountedAndMarkedRed() {
        BufferedImage actual = filled(4, 3, BASE);
        actual.setRGB(1, 2, new Color(200, 120, 140).getRGB());

        ImageDiff.Result result = ImageDiff.compare(filled(4, 3, BASE), actual, 0);

        assertThat(result.differs()).isTrue();
        assertThat(result.mismatchedPixelCount()).isEqualTo(1);
        assertThat(result.maxChannelDelta()).isEqualTo(100);
        assertThat(result.summary()).isEqualTo("size=4x3 mismatched=1/12 maxDelta=100");
        assertThat(result.diffImage().getRGB(1, 2)).isEqualTo(Color.RED.getRGB());
        assertThat(result.diffImage().getRGB(0, 0)).isNotEqualTo(Color.RED.getRGB());
        assertThat(result.withinBudget(0)).isFalse();
        assertThat(result.withinBudget(1)).isTrue();
    }

    @Test
    void everyChannelCountsTowardsTheDelta() {
        Color[] shifted = {
                new Color(110, 120, 140),
                new Color(100, 130, 140),
                new Color(100, 120, 150)
        };
        for (Color color : shifted) {
            ImageDiff.Result result = ImageDiff.compare(filled(2, 2, BASE), filled(2, 2, color), 0);

            assertThat(result.maxChannelDelta()).as("delta for %s", color).isEqualTo(10);
            assertThat(result.mismatchedPixelCount()).as("mismatches for %s", color).isEqualTo(4);
        }
    }

    @Test
    void theDeltaIsTheLargestChannelNotTheSum() {
        ImageDiff.Result result = ImageDiff.compare(
                filled(2, 2, BASE), filled(2, 2, new Color(104, 125, 137)), 4);

        assertThat(result.maxChannelDelta()).isEqualTo(5);
        assertThat(result.mismatchedPixelCount()).isEqualTo(4);
    }

    @Test
    void aDeltaEqualToTheToleranceStillMatches() {
        ImageDiff.Result result = ImageDiff.compare(
                filled(3, 3, BASE), filled(3, 3, new Color(106, 120, 140)), 6);

        assertThat(result.differs()).isFalse();
        assertThat(result.mismatchedPixelCount()).isZero();
        assertThat(result.maxChannelDelta())
                .as("the largest delta is reported even when it is within tolerance")
                .isEqualTo(6);
    }

    @Test
    void aDeltaOneOverTheToleranceIsAMismatch() {
        ImageDiff.Result result = ImageDiff.compare(
                filled(3, 3, BASE), filled(3, 3, new Color(107, 120, 140)), 6);

        assertThat(result.differs()).isTrue();
        assertThat(result.mismatchedPixelCount()).isEqualTo(9);
        assertThat(result.maxChannelDelta()).isEqualTo(7);
    }

    @Test
    void alphaIsIgnored() {
        BufferedImage expected = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        BufferedImage actual = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        fill(expected, new Color(100, 120, 140, 255));
        fill(actual, new Color(100, 120, 140, 10));

        ImageDiff.Result result = ImageDiff.compare(expected, actual, 0);

        assertThat(result.differs()).isFalse();
        assertThat(result.maxChannelDelta()).isZero();
    }

    @Test
    void aWidthMismatchDiffersWithoutADiffImage() {
        ImageDiff.Result result = ImageDiff.compare(filled(4, 3, BASE), filled(5, 3, BASE), 255);

        assertThat(result.differs()).isTrue();
        assertThat(result.mismatchedPixelCount()).isEqualTo(Long.MAX_VALUE);
        assertThat(result.maxChannelDelta()).isEqualTo(255);
        assertThat(result.summary()).isEqualTo("4x3 vs 5x3");
        assertThat(result.diffImage()).isNull();
        assertThat(result.withinBudget(Long.MAX_VALUE - 1)).isFalse();
    }

    @Test
    void aHeightMismatchDiffersWithoutADiffImage() {
        ImageDiff.Result result = ImageDiff.compare(filled(4, 3, BASE), filled(4, 2, BASE), 0);

        assertThat(result.differs()).isTrue();
        assertThat(result.summary()).isEqualTo("4x3 vs 4x2");
        assertThat(result.diffImage()).isNull();
    }

    @Test
    void nullImagesAreRefused() {
        BufferedImage image = filled(1, 1, BASE);

        assertThatThrownBy(() -> ImageDiff.compare(null, image, 0))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("expected");
        assertThatThrownBy(() -> ImageDiff.compare(image, null, 0))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("actual");
    }

    @Test
    void theToleranceMustBeAChannelValue() {
        BufferedImage image = filled(1, 1, BASE);

        assertThatThrownBy(() -> ImageDiff.compare(image, image, -1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("perPixelTolerance must be 0..255, got -1");
        assertThatThrownBy(() -> ImageDiff.compare(image, image, 256))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("perPixelTolerance must be 0..255, got 256");
        assertThatNoException().isThrownBy(() -> ImageDiff.compare(image, image, 0));
        assertThatNoException().isThrownBy(() -> ImageDiff.compare(image, image, 255));
    }

    private static BufferedImage filled(int width, int height, Color color) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        fill(image, color);
        return image;
    }

    private static void fill(BufferedImage image, Color color) {
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                image.setRGB(x, y, color.getRGB());
            }
        }
    }
}
