package com.demcha.compose.document.templates.fidelity;

import com.demcha.compose.document.templates.fidelity.DocxDefaultTextRecord.Kind;
import com.demcha.compose.document.templates.fidelity.DocxDefaultTextRecord.Text;
import com.demcha.compose.document.templates.fidelity.DocxSectionReading.Runs;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.demcha.compose.document.templates.fidelity.DocxFixtures.paragraph;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests that {@link DocxDefaultTextRecord} holds a file to what is recorded: that the defect in one
 * place more, in one less, in another property or mended is seen.
 */
class DocxDefaultTextRecordTest {

    private static final Kind PARAGRAPH = new Kind(Text.LITTLE, 0, 0, 0);
    private static final Kind TITLES = new Kind(Text.TITLES, 0, 0, 0);
    private static final Kind ONE_EMPTY = new Kind(Text.NONE, 1, 0, 0);

    private static final String FONT =
            "<w:rFonts w:ascii=\"Helvetica\" w:hAnsi=\"Helvetica\" w:cs=\"Helvetica\" w:eastAsia=\"Helvetica\"/>";
    private static final String BODY = properties(28, "000000");
    private static final String TITLE = properties(22, "222632");
    private static final String EMPTY = "<w:p/>";

    @Test
    void whatIsRecordedPasses() throws Exception {
        assertThat(broken(TITLES, read(BODY, EMPTY), read(TITLE, EMPTY))).isEmpty();
        assertThat(broken(ONE_EMPTY, read(BODY, EMPTY), read("", EMPTY))).isEmpty();
        assertThat(broken(PARAGRAPH, read(BODY, EMPTY), read(BODY, EMPTY))).isEmpty();
    }

    @Test
    void onePlaceMoreOrLessIsSeen() throws Exception {
        assertThat(broken(TITLES, read(BODY, EMPTY + EMPTY), read(TITLE, EMPTY + EMPTY)))
                .singleElement().asString().contains("marks=2", "recorded is", "marks=1");
        assertThat(broken(TITLES, read(BODY, ""), read(TITLE, "")))
                .anySatisfy(line -> assertThat(line).contains("marks=0", "recorded is", "marks=1"))
                .anySatisfy(line -> assertThat(line).contains("where the record has it differ"));
        assertThat(broken(TITLES, read(BODY, exact()), read(TITLE, exact())))
                .singleElement().asString().contains("exact=1", "exact=0");
    }

    @Test
    void aMendIsSeen() throws Exception {
        String sized = paragraph("<w:pPr><w:rPr>" + BODY + "</w:rPr></w:pPr>");

        assertThat(broken(TITLES, read(BODY, sized), read(TITLE, sized))).as("the paragraph states what it is set in")
                .anySatisfy(line -> assertThat(line).contains("marks=0", "recorded is", "marks=1"));
        assertThat(broken(TITLES, read(BODY, EMPTY), read(BODY, EMPTY))).as("the default stays what it was")
                .anySatisfy(line -> assertThat(line).contains("the document's default text is"))
                .anySatisfy(line -> assertThat(line).startsWith("DocxDefaultTextRecord: ")
                        .contains("where the record has it differ", "the record goes"));
    }

    /** Half a repair: the paragraph below states its font or its colour, and its size is still the default's. */
    @Test
    void aMendOfTheFontOrTheColourAloneIsSeen() throws Exception {
        String font = paragraph("<w:pPr><w:rPr>" + FONT + "</w:rPr></w:pPr>");
        String colour = paragraph("<w:pPr><w:rPr><w:color w:val=\"000000\"/></w:rPr></w:pPr>");

        assertThat(broken(TITLES, read(BODY, font), read(TITLE, font))).singleElement().asString()
                .contains("leaves [colour, size, size of complex scripts, text fill] to the default");
        assertThat(broken(TITLES, read(BODY, colour), read(TITLE, colour))).singleElement().asString()
                .contains("leaves [font for ascii, font for cs, font for eastAsia, font for hAnsi, size, "
                          + "size of complex scripts, text fill] to the default");
    }

    @Test
    void aPropertyThatComesFromElsewhereIsSeen() throws Exception {
        String styled = paragraph("<w:pPr><w:pStyle w:val=\"Other\"/></w:pPr>");

        assertThat(broken(TITLES, read(BODY, styled), read(TITLE, styled)))
                .singleElement().asString().contains("takes its colour from elsewhere than the default", "ABCDEF");
    }

    @Test
    void aDifferenceThatIsNotRecordedIsSeen() throws Exception {
        assertThat(broken(PARAGRAPH, read(BODY, EMPTY), read(TITLE, EMPTY)))
                .anySatisfy(line -> assertThat(line).contains("the document's default text is"))
                .anySatisfy(line -> assertThat(line).contains("which is not recorded"));
    }

    @Test
    void textIsWrittenOtherwiseBehindAnotherDefaultAndNowhereElse() {
        assertThat(DocxDefaultTextRecord.isWrittenOtherwise(TITLES, PARAGRAPH, PARAGRAPH)).isTrue();
        assertThat(DocxDefaultTextRecord.isWrittenOtherwise(TITLES, ONE_EMPTY, PARAGRAPH)).as("no text").isFalse();
        assertThat(DocxDefaultTextRecord.isWrittenOtherwise(ONE_EMPTY, PARAGRAPH, PARAGRAPH)).as("the same default")
                .isFalse();
    }

    @Test
    void aKindNobodyRecordedIsRefused() {
        assertThatThrownBy(() -> DocxDefaultTextRecord.of("barcode")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("nothing is recorded of the kind \"barcode\"");
    }

    /** How a section of one empty paragraph misses its record behind the given kind. */
    private static List<String> broken(Kind first, DocxSectionReading before, DocxSectionReading now) {
        return DocxDefaultTextRecord.broken(first, ONE_EMPTY, PARAGRAPH, before, now);
    }

    private static DocxSectionReading read(String defaultText, String section) throws Exception {
        String end = "<w:sectPr/>";
        String styles = "<w:styles " + DocxFixtures.NAMESPACES + ">"
                        + "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:rPr>" + defaultText
                        + "</w:rPr></w:style><w:style w:type=\"paragraph\" w:styleId=\"Other\"><w:basedOn w:val=\"Normal\"/>"
                        + "<w:rPr><w:color w:val=\"ABCDEF\"/></w:rPr></w:style></w:styles>";
        return DocxSectionReading.ofTheSecond("sample", DocxFixtures.docx(Map.of(
                "word/document.xml", DocxFixtures.body(paragraph("<w:pPr>" + end + "</w:pPr>") + section + end),
                "word/styles.xml", styles)), Runs.RESOLVED);
    }

    private static String exact() {
        return paragraph("<w:pPr><w:spacing w:line=\"20\" w:lineRule=\"exact\"/></w:pPr>");
    }

    private static String properties(int halfPoints, String colour) {
        return FONT + "<w:color w:val=\"" + colour + "\"/><w:sz w:val=\"" + halfPoints + "\"/><w:szCs w:val=\""
               + halfPoints + "\"/>";
    }
}
