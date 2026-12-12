# ADR 0018 — Rich list items: the number on the marker, blocks on the item

- **Status:** Accepted
- **Date:** 2026-12-05
- **Authors:** Artem Demchyshyn

## Context

A list in the canonical model could nest ([ADR 0012](0012-nested-list-evolution.md)),
carry styled lead content and draw its markers (2.4.0), and still not say three
things that Markdown and Word lists say all the time:

- **A number.** The model had no numbering at all. A numbered list was
  `ListMarker.custom("1.")`, `custom("2.")`, … typed onto each item. It drew
  correctly, but nothing downstream could tell it from any other custom marker.
  The semantic DOCX export can make a Word list only of a level whose items share
  one marker, written as `numFmt="bullet"` with that marker as its `lvlText`; a
  level of typed numbers has a different marker on every item, so it was written
  as text paragraphs, and Word never saw a numbered list at all.
- **A task box.** A checkbox could be drawn inline
  (`InlineShapeRun.checkbox(...)`), but a list had no way to say that an item is
  a task, ticked or not.
- **More than one block per item.** An item was its lead text plus its
  sub-items. A Markdown item of two paragraphs, or one holding a code block or a
  table, had nowhere to put the rest.

Two facts measured on the tree constrained the answer. The PDF and PPTX backends
never read `ListNode`: they draw the fragments the layout emits, so any marker
the layout already draws reaches them unchanged. Only the semantic DOCX export
reads the node, and it already gives every `ListNode` its own `w:abstractNum` and
`w:num`, so two lists never share numbering there today.

## Decision

**The number is on the marker; the blocks are on the item.** `ListNode` does not
change.

```java
public enum ListNumberFormat { DECIMAL, LOWER_ALPHA, UPPER_ALPHA, LOWER_ROMAN, UPPER_ROMAN;
    public String format(int ordinal); }

public sealed interface ListMarkerRole permits ListMarkerRole.Number, ListMarkerRole.Checkbox {
    record Number(ListNumberFormat format, int ordinal, String prefix, String suffix) implements ListMarkerRole { }
    record Checkbox(boolean checked) implements ListMarkerRole { }
}

public record ListMarker(String value, List<InlineRun> runs, ListMarkerRole role) { … }
public record ListItem(String label, List<InlineRun> runs, ListMarker marker,
                       List<ListItem> children, List<DocumentNode> blocks) { … }
```

- **A marker carries a role beside what it draws.** `ListMarker.number(...)`
  draws `prefix + format(ordinal) + suffix` — `"7."`, `"(iv)"` — as its `value`
  and carries the number as a `Number` role. `ListMarker.checkbox(...)` draws
  the existing inline checkbox and carries a `Checkbox` role. The constructor
  refuses a number role whose numeral is not the marker's value, and a checkbox
  role with nothing to draw, so the text the layout draws and the meaning a
  semantic backend reads cannot drift apart. A marker without a role is a plain
  marker, exactly as before. A numbered marker is text — the constructor also
  refuses one with runs, which the layout would draw instead of its value — and
  a task box reads as `☐` or `☑` for its state.
- **The builder resolves the numbers.** `ListBuilder.numbered()`,
  `numbered(format, prefix, suffix)` and `numberedFor(depth, …)` number a depth;
  `start(int)` sets the first ordinal of a scope. At `build()` every item at a
  numbered depth that has no marker of its own gets the next ordinal of its
  scope, so every sub-list counts from its own start, and an item with its own
  marker — or a task — takes no number. Numbering set on a builder handed to a
  sub-item callback numbers that sub-list alone, by depth relative to it, and
  wins over what the outer builder set — so a bullet item can hold a numbered
  sub-list beside items whose sub-lists stay bulleted, as Markdown allows. A
  depth is numbered or has a `markerFor` override, never both; the last call
  wins.
- **Letters repeat as Word's do.** `ListNumberFormat.format` repeats letters past
  the alphabet (27 is `aa`, as in Word, not `AA` as in a spreadsheet column),
  writes Roman numerals from 1 to 3999, and falls back to a decimal number for
  what a style cannot write, such as 0. What Word shows for 0 or above 3999 in a
  letter or Roman level has not been measured; the DOCX export work checks it.
- **An item holds blocks.** `ListItem.blocks` are whole blocks — paragraphs,
  tables, code, a separate list — in the item's text column, after its lead
  content and before its `children`. A sub-list of the same list stays in
  `children`; a `ListNode` in `blocks` is a list of its own. The DSL reaches them
  through `ListBuilder.item(Consumer<ListItemBuilder>)`, whose builder takes
  `text`, `rich`, `marker`, `checked`, `blocks(Consumer<SectionBuilder>)` and
  `subItems(Consumer<ListBuilder>)`; `ListBuilder.addTask(checked, content)` adds
  a task item.
- **List identity is the node.** Every `ListNode` is numbered on its own, and two
  lists — adjacent ones too — never continue each other's numbers. Continuing a
  list across an interrupting paragraph is not expressible.

Both records keep their previous canonical constructors as explicit constructors
(`ListMarker(String, List<InlineRun>)`, `ListItem(String, List<InlineRun>,
ListMarker, List<ListItem>)`), the pattern `ListNode` set in ADR 0012, so code
compiled against 2.5 links unchanged, and code that constructs or reads the
records recompiles unchanged. A record pattern that deconstructs them
(`instanceof ListMarker(var value, var runs)`) names every component and does
not recompile — a source-only break, as ADR 0012's new `ListNode` component was.
The new `ListBuilder` entry is a new name, `item(...)`: an
`addItem(Consumer<ListItemBuilder>)` would have the erasure of the existing
`addItem(Consumer<RichText>)`. No existing method gains an overload, so no call
that compiles today becomes ambiguous.

## What this change does not do

The model and the DSL land first; the outputs do not change yet.

- **Blocks are carried, not laid out.** List layout does not place an item's
  `blocks`, so they reach neither PDF, PPTX nor DOCX. The release that publishes
  this API lays them out — the item's content column holding the lead, the
  blocks and then the sub-items, split across pages — and does not ship without
  it.

  *Done since.* The layout sets an item's blocks in its text column, under its
  lead and above its sub-items, and breaks them over pages as any block; PDF
  draws what it lays out, and PPTX draws the same fragments, not yet checked
  there. The DOCX export writes them after the item's paragraph and before its
  sub-items, each as its kind is written, with no number of its own, in the
  column Word sets the item's text in — a table's border there — and matches
  the list's items to the layout's lines as a list without blocks, except in a
  list composed in a table cell. In Word 16, Enter at the end of an item still
  gives the next item and Enter at the end of a block a paragraph in the same
  column with no number; a list among the blocks is numbered on its own.
- **The DOCX export still writes the drawn text.** A numbered list reaches Word as its
  drawn text, as `custom("1.")` did. Rebuilding a native Word list from the
  roles — `w:numFmt` from the format, `w:lvlText` from the affixes, `w:start`
  from the first ordinal, a ballot-box bullet for a task, one `w:num` per list —
  is the export work that ships with the layout.

  *Done since.* The DOCX export writes a numbered depth as a Word level of the
  number's format, its text the affixes around `%N`, its start the group's
  first ordinal, and a `w:num` for every place a list stands, so the same node
  added twice and two equal lists one after the other each count from their
  start. It does so where Word and LibreOffice count as the page does: ordinals
  one after the other at a depth, a sub-list starting alike under every item,
  decimals to 65535, letters from 1 to 780 and Roman numerals from 1 to 3999
  (measured in Word 16 and LibreOffice 24.2: past them LibreOffice counts from
  0 again, Word restarts the letters and draws nothing for 0, and both write
  `MMMM` where the page writes the number), and affixes holding no `%` before a digit; any other numbered list
  keeps its drawn text. A task
  stands in a Word list of its own whose levels number nothing, its box the
  drawn picture before its text — not a content control, so Enter after a task
  gives an item of the list with no box. An item of runs — bold, a link —
  stands in the Word list as a plain item does, a bulleted one included, where
  it was written as text after its marker.
- **PDF and PPTX draw numbers and boxes already, not yet aligned.** A numbered
  marker is text the layout already draws, and a task box is a drawn marker the
  layout already lays out on the measured marker column (`hangingIndent(true)`).
  But that column is measured per item, so the text of `10.` starts one digit
  further right than the text of `9.`, and `iv)` further than `i)`; a Word list
  level shares one text column. A shared column per numbered level is layout
  work that ships with this API. Without `hangingIndent(true)` a numbered list
  takes the older nested layout — the number a first-line prefix, wrapped lines
  back at the left edge, an author-typed `"- "` kept — which is why the
  `numbered()` Javadoc asks for the hanging indent.

  *Done since.* Under `hangingIndent(true)` the layout now gives the items whose
  marker carries a role — a number or a task box — the column of the widest
  such marker at their depth anywhere in the list, so their text starts at one
  x and their sub-items hang from it. A marker without a role keeps a column as
  wide as itself, also beside numbered items. The marker is still drawn from
  the column's left edge at its own width.

Nothing an existing builder call produces sets a role or a block, and the layout
reads a role only to share a marker column, so every list built without the new
calls exports byte for byte as it did.

## Consequences

### Positive

- **Numbering costs the fixed-layout backends no new drawing path**, and the
  number a page shows is by construction the number its marker carries.
- **`ListNode` does not grow.** It stays at fourteen components; the change is
  one component on each of two small records.
- **Hand-built items can be numbered** — `ListMarker.decimal(7)` — without a
  builder.

### Negative

- **Word's numbers are rebuilt from ordinals.** A level whose ordinals are not
  consecutive from one start cannot be a native Word level and will have to stay
  text.
- **Blocks render before sub-items.** A Markdown paragraph that follows a
  sub-list inside the same item comes out above it. Such an item can put that
  sub-list in `blocks` as a list of its own.
- **`equals`, `hashCode` and `toString` of `ListMarker` and `ListItem` change** —
  they include the new component. Nothing in the tree relied on the old text.

### Alternatives considered

- **Numbering declared on the list, as `numbering.xml` declares it.** A
  fifteenth `ListNode` component listing each level's format, affixes and start,
  with an id another list could continue. It mirrors Word one to one and allows
  real continuation across an interrupting paragraph, but the numbers would no
  longer exist in the model: the layout and every reader would compute them, an
  item's own marker and the list's numbering would need a precedence rule, and
  `ListNode` would grow again. Rejected for the cost it moves into layout.
- **The item body as one ordered sequence of blocks**, a `ListNode` inside it
  being the item's sub-list. Exact CommonMark order, but two ways to nest with
  different meanings — a `ListNode` would mean "a separate list" everywhere else
  and "the same list" here. Rejected as the hardest shape to render and review.

## References

- ADR 0012 — nested lists, and the back-compat constructor pattern:
  [`0012-nested-list-evolution.md`](0012-nested-list-evolution.md).
- ADR 0003 — API stability:
  [`0003-api-stability-and-internal-marker.md`](0003-api-stability-and-internal-marker.md).
- Tests: `core/src/test/java/com/demcha/compose/document/node/ListMarkerRoleTest.java`,
  `ListNumberFormatTest.java`, `ListItemBlocksTest.java`;
  `core/src/test/java/com/demcha/compose/document/dsl/ListBuilderNumberingTest.java`,
  `ListItemBuilderTest.java`.
