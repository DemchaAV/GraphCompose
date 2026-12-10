# Font fallback: a chain of families for what one family cannot draw

A family draws the characters its faces carry. Without help, a character outside
them is drawn as `?` in a PDF (see [font coverage](../font-coverage.md)), so a
paragraph mixing Latin, Arabic and Korean needed one font that carries all three.

A **fallback chain** names the families tried, in order, for a character the
family cannot draw. The layout measures each stretch of text in the family that
draws it, and the PDF and DOCX outputs draw it in that family.

> **Experimental (`@Beta`) in 2.6.0.** `FontFamilyDefinition.fallbacks()`,
> `FontFamilyDefinition.withFallbacks(...)`, `FontFamilyDefinition.Builder.fallback(...)`,
> the `FontLibrary` members that carry the chain to measurement, and the `FontFace`,
> `GlyphCoverage` and `FontFallbackResolver` types are marked `@Beta`: the backends
> adopt the chain in stages — PPTX does not yet — and what they need from it may
> still move its shape. See [API stability](../api-stability.md).

## Give your own family a chain

`fallback(...)` on the family's builder appends one family to its chain:

<!-- doc-example: id=font-fallback-own-family mode=method -->
```java
import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontName;
import java.nio.file.Path;

FontFamilyDefinition brand = FontFamilyDefinition
        .files("Brand Sans", Path.of("fonts/BrandSans-Regular.ttf"))
        .boldPath(Path.of("fonts/BrandSans-Bold.ttf"))
        .fallback(FontName.AMIRI)          // Arabic
        .fallback(FontName.GOTHIC_A1)      // Hangul
        .build();

DocumentTextStyle body = DocumentTextStyle.builder()
        .fontName(brand.name())
        .size(11)
        .build();

try (DocumentSession document = GraphCompose.document(Path.of("letter.pdf"))
        .registerFontFamily(brand)
        .create()) {
    document.pageFlow(page -> page
            .addParagraph(p -> p.text("Thank you — شكرا — 감사합니다").textStyle(body)));
    document.buildPdf();
}
```

Amiri and Gothic A1 are bundled families, available with `graph-compose-fonts` on
the classpath; the [fonts README](../../fonts/README.md#which-script-needs-which-family)
says which bundled family covers which script. A chain can name any family the
document registers, your own included — for Chinese or Japanese, which no bundled
family covers, a TrueType face of your own.

## Give a bundled or standard family a chain

A bundled or standard-14 family is registered without a chain. Copy its definition
with `withFallbacks(...)` and register the copy: a later definition of a family
replaces the earlier one, its chain included.

<!-- doc-example: id=font-fallback-bundled-family mode=method -->
```java
import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.font.DefaultFonts;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontName;
import java.nio.file.Path;
import java.util.List;

FontFamilyDefinition helvetica = DefaultFonts.standardFamilies().stream()
        .filter(family -> family.name().equals(FontName.HELVETICA))
        .findFirst()
        .orElseThrow()
        .withFallbacks(List.of(FontName.AMIRI, FontName.GOTHIC_A1));

DocumentTextStyle body = DocumentTextStyle.builder()
        .fontName(FontName.HELVETICA)
        .size(11)
        .build();

try (DocumentSession document = GraphCompose.document(Path.of("mixed.pdf"))
        .registerFontFamily(helvetica)
        .create()) {
    document.pageFlow(page -> page
            .addParagraph(p -> p.text("Order 1042: العربية, 한국어").textStyle(body)));
    document.buildPdf();
}
```

`DefaultFonts.bundledFamilies()` lists the bundled Google families as well as the
standard-14, for the same route; a Google family, and any bundled chain member,
needs `graph-compose-fonts` on the classpath.

## How a character finds its family

- The text's own family first, then the chain in order: the first family whose
  face draws the character draws it.
- The chain is walked in the face the text is set in: a bold run asks each family
  for its bold face, and no other face is tried to avoid a `?`.
- The chain is not transitive: a member's own chain is not consulted.
- A character no family in the chain draws stays in the text's own family, exactly
  as without a chain — in a PDF, a `?`.
- A space the text's own family draws is set in that family, also between two words
  a fallback family draws.
- A chain member the document never registers is refused at the first layout or
  render, with an `IllegalArgumentException` naming the family and the member — not
  at registration, so families may be registered in any order. A DOCX export, which
  asks for the layout, is then written without the layout's geometry, and its
  report's `measured geometry` note says why.

The probe that answers "does this face draw this character" is `GlyphCoverage`, an
extension SPI the backends implement, Experimental like the rest of the chain. Registering families through
`registerFontFamily(...)` is all an author does; nothing here asks you to implement
it.

## What the layout measures

Each stretch is measured in the family that draws it, so a line breaks where the
drawn text ends. A paragraph line holding fallback text grows to the tallest face
it is drawn in — 12pt Helvetica holding Amiri is 21.096pt tall, against 11.1pt for
Latin alone — so a taller face does not overlap the lines around it. A table cell
gives all its lines one height, the tallest any of them grows to.

A document whose families have no chain, or whose chains name only registered
families and whose own faces draw all of its text, lays out exactly as it did before
chains existed.

## What each output draws

| Output | With a chain |
| --- | --- |
| PDF | Each stretch in its family: paragraphs, inline chips, table cells, and the node [zones](pdf-chrome.md#a-zone-nodes-in-the-band-not-text-slots) a page chrome holds. **Not** the text slots of a running header or footer (`DocumentHeaderFooter`): those are drawn in the zone's family alone, and a character it cannot draw is a `?`. Nor a watermark, which is drawn in one font. |
| DOCX | One Word run per stretch, naming its family in `w:rFonts`; a fallback family is declared and embedded only where some stretch is set in it. Running header and footer text is cut too. |
| PPTX | No chain is consulted. A run names the style's own family, and a character that family cannot draw is written as `?`. A paragraph's frames still take the widths and heights the layout measured through the chain; a table cell's line is measured again in the style's own face to be placed in a centred or right-aligned cell. |

Three DOCX limits were measured and are left open: the export writes one exact
line height for a whole paragraph, so all its lines are spaced alike —
on a three-line 11pt Helvetica paragraph whose middle line holds fallback text,
Word and LibreOffice set about 19.3pt between every line, where the PDF grows only
that line; Word
sets Gothic A1's kana in MS Mincho; and LibreOffice 24.2 scales a raised run of
fallback text by its face. The numbers, and everything each backend does, are in
the [Font fallback](../architecture/backend-capability-details.md#font-fallback)
entry of the capability details.

## See also

- [Font coverage and glyph fallback](../font-coverage.md) — WinAnsi, the `?`, and
  the other ways to get a missing symbol.
- [Text direction](text-direction.md) — right-to-left text and the bundled Hebrew
  and Arabic families.
- [ADR 0019 — Font fallback](../adr/0019-font-fallback.md) — the decision and what
  2.6.0 made of it.
