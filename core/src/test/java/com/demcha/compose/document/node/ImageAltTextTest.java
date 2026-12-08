package com.demcha.compose.document.node;

import com.demcha.compose.document.image.DocumentImageData;
import com.demcha.compose.document.image.DocumentImageFitMode;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTransform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The text description an image node and an inline image run carry: what is kept,
 * what counts as none, and that every constructor from before it describes nothing.
 *
 * @author Artem Demchyshyn
 */
class ImageAltTextTest {

    private static final DocumentImageData DATA = DocumentImageData.fromBytes(new byte[]{1, 2, 3});
    private static final DocumentLinkOptions LINK = new DocumentLinkOptions("https://example.com");

    private static ImageNode node(String altText) {
        return new ImageNode("Pic", DATA, 20.0, 10.0, null, DocumentImageFitMode.CONTAIN, null, null,
                DocumentInsets.zero(), DocumentInsets.zero(), DocumentTransform.NONE, "pic", altText);
    }

    private static InlineImageRun run(String altText) {
        return new InlineImageRun(DATA, 8, 8, InlineImageAlignment.BASELINE, 1.0, null, altText);
    }

    @Test
    void aDescriptionIsKeptStrippedWithItsInnerSpacing() {
        assertThat(node("  A red square,  blue inside \n").altText()).isEqualTo("A red square,  blue inside");
        assertThat(run("\tLogo  of the firm ").altText()).isEqualTo("Logo  of the firm");
    }

    @Test
    void aDescriptionWithNothingToStripIsKeptAsGiven() {
        assertThat(node("Chart of sales").altText()).isEqualTo("Chart of sales");
        assertThat(run("Phone icon").altText()).isEqualTo("Phone icon");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "\t", " \n\r ", "\u2003"})
    void nullEmptyOrWhitespaceOnlyIsNoDescription(String altText) {
        assertThat(node(altText).altText()).isNull();
        assertThat(run(altText).altText()).isNull();
    }

    @Test
    void theDescriptionIsTheLastComponentOfBothRecords() {
        assertThat(lastComponent(ImageNode.class)).isEqualTo("altText");
        assertThat(lastComponent(InlineImageRun.class)).isEqualTo("altText");
    }

    @Test
    void everyImageNodeConstructorFromBeforeDescribesNothing() {
        ImageNode canonicalBefore = new ImageNode("Pic", DATA, 20.0, 10.0, 1.5, DocumentImageFitMode.COVER,
                new InternalLinkTarget("there"), null, DocumentInsets.of(1), DocumentInsets.of(2),
                DocumentTransform.NONE, " pic ");
        ImageNode withLinkOptions = new ImageNode("Pic", DATA, 20.0, 10.0, null, DocumentImageFitMode.CONTAIN,
                LINK, null, DocumentInsets.zero(), DocumentInsets.zero(), DocumentTransform.NONE);
        ImageNode plain = new ImageNode("Pic", DATA, 20.0, 10.0, DocumentInsets.zero(), DocumentInsets.zero());
        ImageNode withLink = new ImageNode("Pic", DATA, 20.0, 10.0, LINK, null,
                DocumentInsets.zero(), DocumentInsets.zero());
        ImageNode withFit = new ImageNode("Pic", DATA, 20.0, 10.0, null, DocumentImageFitMode.CONTAIN, LINK, null,
                DocumentInsets.zero(), DocumentInsets.zero());

        assertThat(canonicalBefore.altText()).isNull();
        assertThat(canonicalBefore.anchor()).isEqualTo("pic");
        assertThat(canonicalBefore.linkTarget()).isEqualTo(new InternalLinkTarget("there"));
        assertThat(withLinkOptions.altText()).isNull();
        assertThat(withLinkOptions.linkTarget()).isEqualTo(new ExternalLinkTarget(LINK));
        assertThat(plain.altText()).isNull();
        assertThat(withLink.altText()).isNull();
        assertThat(withFit.altText()).isNull();
    }

    @Test
    void theCanonicalFormBeforeEqualsTheNewOneWithNoDescription() {
        ImageNode before = new ImageNode("Pic", DATA, 20.0, 10.0, null, DocumentImageFitMode.CONTAIN, null, null,
                DocumentInsets.zero(), DocumentInsets.zero(), DocumentTransform.NONE, "pic");

        assertThat(before).isEqualTo(node(null)).isEqualTo(node("  "));
        assertThat(new InlineImageRun(DATA, 8, 8, InlineImageAlignment.BASELINE, 1.0, (DocumentLinkTarget) null))
                .isEqualTo(run(null));
    }

    @Test
    void everyInlineImageRunConstructorFromBeforeDescribesNothing() {
        assertThat(new InlineImageRun(DATA, 8, 8).altText()).isNull();
        assertThat(new InlineImageRun(DATA, 8, 8, InlineImageAlignment.TEXT_TOP).altText()).isNull();
        InlineImageRun withTarget = new InlineImageRun(DATA, 8, 8, InlineImageAlignment.CENTER, 0.0,
                new InternalLinkTarget("there"));
        InlineImageRun withOptions = new InlineImageRun(DATA, 8, 8, InlineImageAlignment.CENTER, 0.0, LINK);

        assertThat(withTarget.altText()).isNull();
        assertThat(withTarget.linkTarget()).isEqualTo(new InternalLinkTarget("there"));
        assertThat(withOptions.altText()).isNull();
        assertThat(withOptions.linkTarget()).isEqualTo(new ExternalLinkTarget(LINK));
    }

    @Test
    void twoImagesThatDifferOnlyInTheirDescriptionAreNotEqual() {
        assertThat(node("One")).isNotEqualTo(node("Two")).isNotEqualTo(node(null));
        assertThat(run("One")).isNotEqualTo(run("Two")).isNotEqualTo(run(null));
    }

    @Test
    void theDescriptionLeavesEveryOtherComponentAsGiven() {
        ImageNode described = node("Described");
        ImageNode bare = node(null);
        InlineImageRun describedRun = run("Described");
        InlineImageRun bareRun = run(null);

        assertThat(described.anchor()).isEqualTo(bare.anchor());
        assertThat(described.fitMode()).isEqualTo(bare.fitMode());
        assertThat(described.width()).isEqualTo(bare.width());
        assertThat(describedRun.alignment()).isEqualTo(bareRun.alignment());
        assertThat(describedRun.baselineOffset()).isEqualTo(bareRun.baselineOffset());
        assertThat(describedRun.width()).isEqualTo(bareRun.width());
    }

    private static String lastComponent(Class<? extends Record> record) {
        RecordComponent[] components = record.getRecordComponents();
        return Arrays.stream(components).reduce((first, second) -> second).orElseThrow().getName();
    }
}
