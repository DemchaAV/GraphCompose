package com.demcha.compose.document.templates.fidelity;

import com.demcha.compose.document.backend.semantic.docx.DocxExportReport.Note;
import com.demcha.compose.document.backend.semantic.docx.DocxExportReport.Severity;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Tests that {@link DocxSectionNotes} gives each note to the section it names, and refuses one that names none. */
class DocxSectionNotesTest {

    private static final String EXACT = "<w:pPr><w:spacing w:line=\"240\" w:lineRule=\"exact\"/></w:pPr>";
    private static final String ONE_EXACT = "the lines of one paragraph are written at an exact height";

    @Test
    void aNoteIsTheSectionsWhoseNumberOrFlowItNames() throws Exception {
        Note byNumber = note("page zone", "section 2, page 1", "a band");
        Note byFlow = note("row", DocxSectionNotes.SECOND_FLOW + "[0]/RowNode[0]", "a row");
        Note inTheDetail = note("anchor", null, "named again in section 2");

        DocxSectionNotes notes = notes("", byNumber, note("page zone", "section 1", "a band"), byFlow,
                note("row", DocxSectionNotes.FIRST_FLOW + "[0]/RowNode[0]", "a row"), inTheDetail);

        assertThat(notes.ofTheSecond()).containsExactly(byNumber, byFlow, inTheDetail);
        assertThat(notes.refused()).isEmpty();
    }

    @Test
    void aNoteThatNamesNeitherSectionOrBothIsRefused() throws Exception {
        assertThat(notes("", note("row", "RowNode[0]", "a row")).refused())
                .singleElement().asString().contains("names neither section");
        assertThat(notes("", note("row", "section 12", "a row")).refused())
                .singleElement().asString().contains("names neither section");
        assertThat(notes("", note("anchor", "section 2", "named in section 1 already")).refused())
                .singleElement().asString().contains("names both sections");
    }

    @Test
    void theNoteForTheWholeDocumentIsTakenByItsNumber() throws Exception {
        String one = DocxFixtures.paragraph(EXACT + "<w:r><w:t>exact</w:t></w:r>");
        String empty = DocxFixtures.paragraph(EXACT + "<w:r><w:t> </w:t></w:r>");

        assertThat(notes(one + empty, note("line height", null, ONE_EXACT)).refused()).isEmpty();
        assertThat(notes(one + one, note("line height", null,
                "the lines of 2 paragraphs are written at an exact height")).refused()).isEmpty();

        assertThat(notes(one + one, note("line height", null, ONE_EXACT)).refused())
                .as("the number of another file").hasSize(2);
        assertThat(notes(one, note("line spacing", null, ONE_EXACT)).refused())
                .as("another subject").hasSize(2);
        assertThat(notes(one).refused()).as("no note where there has to be one")
                .singleElement().asString().contains("1 paragraphs of text at an exact height, and 0 notes");
    }

    @Test
    void theTextOfALinkAndOfAHeaderIsCountedAndThatOfAnotherPartIsNot() throws Exception {
        String one = DocxFixtures.paragraph(EXACT + "<w:r><w:t>exact</w:t></w:r>");
        byte[] docx = DocxFixtures.docx(Map.of(
                "word/document.xml", DocxFixtures.body(DocxFixtures.paragraph(EXACT
                        + "<w:hyperlink><w:r><w:t>exact</w:t></w:r></w:hyperlink>")),
                "word/header1.xml", DocxFixtures.header(one),
                "word/comments.xml", DocxFixtures.body(one)));

        assertThat(DocxSectionNotes.of("sample", List.of(note("line height", null,
                "the lines of 2 paragraphs are written at an exact height")), docx).refused()).isEmpty();
    }

    private static Note note(String subject, String path, String detail) {
        return new Note(Severity.APPROXIMATED, subject, path, detail);
    }

    private static DocxSectionNotes notes(String body, Note... notes) throws Exception {
        return DocxSectionNotes.of("sample", List.of(notes),
                DocxFixtures.docx(Map.of("word/document.xml", DocxFixtures.body(body))));
    }
}
