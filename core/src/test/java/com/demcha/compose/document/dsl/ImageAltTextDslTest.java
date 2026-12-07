package com.demcha.compose.document.dsl;

import com.demcha.compose.document.image.DocumentImageData;
import com.demcha.compose.document.node.DocumentLinkOptions;
import com.demcha.compose.document.node.ExternalLinkTarget;
import com.demcha.compose.document.node.ImageNode;
import com.demcha.compose.document.node.InlineImageAlignment;
import com.demcha.compose.document.node.InlineImageRun;
import com.demcha.compose.document.node.InlineRun;
import com.demcha.compose.document.node.InternalLinkTarget;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The DSL calls that set an image's text description: the block image builder and the
 * inline-image forms of {@link RichText} and {@link ParagraphBuilder}.
 *
 * @author Artem Demchyshyn
 */
class ImageAltTextDslTest {

    private static final DocumentImageData DATA = DocumentImageData.fromBytes(new byte[]{1, 2, 3});
    private static final DocumentLinkOptions LINK = new DocumentLinkOptions("https://example.com");

    @Test
    void anImageBuiltWithADescriptionCarriesItStripped() {
        ImageNode node = new ImageBuilder().source(DATA).size(10, 10).altText("  Company logo ").build();

        assertThat(node.altText()).isEqualTo("Company logo");
    }

    @Test
    void anImageBuiltWithoutADescriptionHasNone() {
        assertThat(new ImageBuilder().source(DATA).build().altText()).isNull();
    }

    @Test
    void aBlankOrNullDescriptionOnTheBuilderIsNone() {
        assertThat(new ImageBuilder().source(DATA).altText("   ").build().altText()).isNull();
        assertThat(new ImageBuilder().source(DATA).altText("").build().altText()).isNull();
        assertThat(new ImageBuilder().source(DATA).altText(null).build().altText()).isNull();
    }

    @Test
    void theLastDescriptionSetOnTheBuilderWins() {
        assertThat(new ImageBuilder().source(DATA).altText("First").altText("Second").build().altText())
                .isEqualTo("Second");
        assertThat(new ImageBuilder().source(DATA).altText("First").altText(null).build().altText()).isNull();
    }

    @Test
    void theBuilderDescriptionLeavesTheImagesOtherSettingsAlone() {
        ImageNode node = new ImageBuilder().name("Logo").source(DATA).size(10, 12).anchor("logo")
                .link(LINK).altText("Logo").build();

        assertThat(node.name()).isEqualTo("Logo");
        assertThat(node.width()).isEqualTo(10.0);
        assertThat(node.height()).isEqualTo(12.0);
        assertThat(node.anchor()).isEqualTo("logo");
        assertThat(node.linkTarget()).isEqualTo(new ExternalLinkTarget(LINK));
    }

    @Test
    void anImageAddedThroughAFlowCarriesItsDescription() {
        SectionBuilder section = new SectionBuilder();
        section.addImage(image -> image.source(DATA).size(10, 10).altText("Inside a flow"));

        ImageNode node = (ImageNode) section.build().children().get(0);
        assertThat(node.altText()).isEqualTo("Inside a flow");
    }

    @Test
    void richTextImageCarriesItsDescriptionAndLink() {
        InlineImageRun run = onlyImage(RichText.empty()
                .image(DATA, 8, 9, InlineImageAlignment.BASELINE, 1.5, LINK, " Phone ").runs());

        assertThat(run.altText()).isEqualTo("Phone");
        assertThat(run.linkTarget()).isEqualTo(new ExternalLinkTarget(LINK));
        assertThat(run.width()).isEqualTo(8.0);
        assertThat(run.height()).isEqualTo(9.0);
        assertThat(run.alignment()).isEqualTo(InlineImageAlignment.BASELINE);
        assertThat(run.baselineOffset()).isEqualTo(1.5);
    }

    @Test
    void richTextImageWithNoLinkAndNoAlignmentTakesTheDefaults() {
        InlineImageRun run = onlyImage(RichText.empty().image(DATA, 8, 8, null, 0.0, null, "Mail").runs());

        assertThat(run.altText()).isEqualTo("Mail");
        assertThat(run.linkTarget()).isNull();
        assertThat(run.alignment()).isEqualTo(InlineImageAlignment.CENTER);
    }

    @Test
    void richTextImageLinkToCarriesItsDescriptionAndAnchor() {
        InlineImageRun run = onlyImage(RichText.empty()
                .imageLinkTo(DATA, 8, 8, InlineImageAlignment.CENTER, 0.0, "intro", "Back to the top").runs());

        assertThat(run.altText()).isEqualTo("Back to the top");
        assertThat(run.linkTarget()).isEqualTo(new InternalLinkTarget("intro"));
    }

    @Test
    void richTextFormsWithoutADescriptionHaveNone() {
        List<InlineRun> runs = RichText.empty()
                .image(DATA, 8, 8)
                .image(DATA, 8, 8, null)
                .image(DATA, 8, 8, InlineImageAlignment.CENTER, 0.0, null)
                .image(DATA, 8, 8, InlineImageAlignment.CENTER, 0.0, null, null)
                .image(DATA, 8, 8, InlineImageAlignment.CENTER, 0.0, LINK, "   ")
                .imageLinkTo(DATA, 8, 8, "intro")
                .imageLinkTo(DATA, 8, 8, InlineImageAlignment.CENTER, 0.0, "intro")
                .imageLinkTo(DATA, 8, 8, InlineImageAlignment.CENTER, 0.0, "intro", "")
                .runs();

        assertThat(runs).hasSize(8).allSatisfy(run -> assertThat(((InlineImageRun) run).altText()).isNull());
    }

    @Test
    void theSixArgumentFormsBuildTheSameRunAsTheSevenArgumentFormsWithNoDescription() {
        assertThat(RichText.empty().image(DATA, 8, 8, InlineImageAlignment.TEXT_TOP, 2.0, LINK).runs())
                .isEqualTo(RichText.empty().image(DATA, 8, 8, InlineImageAlignment.TEXT_TOP, 2.0, LINK, null).runs());
        assertThat(RichText.empty().imageLinkTo(DATA, 8, 8, InlineImageAlignment.BASELINE, -1.0, "intro").runs())
                .isEqualTo(RichText.empty().imageLinkTo(DATA, 8, 8, InlineImageAlignment.BASELINE, -1.0, "intro", null)
                        .runs());
        assertThat(new ParagraphBuilder().inlineImage(DATA, 8, 8, InlineImageAlignment.TEXT_TOP, 2.0, LINK).build()
                .inlineRuns())
                .isEqualTo(new ParagraphBuilder().inlineImage(DATA, 8, 8, InlineImageAlignment.TEXT_TOP, 2.0, LINK, null)
                        .build().inlineRuns());
        assertThat(new ParagraphBuilder().inlineImageLinkTo(DATA, 8, 8, null, 0.0, "intro").build().inlineRuns())
                .isEqualTo(new ParagraphBuilder().inlineImageLinkTo(DATA, 8, 8, null, 0.0, "intro", null).build()
                        .inlineRuns());
    }

    @Test
    void richTextImageLinkToStillRejectsABlankAnchor() {
        assertThatThrownBy(() -> RichText.empty().imageLinkTo(DATA, 8, 8, null, 0.0, " ", "Described"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void paragraphInlineImageCarriesItsDescriptionAndLink() {
        InlineImageRun run = onlyImage(new ParagraphBuilder()
                .inlineImage(DATA, 8, 8, InlineImageAlignment.BASELINE, -1.0, LINK, "Chart ").build().inlineRuns());

        assertThat(run.altText()).isEqualTo("Chart");
        assertThat(run.linkTarget()).isEqualTo(new ExternalLinkTarget(LINK));
        assertThat(run.baselineOffset()).isEqualTo(-1.0);
    }

    @Test
    void paragraphInlineImageLinkToCarriesItsDescriptionAndAnchor() {
        InlineImageRun run = onlyImage(new ParagraphBuilder()
                .inlineImageLinkTo(DATA, 8, 8, null, 0.0, "intro", "Arrow up").build().inlineRuns());

        assertThat(run.altText()).isEqualTo("Arrow up");
        assertThat(run.linkTarget()).isEqualTo(new InternalLinkTarget("intro"));
        assertThat(run.alignment()).isEqualTo(InlineImageAlignment.CENTER);
    }

    @Test
    void paragraphFormsWithoutADescriptionHaveNone() {
        List<InlineRun> runs = new ParagraphBuilder()
                .inlineImage(DATA, 8, 8)
                .inlineImage(DATA, 8, 8, null)
                .inlineImage(DATA, 8, 8, InlineImageAlignment.CENTER, 0.0, null)
                .inlineImage(DATA, 8, 8, InlineImageAlignment.CENTER, 0.0, null, null)
                .inlineImage(DATA, 8, 8, InlineImageAlignment.CENTER, 0.0, LINK, " \t ")
                .inlineImageLinkTo(DATA, 8, 8, "intro")
                .inlineImageLinkTo(DATA, 8, 8, InlineImageAlignment.CENTER, 0.0, "intro")
                .inlineImageLinkTo(DATA, 8, 8, InlineImageAlignment.CENTER, 0.0, "intro", null)
                .build().inlineRuns();

        assertThat(runs).hasSize(8).allSatisfy(run -> assertThat(((InlineImageRun) run).altText()).isNull());
    }

    @Test
    void paragraphInlineImageLinkToStillRejectsABlankAnchor() {
        assertThatThrownBy(() -> new ParagraphBuilder().inlineImageLinkTo(DATA, 8, 8, null, 0.0, "", "Described"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static InlineImageRun onlyImage(List<InlineRun> runs) {
        assertThat(runs).hasSize(1);
        return (InlineImageRun) runs.get(0);
    }
}
