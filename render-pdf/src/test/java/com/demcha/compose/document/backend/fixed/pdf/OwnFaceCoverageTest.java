package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.engine.text.bidi.ArabicShaper;
import com.demcha.compose.font.DefaultFonts;
import com.demcha.compose.font.FontFace;
import com.demcha.compose.font.FontFallbackResolver;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontFallbackResolver.Segment;
import com.demcha.compose.font.FontLibrary;
import com.demcha.compose.font.FontName;
import com.demcha.compose.font.GlyphCoverage;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins that the own-face shortcut never contradicts the resolver: whenever it says a
 * text's own face draws all of it, the resolver cuts that text into one run in that
 * family. A {@code false} only sends the text to the resolver. The coverage is asked once
 * per face and character.
 */
class OwnFaceCoverageTest {

    private static final String ZWJ = String.valueOf((char) 0x200D);
    private static final String RLM = String.valueOf((char) 0x200F);
    private static final String VS16 = String.valueOf((char) 0xFE0F);
    private static final String KEYCAP = String.valueOf((char) 0x20E3);
    private static final String HEART = String.valueOf((char) 0x2764);

    private static final List<String> TEXTS = List.of(
            "Plain Latin text, café — and digits 0123",
            "Latin " + ArabicShaper.shape("العربية") + " end",
            "kana かな",
            "  leading spaces and a tab\tand a line break\n",
            "zero" + ZWJ + "width joiner and a mark" + RLM,
            "keycap 1" + VS16 + KEYCAP + " and heart " + HEART + VS16,
            "emoji 😀 outside the BMP",
            "ж",
            " ");

    @Test
    void whenTheOwnFaceDrawsAllTheResolverCutsOneRunInTheFamily() {
        FontLibrary library = PdfFontLibraryFactory.measurementLibrary(List.of(helveticaFallingBackTo(
                FontName.AMIRI, FontName.GOTHIC_A1, FontName.ANDIKA)));
        PdfGlyphCoverage coverage = new PdfGlyphCoverage(library);
        FontFallbackResolver resolver = library.fallbackResolver(coverage);
        OwnFaceCoverage ownFace = new OwnFaceCoverage(coverage);

        for (FontFace face : FontFace.values()) {
            for (String text : TEXTS) {
                List<Segment> runs = resolver.split(FontName.HELVETICA, face, text);
                boolean oneOwnRun = runs.size() == 1 && runs.get(0).family().equals(FontName.HELVETICA);
                boolean drawsAll = ownFace.drawsAll(FontName.HELVETICA, face, text);
                if (drawsAll) {
                    assertThat(oneOwnRun).as("%s in %s", text, face).isTrue();
                }
                if (text.codePoints().anyMatch(Character::isSupplementaryCodePoint)) {
                    assertThat(drawsAll).as(text).isFalse();
                }
            }
        }
        assertThat(ownFace.drawsAll(FontName.HELVETICA, FontFace.REGULAR, TEXTS.get(0))).isTrue();
        assertThat(ownFace.drawsAll(FontName.HELVETICA, FontFace.BOLD_ITALIC, TEXTS.get(0))).isTrue();
        assertThat(ownFace.drawsAll(FontName.HELVETICA, FontFace.REGULAR, "zero" + ZWJ + "width joiner")).isTrue();
        assertThat(ownFace.drawsAll(FontName.HELVETICA, FontFace.REGULAR, TEXTS.get(1))).isFalse();
        assertThat(ownFace.drawsAll(FontName.HELVETICA, FontFace.REGULAR, "a\tb"))
                .as("a character no family draws is left to the resolver, which keeps it in the own family")
                .isFalse();
        assertThat(ownFace.drawsAll(FontName.DEFAULT, FontFace.REGULAR, TEXTS.get(2)))
                .as("DEFAULT is asked as HELVETICA")
                .isFalse();
    }

    @Test
    void eachFaceAndCharacterIsAskedOnce() {
        AtomicInteger asked = new AtomicInteger();
        GlyphCoverage latinOnly = (family, face, codePoint) -> {
            asked.incrementAndGet();
            return codePoint < 0x80;
        };
        OwnFaceCoverage ownFace = new OwnFaceCoverage(latinOnly);

        assertThat(ownFace.drawsAll(FontName.HELVETICA, FontFace.REGULAR, "abba")).isTrue();
        assertThat(asked).hasValue(2);
        assertThat(ownFace.drawsAll(FontName.HELVETICA, FontFace.REGULAR, "abba ж")).isFalse();
        assertThat(ownFace.drawsAll(FontName.HELVETICA, FontFace.REGULAR, "abba ж")).isFalse();
        assertThat(asked).as("a, b, space, ж — each once").hasValue(4);
        assertThat(ownFace.drawsAll(FontName.HELVETICA, FontFace.BOLD, "a")).isTrue();
        assertThat(asked).as("another face asks again").hasValue(5);
    }

    private static FontFamilyDefinition helveticaFallingBackTo(FontName... chain) {
        return DefaultFonts.standardFamilies().stream()
                .filter(definition -> definition.name().equals(FontName.HELVETICA))
                .findFirst()
                .orElseThrow()
                .withFallbacks(List.of(chain));
    }
}
