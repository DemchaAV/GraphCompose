package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.backend.fixed.pdf.PdfFallbackRuns;
import com.demcha.compose.document.backend.fixed.pdf.PdfFontLibraryFactory;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.engine.components.content.text.TextDecoration;
import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.dsl.ShapeContainerBuilder;
import com.demcha.compose.document.node.DocumentLinkOptions;
import com.demcha.compose.document.output.DocumentHeaderFooter;
import com.demcha.compose.document.output.DocumentHeaderFooterZone;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.document.table.DocumentTableColumn;
import com.demcha.compose.font.DefaultFonts;
import com.demcha.compose.font.FontFallbackResolver;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontLibrary;
import com.demcha.compose.font.FontName;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTFonts;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTR;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pins how a run's text is written in the families a font fallback chain cuts it into: one
 * Word run per stretch, a fallback family's stretch naming that family in all four
 * {@code w:rFonts} slots, the text's own stretches as the run is without a chain, in every path
 * that writes text — a paragraph, a paragraph's runs, a list's item, a table's cell, a header's
 * band and a badge's shape — and the font table shipping the fallback faces a stretch uses and
 * no other.
 *
 * <p>The cut is a stand-in by script, so what is pinned is the writing and not which family
 * draws a character: Arabic letters in Amiri, kana in Gothic A1, everything else, spaces
 * included, in the text's own family — a space between two kana words stays in it, as the page
 * cuts whitespace on its own.</p>
 */
class DocxFontFallbackRunsTest {

    private static final String ARABIC = "العربية";
    private static final String KANA = "かな";

    private static final DocumentTextStyle BODY =
            DocumentTextStyle.builder().fontName(FontName.HELVETICA).size(11).build();
    private static final DocumentTextStyle BOLD = DocumentTextStyle.builder().fontName(FontName.HELVETICA)
            .size(11).decoration(DocumentTextDecoration.BOLD).build();

    private static final String AMIRI = wordFamily(FontName.AMIRI);
    private static final String GOTHIC = wordFamily(FontName.GOTHIC_A1);

    /** Arabic letters in Amiri, kana in Gothic A1, anything else in the text's own family. */
    static final DocxFallbackRuns.Cut BY_SCRIPT = (style, text) -> {
        FontName own = FontLibrary.resolveFamily(style.fontName());
        List<FontFallbackResolver.Segment> segments = new ArrayList<>();
        int start = 0;
        FontName current = own;
        for (int index = 0; index < text.length(); ) {
            int codePoint = text.codePointAt(index);
            FontName family = familyOf(codePoint, own);
            if (index > start && !family.equals(current)) {
                segments.add(new FontFallbackResolver.Segment(start, index, current));
                start = index;
            }
            current = family;
            index += Character.charCount(codePoint);
        }
        segments.add(new FontFallbackResolver.Segment(start, text.length(), current));
        return segments.size() == 1 && current.equals(own) ? List.of() : segments;
    };

    @Test
    void aMixedParagraphIsOneRunPerFamilyEachFallbackNamingItsFamilyInEverySlot() throws Exception {
        try (XWPFDocument document = export(BY_SCRIPT,
                page -> page.addParagraph(p -> p.text("Latin " + ARABIC + " " + KANA + " end").textStyle(BODY)))) {
            List<XWPFRun> runs = bodyParagraph(document, "Latin").getRuns();

            assertThat(runs).extracting(XWPFRun::text)
                    .containsExactly("Latin ", ARABIC, " ", KANA, " end");
            assertThat(runs).extracting(DocxFontFallbackRunsTest::family)
                    .containsExactly(null, AMIRI, null, GOTHIC, null);
            assertEverySlot(runs.get(1), AMIRI);
            assertEverySlot(runs.get(3), GOTHIC);
        }
    }

    @Test
    void aFallbackStretchOfARunInAnotherFamilyNamesTheFallbackInEverySlot() throws Exception {
        // A run in a family other than the document's carries all four slots of its own family;
        // its fallback stretch, copied from it, has to replace every one of them.
        DocumentTextStyle times = DocumentTextStyle.builder().fontName(FontName.TIMES_ROMAN).size(11).build();
        try (XWPFDocument document = export(BY_SCRIPT, page -> {
            page.addParagraph(p -> p.text("Body text sets the document's own family.").textStyle(BODY));
            page.addParagraph(p -> p.text("More body text in the document's family.").textStyle(BODY));
            page.addParagraph(p -> p.text("Title " + ARABIC).textStyle(times));
        })) {
            List<XWPFRun> runs = bodyParagraph(document, "Title").getRuns();

            assertThat(runs).extracting(XWPFRun::text).containsExactly("Title ", ARABIC);
            assertThat(family(runs.get(0))).as("the run's own family, written on it").isNotNull().isNotEqualTo(AMIRI);
            assertEverySlot(runs.get(1), AMIRI);
        }
    }

    @Test
    void aSpaceBetweenTwoFallbackWordsStaysInTheTextsOwnFamily() throws Exception {
        try (XWPFDocument document = export(BY_SCRIPT,
                page -> page.addParagraph(p -> p.text(KANA + " " + KANA).textStyle(BODY)))) {
            List<XWPFRun> runs = bodyParagraph(document, KANA).getRuns();

            assertThat(runs).extracting(XWPFRun::text).containsExactly(KANA, " ", KANA);
            assertThat(runs).extracting(DocxFontFallbackRunsTest::family).containsExactly(GOTHIC, null, GOTHIC);
        }
    }

    @Test
    void theParagraphMarkKeepsTheTextsOwnFamilyWhereTheTextEndsInAFallback() throws Exception {
        try (XWPFDocument document = export(BY_SCRIPT,
                page -> page.addParagraph(p -> p.text("Latin " + ARABIC).textStyle(BODY)))) {
            XWPFParagraph paragraph = bodyParagraph(document, "Latin");

            assertThat(family(paragraph.getRuns().get(1))).isEqualTo(AMIRI);
            String mark = paragraph.getCTP().isSetPPr() && paragraph.getCTP().getPPr().isSetRPr()
                    ? paragraph.getCTP().getPPr().getRPr().xmlText() : "";
            assertThat(mark).doesNotContain(AMIRI);
        }
    }

    @Test
    void aFallbackStretchOfAStyledRunKeepsTheRunsOtherProperties() throws Exception {
        try (XWPFDocument document = export(BY_SCRIPT, page -> page.addParagraph(p -> p
                .textStyle(BODY)
                .inlineText("plain ")
                .inlineText("bold " + ARABIC, BOLD)))) {
            List<XWPFRun> runs = bodyParagraph(document, "plain").getRuns();

            assertThat(runs).extracting(XWPFRun::text).containsExactly("plain ", "bold ", ARABIC);
            assertThat(runs).extracting(XWPFRun::isBold).containsExactly(false, true, true);
            assertThat(runs).extracting(DocxFontFallbackRunsTest::family).containsExactly(null, null, AMIRI);
        }
    }

    @Test
    void aLinkedRunIsCutInsideItsOneLink() throws Exception {
        try (XWPFDocument document = export(BY_SCRIPT, page -> page.addParagraph(p -> p
                .textStyle(BODY)
                .inlineText("see ")
                .inlineLink("the " + KANA, new DocumentLinkOptions("https://example.com/kana"))))) {
            XWPFParagraph paragraph = bodyParagraph(document, "see");

            assertThat(paragraph.getCTP().sizeOfHyperlinkArray()).as("one link").isEqualTo(1);
            List<CTR> linked = List.of(paragraph.getCTP().getHyperlinkArray(0).getRArray());
            assertThat(linked).extracting(run -> run.getTArray(0).getStringValue()).containsExactly("the ", KANA);
            assertThat(linked.get(1).getRPr().getRFontsArray(0).getAscii()).isEqualTo(GOTHIC);
        }
    }

    @Test
    void aChipsStretchesAreAllShadedAsTheChip() throws Exception {
        try (XWPFDocument document = export(BY_SCRIPT, page -> page.addParagraph(p -> p
                .textStyle(BODY)
                .inlineText("state ")
                .inlineHighlight(KANA + " ok", BODY, DocumentColor.rgb(255, 240, 150), 0, DocumentInsets.of(0))))) {
            List<XWPFRun> runs = bodyParagraph(document, "state").getRuns();
            List<XWPFRun> chip = runs.subList(1, runs.size());

            assertThat(chip).extracting(XWPFRun::text).containsExactly(KANA, " ok");
            assertThat(chip).allSatisfy(run -> assertThat(run.getCTR().getRPr().sizeOfShdArray()).isEqualTo(1));
            assertThat(family(chip.get(0))).isEqualTo(GOTHIC);
        }
    }

    @Test
    void aPaddedChipsClosingSpaceGoesAfterTheLastLetterOfItsLastStretch() throws Exception {
        try (XWPFDocument document = export(BY_SCRIPT, page -> page.addParagraph(p -> p
                .textStyle(BODY)
                .inlineText("state ")
                .inlineHighlight(KANA + " ok", BODY, DocumentColor.rgb(255, 240, 150), 0,
                        DocumentInsets.symmetric(0, 4))
                .inlineText(" after")))) {
            List<XWPFRun> runs = bodyParagraph(document, "state").getRuns();
            List<XWPFRun> chip = shaded(runs);

            assertThat(chip).extracting(XWPFRun::text).containsExactly(KANA, " o", "k");
            assertThat(chip).extracting(XWPFRun::getCharacterSpacing).containsExactly(0, 0, 80);
        }
    }

    @Test
    void aPaddedChipHoldingArabicIsNotSpacedAfterItsLatinStretch() throws Exception {
        // The report reads the whole chip's text: Arabic in it in a left-to-right paragraph
        // gives its closing padding up, so its last stretch, Latin though it is, is not spaced.
        try (XWPFDocument document = export(BY_SCRIPT, page -> page.addParagraph(p -> p
                .textStyle(BODY)
                .inlineText("state ")
                .inlineHighlight(ARABIC + " ok", BODY, DocumentColor.rgb(255, 240, 150), 0,
                        DocumentInsets.symmetric(0, 4))
                .inlineText(" after")))) {
            List<XWPFRun> runs = bodyParagraph(document, "state").getRuns();

            List<XWPFRun> chip = shaded(runs);

            assertThat(chip).extracting(XWPFRun::text).containsExactly(ARABIC, " ok");
            assertThat(chip).noneMatch(run -> run.getCharacterSpacing() > 0);
        }
    }

    @Test
    void aChainedFamilyWhoseFaceCannotBeReadIsExportedUncut() throws Exception {
        // Its bold file is missing: the layout fails and the export goes on without it, writing
        // the text it cannot cut whole and saying so, rather than failing in the layout's stead.
        FontFamilyDefinition broken = FontFamilyDefinition
                .classpath("Broken Lato", "fonts/google/lato/Lato-Regular.ttf")
                .boldResource("fonts/google/lato/No-Such-Bold.ttf")
                .fallback(FontName.AMIRI)
                .build();
        DocumentTextStyle bold = DocumentTextStyle.builder().fontName(FontName.of("Broken Lato"))
                .size(11).decoration(DocumentTextDecoration.BOLD).build();
        java.util.concurrent.atomic.AtomicReference<DocxExportReport> report =
                new java.util.concurrent.atomic.AtomicReference<>();
        byte[] docx;
        try (DocumentSession session = GraphCompose.document().pageSize(400, 600).margin(DocumentInsets.of(24))
                .registerFontFamily(broken).create()) {
            session.pageFlow(page -> page.addParagraph(p -> p.text("Bold " + ARABIC).textStyle(bold)));
            docx = session.export(new DocxSemanticBackend(report::set));
        }
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docx))) {
            assertThat(bodyParagraph(document, "Bold").getRuns()).extracting(XWPFRun::text)
                    .containsExactly("Bold " + ARABIC);
            assertThat(report.get().notes()).anyMatch(note -> note.subject().equals("font fallback"));
        }
    }

    @Test
    void aListItemsTextIsCut() throws Exception {
        try (XWPFDocument document = export(BY_SCRIPT,
                page -> page.addList(list -> list.textStyle(BODY).addItem("item " + ARABIC)))) {
            List<XWPFRun> runs = bodyParagraph(document, "item").getRuns();

            assertThat(runs).filteredOn(run -> run.text().contains(ARABIC)).singleElement()
                    .satisfies(run -> assertThat(run.text()).isEqualTo(ARABIC))
                    .satisfies(run -> assertEverySlot(run, AMIRI));
            assertThat(runs).filteredOn(run -> run.text().contains("item"))
                    .allSatisfy(run -> assertThat(family(run)).isNull());
        }
    }

    @Test
    void aListItemOfRunsIsCutRunByRun() throws Exception {
        try (XWPFDocument document = export(BY_SCRIPT, page -> page.addList(list -> list.textStyle(BODY)
                .hangingIndent(true)
                .addItem(text -> text.plain("rich ").bold(KANA))))) {
            List<XWPFRun> runs = bodyParagraph(document, "rich").getRuns();

            assertThat(runs).filteredOn(run -> KANA.equals(run.text())).singleElement()
                    .satisfies(run -> assertEverySlot(run, GOTHIC))
                    .satisfies(run -> assertThat(run.isBold()).isTrue());
        }
    }

    @Test
    void aTableCellsLinesAreCutAndTheNextLineGoesOnInTheCellsOwnFace() throws Exception {
        try (XWPFDocument document = export(BY_SCRIPT, page -> page.addTable(table -> table
                .columns(DocumentTableColumn.fixed(300))
                .rowCells(com.demcha.compose.document.table.DocumentTableCell.lines("cell " + KANA, "next"))))) {
            XWPFParagraph cell = document.getTables().get(0).getRow(0).getCell(0).getParagraphs().get(0);
            List<XWPFRun> runs = cell.getRuns();

            assertThat(runs).extracting(XWPFRun::text).containsExactly("cell ", KANA, "\nnext");
            assertThat(family(runs.get(1))).isEqualTo(GOTHIC);
            assertThat(family(runs.get(2))).isEqualTo(family(runs.get(0)));
            assertThat(runs.get(2).getCTR().sizeOfBrArray()).as("the break opens the cell's own run").isEqualTo(1);
        }
    }

    @Test
    void aCellLineOpeningInAFallbackLeavesTheLinesBeforeItInTheCellsFace() throws Exception {
        try (XWPFDocument document = export(BY_SCRIPT, page -> page.addTable(table -> table
                .columns(DocumentTableColumn.fixed(300))
                .rowCells(com.demcha.compose.document.table.DocumentTableCell.lines("hello", ARABIC + " x"))))) {
            List<XWPFRun> runs = document.getTables().get(0).getRow(0).getCell(0).getParagraphs().get(0).getRuns();

            assertThat(runs).extracting(XWPFRun::text).containsExactly("hello\n", ARABIC, " x");
            assertThat(family(runs.get(0))).isNotEqualTo(AMIRI);
            assertEverySlot(runs.get(1), AMIRI);
            assertThat(family(runs.get(2))).isEqualTo(family(runs.get(0)));
        }
    }

    @Test
    void aCellLineAllInAFallbackIsFollowedByALineInTheCellsFace() throws Exception {
        try (XWPFDocument document = export(BY_SCRIPT, page -> page.addTable(table -> table
                .columns(DocumentTableColumn.fixed(300))
                .rowCells(com.demcha.compose.document.table.DocumentTableCell.lines(ARABIC, "next"))))) {
            List<XWPFRun> runs = document.getTables().get(0).getRow(0).getCell(0).getParagraphs().get(0).getRuns();

            assertThat(runs).extracting(XWPFRun::text).containsExactly(ARABIC, "\nnext");
            assertEverySlot(runs.get(0), AMIRI);
            assertThat(family(runs.get(1))).isNotEqualTo(AMIRI);
        }
    }

    @Test
    void aHeaderBandsTextIsCut() throws Exception {
        try (XWPFDocument document = export(BY_SCRIPT, page -> page.addParagraph(p -> p.text("Body").textStyle(BODY)),
                DocumentHeaderFooter.builder().leftText("head " + KANA).zone(DocumentHeaderFooterZone.HEADER)
                        .height(20).build())) {
            List<XWPFRun> runs = document.getHeaderList().stream()
                    .flatMap(header -> header.getParagraphs().stream())
                    .filter(paragraph -> paragraph.getText().contains("head"))
                    .findFirst().orElseThrow().getRuns();

            assertThat(runs).extracting(XWPFRun::text).containsSubsequence("head ", KANA);
            assertThat(runs).filteredOn(run -> KANA.equals(run.text()))
                    .singleElement().satisfies(run -> assertEverySlot(run, GOTHIC));
        }
    }

    @Test
    void aBadgesTextIsCutInItsShape() throws Exception {
        try (XWPFDocument document = export(BY_SCRIPT, page -> page.add(new ShapeContainerBuilder().name("Badge")
                .circle(88).fillColor(DocumentColor.rgb(30, 60, 120))
                .center(new ParagraphBuilder().text("A" + KANA).textStyle(BODY).build()).build()))) {
            String xml = document.getDocument().xmlText();
            String box = xml.substring(xml.indexOf("<w:txbxContent>"), xml.indexOf("</w:txbxContent>"));

            assertThat(box).contains(">A</w:t>").contains(">" + KANA + "</w:t>")
                    .contains("w:ascii=\"" + GOTHIC + "\"");
        }
    }

    @Test
    void theFontTableShipsTheFallbackFacesAStretchUsesAndNoOther() throws Exception {
        try (XWPFDocument document = export(BY_SCRIPT, page -> page.addParagraph(p -> p
                .textStyle(BODY)
                .inlineText("plain " + ARABIC + " ")
                .inlineText(ARABIC, BOLD)))) {
            List<DocxFontTableFixtures.FontElement> elements = DocxFontTableFixtures.fontElements(document);

            assertThat(elements).extracting(DocxFontTableFixtures.FontElement::name).containsExactly(AMIRI);
            assertThat(elements.get(0).slots()).containsExactly("embedRegular", "embedBold");
        }
    }

    @Test
    void textItsOwnFamilyDrawsAllOfIsWrittenAsWithoutTheCut() throws Exception {
        Consumer<PageFlowBuilder> latin = page -> {
            page.addParagraph(p -> p.text("Latin only, no fallback").textStyle(BODY));
            page.addList(list -> list.textStyle(BODY).addItem("one item"));
            page.addTable(table -> table.columns(DocumentTableColumn.fixed(200)).row("a cell"));
        };

        byte[] cut = exportBytes(BY_SCRIPT, latin, null);
        byte[] none = exportBytes(null, latin, null);

        assertThat(part(cut, "word/document.xml")).isEqualTo(part(none, "word/document.xml"));
        assertThat(part(cut, "word/fontTable.xml")).isEqualTo(part(none, "word/fontTable.xml"));
    }

    @Test
    void withoutACutAChainedDocumentNamesNoFallbackFamily() throws Exception {
        try (XWPFDocument document = export(null,
                page -> page.addParagraph(p -> p.text("Latin " + ARABIC).textStyle(BODY)))) {
            assertThat(bodyParagraph(document, "Latin").getRuns()).extracting(XWPFRun::text)
                    .containsExactly("Latin " + ARABIC);
            assertThat(document.getDocument().xmlText()).doesNotContain(AMIRI);
        }
    }

    @Test
    void aCutThatLeavesACharacterOutIsRefused() {
        DocxFallbackRuns.Cut gap = (style, text) -> List.of(
                new FontFallbackResolver.Segment(0, 2, FontName.HELVETICA),
                new FontFallbackResolver.Segment(3, text.length(), FontName.AMIRI));
        DocxFallbackRuns.Cut overlap = (style, text) -> List.of(
                new FontFallbackResolver.Segment(0, text.length(), FontName.HELVETICA),
                new FontFallbackResolver.Segment(1, 2, FontName.AMIRI));

        for (DocxFallbackRuns.Cut broken : List.of(gap, overlap)) {
            assertRefused(broken, "abcdef");
        }
    }

    @Test
    void aCutInsideACharacterOrALineBreakIsRefused() {
        // U+1F600 is two chars; "\r\n" is one break: cut between their halves, each would be
        // written as two.
        String emoji = "a😀b";
        String broken = "a\r\nb";
        DocxFallbackRuns.Cut atTheSecondChar = (style, text) -> List.of(
                new FontFallbackResolver.Segment(0, 2, FontName.HELVETICA),
                new FontFallbackResolver.Segment(2, text.length(), FontName.AMIRI));

        assertRefused(atTheSecondChar, emoji);
        assertRefused(atTheSecondChar, broken);
        assertThat(new DocxFallbackRuns(atTheSecondChar, FontName::name).write(
                new XWPFDocument().createParagraph(), new XWPFDocument().createParagraph().createRun(),
                BODY, "abcd", XWPFRun::setText)).as("the same cut of whole characters").hasSize(2);
    }

    @Test
    void thePublicBackendWritesTheRunsThePdfBackendCutsTheTextInto() throws Exception {
        String text = "Latin " + ARABIC + " " + KANA + " " + KANA + " end";
        List<FontFallbackResolver.Segment> pageRuns = PdfFallbackRuns
                .of(PdfFontLibraryFactory.measurementLibrary(List.of(chainedHelvetica())))
                .runs(new TextStyle(FontName.HELVETICA, 11, TextDecoration.DEFAULT, java.awt.Color.BLACK), text);
        assertThat(pageRuns).as("the page cuts the text").hasSizeGreaterThan(1);

        PublicExport export = exportThroughThePublicBackend(chainedHelvetica(),
                page -> page.addParagraph(p -> p.text(text).textStyle(BODY)));
        try (XWPFDocument document = export.document()) {
            assertThat(export.layoutFailed()).isFalse();
            List<XWPFRun> runs = bodyParagraph(document, "Latin").getRuns();

            assertThat(runs).extracting(XWPFRun::text)
                    .containsExactlyElementsOf(pageRuns.stream()
                            .map(run -> text.substring(run.start(), run.end())).toList());
            for (int index = 0; index < runs.size(); index++) {
                FontName family = pageRuns.get(index).family();
                if (family.equals(FontName.HELVETICA)) {
                    assertThat(family(runs.get(index))).as("own stretch %d", index).isNull();
                } else {
                    assertEverySlot(runs.get(index), wordFamily(family));
                }
            }
        }
    }

    @Test
    void thePublicBackendCutsARunInTheFaceItsStyleSelects() throws Exception {
        // A family whose regular and bold-italic faces draw no Arabic and whose bold and italic
        // faces do: the page cuts the regular and bold-italic text and leaves the bold and italic
        // text whole, so a cut asked in one face for every run, or in a face that drops one of
        // the run's bold or italic, writes one of the four paragraphs wrong. A wrong face of the
        // same coverage (bold for italic, regular for bold-italic) cuts the same and is not seen.
        FontFamilyDefinition mixed = FontFamilyDefinition
                .classpath("Two Coverages", "fonts/google/lato/Lato-Regular.ttf")
                .boldResource("fonts/google/amiri/Amiri-Bold.ttf")
                .italicResource("fonts/google/amiri/Amiri-Italic.ttf")
                .boldItalicResource("fonts/google/lato/Lato-BoldItalic.ttf")
                .fallback(FontName.AMIRI)
                .build();
        record Case(String word, DocumentTextDecoration decoration, boolean cut) {
            String text() {
                return word + " " + ARABIC;
            }
        }
        List<Case> cases = List.of(
                new Case("Plain", DocumentTextDecoration.DEFAULT, true),
                new Case("Heavy", DocumentTextDecoration.BOLD, false),
                new Case("Slanted", DocumentTextDecoration.ITALIC, false),
                new Case("Both", DocumentTextDecoration.BOLD_ITALIC, true));
        PdfFallbackRuns page = PdfFallbackRuns.of(PdfFontLibraryFactory.measurementLibrary(List.of(mixed)));

        PublicExport export = exportThroughThePublicBackend(mixed, flow -> cases.forEach(c -> flow.addParagraph(
                p -> p.text(c.text()).textStyle(DocumentTextStyle.builder().fontName(mixed.name()).size(11)
                        .decoration(c.decoration()).build()))));
        assertThat(export.layoutFailed()).as("the export had its layout").isFalse();
        try (XWPFDocument document = export.document()) {
            for (Case each : cases) {
                List<FontFallbackResolver.Segment> pageRuns = page.runs(new TextStyle(mixed.name(), 11,
                        TextDecoration.valueOf(each.decoration().name()), java.awt.Color.BLACK), each.text());
                assertThat(pageRuns.isEmpty()).as("the page leaves the %s text whole", each.word())
                        .isEqualTo(!each.cut());
                List<String> expected = pageRuns.isEmpty() ? List.of(each.text())
                        : pageRuns.stream().map(run -> each.text().substring(run.start(), run.end())).toList();

                List<XWPFRun> runs = bodyParagraph(document, each.word()).getRuns();
                assertThat(runs).extracting(XWPFRun::text).as(each.word()).containsExactlyElementsOf(expected);
                for (int index = 0; index < runs.size(); index++) {
                    if (!pageRuns.isEmpty() && pageRuns.get(index).family().equals(FontName.AMIRI)) {
                        assertEverySlot(runs.get(index), AMIRI);
                    } else {
                        // The family is the document's default, so its own stretches name none.
                        assertThat(family(runs.get(index))).as("%s own stretch %d", each.word(), index).isNull();
                    }
                }
            }
        }
    }

    @Test
    void thePublicBackendCutsNothingWithoutAChain() throws Exception {
        PublicExport export = exportThroughThePublicBackend(null,
                page -> page.addParagraph(p -> p.text("Latin " + ARABIC + " " + KANA).textStyle(BODY)));
        try (XWPFDocument document = export.document()) {
            assertThat(bodyParagraph(document, "Latin").getRuns()).hasSize(1);
            assertThat(new String(part(export.docx(), "word/fontTable.xml"), java.nio.charset.StandardCharsets.UTF_8))
                    .doesNotContain(AMIRI).doesNotContain(GOTHIC);
        }
    }

    @Test
    void aChainMemberNeverRegisteredIsNamedNowhere() throws Exception {
        // The session refuses the chain, so the export goes on without a layout; the cut over the
        // measurement fonts leaves the member out, and the file names it in no run and no table.
        FontName nowhere = FontName.of("Nowhere Sans");
        FontFamilyDefinition chained = chainedHelvetica().withFallbacks(List.of(nowhere, FontName.AMIRI));
        PublicExport export = exportThroughThePublicBackend(chained,
                page -> page.addParagraph(p -> p.text("Latin " + ARABIC).textStyle(BODY)));
        try (XWPFDocument document = export.document()) {
            String body = new String(part(export.docx(), "word/document.xml"), java.nio.charset.StandardCharsets.UTF_8);
            String fonts = new String(part(export.docx(), "word/fontTable.xml"), java.nio.charset.StandardCharsets.UTF_8);

            assertThat(export.layoutFailed()).as("the session refused the chain").isTrue();
            assertThat(bodyParagraph(document, "Latin").getText()).isEqualTo("Latin " + ARABIC);
            assertThat(body).doesNotContain("Nowhere");
            assertThat(fonts).doesNotContain("Nowhere");
        }
    }

    private record PublicExport(byte[] docx, boolean layoutFailed) {
        XWPFDocument document() throws java.io.IOException {
            return new XWPFDocument(new ByteArrayInputStream(docx));
        }
    }

    /** An export through the public constructor, with {@code family} registered where given. */
    private static PublicExport exportThroughThePublicBackend(FontFamilyDefinition family,
                                                              Consumer<PageFlowBuilder> content) throws Exception {
        java.util.concurrent.atomic.AtomicReference<DocxExportReport> report =
                new java.util.concurrent.atomic.AtomicReference<>();
        GraphCompose.DocumentBuilder builder = GraphCompose.document().pageSize(400, 600).margin(DocumentInsets.of(24));
        if (family != null) {
            builder.registerFontFamily(family);
        }
        try (DocumentSession session = builder.create()) {
            session.pageFlow(content);
            byte[] docx = session.export(new DocxSemanticBackend(report::set));
            boolean failed = report.get().notes().stream().anyMatch(note -> note.subject().equals("measured geometry"));
            return new PublicExport(docx, failed);
        }
    }

    /** A paragraph's runs shaded as a chip is. */
    private static List<XWPFRun> shaded(List<XWPFRun> runs) {
        return runs.stream().filter(run -> run.getCTR().isSetRPr() && run.getCTR().getRPr().sizeOfShdArray() > 0)
                .toList();
    }

    private static void assertRefused(DocxFallbackRuns.Cut cut, String text) {
        assertThatThrownBy(() -> new DocxFallbackRuns(cut, FontName::name).write(
                new XWPFDocument().createParagraph(), new XWPFDocument().createParagraph().createRun(),
                BODY, text, XWPFRun::setText))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("does not cover");
    }

    private static FontName familyOf(int codePoint, FontName own) {
        Character.UnicodeScript script = Character.UnicodeScript.of(codePoint);
        return switch (script) {
            case ARABIC -> FontName.AMIRI;
            case HIRAGANA, KATAKANA -> FontName.GOTHIC_A1;
            default -> own;
        };
    }

    private static String wordFamily(FontName name) {
        return DocxFontTable.familiesByName(null).get(name).wordFamily();
    }

    /** The family a run names in {@code w:ascii}, or null where it names none. */
    private static String family(XWPFRun run) {
        return run.getCTR().isSetRPr() && run.getCTR().getRPr().sizeOfRFontsArray() > 0
                ? run.getCTR().getRPr().getRFontsArray(0).getAscii() : null;
    }

    private static void assertEverySlot(XWPFRun run, String family) {
        CTFonts fonts = run.getCTR().getRPr().getRFontsArray(0);
        assertThat(List.of(fonts.getAscii(), fonts.getHAnsi(), fonts.getCs(), fonts.getEastAsia()))
                .as("every slot of " + run.text())
                .containsOnly(family);
    }

    private static XWPFParagraph bodyParagraph(XWPFDocument document, String containing) {
        return document.getParagraphs().stream()
                .filter(paragraph -> paragraph.getText().contains(containing))
                .findFirst().orElseThrow();
    }

    /** Helvetica falling back to Amiri, then Gothic A1, as the page's fallback tests register it. */
    private static FontFamilyDefinition chainedHelvetica() {
        return DefaultFonts.standardFamilies().stream()
                .filter(family -> family.name().equals(FontName.HELVETICA))
                .findFirst().orElseThrow()
                .withFallbacks(List.of(FontName.AMIRI, FontName.GOTHIC_A1));
    }

    private static XWPFDocument export(DocxFallbackRuns.Cut cut, Consumer<PageFlowBuilder> content) throws Exception {
        return export(cut, content, null);
    }

    private static XWPFDocument export(DocxFallbackRuns.Cut cut, Consumer<PageFlowBuilder> content,
                                       DocumentHeaderFooter band) throws Exception {
        return new XWPFDocument(new ByteArrayInputStream(exportBytes(cut, content, band)));
    }

    private static byte[] exportBytes(DocxFallbackRuns.Cut cut, Consumer<PageFlowBuilder> content,
                                      DocumentHeaderFooter band) throws Exception {
        java.util.concurrent.atomic.AtomicReference<DocxExportReport> report =
                new java.util.concurrent.atomic.AtomicReference<>();
        Function<FontLibrary, DocxFallbackRuns.Cut> cutting = cut == null ? null : fonts -> cut;
        try (DocumentSession session = GraphCompose.document().pageSize(400, 600).margin(DocumentInsets.of(24))
                .registerFontFamily(chainedHelvetica())
                .create()) {
            if (band != null) {
                session.header(band);
            }
            session.pageFlow(content);
            byte[] docx = session.export(new DocxSemanticBackend(cutting, report::set));
            assertThat(report.get().notes()).as("the export had its layout")
                    .noneMatch(note -> note.subject().equals("measured geometry"));
            return docx;
        }
    }

    private static byte[] part(byte[] docx, String name) throws Exception {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(docx))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (entry.getName().equals(name)) {
                    return zip.readAllBytes();
                }
            }
        }
        return new byte[0];
    }
}
