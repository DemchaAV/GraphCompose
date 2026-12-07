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
