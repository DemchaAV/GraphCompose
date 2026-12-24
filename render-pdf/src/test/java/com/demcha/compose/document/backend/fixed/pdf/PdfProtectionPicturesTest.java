package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.backend.fixed.FixedLayoutRenderContext;
import com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.PageContent;
import com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.Protection;
import com.demcha.compose.document.style.DocumentInsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.List;

import static com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.OWNER_PASSWORD;
import static com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.USER_PASSWORD;
import static com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.assertCarries;
import static com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.contentOf;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pictures of a document with a user password: a picture cannot ask for one, so it shows what the
 * unprotected document shows, and the PDF written before or after it stays protected. The
 * opaque pictures of all pages, for every kind of text, are rows of {@link PdfProtectionPathsTest}.
 */
class PdfProtectionPicturesTest {

    private static final int DPI = 72;
    private static final Protection PROTECTION = Protection.of(USER_PASSWORD, OWNER_PASSWORD);

    private DocumentSession open;
    private DocumentSession locked;

    @BeforeEach
    void openTheSameDocumentWithAndWithoutAProtection() {
        open = twoPages();
        locked = twoPages();
        locked.protect(PROTECTION.forSession());
    }

    @AfterEach
    void closeTheSessions() {
        open.close();
        locked.close();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void onePageIsDrawnAsWithoutTheProtection(boolean transparent) throws Exception {
        BufferedImage second = locked.toImage(1, DPI, transparent);

        assertThat(pixels(second)).isEqualTo(pixels(open.toImage(1, DPI, transparent)))
                .as("the page that was asked for").isNotEqualTo(pixels(locked.toImage(0, DPI, transparent)));
        assertThat(second.getColorModel().hasAlpha()).isEqualTo(transparent);
        assertThat(second.getRGB(0, 0) >>> 24).as("alpha of the background").isEqualTo(transparent ? 0 : 255);
    }

    @Test
    void theShortFormDrawsThePageToo() throws Exception {
        assertThat(pixels(locked.toImage(1, DPI))).isEqualTo(pixels(open.toImage(1, DPI)));
    }

    @Test
    void everyPageIsDrawnOnATransparentBackground() throws Exception {
        List<BufferedImage> pages = locked.toImages(DPI, true);

        assertThat(pages).hasSize(2).allSatisfy(page -> assertThat(page.getRGB(0, 0) >>> 24).isZero());
        assertThat(pages.stream().map(PdfProtectionPicturesTest::pixels))
                .containsExactlyElementsOf(open.toImages(DPI, true).stream()
                        .map(PdfProtectionPicturesTest::pixels).toList());
    }

    @Test
    void theSessionWritesAProtectedPdfBeforeAndAfterThePictures() throws Exception {
        List<PageContent> content = contentOf(open.toPdfBytes());

        assertCarries(locked.toPdfBytes(), PROTECTION, content);
        assertThat(locked.toImages(DPI)).hasSize(2);
        assertCarries(locked.toPdfBytes(), PROTECTION, content);
        assertThat(locked.toImage(0, DPI)).isNotNull();
        assertCarries(locked.toPdfBytes(), PROTECTION, content);
    }

    @Test
    void oneBackendWritesAProtectedPdfBeforeAndAfterThePictures() throws Exception {
        PdfFixedLayoutBackend backend = PdfFixedLayoutBackend.builder().protect(PROTECTION.forBackend()).build();
        FixedLayoutRenderContext context = new FixedLayoutRenderContext(open.canvas(), List.of(), null, null);
        List<PageContent> content = contentOf(open.toPdfBytes());

        assertCarries(backend.render(open.layoutGraph(), context), PROTECTION, content);
        assertThat(backend.renderToImages(open.layoutGraph(), context, DPI, false, -1)).hasSize(2);
        assertCarries(backend.render(open.layoutGraph(), context), PROTECTION, content);
        assertThat(backend.renderToImages(open.layoutGraph(), context, DPI, false, 1)).hasSize(1);
        assertCarries(backend.render(open.layoutGraph(), context), PROTECTION, content);
    }

    private static DocumentSession twoPages() {
        DocumentSession session = GraphCompose.document()
                .pageSize(300, 120)
                .margin(DocumentInsets.of(20))
                .create();
        session.pageFlow(page -> page
                .addParagraph("Quarterly report")
                .addPageBreak(pageBreak -> pageBreak.name("OutlookPage"))
                .addParagraph("Outlook for the next quarter"));
        return session;
    }

    private static List<Integer> pixels(BufferedImage page) {
        return Arrays.stream(
                page.getRGB(0, 0, page.getWidth(), page.getHeight(), null, 0, page.getWidth())).boxed().toList();
    }
}
