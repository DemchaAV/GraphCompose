package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.MultiSectionDocument;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.node.TextDirection;
import com.demcha.compose.document.output.DocumentHeaderFooter;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentLetterSpacing;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontName;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSDocument;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObjectKey;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import static com.demcha.compose.document.backend.fixed.pdf.LetterSpacedPdf.text;
import static com.demcha.compose.document.style.DocumentTextDecoration.BOLD;
import static com.demcha.compose.document.style.DocumentTextDecoration.BOLD_ITALIC;
import static com.demcha.compose.document.style.DocumentTextDecoration.DEFAULT;
import static com.demcha.compose.document.style.DocumentTextDecoration.ITALIC;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins that a font file is embedded once in a PDF, whatever styles and families draw with it,
 * and that the text is placed and reads as it does with a font for each of them.
 *
 * <p>The comparison is a second render of the same document in which every style has a copy of
 * the file under a path of its own. Those are different files, so each is embedded by itself.</p>
 */
class PdfOneFontPerFileTest {

    private static final String LATO = "fonts/google/lato/Lato-Regular.ttf";
    private static final String AMIRI = "fonts/google/amiri/Amiri-Regular.ttf";
    private static final String GEORGIAN = "fonts/google/notosansgeorgian/NotoSansGeorgian-Regular.ttf";
    private static final String ARMENIAN = "fonts/google/notosansarmenian/NotoSansArmenian-Regular.ttf";

    /** U+2010, which Lato draws with the glyph of the ordinary hyphen-minus. */
    private static final String HYPHEN = Character.toString(0x2010);

    @TempDir
    Path directory;

    private int copies;

    @Test
    void aFamilyWithOneFileIsEmbeddedOnceForItsFourStyles() throws Exception {
        Consumer<PageFlowBuilder> body = page -> {
            for (DocumentTextDecoration style : List.of(DEFAULT, BOLD, ITALIC, BOLD_ITALIC)) {
                paragraph(page, "One", style, 0, "Drawn as " + style);
            }
        };

        byte[] shared = render(body, oneFile("One", copy(LATO)));
        byte[] separate = render(body, filePerStyle("One", LATO));

        assertThat(embedded(shared)).isEqualTo(new Embedded(1, 1));
        assertThat(embedded(separate)).isEqualTo(new Embedded(4, 4));
        assertSamePage(shared, separate);
    }

    @Test
    void twoFamiliesOnOneFileAreEmbeddedOnceAndTwoFilesTwice() throws Exception {
        Consumer<PageFlowBuilder> body = page -> {
            paragraph(page, "One", DEFAULT, 0, "First family");
            paragraph(page, "Two", DEFAULT, 0, "Second family");
        };
        Path file = copy(LATO);

        assertThat(embedded(render(body, oneFile("One", file), oneFile("Two", file))))
                .isEqualTo(new Embedded(1, 1));
        assertThat(embedded(render(body, oneFile("One", file), oneFile("Two", copy(LATO)))))
                .describedAs("two copies of one file").isEqualTo(new Embedded(2, 2));
        assertThat(embedded(render(body, oneFile("One", file), oneFile("Two", copy(GEORGIAN)))))
                .describedAs("two different files").isEqualTo(new Embedded(2, 2));
    }

    @Test
    void aDocumentOfSeveralSectionsWithHeadersAndFootersEmbedsAFileOnce() throws Exception {
        Path file = copy(LATO);
        try (MultiSectionDocument document = GraphCompose.documents()
                .section(section(file, "One", DEFAULT))
                .section(section(file, "Two", BOLD))
                .create()) {
            byte[] pdf = document.toPdfBytes();

            assertThat(embedded(pdf)).isEqualTo(new Embedded(1, 1));
            assertThat(text(pdf)).contains("Header One", "Body One", "Footer One",
                    "Header Two", "Body Two", "Footer Two");
        }
    }

    @Test
    void letterSpacedTextOfTwoStylesIsPlacedAndReadAsWithAFontForEach() throws Exception {
        Consumer<PageFlowBuilder> body = page -> {
            for (DocumentTextDecoration style : List.of(DEFAULT, BOLD)) {
                for (double spacing : new double[]{0, 1, 2.5}) {
                    paragraph(page, "One", style, spacing, "SPACED " + spacing + " " + style);
                }
            }
        };

        byte[] shared = render(body, oneFile("One", copy(LATO)));
        byte[] separate = render(body, filePerStyle("One", LATO));

        // One font as it is and one for each of the two spacings, all over one program.
        assertThat(embedded(shared)).isEqualTo(new Embedded(1, 3));
        assertThat(embedded(separate)).isEqualTo(new Embedded(2, 6));
        assertSamePage(shared, separate);
    }

    @Test
    void reorderedTextOfTwoStylesStillCopiesAsTheLettersWritten() throws Exception {
        String regular = "مرحبا بالعالم";
        String bold = "شحنة سريعة";
        Consumer<PageFlowBuilder> body = page -> {
            page.addParagraph(p -> p.text(regular)
                    .direction(TextDirection.RTL).textStyle(style("One", DEFAULT, 0)));
            page.addParagraph(p -> p.text(bold)
                    .direction(TextDirection.RTL).textStyle(style("One", BOLD, 0)));
        };

        byte[] shared = render(body, oneFile("One", copy(AMIRI)));
        byte[] separate = render(body, filePerStyle("One", AMIRI));

        assertThat(embedded(shared)).isEqualTo(new Embedded(1, 1));
        assertThat(embedded(separate)).isEqualTo(new Embedded(2, 2));
        assertSamePage(shared, separate);
        assertThat(text(shared).lines()).containsExactly(regular, bold);
        // What each glyph stands for in the font itself, which ActualText does not cover up.
        assertThat(DrawnGlyphs.matching(shared, character -> character >= 0xFE70 && character <= 0xFEFC))
                .describedAs("glyphs that copy as a joined form instead of a letter").isEmpty();
        assertThat(DrawnGlyphs.readLeftToRight(shared)).isEqualTo(DrawnGlyphs.readLeftToRight(separate));
    }

    @Test
    void aFallbackFamilyIsChosenAsBeforeAndSharesTheFontOfItsFile() throws Exception {
        String georgian = "გამარჯობა";
        Consumer<PageFlowBuilder> body = page -> {
            paragraph(page, "Main", DEFAULT, 0, "Latin " + georgian);
            paragraph(page, "Main", BOLD, 0, "Bold " + georgian);
            paragraph(page, "Direct", DEFAULT, 0, georgian);
        };
        Path file = copy(GEORGIAN);

        // The chain asks Armenian first, which has none of these letters.
        byte[] shared = render(body,
                chained(oneFile("Main", copy(LATO))), oneFile("Armenian", copy(ARMENIAN)),
                oneFile("Georgian", file), oneFile("Direct", file));
        byte[] separate = render(body,
                chained(filePerStyle("Main", LATO)), filePerStyle("Armenian", ARMENIAN),
                filePerStyle("Georgian", GEORGIAN), filePerStyle("Direct", GEORGIAN));

        assertThat(embedded(shared)).isEqualTo(new Embedded(2, 2));
        assertThat(embedded(separate)).isEqualTo(new Embedded(5, 5));
        assertSamePage(shared, separate);
        assertThat(glyphs(shared)).filteredOn(glyph -> glyph.character().equals("გ"))
                .hasSize(3).allSatisfy(glyph -> assertThat(glyph.font()).startsWith("NotoSansGeorgian"));
    }

    /**
     * The one visible consequence of the shared font. PDFBox records one character for each
     * glyph of a font, so when two styles write two characters that the file draws with one
     * glyph, both copy as the character drawn first. Within one style it already was so.
     */
    @Test
    void twoCharactersOnOneGlyphCopyAsTheFirstDrawnAcrossTheStylesOfOneFile() throws Exception {
        Consumer<PageFlowBuilder> body = page -> {
            paragraph(page, "One", DEFAULT, 0, "x" + HYPHEN + "ray");
            paragraph(page, "One", BOLD, 0, "e-mail");
        };

        assertThat(text(render(body, oneFile("One", copy(LATO)))).lines())
                .describedAs("one file").containsExactly("x" + HYPHEN + "ray", "e" + HYPHEN + "mail");
        assertThat(text(render(body, filePerStyle("One", LATO))).lines())
                .describedAs("a file for each style").containsExactly("x" + HYPHEN + "ray", "e-mail");
    }

    private static DocumentSession section(Path file, String family, DocumentTextDecoration style) {
        DocumentSession session = GraphCompose.document().pageSize(300, 200).margin(DocumentInsets.of(40))
                .registerFontFamily(oneFile(family, file)).create();
        FontName name = FontName.of(family);
        session.header(DocumentHeaderFooter.builder().leftText("Header " + family).fontName(name).build());
        session.footer(DocumentHeaderFooter.builder().leftText("Footer " + family).fontName(name).build());
        session.pageFlow(page -> paragraph(page, family, style, 0, "Body " + family));
        return session;
    }

    private static void paragraph(PageFlowBuilder page, String family, DocumentTextDecoration style,
                                  double spacing, String text) {
        page.addParagraph(p -> p.text(text).textStyle(style(family, style, spacing)));
    }

    private static DocumentTextStyle style(String family, DocumentTextDecoration style, double spacing) {
        return DocumentTextStyle.builder().fontName(FontName.of(family)).decoration(style).size(12)
                .letterSpacing(DocumentLetterSpacing.points(spacing)).build();
    }

    private static byte[] render(Consumer<PageFlowBuilder> body, FontFamilyDefinition... families)
            throws Exception {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(400, 400)
                .margin(DocumentInsets.of(30))
                .create()) {
            for (FontFamilyDefinition family : families) {
                session.registerFontFamily(family);
            }
            session.pageFlow(body);
            return session.toPdfBytes();
        }
    }

    private static FontFamilyDefinition oneFile(String name, Path file) {
        return FontFamilyDefinition.files(name, file).build();
    }

    /** A family that looks like one with a single file, but has a copy of it for each style. */
    private FontFamilyDefinition filePerStyle(String name, String resource) throws IOException {
        return FontFamilyDefinition.files(name, copy(resource))
                .boldPath(copy(resource))
                .italicPath(copy(resource))
                .boldItalicPath(copy(resource))
                .build();
    }

    private static FontFamilyDefinition chained(FontFamilyDefinition family) {
        return family.withFallbacks(List.of(FontName.of("Armenian"), FontName.of("Georgian")));
    }

    private Path copy(String resource) throws IOException {
        try (InputStream in = PdfOneFontPerFileTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).describedAs(resource).isNotNull();
            return Files.write(directory.resolve("face-" + copies++ + ".ttf"), in.readAllBytes());
        }
    }

    /** What a saved file holds: embedded font programs, and the font objects that draw with them. */
    private record Embedded(int programs, int fonts) {
    }

    private static Embedded embedded(byte[] pdf) throws IOException {
        Set<COSBase> programs = Collections.newSetFromMap(new IdentityHashMap<>());
        int fonts = 0;
        try (PDDocument document = Loader.loadPDF(pdf)) {
            COSDocument file = document.getDocument();
            for (COSObjectKey key : file.getXrefTable().keySet()) {
                if (file.getObjectFromPool(key).getObject() instanceof COSDictionary font
                        && COSName.TYPE0.equals(font.getCOSName(COSName.SUBTYPE))) {
                    fonts++;
                    COSDictionary descendant =
                            (COSDictionary) font.getCOSArray(COSName.DESCENDANT_FONTS).getObject(0);
                    programs.add(descendant.getCOSDictionary(COSName.FONT_DESC).getCOSStream(COSName.FONT_FILE2));
                }
            }
        }
        return new Embedded(programs.size(), fonts);
    }

    /** One glyph as it is read back: its character, the face that drew it, and its box. */
    private record Glyph(String character, String font, float x, float y, float width) {
    }

    private static List<Glyph> glyphs(byte[] pdf) throws IOException {
        List<Glyph> glyphs = new ArrayList<>();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            new PDFTextStripper() {
                @Override
                protected void processTextPosition(TextPosition position) {
                    String font = position.getFont().getName();
                    glyphs.add(new Glyph(position.getUnicode(), font.substring(font.indexOf('+') + 1),
                            position.getXDirAdj(), position.getYDirAdj(), position.getWidthDirAdj()));
                    super.processTextPosition(position);
                }
            }.getText(document);
        }
        return glyphs;
    }

    private static void assertSamePage(byte[] shared, byte[] separate) throws IOException {
        assertThat(glyphs(shared)).isNotEmpty().isEqualTo(glyphs(separate));
        assertThat(DrawnPen.placements(shared)).isEqualTo(DrawnPen.placements(separate));
        assertThat(text(shared)).isEqualTo(text(separate));
    }
}
