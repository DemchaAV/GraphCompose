# ADR 0019 — Font fallback: a chain on the family, a resolver per character

- **Status:** Accepted
- **Date:** 2026-12-05
- **Authors:** Artem Demchyshyn

## Context

Text is drawn in exactly one family. A character that family has no glyph for is
replaced: the PDF backend writes `?` and logs `glyph.missing` once per font and code
point. A document that
mixes scripts, or puts a symbol or an emoji into running text, has had one way out —
cut the text by hand into runs and give each the family that can draw it.

Four facts measured on the tree shaped the answer:

- `FontLibrary` does not know `FontFamilyDefinition`. It maps a `FontName` to
  backend font objects, and a backend fills it from the definitions it is given.
- Every backend is already handed the document's own definitions: the fixed-layout
  measurement and render contexts and the semantic export context all carry them.
  Anything that lives on a definition reaches PDF, PPTX and DOCX with no new wiring.
- Only the PDF backend knows which glyphs a font has; it already probes and memoizes
  that per font and code point. The DOCX and PPTX backends measure text through it,
  so one coverage source serves all three and their line breaks agree.
- Coverage is a property of a face, not a family: the same family can carry a script
  in its regular face and lack it in its italic.

## Decision

**A family names its fallbacks; a resolver picks a family per character through a
coverage probe the backend implements.** Everything lives in
`com.demcha.compose.font`, so the font catalog still names fonts and never loads
them.

- `FontFamilyDefinition.fallbacks()` is the chain: the families tried, in order, for a
  character the family cannot draw. `FontFamilyDefinition.Builder.fallback(FontName)`
  appends to it; `withFallbacks(List<FontName>)` copies a definition with a new chain,
  which is how a bundled or standard-14 family gets one. Empty by default.
- `FontLibrary.registerFallbacks(FontName, List<FontName>)` and `fallbacksOf(FontName)`
  carry the chains where measurement can reach them — measurement holds a
  `FontLibrary`, not the definitions — and `fallbackResolver(GlyphCoverage)` hands a
  copy of them to a resolver.
- `GlyphCoverage` — `covers(family, face, codePoint)` — is the probe, an Extension SPI.
  `FontFace` names the four faces it is asked about.
- `FontFallbackResolver.resolve(family, face, codePoint)` returns the family that draws
  one code point; `split(family, face, text)` cuts text into `Segment`s, each drawn in
  one family.

The rule the resolver applies:

- The text's own family first, then its chain in order; the first that covers the code
  point draws it.
- The chain is walked in the face the text is set in. There is no second pass that
  draws a glyph in another face to avoid a replacement: a bold run set in a regular
  font would lose its weight in DOCX, where the weight is a run property.
- The chain is not transitive. A fallback's own chain is not consulted, so chains cannot
  loop and a miss asks the coverage at most once for the family and once per member.
- When no family covers the code point, the text's own family draws it — exactly the
  family that draws it with no chain, so the backend reports and replaces the glyph as it
  does today.
- Spaces, combining marks and format characters (zero-width joiner, bidi controls) stay
  in the run before them when its family covers them — those opening the text join its
  first run on the same condition — so `Latin العربية` is two runs and a base letter and
  its accent are not split across fonts. The condition cuts the other way for an emoji
  presentation: in a keycap `1️⃣`, or `❤️`, the base is a character the text's family
  draws and the variation selector is not, so the base stays in the text's family and
  the selector goes to the emoji family. Whether such a base should follow its selector
  is left to the change that wires measurement.
- Families are resolved as `FontLibrary.resolveFamily` resolves them; a chain holds no
  duplicates and never its own family.
- Coverage answers are memoized per family, face and code point, in a memo that starts
  over at a cap.

The new types and members carry `@Beta` (Experimental): the seam is introduced before
its callers, and what they need from it may still move its shape.

## Staging

This decision lands as API only. Nothing in layout, measurement or any backend calls
the resolver yet, so every document renders as it did, with or without a chain.

- A following change wires measurement and the PDF backend: the PDF backend implements
  `GlyphCoverage` over the glyph probe it already has, registers each definition's chain
  in the library it builds, and layout measures and draws each segment in its own font.
  That change also refuses a chain naming a family the document never registered, with
  the family's name, when the library is built — a misspelt fallback otherwise draws the
  same replacement glyphs as no fallback at all, and says nothing.
- Another writes the DOCX side: each segment becomes its own run with the fallback
  family in `w:rFonts`, and the fallback families are embedded with the rest. Word's own
  per-script font slots are not relied on — they choose by script class, not by glyph,
  and would not match the PDF.
- PPTX follows the same segments with `a:latin` / `a:ea` / `a:cs` typefaces.

## Alternatives considered

**One chain for the whole document**, on the document builder and the session.
Convenient for "any text, any family" — the case the bundled default family has today,
whose chain needs `withFallbacks` and a re-registration under this decision. It would
widen the backend contexts and the measurement SPI, and could not give a monospace
family a monospace fallback while the body falls back to a serif. It stays available as
an additive layer on top of the per-family chain.

**Fallbacks by Unicode script**, with no coverage probe. Pure and cheap, but blind to
partial coverage: a family that draws a script but lacks a few of its symbols, arrows or
an emoji still prints the replacement, digits and punctuation belong to no one script,
and an italic face that lacks a script its regular face has cannot be worked around.

## Amendment — 2026-12-10

The staging above landed in 2.6.0 (#1148, #1149, #1150, #1151), and not all of it as
written. The decision stands: a chain on the family, a resolver per character, a
coverage probe the backend implements, and the API as described, still `@Beta`. What
changed is listed here; what each backend does in full is in the
[Font fallback](../architecture/backend-capability-details.md#font-fallback) entry of
the capability details.

- **Whitespace is resolved on its own.** Layout measures a line of several spans, and
  a highlight chip, word by word and space by space, then draws the words of one style
  as one span. To draw that joined text as wide as its words were measured,
  measurement and drawing cut text the same way (`PdfFallbackTextMeasurement.cut`):
  each stretch of whitespace (`Character.isWhitespace`), and each stretch of other text
  between them, goes to the resolver on its own, and neighbouring runs in one family
  are merged. A space the text's own family draws is therefore set in that family, also
  between two words a fallback family draws — two kana words in a Helvetica paragraph
  whose chain names Gothic A1 are set in Gothic A1 with a Helvetica space between
  them — where the rule in Decision keeps it in the run before it. `Latin العربية` is
  still two runs: its space joins the Latin word, both being in the text's own family.
  A no-break space is not whitespace there, so it keeps the rule in Decision, as a
  combining mark or a format character does: it stays in the run before it when that
  run's family draws it. One case still parts measurement from drawing: where two spans
  of one style meet without whitespace, the first ending in fallback text and the
  second opening with a no-break space or a combining mark, that character can be
  measured in the text's own family and drawn in the fallback family.
- **Emoji presentation keeps the rule.** The change that wired measurement left a
  keycap `1️⃣` and `❤️` as the resolver cuts them: the base in the text's family, the
  variation selector in a chain member that maps it (among the bundled faces, Gentium
  Plus and Andika do). No bundled face draws U+20E3 or U+2764, so with the bundled
  faces the cut draws nothing worse than before: a `?` becomes an invisible selector. A
  rule that keeps such a cluster together waits for a bundled emoji face.
- **An unknown chain member is refused at layout, not at registration.** A document
  session rebuilds its measurement on every `registerFontFamily`, so a check there
  would make registration order matter. `DocumentSession` checks the chains before each
  layout it computes, against the library that layout measures with, and refuses a
  member still not registered with an `IllegalArgumentException` naming the family and
  the member; the PDF backend's render library still refuses when it is built, as
  Staging says. Families can be registered in any order. Registration is atomic: a
  definition whose measurement cannot be built is not kept, and the measurement already
  open stays in use. A DOCX export, which asks for the layout, logs the refusal and is
  written without measured geometry, its report's `measured geometry` note saying why.
- **A line grows to its tallest face.** Decision said nothing of line height. A
  paragraph line holding fallback text grows to the tallest face it is drawn in —
  12pt Helvetica holding Amiri is 21.096pt, against 11.1pt for Latin alone — so a taller
  fallback face never overlaps the neighbouring lines. A table cell carries one line
  height for all its lines, so a cell with fallback text takes the tallest any of its
  lines grows to, its lines without fallback text included (#1150).
- **PDF** draws each run in its family in a paragraph's spans, a highlight chip and a
  table cell's lines, a right-to-left line in visual order. The cut it draws with is
  the cut layout measured with (`PdfFallbackRuns`, #1149). The text of a repeating
  header or footer is not cut: it is drawn in its zone's family alone, a character that
  family cannot draw as `?`. A page zone is drawn as any paragraph, so it is cut. A
  watermark and the debug node labels are drawn in one font, as before.
- **DOCX** writes one `w:r` per run, a run a fallback family draws naming that family in
  all four `w:rFonts` slots, and declares and ships a fallback family in the font table
  only where some run is set in it. Word's per-script slots are not relied on, as
  Staging says; the repeating header and footer are cut too. Three limits were measured
  and left open. The export writes one exact line height per paragraph, so on a
  three-line 11pt Helvetica paragraph whose middle line holds fallback text, Word and
  LibreOffice spaced all its lines about 19.3pt apart, where the PDF grows only that
  line. Word sets Gothic A1's kana in MS Mincho, where LibreOffice sets them in
  Gothic A1. LibreOffice 24.2 scales a `w:position` raise of fallback text by its
  face, where Word raises it exactly.
- **PPTX** does not follow the runs in 2.6.0. A run names the style's own family, and a
  character that family's face cannot draw is written as `?`, as without a chain; a
  paragraph's frames take the widths and heights layout measured through the chain, as
  the PDF's lines do.

A document whose families have no chain, or whose chains name only registered families
and whose own faces draw all of its text, is measured, drawn and exported exactly as it
would be with no chain at all.
