package com.demcha.compose.document.templates.fidelity;

import com.demcha.compose.document.templates.fidelity.DocxSectionReading.Line;
import com.demcha.compose.document.templates.fidelity.DocxSectionReading.Runs;
import com.demcha.compose.document.templates.fidelity.DocxSectionReading.WithoutACharacter;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.demcha.compose.document.templates.fidelity.DocxFixtures.paragraph;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests that {@link DocxSectionReading} reads references as what they lead to and runs as what an
 * editor sets them in, and that it refuses what it has no reading for.
 */
class DocxSectionReadingTest {

    private static final String R_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String R = " xmlns:r=\"" + R_NS + "\"";
    private static final String END = "<w:sectPr><w:pgSz w:w=\"7200\"/></w:sectPr>";
    private static final String FIRST = paragraph("<w:pPr>" + END + "</w:pPr>");
    private static final String TEXT = "<w:r><w:t>text</w:t></w:r>";

    @Test
    void aDocumentOfOtherThanTwoSectionsIsRefused() {
        refuses("it holds 1, states the properties of 1", () -> read(DocxFixtures.body(paragraph(TEXT) + END)));
        refuses("it holds 3, states the properties of 3", () -> read(DocxFixtures.body(FIRST + FIRST + END)));
        refuses("1 elements stand after the last", () -> read(DocxFixtures.body(FIRST + FIRST + paragraph(TEXT))));
        refuses("states the properties of 3", () -> read(section("<w:tbl>" + FIRST + "</w:tbl>")));
    }

    @Test
    void theSectionIsReadWithItsPropertiesAndNothingOfTheOneBefore() throws Exception {
        String read = read(DocxFixtures.body(paragraph("<w:r><w:t>before</w:t></w:r>") + FIRST + paragraph(TEXT) + END))
                .text();

        assertThat(read).contains("\"text\"", "<w:pgSz w:w=\"7200\">").doesNotContain("before");
    }

    @Test
    void aRunIsSetInTheLastThingThatStatesEachProperty() throws Exception {
        assertThat(sizeAndColour(TEXT)).as("the default style over the defaults").containsExactly("28 half-points",
                DocxSectionReading.UNSTATED);
        assertThat(sizeAndColour("<w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr>" + TEXT)).as("the paragraph's style, "
                + "and the one it is based on").containsExactly("28 half-points", "<w:color w:val=\"112233\">");
        assertThat(sizeAndColour("<w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr><w:r><w:rPr><w:color w:val=\"445566\"/>"
                                 + "<w:sz w:val=\"30\"/></w:rPr><w:t>text</w:t></w:r>")).as("the run over all")
                .containsExactly("30 half-points", "<w:color w:val=\"445566\">");
        assertThat(read(section(paragraph("<w:r><w:rPr><w14:textFill xmlns:w14=\""
                                          + "http://schemas.microsoft.com/office/word/2010/wordml\"><w14:solidFill/>"
                                          + "</w14:textFill></w:rPr><w:t>text</w:t></w:r>"))).text())
                .contains("run, text fill: <w14:textFill><w14:solidFill></></>");
    }

    @Test
    void aRunThatStatesWhatItsStyleDoesReadsTheSameAsOneThatLeavesItOut() throws Exception {
        String leftOut = section(paragraph(TEXT));
        String stated = section(paragraph("<w:r><w:rPr><w:sz w:val=\"28\"/></w:rPr><w:t>text</w:t></w:r>"));

        assertThat(read(leftOut, Runs.RESOLVED).firstDifference(read(stated, Runs.RESOLVED))).isEmpty();
        assertThat(read(leftOut, Runs.AS_WRITTEN).firstDifference(read(stated, Runs.AS_WRITTEN)))
                .get().asString().contains("section/w:p[1]/w:r[1]/w:rPr[1]");
    }

    @Test
    void theRunPropertiesOfAStyleAreReadWithItWhereNoRunIsResolved() throws Exception {
        assertThat(read(section(paragraph("<w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr>" + TEXT)), Runs.AS_WRITTEN)
                .text()).contains("the style Heading1", "<w:rPr>", "<w:color w:val=\"112233\">");
    }

    @Test
    void aReadingThatEndsEarlierDiffersWhereTheOtherGoesOn() throws Exception {
        DocxSectionReading longer = read(section(paragraph(TEXT) + END));
        DocxSectionReading shorter = read(section(paragraph(TEXT) + "<w:sectPr></w:sectPr>"));

        assertThat(longer.firstDifference(shorter)).get().asString().startsWith("section/w:sectPr[1]/w:pgSz[1]: ");
        assertThat(shorter.firstDifference(longer)).get().asString().startsWith("section/w:sectPr[1]/w:pgSz[1]: ");
    }

    @Test
    void aPropertyOfARunThatIsNotResolvedIsReadAsWritten() throws Exception {
        assertThat(read(section(paragraph("<w:r><w:rPr><w:b/><w:spacing w:val=\"4\"/></w:rPr><w:t>text</w:t></w:r>")))
                .text()).contains("<w:b>", "<w:spacing w:val=\"4\">");
        refuses("the font attribute w:asciiTheme", () -> read(section(paragraph(
                "<w:r><w:rPr><w:rFonts w:asciiTheme=\"minorHAnsi\"/></w:rPr></w:r>"))));
        refuses("a w:rStyle is not followed here", () -> read(section(paragraph(
                "<w:r><w:rPr><w:rStyle w:val=\"Strong\"/></w:rPr></w:r>"))));
        refuses("a w:tblStyle is not followed here", () -> read(section(
                "<w:tbl><w:tblPr><w:tblStyle w:val=\"Grid\"/></w:tblPr></w:tbl>")));
    }

    @Test
    void whatHoldsACharacterIsFollowedAndSoHasToKeepItsSize() throws Exception {
        for (String character : List.of(
                "<w:t xml:space=\"preserve\"> </w:t>",
                "<w:t>a</w:t>",
                "<w:tab/>",
                "<w:sym w:char=\"F0B7\"/>",
                "<w:fldChar w:fldCharType=\"begin\"/>",
                "<w:instrText> PAGE </w:instrText>",
                "<w:footnoteRef/>",
                "<w:noBreakHyphen/>",
                "<w:br/><w:t> </w:t>")) {
            String stated = section(paragraph("<w:r><w:rPr><w:sz w:val=\"22\"/></w:rPr>" + character + "</w:r>"));
            String lost = section(paragraph("<w:r>" + character + "</w:r>"));

            assertThat(read(lost).withoutACharacter()).as(character).isEmpty();
            assertThat(read(stated).firstDifference(read(lost))).as(character).get().asString()
                    .contains("run, size: 22 half-points", "run, size: 28 half-points");
            assertThat(read(lost).text()).as(character).contains("mark, size: 28 half-points");
        }
    }

    @Test
    void whatHoldsNoCharacterIsReadAsWrittenAndHandedOverWithWhatItIsSetIn() throws Exception {
        for (String nothing : List.of(
                "",
                "<w:r/>",
                "<w:r><w:t></w:t></w:r>",
                "<w:r><w:br w:type=\"page\"/></w:r>",
                "<w:r><w:cr/><w:lastRenderedPageBreak/></w:r>",
                "<w:hyperlink w:anchor=\"here\"><w:r><w:t/></w:r></w:hyperlink>",
                "<w:bookmarkStart w:id=\"1\" w:name=\"here\"/>",
                drawing(1, 1))) {
            DocxSectionReading larger = read(section(paragraph(nothing)));
            DocxSectionReading smaller = read(section(paragraph(nothing)), Runs.RESOLVED, "22");

            assertThat(larger.firstDifference(smaller)).as(nothing).isEmpty();
            assertThat(larger.withoutACharacter()).as(nothing).hasSize(nothing.contains("<w:r") ? 2 : 1)
                    .allSatisfy(held -> assertThat(held.formatting()).containsEntry("size", "28 half-points"))
                    .allMatch(WithoutACharacter::leavesItsSize).noneMatch(WithoutACharacter::exact);
            assertThat(smaller.withoutACharacter()).as(nothing)
                    .allSatisfy(held -> assertThat(held.formatting()).containsEntry("size", "22 half-points"));
        }
    }

    @Test
    void whatHoldsNoCharacterStillHasToBeWrittenTheSame() throws Exception {
        String bare = section(paragraph("<w:r><w:br/></w:r>"));
        String sized = section(paragraph("<w:pPr><w:spacing w:line=\"20\" w:lineRule=\"exact\"/><w:rPr><w:sz w:val=\"2\"/>"
                                         + "</w:rPr></w:pPr><w:r><w:rPr><w:b/><w:sz w:val=\"2\"/></w:rPr><w:br/></w:r>"));

        assertThat(read(bare).firstDifference(read(sized))).isPresent();
        assertThat(read(sized).text()).contains("run without a character, as written", "<w:b>", "<w:sz w:val=\"2\">");
        assertThat(read(sized).withoutACharacter()).hasSize(2).allMatch(WithoutACharacter::exact)
                .noneMatch(WithoutACharacter::leavesItsSize);
    }

    @Test
    void theTextOfADrawingIsReadForItself() throws Exception {
        DocxSectionReading read = read(section(paragraph("<w:r><w:drawing><wps:txbx><w:txbxContent>" + paragraph(TEXT)
                                                         + "</w:txbxContent></wps:txbx></w:drawing></w:r>")));

        assertThat(read.withoutACharacter()).extracting(WithoutACharacter::place)
                .containsExactly("section/w:p[1]/mark", "section/w:p[1]/w:r[1]/formatting");
        assertThat(read.text()).containsOnlyOnce("run, size: 28 half-points")
                .containsOnlyOnce("mark, size: 28 half-points");
    }

    @Test
    void aListIsReadAsItsLevelAndWhereItStarted() throws Exception {
        String item = "<w:pPr><w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\"%s\"/></w:numPr></w:pPr>" + TEXT;
        String read = read(section(paragraph(item.formatted("7")) + paragraph(item.formatted("7")))).text();

        assertThat(read).contains("in list #1, of definition #1, started in this section",
                "<w:start w:val=\"3\">", "marker, size: 40 half-points", "<w:multiLevelType w:val=\"multilevel\">")
                .doesNotContain("\"7\"", "in list #2");
        assertThat(read(section(paragraph(item.formatted("7").replace("<w:ilvl w:val=\"0\"/>", "")))).text())
                .as("no level stated").contains("<w:start w:val=\"3\">");
        refuses("has no abstractNum 9", () -> read(section(paragraph(item.formatted("5")))));
        assertThat(read(DocxFixtures.body(paragraph(item.formatted("8")) + FIRST + paragraph(item.formatted("7")) + END))
                .text()).contains("counting on from the section before");
        assertThat(read(section(paragraph(item.formatted("0")))).text()).contains("in no list");
        refuses("has no num 9", () -> read(section(paragraph(item.formatted("9")))));
        refuses("takes its list from a style", () -> read(section(paragraph("<w:pPr><w:numPr/></w:pPr>" + TEXT))));
        refuses("list 6 overrides a level", () -> read(section(paragraph(item.formatted("6")))));
        refuses("the list has no level 5", () -> read(section(paragraph(
                item.formatted("7").replace("<w:ilvl w:val=\"0\"/>", "<w:ilvl w:val=\"5\"/>")))));
    }

    @Test
    void theDefaultStyleIsReadWithEveryTextAndItsNameOnlyWhereItIsAnother() throws Exception {
        Map<String, String> parts = parts(section(paragraph(TEXT)), "28");
        DocxSectionReading named = read(parts, Runs.RESOLVED);
        parts.computeIfPresent("word/styles.xml", (part, styles) -> styles.replace("<w:name w:val=\"Normal\"/>",
                "<w:name w:val=\"Body\"/><w:pPr><w:keepNext/></w:pPr>"));

        assertThat(named.text()).doesNotContain("<w:name");
        assertThat(read(parts, Runs.RESOLVED).text()).contains("<w:name w:val=\"Body\">", "<w:keepNext>");
    }

    @Test
    void aStyleThatCannotBeFollowedIsRefused() {
        refuses("the style Gone is not in the document", () -> read(section(paragraph(
                "<w:pPr><w:pStyle w:val=\"Gone\"/></w:pPr>"))));
        refuses("the style Loop is based on itself", () -> read(section(paragraph(
                "<w:pPr><w:pStyle w:val=\"Loop\"/></w:pPr>"))));
        refuses("text that stands in no paragraph", () -> read(section(TEXT)));
        refuses("the run properties of a w:tcPr are not resolved here", () -> read(section(
                "<w:tbl><w:tcPr><w:rPr/></w:tcPr></w:tbl>")));
    }

    @Test
    void aReferenceIsReadAsWhatItLeadsTo() throws Exception {
        String read = read(section(paragraph("<w:hyperlink" + R + " r:id=\"rId1\">" + TEXT + "</w:hyperlink>"
                + picture("rId2")) + sectionProperties("rId3"))).text();

        assertThat(read).contains("r:id=\"to https://example.org/\"",
                "r:embed=\"a picture of 5 bytes, SHA-256 " + WordConversion.sha256("bytes".getBytes()),
                "\"on every page\"").doesNotContain("rId");
        assertThat(read(section(paragraph("<w:hyperlink" + R + " r:id=\"rId2\"/><a:hlinkClick" + R + " r:id=\"rId1\"/>")))
                .text()).contains("<w:hyperlink r:id=\"within the file to word/media/picture.png\">",
                "<a:hlinkClick r:id=\"to https://example.org/\">");
    }

    @Test
    void aReferenceThatDoesNotLeadToAPartOfThePackageIsRefused() {
        refuses("a:blip leads out of the package, to https://example.org/", () -> read(section(paragraph(
                picture("rId1")))));
        refuses("no part word/media/gone.png", () -> read(section(paragraph(picture("rId4")))));
        refuses("has no part word/media/gone.png", () -> read(section(paragraph(TEXT) + sectionProperties("rId4"))));
    }

    @Test
    void whatIsNoXmlOfElementsAndTextIsRefused() {
        Map<String, String> parts = parts("<w:document", "28");

        assertThatThrownBy(() -> read(parts, Runs.RESOLVED)).isInstanceOf(IOException.class)
                .hasMessageContaining("word/document.xml cannot be read");
        refuses("a node that is neither an element nor text: #comment", () -> read(section(paragraph(
                "<!-- a comment -->" + TEXT))));
    }

    @Test
    void aPackageThatHoldsAPartTwiceIsRefused() throws Exception {
        String once = new String(DocxFixtures.docx(parts(section(paragraph(TEXT)), "28")), StandardCharsets.ISO_8859_1);
        byte[] twice = once.replace("word/header2.xml", "word/header1.xml").getBytes(StandardCharsets.ISO_8859_1);

        refuses("sample holds word/header1.xml twice", () -> DocxSectionReading.ofTheSecond("sample", twice, Runs.RESOLVED));
    }

    @Test
    void aReferenceOrAnIdWithNoReadingIsRefused() {
        refuses("the reference r:id of c:chart has no reading here", () -> read(section(paragraph(
                "<c:chart xmlns:c=\"urn:chart\"" + R + " r:id=\"rId1\"/>"))));
        refuses("the reference r:link of a:blip has no reading here", () -> read(section(paragraph(
                "<a:blip" + R + " r:link=\"rId2\"/>"))));
        refuses("has no relationship \"rId9\"", () -> read(section(paragraph(picture("rId9")))));
        refuses("the id w:rsidR of w:p has no reading here", () -> read(section("<w:p w:rsidR=\"00A1\"/>")));
        refuses("the id w:id of w:commentReference has no reading here", () -> read(section(paragraph(
                "<w:r><w:commentReference w:id=\"0\"/></w:r>"))));
        refuses("a drawing in VML has no reading here: v:shape", () -> read(section(paragraph(
                "<w:r><w:pict><v:shape xmlns:v=\"urn:schemas-microsoft-com:vml\" type=\"#t\"/></w:pict></w:r>"))));
        refuses("a drawing in VML has no reading here: o:relid", () -> read(section(paragraph(
                "<a:blip xmlns:o=\"urn:schemas-microsoft-com:office:office\" o:relid=\"rId2\"/>"))));
        refuses("the field \" DATE \" has no reading here", () -> read(section(paragraph(
                "<w:r><w:instrText> DATE </w:instrText></w:r>"))));
    }

    @Test
    void aCountedNumberIsReadAsItsPlaceAndOneUsedTwiceIsTheSame() throws Exception {
        String read = read(section(paragraph(drawing(100_007, 900) + drawing(100_009, 500) + drawing(100_007, 700)))).text();

        assertThat(read.lines().filter(line -> line.contains("wp:docPr")).map(String::strip))
                .containsExactly("<wp:docPr id=\"#1\" name=\"Drawing #1\">", "<wp:docPr id=\"#2\" name=\"Drawing #2\">",
                        "<wp:docPr id=\"#1\" name=\"Drawing #1\">");
        assertThat(read.lines().filter(line -> line.contains("wp:anchor")).map(String::strip))
                .containsExactly("<wp:anchor relativeHeight=\"number 3 from the back\">",
                        "<wp:anchor relativeHeight=\"number 1 from the back\">",
                        "<wp:anchor relativeHeight=\"number 2 from the back\">");
        assertThat(read(section(paragraph(drawing(2, 500)) + sectionProperties("rId5"))).text()).as("beside its header's")
                .contains("<wp:anchor relativeHeight=\"number 2 from the back\">",
                        "<wp:anchor relativeHeight=\"number 1 from the back\">");
        assertThat(read(section(paragraph("<pic:cNvPr xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\""
                                          + " id=\"9\" name=\"image\"/>"))).text())
                .contains("<pic:cNvPr id=\"#1\" name=\"image\">");
    }

    @Test
    void aNumberOrANameTheSectionBeforeHasTooIsReadAsThat() throws Exception {
        String here = "<w:bookmarkStart w:id=\"41\" w:name=\"here\"/><w:bookmarkEnd w:id=\"41\"/>";
        String shared = read(DocxFixtures.body(paragraph(drawing(7, 100) + here) + FIRST
                                               + paragraph(drawing(7, 200) + here) + END)).text();

        assertThat(shared).contains("<wp:docPr id=\"#1, which the section before has too\"",
                "<w:bookmarkStart w:id=\"#1, which the section before has too\" "
                + "w:name=\"here, which the section before has too\">");
        assertThat(read(DocxFixtures.body(paragraph("<w:pPr>" + sectionProperties("rId5") + "</w:pPr>")
                                          + paragraph(drawing(1, 200)) + END)).text()).as("one of its header")
                .contains("<wp:docPr id=\"#1, which the section before has too\"");
    }

    @Test
    void aLinkIsReadWithTheBookmarkItLeadsTo() throws Exception {
        String here = "<w:bookmarkStart w:id=\"41\" w:name=\"here\"/><w:bookmarkEnd w:id=\"41\"/>";
        String there = "<w:bookmarkStart w:id=\"40\" w:name=\"there\"/><w:bookmarkEnd w:id=\"40\"/>";
        String read = read(DocxFixtures.body(paragraph(there) + FIRST + paragraph(here + link("here") + link("there")
                + link("nowhere") + "<w:r><w:instrText> PAGEREF here </w:instrText></w:r>") + END)).text();

        assertThat(read).contains("w:id=\"#1\"", "here, to bookmark #1 of this section\"",
                "there, to a bookmark of the section before\"", "nowhere, to no bookmark\"",
                "\" PAGEREF here , to bookmark #1 of this section\"").doesNotContain("\"41\"");
    }

    @Test
    void aFieldInOneElementIsReadAsAFieldAndHoldsACharacter() throws Exception {
        DocxSectionReading read = read(section(paragraph("<w:fldSimple w:instr=\" PAGEREF here \"/>")));

        assertThat(read.text()).contains("w:instr=\" PAGEREF here , to no bookmark\"", "mark, size: 28 half-points");
        assertThat(read.withoutACharacter()).isEmpty();
    }

    private static List<String> sizeAndColour(String paragraph) throws Exception {
        List<String> run = read(section(paragraph(paragraph))).lines().stream().map(Line::text).map(String::strip)
                .filter(line -> line.startsWith("run, size: ") || line.startsWith("run, colour: ")).toList();
        return run.stream().map(line -> line.substring(line.indexOf(": ") + 2)).toList();
    }

    private static void refuses(String message, ThrowingCallable reading) {
        assertThatThrownBy(reading).isInstanceOf(IllegalStateException.class).hasMessageContaining(message);
    }

    private static DocxSectionReading read(String body) throws Exception {
        return read(body, Runs.RESOLVED);
    }

    private static DocxSectionReading read(String body, Runs runs) throws Exception {
        return read(body, runs, "28");
    }

    /** Reads the second section of a document whose default paragraph style has the given size, in half-points. */
    private static DocxSectionReading read(String body, Runs runs, String size) throws Exception {
        return read(parts(body, size), runs);
    }

    private static DocxSectionReading read(Map<String, String> parts, Runs runs) throws Exception {
        return DocxSectionReading.ofTheSecond("sample", DocxFixtures.docx(parts), runs);
    }

    private static Map<String, String> parts(String body, String size) {
        Map<String, String> parts = new HashMap<>();
        parts.put("word/document.xml", body);
        parts.put("word/styles.xml", styles("<w:sz w:val=\"20\"/>", "<w:sz w:val=\"" + size + "\"/>",
                "<w:color w:val=\"112233\"/>"));
        parts.put("word/numbering.xml", "<w:numbering " + DocxFixtures.NAMESPACES + "><w:abstractNum w:abstractNumId=\"4\">"
                + "<w:multiLevelType w:val=\"multilevel\"/>"
                + "<w:lvl w:ilvl=\"0\"><w:start w:val=\"3\"/><w:rPr><w:sz w:val=\"40\"/></w:rPr></w:lvl></w:abstractNum>"
                + "<w:num w:numId=\"5\"><w:abstractNumId w:val=\"9\"/></w:num>"
                + "<w:num w:numId=\"6\"><w:abstractNumId w:val=\"4\"/><w:lvlOverride w:ilvl=\"0\"/></w:num>"
                + "<w:num w:numId=\"7\"><w:abstractNumId w:val=\"4\"/></w:num>"
                + "<w:num w:numId=\"8\"><w:abstractNumId w:val=\"4\"/></w:num></w:numbering>");
        parts.put("word/_rels/document.xml.rels", "<Relationships>"
                + "<Relationship Id=\"rId1\" Target=\"https://example.org/\" TargetMode=\"External\"/>"
                + "<Relationship Id=\"rId2\" Target=\"media/picture.png\"/>"
                + "<Relationship Id=\"rId3\" Target=\"header1.xml\"/>"
                + "<Relationship Id=\"rId4\" Target=\"media/gone.png\"/>"
                + "<Relationship Id=\"rId5\" Target=\"header2.xml\"/></Relationships>");
        parts.put("word/media/picture.png", "bytes");
        parts.put("word/header1.xml", DocxFixtures.header(paragraph("<w:r><w:t>on every page</w:t></w:r>")));
        parts.put("word/header2.xml", DocxFixtures.header(paragraph(drawing(1, 300))));
        return parts;
    }

    /** A body whose second section holds the given content, and its properties unless the content states them. */
    private static String section(String content) {
        return DocxFixtures.body(FIRST + content + (content.endsWith("</w:sectPr>") ? "" : END));
    }

    private static String sectionProperties(String header) {
        return "<w:sectPr><w:headerReference" + R + " w:type=\"default\" r:id=\"" + header + "\"/></w:sectPr>";
    }

    private static String picture(String relationship) {
        return "<w:r><w:drawing><a:blip" + R + " r:embed=\"" + relationship + "\"/></w:drawing></w:r>";
    }

    private static String drawing(int id, int height) {
        return "<w:r><w:drawing><wp:anchor relativeHeight=\"" + height + "\"><wp:docPr id=\"" + id + "\" name=\"Drawing "
               + id + "\"/></wp:anchor></w:drawing></w:r>";
    }

    private static String link(String anchor) {
        return "<w:hyperlink w:anchor=\"" + anchor + "\">" + TEXT + "</w:hyperlink>";
    }

    private static String styles(String defaults, String normal, String heading) {
        return "<w:styles " + DocxFixtures.NAMESPACES + "><w:docDefaults><w:rPrDefault><w:rPr>" + defaults
               + "</w:rPr></w:rPrDefault></w:docDefaults>"
               + "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/><w:rPr>"
               + normal + "</w:rPr></w:style>"
               + "<w:style w:type=\"paragraph\" w:styleId=\"Heading1\"><w:name w:val=\"heading 1\"/>"
               + "<w:basedOn w:val=\"Normal\"/><w:rPr>" + heading + "</w:rPr></w:style>"
               + "<w:style w:type=\"paragraph\" w:styleId=\"Loop\"><w:basedOn w:val=\"Loop\"/></w:style></w:styles>";
    }
}
