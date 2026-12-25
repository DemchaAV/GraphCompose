package com.demcha.compose.document.backend.fixed.pdf;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.MultiSectionDocument;
import com.demcha.compose.document.backend.fixed.pdf.options.PdfHeaderFooterOptions;
import com.demcha.compose.document.output.DocumentHeaderFooter;
import com.demcha.compose.document.output.DocumentHeaderFooterZone;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.engine.components.content.header_footer.HeaderFooterConfig;
import com.demcha.compose.engine.render.pdf.helpers.PdfHeaderFooterRenderer;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontName;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TTFSubsetter;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static com.demcha.compose.document.backend.fixed.pdf.LetterSpacedPdf.text;
import static com.demcha.compose.document.style.DocumentTextDecoration.BOLD;
import static com.demcha.compose.document.style.DocumentTextDecoration.DEFAULT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Pins how a header or footer draws the two characters that are about line breaks: a soft hyphen
 * is not shown, since the line never breaks, and a no-break space is an ordinary space on the page.
 *
 * <p>What a slot shows is read glyph by glyph, by what the font in the file says each stands for,
 * and its place is held against widths PDFBox gives for the font on its own.</p>
 */
class PdfHeaderFooterCharactersTest {

    private static final String SHY = Character.toString(0x00AD);
    private static final String NBSP = Character.toString(0x00A0);
    private static final String LATO = "fonts/google/lato/Lato-Regular.ttf";

    private static final float PAGE_WIDTH = 500;
    private static final float PAGE_HEIGHT = 300;
    private static final float LEFT = 40;
    private static final float RIGHT = 70;
    private static final float ZONE_HEIGHT = 30;
    private static final float SIZE = 11;

    @TempDir
    Path directory;

    @ParameterizedTest
    @CsvSource({"Lato,HEADER", "Lato,FOOTER", "Helvetica,HEADER", "Helvetica,FOOTER"})
    void everySlotShowsNoSoftHyphenAndAnOrdinarySpaceAtTheWidthOfWhatItShows(
            String face, DocumentHeaderFooterZone zone) throws Exception {
        byte[] pdf = render(zone, slots(face)
                .leftText("co" + SHY + "op" + NBSP + "left")
                .centerText("e-mail" + SHY + NBSP + "cen" + SHY + "tre")
                .rightText("two" + NBSP + "wo" + SHY + "rds").build());

        List<Glyph> line = line(pdf, zone);
        assertThat(read(line)).isEqualTo("coop left" + "e-mail centre" + "two words");
        assertThat(text(pdf)).contains("coop left", "e-mail centre", "two words").doesNotContain(SHY, NBSP);

        try (PDDocument scratch = new PDDocument()) {
            PDFont font = font(scratch, face);
            double centre = LEFT + (PAGE_WIDTH - LEFT - RIGHT - width(font, "e-mail centre")) / 2;
            double right = PAGE_WIDTH - RIGHT - width(font, "two words");
            assertPlaced(line.subList(0, 9), font, "coop left", LEFT);
            assertPlaced(line.subList(9, 22), font, "e-mail centre", centre);
            assertPlaced(line.subList(22, 31), font, "two words", right);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"Lato", "Helvetica"})
    void aSlotWiderThanThePageStaysOneLine(String face) throws Exception {
        String typed = ("no" + NBSP + "break" + SHY + "able text ").repeat(30).trim();
        String shown = "no breakable text ".repeat(30).trim();

        byte[] pdf = render(DocumentHeaderFooterZone.HEADER, slots(face).leftText(typed).build());

        List<Glyph> line = line(pdf, DocumentHeaderFooterZone.HEADER);
        assertThat(read(line)).describedAs("the whole text on one baseline").isEqualTo(shown);
        assertThat(line.get(0).x()).isCloseTo(LEFT, within(0.01));
        assertThat(line.get(line.size() - 1).x()).describedAs("the premise: wider than the page")
                .isGreaterThan(PAGE_WIDTH);
    }

    @Test
    void aFontWithoutTheTwoCharactersDrawsNoQuestionMarkAndDoesNotWarn() throws Exception {
        FontFamilyDefinition without = FontFamilyDefinition.files("Without", latoWithLettersAndSpaceOnly()).build();
        Logger logger = (Logger) LoggerFactory.getLogger("com.demcha.compose.engine.render.pdf.glyph-fallback");
        Level before = logger.getLevel();
        boolean additive = logger.isAdditive();
        ListAppender<ILoggingEvent> warnings = new ListAppender<>();
        warnings.start();
        logger.setLevel(Level.WARN);
        logger.setAdditive(false);
        logger.addAppender(warnings);
        try {
            byte[] both = render(DocumentHeaderFooterZone.HEADER, slots("Without")
                    .leftText("co" + SHY + "op" + NBSP + "left")
                    .centerText("cen" + SHY + "tre" + NBSP + "part")
                    .rightText("the" + NBSP + "ri" + SHY + "ght").build(), without);

            assertThat(read(line(both, DocumentHeaderFooterZone.HEADER)))
                    .isEqualTo("coop left" + "centre part" + "the right");
            assertThat(warnings.list).extracting(ILoggingEvent::getFormattedMessage).isEmpty();

            byte[] other = render(DocumentHeaderFooterZone.HEADER, slots("Without").leftText("e-mail").build(), without);
            assertThat(read(line(other, DocumentHeaderFooterZone.HEADER)))
                    .describedAs("the premise: what this font lacks is replaced").isEqualTo("e?mail");
            assertThat(warnings.list).describedAs("the premise: and warned about").hasSize(1);
        } finally {
            logger.detachAppender(warnings);
            logger.setAdditive(additive);
            logger.setLevel(before);
        }
    }

    @Test
    void aPrivateUseCharacterOfAnIconFontIsStillDrawn() throws Exception {
        String branch = Character.toString(0xE0A0);

        byte[] pdf = render(DocumentHeaderFooterZone.FOOTER,
                slots("JetBrains Mono").rightText(branch + NBSP + "ma" + SHY + "in").build());

        assertThat(read(line(pdf, DocumentHeaderFooterZone.FOOTER))).isEqualTo(branch + " main");
    }

    @Test
    void otherControlCharactersAreTreatedAsBefore() throws Exception {
        String directionMarks = Character.toString(0x200E) + Character.toString(0x200F);
        String joiners = Character.toString(0x200C) + Character.toString(0x200D);
        String zeroWidthSpace = Character.toString(0x200B);
        String narrowNoBreakSpace = Character.toString(0x202F);

        byte[] pdf = render(DocumentHeaderFooterZone.HEADER, slots("Helvetica")
                .leftText("a" + directionMarks + "b" + joiners + "c\nd\te" + zeroWidthSpace + "f"
                          + narrowNoBreakSpace + "g").build());

        assertThat(read(line(pdf, DocumentHeaderFooterZone.HEADER))).isEqualTo("abcd?e?f?g");
    }

    @Test
    void tokensBesideTheTwoCharactersAreResolved() throws Exception {
        byte[] pdf = render(DocumentHeaderFooterZone.FOOTER, slots("Lato")
                .leftText("Page" + NBSP + "{page}" + NBSP + "of" + NBSP + "{pages}" + SHY)
                .rightText(SHY + "{page}" + SHY + "/" + SHY + "{pages}").build());

        assertThat(read(line(pdf, DocumentHeaderFooterZone.FOOTER))).isEqualTo("Page 1 of 1" + "1/1");
    }

    @Test
    void aSlotOfSoftHyphensOnlyDrawsNothing() throws Exception {
        byte[] pdf = render(DocumentHeaderFooterZone.HEADER, slots("Lato")
                .leftText(SHY).centerText(SHY + SHY).rightText("right").build());

        assertThat(read(line(pdf, DocumentHeaderFooterZone.HEADER))).isEqualTo("right");
        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(LetterSpacedPdf.shownRuns(document.getPage(0)))
                    .describedAs("text drawn: the body and the right slot").hasSize(2);
        }
    }

    @Test
    void whatWasTypedIsKeptInTheModelAndInTheConfiguration() throws Exception {
        String left = "co" + SHY + "op";
        String centre = "two" + NBSP + "words";
        String right = SHY + NBSP + "{page}";
        DocumentHeaderFooter typed = slots("Lato").leftText(left).centerText(centre).rightText(right).build();
        PdfHeaderFooterOptions options = PdfOutputOptionsTranslator.toPdf(typed);
        HeaderFooterConfig configuration = PdfOptionsAdapter.toEngine(options);

        render(DocumentHeaderFooterZone.HEADER, typed);
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            PdfHeaderFooterRenderer.apply(document, List.of(configuration), null, LEFT, RIGHT);
            assertThat(new PDFTextStripper().getText(document)).describedAs("the premise: it was drawn")
                    .contains("coop");
        }

        assertThat(List.of(typed.getLeftText(), typed.getCenterText(), typed.getRightText()))
                .containsExactly(left, centre, right);
        assertThat(List.of(options.getLeftText(), options.getCenterText(), options.getRightText()))
                .containsExactly(left, centre, right);
        assertThat(List.of(configuration.getLeftText(), configuration.getCenterText(), configuration.getRightText()))
                .containsExactly(left, centre, right);
    }

    /**
     * PDFBox records one character for each glyph of a font, the one drawn first, and Lato draws
     * a soft hyphen with the glyph of {@code -} and a no-break space with that of the space. So a
     * header could decide what the text of a later section copies as.
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aHeaderDoesNotChangeWhatAnotherSectionOfTheSameFontFileCopiesAs(boolean headerFirst) throws Exception {
        Path file = directory.resolve("face.ttf");
        try (InputStream in = resource(LATO)) {
            Files.write(file, in.readAllBytes());
        }
        DocumentSession withHeader = section(file, DEFAULT, "first");
        withHeader.header(DocumentHeaderFooter.builder().fontName(FontName.of("One"))
                .leftText("co" + SHY + "op" + NBSP + "house").build());
        DocumentSession bold = section(file, BOLD, "e-mail in two words");

        try (MultiSectionDocument document = GraphCompose.documents()
                .section(headerFirst ? withHeader : bold)
                .section(headerFirst ? bold : withHeader)
                .create()) {
            byte[] pdf = document.toPdfBytes();

            assertThat(glyphs(pdf).stream().map(Glyph::font).distinct())
                    .describedAs("the premise: one font of the file draws both sections").hasSize(1);
            assertThat(read(glyphs(pdf))).contains("coop house", "e-mail in two words").doesNotContain(SHY, NBSP);
        }
    }

    private static DocumentSession section(Path file, DocumentTextDecoration style, String body) {
        DocumentSession session = GraphCompose.document().pageSize(300, 200).margin(DocumentInsets.of(40))
                .registerFontFamily(FontFamilyDefinition.files("One", file).build()).create();
        session.pageFlow(page -> page.addParagraph(p -> p.text(body).textStyle(DocumentTextStyle.builder()
                .fontName(FontName.of("One")).decoration(style).size(12).build())));
        return session;
    }

    private static DocumentHeaderFooter.DocumentHeaderFooterBuilder slots(String face) {
        return DocumentHeaderFooter.builder().fontName(FontName.of(face)).fontSize(SIZE).height(ZONE_HEIGHT);
    }

    /**
     * A copy of Lato that holds the small letters, the space and {@code ?}, and nothing else. The engine
     * remembers by a font's name what it can draw and has warned about, so each copy has its own name.
     */
    private Path latoWithLettersAndSpaceOnly() throws IOException {
        Path file = directory.resolve("letters.ttf");
        try (InputStream in = resource(LATO); OutputStream out = Files.newOutputStream(file)) {
            TTFSubsetter subset = new TTFSubsetter(
                    new TTFParser().parse(new RandomAccessReadBuffer(in.readAllBytes())));
            " ?abcdefghijklmnopqrstuvwxyz".chars().forEach(subset::add);
            subset.setPrefix("Letters" + System.nanoTime());
            subset.writeToStream(out);
        }
        return file;
    }

    private static byte[] render(DocumentHeaderFooterZone zone, DocumentHeaderFooter slots,
                                 FontFamilyDefinition... families) throws Exception {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(PAGE_WIDTH, PAGE_HEIGHT)
                .margin(new DocumentInsets(50, RIGHT, 50, LEFT))
                .create()) {
            for (FontFamilyDefinition family : families) {
                session.registerFontFamily(family);
            }
            if (zone == DocumentHeaderFooterZone.HEADER) {
                session.header(slots);
            } else {
                session.footer(slots);
            }
            session.pageFlow(page -> page.addParagraph("Body"));
            return session.toPdfBytes();
        }
    }

    /** One drawn glyph: what it stands for in its font, that font's object in the file, and where it starts. */
    private record Glyph(String character, COSDictionary font, double x, double y) {
    }

    /** Every glyph of the document, in the order it was drawn. */
    private static List<Glyph> glyphs(byte[] pdf) throws IOException {
        List<Glyph> glyphs = new ArrayList<>();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            new PDFTextStripper() {
                @Override
                protected void processTextPosition(TextPosition position) {
                    glyphs.add(new Glyph(position.getUnicode(), position.getFont().getCOSObject(),
                            position.getXDirAdj(), position.getYDirAdj()));
                }
            }.getText(document);
        }
        return glyphs;
    }

    /** The glyphs that stand on the baseline of the header or footer. */
    private static List<Glyph> line(byte[] pdf, DocumentHeaderFooterZone zone) throws IOException {
        double baseline = zone == DocumentHeaderFooterZone.HEADER
                ? ZONE_HEIGHT - SIZE / 2
                : PAGE_HEIGHT - ZONE_HEIGHT + SIZE;
        return glyphs(pdf).stream().filter(glyph -> Math.abs(glyph.y() - baseline) < 0.01).toList();
    }

    private static String read(List<Glyph> glyphs) {
        return glyphs.stream().map(Glyph::character).collect(Collectors.joining());
    }

    private static void assertPlaced(List<Glyph> glyphs, PDFont font, String shown, double start) throws IOException {
        for (int i = 0; i < shown.length(); i++) {
            assertThat(glyphs.get(i).x()).describedAs("%s: glyph %d", shown, i)
                    .isCloseTo(start + width(font, shown.substring(0, i)), within(0.05));
        }
    }

    private static double width(PDFont font, String text) throws IOException {
        return font.getStringWidth(text) / 1000 * SIZE;
    }

    private static PDFont font(PDDocument scratch, String face) throws IOException {
        if (face.equals("Helvetica")) {
            return new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        }
        try (InputStream in = resource(LATO)) {
            TrueTypeFont program = new TTFParser().parse(new RandomAccessReadBuffer(in.readAllBytes()));
            program.setEnableGsub(false);
            return PDType0Font.load(scratch, program, true);
        }
    }

    private static InputStream resource(String name) {
        InputStream in = PdfHeaderFooterCharactersTest.class.getClassLoader().getResourceAsStream(name);
        assertThat(in).describedAs(name).isNotNull();
        return in;
    }
}
