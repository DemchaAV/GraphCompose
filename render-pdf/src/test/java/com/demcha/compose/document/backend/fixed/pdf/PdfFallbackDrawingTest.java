package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentLetterSpacing;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.document.table.DocumentTableColumn;
import com.demcha.compose.document.table.DocumentTableStyle;
import com.demcha.compose.document.table.DocumentTableTextAnchor;
import com.demcha.compose.engine.text.bidi.ArabicShaper;
import com.demcha.compose.font.DefaultFonts;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontName;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Pins how the PDF backend draws text a font fallback chain covers: every run in the
 * family that has its glyphs, so the page shows no {@code '?'} where a chain member draws
 * the character, and the drawn glyphs span exactly the width layout measured, in
 * paragraphs, highlight chips and table cells alike; a right-to-left run keeps its pieces
 * in visual order.
 */
class PdfFallbackDrawingTest {

    private static final String ARABIC = "العربية";
    private static final String KANA = "かな";
    private static final String MIXED = "Latin " + ARABIC + " " + KANA + " end";

    private static final DocumentTextStyle HELVETICA_12 =
            DocumentTextStyle.builder().fontName(FontName.HELVETICA).size(12).build();

    @Test
    void aMixedParagraphDrawsEachRunInTheFamilyThatHasItsGlyphs() throws Exception {
        Rendered rendered = render(page -> page.addParagraph(p -> p.text(MIXED).textStyle(HELVETICA_12)));

        assertThat(rendered.glyphs()).as("glyphs drawn").isNotEmpty();
        assertThat(rendered.glyphs()).noneSatisfy(glyph -> assertThat(glyph.unicode()).isEqualTo("?"));
        assertEachScriptInItsFamily(rendered.glyphs());
    }

    @Test
    void theDrawnGlyphsSpanTheWidthLayoutMeasured() throws Exception {
        Rendered rendered = render(page -> page.addParagraph(p -> p.text(MIXED).textStyle(HELVETICA_12)));

        double measured = rendered.firstLineWidth();
        assertThat(rendered.extent()).isCloseTo(measured, within(0.05));
    }

    @Test
    void aLineOfSeveralSpansEndsWhereLayoutMeasuredIt() throws Exception {
        // Layout measures a line of several spans word by word and space by space, then
        // joins the words of one style into one span; the spaces between the kana words
        // have to be drawn as wide as they were measured alone.
        Rendered rendered = render(page -> page.addParagraph(p -> p
                .textStyle(HELVETICA_12)
                .inlineText(KANA + " " + KANA + " " + KANA + " ", HELVETICA_12)
                .inlineText("end", DocumentTextStyle.builder().fontName(FontName.HELVETICA).size(12)
                        .decoration(DocumentTextDecoration.BOLD).build())));

        assertThat(rendered.glyphs()).anySatisfy(glyph -> assertThat(isKana(glyph.unicode())).isTrue());
        assertThat(rendered.extent()).isCloseTo(rendered.firstLineWidth(), within(0.05));
    }

    @Test
    void aChipOfSeveralWordsIsDrawnAsWideAsLayoutMeasuredIt() throws Exception {
        Rendered rendered = render(page -> page.addParagraph(p -> p
                .textStyle(HELVETICA_12)
                .inlineHighlight(KANA + " " + KANA + " " + ARABIC + " " + ARABIC, HELVETICA_12,
                        DocumentColor.rgb(255, 240, 150), 0, DocumentInsets.of(0))));

        assertThat(rendered.extent()).isCloseTo(rendered.firstLineWidth(), within(0.05));
    }

    @Test
    void trackedMixedTextIsDrawnAsWideAsLayoutMeasuredIt() throws Exception {
        DocumentTextStyle tracked = DocumentTextStyle.builder().fontName(FontName.HELVETICA).size(12)
                .letterSpacing(DocumentLetterSpacing.points(1.5)).build();
        Rendered rendered = render(page -> page.addParagraph(p -> p.text(MIXED).textStyle(tracked)));

        assertThat(rendered.glyphs()).noneSatisfy(glyph -> assertThat(glyph.unicode()).isEqualTo("?"));
        assertEachScriptInItsFamily(rendered.glyphs());
        // The line ends in Helvetica, drawn with Tc: the extractor's last glyph ends before
        // the spacing that follows it.
        assertThat(rendered.extent()).isCloseTo(rendered.firstLineWidth() - 1.5, within(0.05));
    }

    @Test
    void aTrackedRightAlignedTableCellEndsAtItsPaddingEdge() throws Exception {
        DocumentTextStyle tracked = DocumentTextStyle.builder().fontName(FontName.HELVETICA).size(12)
                .letterSpacing(DocumentLetterSpacing.points(1.5)).build();
        Rendered rendered = render(page -> page.addTable(table -> table
                .columns(DocumentTableColumn.fixed(400))
                .defaultCellStyle(DocumentTableStyle.builder()
                        .textStyle(tracked)
                        .padding(DocumentInsets.of(0))
                        .textAnchor(DocumentTableTextAnchor.CENTER_RIGHT)
                        .build())
                .row("Latin " + KANA + " " + KANA)));

        assertThat(rendered.glyphs()).anySatisfy(glyph -> assertThat(isKana(glyph.unicode())).isTrue());
        assertEachScriptInItsFamily(rendered.glyphs());
        // The kana piece is drawn with a letter-spaced face of Gothic A1, whose glyph widths
        // carry the spacing, so its last glyph reaches the edge the line was aligned to.
        // Drawn in the plain face with Tc, it would stop one spacing short of it.
        double right = rendered.glyphs().stream().mapToDouble(glyph -> glyph.x() + glyph.width()).max().orElseThrow();
        assertThat(right).isCloseTo(24 + 400, within(0.05));
    }

    @Test
    void withoutTheChainTheSameParagraphDrawsQuestionMarks() throws Exception {
        Rendered rendered = render(false, page -> page.addParagraph(p -> p.text(MIXED).textStyle(HELVETICA_12)));

        assertThat(rendered.glyphs()).anySatisfy(glyph -> assertThat(glyph.unicode()).isEqualTo("?"));
    }

    @Test
    void aRightToLeftRunKeepsItsPiecesInVisualOrder() throws Exception {
        // All of it resolves right to left: the katakana middle dot is a neutral between
        // two Arabic words, and only Gothic A1 draws it. One right-to-left run, three
        // pieces: the first word read is the rightmost one drawn.
        String first = "سلام";
        String second = "مرحبا";
        Rendered rendered = render(page -> page.addParagraph(p -> p.text(first + "・" + second).textStyle(HELVETICA_12)));

        List<Glyph> glyphs = rendered.glyphs();
        Glyph dot = glyphs.stream().filter(glyph -> glyph.font().contains("Gothic")).findFirst().orElseThrow();
        long rightOfDot = glyphs.stream()
                .filter(glyph -> glyph.font().contains("Amiri") && glyph.x() > dot.x())
                .count();
        long leftOfDot = glyphs.stream()
                .filter(glyph -> glyph.font().contains("Amiri") && glyph.x() < dot.x())
                .count();
        assertThat(rightOfDot).isEqualTo(ArabicShaper.shape(first).codePointCount(0, ArabicShaper.shape(first).length()));
        assertThat(leftOfDot).isEqualTo(ArabicShaper.shape(second).codePointCount(0, ArabicShaper.shape(second).length()));
        assertThat(rendered.extent()).isCloseTo(rendered.firstLineWidth(), within(0.05));
    }

    @Test
    void aHighlightChipDrawsEachRunInItsFamily() throws Exception {
        Rendered rendered = render(page -> page.addParagraph(p -> p
                .text("Chip: ")
                .textStyle(HELVETICA_12)
                .inlineHighlight(KANA + " Latin " + ARABIC, HELVETICA_12,
                        DocumentColor.rgb(255, 240, 150), 2, DocumentInsets.of(2))));

        assertThat(rendered.glyphs()).noneSatisfy(glyph -> assertThat(glyph.unicode()).isEqualTo("?"));
        assertEachScriptInItsFamily(rendered.glyphs());
        assertThat(rendered.glyphs()).anySatisfy(glyph -> assertThat(isKana(glyph.unicode())).isTrue());
    }

    @Test
    void aTableCellDrawsEachRunInItsFamily() throws Exception {
        Rendered rendered = render(page -> page.addTable(table -> table
                .columns(DocumentTableColumn.fixed(400))
                .defaultCellStyle(DocumentTableStyle.builder().textStyle(HELVETICA_12).build())
                .row(MIXED)));

        assertThat(rendered.glyphs()).as("glyphs drawn").isNotEmpty();
        assertThat(rendered.glyphs()).noneSatisfy(glyph -> assertThat(glyph.unicode()).isEqualTo("?"));
        assertEachScriptInItsFamily(rendered.glyphs());
        assertThat(rendered.glyphs()).anySatisfy(glyph -> assertThat(isArabic(glyph.unicode())).isTrue());
    }

    @Test
    void aRightAlignedTableCellPlacesTheLineByItsFallbackWidth() throws Exception {
        // The cell right-aligns its line by the line's drawn width: measured in one family,
        // the kana would be two '?' wide and the line would end short of the padding edge.
        Rendered rendered = render(page -> page.addTable(table -> table
                .columns(DocumentTableColumn.fixed(400))
                .defaultCellStyle(DocumentTableStyle.builder()
                        .textStyle(HELVETICA_12)
                        .padding(DocumentInsets.of(0))
                        .textAnchor(DocumentTableTextAnchor.CENTER_RIGHT)
                        .build())
                .row("Latin " + KANA)));

        double right = rendered.glyphs().stream().mapToDouble(glyph -> glyph.x() + glyph.width()).max().orElseThrow();
        assertThat(right).isCloseTo(24 + 400, within(0.05));
    }

    private static void assertEachScriptInItsFamily(List<Glyph> glyphs) {
        for (Glyph glyph : glyphs) {
            if (glyph.unicode().codePoints().allMatch(Character::isLetter)
                    && glyph.unicode().codePoints().allMatch(cp -> cp < 0x80)) {
                assertThat(glyph.font()).as("Latin '%s'", glyph.unicode()).contains("Helvetica");
            } else if (isKana(glyph.unicode())) {
                assertThat(glyph.font()).as("kana '%s'", glyph.unicode()).contains("Gothic");
            } else if (isArabic(glyph.unicode())) {
                assertThat(glyph.font()).as("Arabic '%s'", glyph.unicode()).contains("Amiri");
            }
        }
    }

    private static boolean isKana(String text) {
        return !text.isEmpty() && text.codePoints().allMatch(cp -> cp >= 0x3040 && cp <= 0x30FF);
    }

    private static boolean isArabic(String text) {
        return !text.isEmpty() && text.codePoints().allMatch(cp ->
                (cp >= 0x0600 && cp <= 0x06FF) || (cp >= 0xFB50 && cp <= 0xFDFF) || (cp >= 0xFE70 && cp <= 0xFEFF));
    }

    private static Rendered render(Consumer<PageFlowBuilder> content) throws IOException {
        return render(true, content);
    }

    private static Rendered render(boolean chained, Consumer<PageFlowBuilder> content) throws IOException {
        GraphCompose.DocumentBuilder builder = GraphCompose.document().pageSize(600, 400).margin(DocumentInsets.of(24));
        if (chained) {
            builder.registerFontFamily(helveticaFallingBackTo(FontName.AMIRI, FontName.GOTHIC_A1));
        }
        byte[] pdf;
        double firstLineWidth = Double.NaN;
        try (DocumentSession session = builder.create()) {
            session.pageFlow(content);
            for (PlacedFragment fragment : session.layoutGraph().fragments()) {
                if (fragment.payload() instanceof ParagraphFragmentPayload paragraph && Double.isNaN(firstLineWidth)) {
                    firstLineWidth = paragraph.lines().get(0).width();
                }
            }
            pdf = session.toPdfBytes();
        }
        List<Glyph> glyphs = new ArrayList<>();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper() {
                @Override
                protected void processTextPosition(TextPosition position) {
                    String name = position.getFont().getName();
                    glyphs.add(new Glyph(position.getUnicode(),
                            name.contains("+") ? name.substring(name.indexOf('+') + 1) : name,
                            position.getXDirAdj(), position.getWidthDirAdj()));
                }
            };
            stripper.getText(document);
        }
        return new Rendered(List.copyOf(glyphs), firstLineWidth);
    }

    private static FontFamilyDefinition helveticaFallingBackTo(FontName... chain) {
        return DefaultFonts.standardFamilies().stream()
                .filter(definition -> definition.name().equals(FontName.HELVETICA))
                .findFirst()
                .orElseThrow()
                .withFallbacks(List.of(chain));
    }

    private record Glyph(String unicode, String font, double x, double width) {
    }

    private record Rendered(List<Glyph> glyphs, double firstLineWidth) {

        /** From the left edge of the leftmost glyph to the right edge of the rightmost. */
        double extent() {
            double left = glyphs.stream().mapToDouble(Glyph::x).min().orElseThrow();
            double right = glyphs.stream().mapToDouble(glyph -> glyph.x() + glyph.width()).max().orElseThrow();
            return right - left;
        }
    }
}
