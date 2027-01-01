package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.templates.api.DocumentTemplate;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvEntry;
import com.demcha.compose.document.templates.cv.data.CvSection;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import com.demcha.compose.document.templates.cv.data.RowStyle;
import com.demcha.compose.document.templates.cv.data.RowsSection;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static com.demcha.compose.document.templates.cv.presets.LongerCvReading.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/**
 * The bands of {@link SerifHeadline} and {@link VioletGrid} whose entries stand side by side: however many there are, each
 * has width for its text, and those that do not stand in one row go on in rows below it, in the same columns.
 */
class LongBandsTest {

    @Test
    void everyCertificationOfSerifHeadlineIsPrinted() throws Exception {
        for (int count : new int[] {1, 5, 6, 12, 40, 100}) {
            assertPrinted(SerifHeadline.create(), serif(certifications(count)), count);
        }
    }

    @Test
    void everyAchievementOfSerifHeadlineIsPrinted() throws Exception {
        for (int count : new int[] {1, 5, 6, 12, 40, 100}) {
            assertPrinted(SerifHeadline.create(), serif(entries("Achievements", count, "trophy")), count);
        }
    }

    @Test
    void everyProjectOfSerifHeadlineIsPrintedOrTheCvIsRefused() throws Exception {
        for (int count : new int[] {1, 3, 4, 6, 9}) {
            assertPrinted(SerifHeadline.create(), serif(entries("Projects", count, "cart")), count);
        }
        assertThatThrownBy(() -> layout(SerifHeadline.create(), serif(entries("Projects", 40, "cart"))))
                .isInstanceOf(AtomicNodeTooLargeException.class).hasMessageContaining("BodyColumns");
    }

    @Test
    void everySkillOfVioletGridIsPrinted() throws Exception {
        for (int count : new int[] {1, 8, 9, 16, 17, 40, 100}) {
            assertPrinted(VioletGrid.create(), violet(count), count);
        }
    }

    @Test
    void theEntriesStandInRowsAndUnderEachOther() {
        for (int count : new int[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 11, 17}) {
            assertRows(layout(SerifHeadline.create(), serif(certifications(count))), "CertificationTitle_", count, 5);
            assertRows(layout(SerifHeadline.create(), serif(entries("Achievements", count, "trophy"))), "AchievementTitle_",
                    count, 5);
            assertRows(layout(VioletGrid.create(), violet(count)), "SkillLabel_", count, 8);
        }
        for (int count : new int[] {1, 2, 3, 4, 5, 6, 7}) {
            assertRows(layout(SerifHeadline.create(), serif(entries("Projects", count, "cart"))), "ProjectTitle_", count, 3);
        }
    }

    /** Entries of one row share their top edge, and each stands at the left edge of the one a row above it. */
    private static void assertRows(LayoutGraph layout, String name, int count, int inARow) {
        List<PlacedNode> titles = layout.nodes().stream()
                .filter(node -> node.semanticName() != null && node.semanticName().startsWith(name)).toList();
        assertThat(titles).describedAs("%s of %d", name, count).hasSize(count);
        for (int i = 0; i < count; i++) {
            PlacedNode title = titles.get(i);
            PlacedNode opensTheRow = titles.get(i - i % inARow);
            assertThat(List.of(title.startPage(), title.placementY() + title.placementHeight()))
                    .describedAs("the page and the top of %s%d of %d", name, i, count)
                    .isEqualTo(List.of(opensTheRow.startPage(), opensTheRow.placementY() + opensTheRow.placementHeight()));
            if (i >= inARow) {
                PlacedNode above = titles.get(i - inARow);
                assertThat(title.placementX()).describedAs("the left edge of %s%d of %d", name, i, count)
                        .isCloseTo(above.placementX(), within(0.01));
                assertThat(title.startPage() > above.startPage() || title.placementY() < above.placementY())
                        .describedAs("%s%d of %d is under the one a row above", name, i, count).isTrue();
            }
        }
    }

    private static void assertPrinted(DocumentTemplate<CvDocument> preset, CvDocument cv, int count) throws Exception {
        try (DocumentSession session = GraphCompose.document().create()) {
            preset.compose(session, cv);
            try (PDDocument pdf = Loader.loadPDF(session.toPdfBytes())) {
                String text = new PDFTextStripper().getText(pdf);
                for (int i = 100; i < 100 + count; i++) {
                    assertThat(text).describedAs("%d of them", count).containsOnlyOnce("T" + i).containsOnlyOnce("B" + i);
                }
            }
        }
    }

    private static LayoutGraph layout(DocumentTemplate<CvDocument> preset, CvDocument cv) {
        try (DocumentSession session = GraphCompose.document().create()) {
            preset.compose(session, cv);
            return session.layoutGraph();
        } catch (RuntimeException refused) {
            throw refused;
        } catch (Exception broken) {
            throw new AssertionError(broken);
        }
    }

    private static CvDocument serif(CvSection section) {
        return with(SerifHeadlineFixtures.canonicalCv(), section);
    }

    private static CvDocument violet(int count) {
        return with(VioletGridFixtures.canonicalCv(), entries("SKILLS", count, "wireframing"));
    }

    private static EntriesSection entries(String title, int count, String icon) {
        return new EntriesSection(title, IntStream.range(100, 100 + count)
                .mapToObj(i -> CvEntry.builder("T" + i).body("B" + i).icon(icon).build()).toList());
    }

    private static RowsSection certifications(int count) {
        RowsSection.Builder rows = RowsSection.builder("Certifications", RowStyle.PLAIN);
        IntStream.range(100, 100 + count).forEach(i -> rows.row("T" + i, "B" + i));
        return rows.build();
    }
}
