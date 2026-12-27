package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentPageSize;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvEntry;
import com.demcha.compose.document.templates.cv.data.CvRow;
import com.demcha.compose.document.templates.cv.data.CvSection;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import com.demcha.compose.document.templates.cv.data.ParagraphSection;
import com.demcha.compose.document.templates.cv.data.RowsSection;
import com.demcha.compose.document.templates.cv.data.SkillsSection;

import java.util.Map;

/** The shared sample as {@link Panel} prints it: under the preset's own headings, and without the marks of bold and italic. */
final class PanelFixtures {

    /** The heading of the card each section of the shared sample goes to. */
    private static final Map<String, String> HEADINGS = Map.of("Professional Summary", "Profile", "Technical Skills", "Skills",
            "Education", "Education", "Projects", "Projects", "Professional Experience", "Experience",
            "Additional Information", "Additional");

    private PanelFixtures() {
    }

    static DocumentSession session() {
        return GraphCompose.document().pageSize(DocumentPageSize.A4).margin(DocumentInsets.of(Panel.RECOMMENDED_MARGIN)).create();
    }

    static CvDocument canonicalCv() {
        CvDocument sample = CvPresetFixtures.canonicalDocument();
        return new CvDocument(sample.identity(), sample.placements().stream()
                .map(placement -> new CvDocument.Placement(placement.slot(), asPrinted(placement.section()))).toList());
    }

    private static CvSection asPrinted(CvSection section) {
        String heading = HEADINGS.get(section.title());
        if (section instanceof ParagraphSection paragraph) {
            return new ParagraphSection(heading, plain(paragraph.body()));
        }
        if (section instanceof SkillsSection skills) {
            return new SkillsSection(heading, skills.groups());
        }
        if (section instanceof RowsSection rows) {
            return new RowsSection(heading, rows.rows().stream().map(row -> new CvRow(row.label(), plain(row.body()))).toList(),
                    rows.style());
        }
        return new EntriesSection(heading, ((EntriesSection) section).entries().stream()
                .map(entry -> new CvEntry(entry.title(), entry.subtitle(), entry.date(), plain(entry.body()))).toList());
    }

    private static String plain(String text) {
        return text.replace("*", "");
    }
}
