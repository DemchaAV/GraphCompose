package com.demcha.compose.document.templates.fidelity;

import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.backend.semantic.docx.DocxExportReport;
import com.demcha.compose.document.backend.semantic.docx.DocxSemanticBackend;
import com.demcha.compose.document.templates.fidelity.DocxPackageComparison.Difference;
import com.demcha.compose.document.templates.fidelity.DocxPackageComparison.Entry;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.demcha.compose.document.templates.fidelity.DocxFixtures.assertLaidOut;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * The corpus exports to the same bytes twice in one run, and one length changed by one in any kind
 * of part a corpus document holds is found, in the part it was changed in.
 *
 * <p>The second pass finds what an export keeps of the one before it, which it can keep in two
 * places. The pass goes through the corpus backwards, so each document follows another than it did
 * the first time: that shows a static value kept. And it exports the whole corpus through one backend,
 * where the first pass builds a new one for every document: that shows a field of the backend that is
 * not set back when an export starts. The notes of each export's report must be the same in both
 * passes too, in the same order, and every document of both must have been exported from its
 * layout.</p>
 *
 * <p>For the lengths, the parts of the corpus are sorted into kinds, a header's number aside. A
 * kind stands in one of two lists. {@link #A_LENGTH_OF} names, for each kind that holds lengths, one
 * of them, chosen for what it is and not for being the first number in the part. {@link #NO_LENGTH_IN}
 * holds the kinds without any, each with every element and attribute it uses, so that a length
 * written into one of them later is a name not in the list and fails. A kind in neither list
 * fails, and so does a kind or a name listed that the corpus no longer holds. A chart's workbook,
 * itself a package, is one kind: its parts are compared each by itself, and not sorted.</p>
 *
 * <p>What this does not see:</p>
 * <ul>
 *   <li>A shape no corpus document has, and with it the code of the export that writes it. Among them
 *       are Word's own list for task items, the export of several sections, a date token in a header
 *       or footer, and an export without a layout, which this test refuses.</li>
 *   <li>A value kept whose leftover no corpus document shows in the order it is exported in. A field
 *       of the backend that only documents after the one that left it in the corpus would show is not
 *       seen, since the one backend exports those first; nor is a static value that stays for good and
 *       that only those show, since they show it in both passes. A value the next export writes over
 *       reaches only the document exported next: it is not seen when that one does not show it, nor,
 *       for a static value, when both neighbours of a document leave the same.</li>
 *   <li>What an export that threw leaves behind, since no corpus export throws.
 *       {@code DocxExportIsolationTest} in {@code render-docx} checks some of it, on documents of its
 *       own.</li>
 *   <li>What an export does on several threads at once.</li>
 *   <li>An order that changes from one JVM to the next, such as {@code Map.copyOf}'s, since both
 *       passes run in one.</li>
 *   <li>A difference between two builds, since both passes are this one's, on one machine.</li>
 * </ul>
 *
 * <p>Two builds are compared by hand ({@link DocxBaseExport}): that sees the last of these, and may
 * see the one before it, though two runs can fall on the same order.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DocxCorpusPackageTest {

    /**
     * A length some kind of part holds, and the change that makes it one more.
     *
     * @param what   which length it is
     * @param within the part it stands in when the changed part is a package itself, or empty
     * @param change the part with that length one more; refuses a part that does not hold it
     */
    private record Length(String what, String within, UnaryOperator<byte[]> change) {
    }

    /** For each kind of part that holds lengths, the one that is changed. */
    private static final Map<String, Length> A_LENGTH_OF = Map.ofEntries(
            Map.entry("word/document.xml", inXml("a paragraph's space above it, in twips",
                    "<w:spacing\\b[^>]*? w:before=\"([1-9]\\d*)\"")),
            Map.entry("word/headerN.xml", inXml("the height of a paragraph's line, in twips",
                    "<w:spacing\\b[^>]*? w:lineRule=\"exact\" w:line=\"([1-9]\\d*)\"")),
            Map.entry("word/footerN.xml", inXml("the height of a paragraph's line, in twips",
                    "<w:spacing\\b[^>]*? w:lineRule=\"exact\" w:line=\"([1-9]\\d*)\"")),
            // The only length a corpus document's styles hold beside the sizes of their type, and 0:
            // the line of the same element counts in 240ths of a line.
            Map.entry("word/styles.xml", inXml("the space every paragraph has below it by default, in twips",
                    "<w:pPrDefault>.*?<w:spacing\\b[^>]*? w:after=\"(\\d+)\"")),
            Map.entry("word/numbering.xml", inXml("a list level's indent, in twips",
                    "<w:lvl\\b.*?<w:ind\\b[^>]*? w:left=\"([1-9]\\d*)\"")),
            Map.entry("word/charts/chartN.xml", inXml("the width of a chart's line, in EMU",
                    "<a:ln\\b[^>]*? w=\"([1-9]\\d*)\"")),
            // The drawing over a chart is placed in shares of the chart's width, to five places, and
            // every length it gives in EMU is 0.
            Map.entry("word/drawings/drawingN.xml", inXml("where a chart's centre text starts across it",
                    "<cdr:from>\\s*<cdr:x>(\\d+\\.\\d+)</cdr:x>")),
            // The three kinds whose lengths no XML of the package shows.
            Map.entry("word/embeddings/Microsoft_Excel_WorksheetN.xlsx", inWorkbook("a row's height in a chart's "
                    + "workbook, in points", "xl/worksheets/sheet1.xml", " defaultRowHeight=\"(\\d+\\.\\d+)\"")),
            Map.entry("word/fonts/fontN.odttf", new Length("a glyph's advance, in the font's units", "",
                    DocxCorpusPackageTest::withAWiderGlyph)),
            Map.entry("word/media/imageN.png", new Length("how many of a picture's pixels a metre holds", "",
                    DocxCorpusPackageTest::withDenserPixels)));

    /** The names a relationships part uses; the body's, which hold the links, use one more. */
    private static final Set<String> RELATIONSHIPS =
            Set.of("Relationships", "Relationship", "@Id", "@Type", "@Target");

    /** For each kind of part that holds no length, every element and attribute it uses. */
    private static final Map<String, Set<String>> NO_LENGTH_IN = Map.of(
            "[Content_Types].xml", Set.of("Types", "Default", "Override", "@Extension", "@PartName", "@ContentType"),
            "_rels/.rels", RELATIONSHIPS,
            "word/_rels/document.xml.rels",
            Set.of("Relationships", "Relationship", "@Id", "@Type", "@Target", "@TargetMode"),
            "word/_rels/headerN.xml.rels", RELATIONSHIPS,
            "word/_rels/fontTable.xml.rels", RELATIONSHIPS,
            "word/charts/_rels/chartN.xml.rels", RELATIONSHIPS,
            "docProps/app.xml", Set.of("Properties", "Application"),
            "docProps/core.xml", Set.of("coreProperties", "created", "modified", "creator", "@type"),
            "word/settings.xml", Set.of("settings", "embedTrueTypeFonts"),
            "word/fontTable.xml", Set.of("fonts", "font", "@name", "embedRegular", "embedBold", "embedItalic",
                    "embedBoldItalic", "@id", "@fontKey"));

    /** Each corpus document's DOCX, by its stem, exported in the corpus's order. */
    private final Map<String, byte[]> firstPass = new LinkedHashMap<>();

    /** The notes of each of those exports, by the document's stem. */
    private final Map<String, List<DocxExportReport.Note>> firstNotes = new LinkedHashMap<>();

    @BeforeAll
    void exportTheCorpus() throws Exception {
        for (DocxCorpusDocument document : DocxFidelityCorpusTest.corpus()) {
            Exported exported = new Exporter().export(document);
            firstPass.put(document.stem(), exported.docx());
            firstNotes.put(document.stem(), exported.notes());
        }
    }

    @Test
    void theCorpusExportedAgainBackwardsThroughOneBackendIsTheSame() throws Exception {
        List<DocxCorpusDocument> backwards = new ArrayList<>(DocxFidelityCorpusTest.corpus());
        Collections.reverse(backwards);
        Exporter one = new Exporter();
        List<Difference> differences = new ArrayList<>();
        Map<String, List<DocxExportReport.Note>> notes = new LinkedHashMap<>();
        for (DocxCorpusDocument document : backwards) {
            Exported exported = one.export(document);
            differences.addAll(DocxPackageComparison.between(document.stem(), firstPass.get(document.stem()),
                    exported.docx()));
            notes.put(document.stem(), exported.notes());
        }
        assertThat(notes.keySet()).as("every document of the first pass, again").isEqualTo(firstPass.keySet());
        assertThat(firstNotes.values()).as("some exports have notes to compare").anyMatch(first -> !first.isEmpty());
        List<String> otherNotes = new ArrayList<>();
        notes.forEach((stem, second) -> firstOtherNote(firstNotes.get(stem), second)
                .ifPresent(difference -> otherNotes.add(stem + ": " + difference)));
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(differences).as("what the second pass wrote otherwise").isEmpty();
            softly.assertThat(otherNotes).as("the documents whose second export has other notes").isEmpty();
        });
    }

    @Test
    void aNoteLostGivenTwiceChangedOrMovedIsShownWhereTheNotesFirstDiffer() {
        DocxExportReport.Note a = note("a");
        DocxExportReport.Note b = note("b");
        DocxExportReport.Note c = note("c");
        List<DocxExportReport.Note> first = List.of(a, b, c);

        assertThat(firstOtherNote(first, List.of(a, b, c))).as("the same notes").isEmpty();
        assertThat(firstOtherNote(List.of(), List.of())).as("no notes in either pass").isEmpty();
        assertThat(firstOtherNote(first, List.of(a, c))).as("one lost")
                .contains("3 notes in the first pass and 2 in the second; number 2 is now " + c + ", and was " + b);
        assertThat(firstOtherNote(first, List.of(a, b))).as("the last one lost")
                .contains("3 notes in the first pass and 2 in the second; number 3 is now missing, and was " + c);
        assertThat(firstOtherNote(first, List.of(a, b, c, c))).as("the last one twice")
                .contains("3 notes in the first pass and 4 in the second; number 4 is now " + c + ", and was missing");
        assertThat(firstOtherNote(first, List.of(a, note("other"), c))).as("one changed")
                .contains("3 notes in the first pass and 3 in the second; number 2 is now " + note("other")
                          + ", and was " + b);
        assertThat(firstOtherNote(first, List.of(b, a, c))).as("two in another order")
                .contains("3 notes in the first pass and 3 in the second; number 1 is now " + b + ", and was " + a);
    }

    @Test
    void everyKindOfPartInTheCorpusIsListedAndNoneListedIsGone() throws Exception {
        assertThat(unlisted(firstPass)).as("kinds of part nobody has said the lengths of").isEmpty();
        Set<String> listed = new TreeSet<>(A_LENGTH_OF.keySet());
        listed.addAll(NO_LENGTH_IN.keySet());
        assertThat(kinds(firstPass)).as("the kinds of part the corpus holds").isEqualTo(listed);
        assertThat(A_LENGTH_OF.keySet()).as("a kind stands in one list").doesNotContainAnyElementsOf(NO_LENGTH_IN.keySet());
    }

    @Test
    void aKindOfPartInNeitherListIsNamed() throws Exception {
        byte[] planted = changed(firstPass.values().iterator().next(),
                parts -> parts.put("word/footnotes3.xml", "<footnotes/>".getBytes(StandardCharsets.UTF_8)));

        assertThat(unlisted(Map.of("planted", planted))).containsExactly("word/footnotesN.xml");
    }

    @Test
    void oneLengthOneMoreIsFoundInThePartItWasChangedIn() throws Exception {
        for (Map.Entry<String, Length> kind : A_LENGTH_OF.entrySet()) {
            Length length = kind.getValue();
            Changed changed = changedFirst(kind.getKey(), length);
            byte[] exported = firstPass.get(changed.stem());

            // Packed again with nothing changed it is the same file, so what is found is the length's.
            // A workbook packed again is not, and that alone would be named as the archive's.
            assertThat(DocxPackageComparison.between(changed.stem(), exported, changed(exported, parts -> {
            }))).as("%s, packed again", changed.stem()).isEmpty();
            assertThat(DocxPackageComparison.between(changed.stem(), exported, changed.docx()))
                    .as("%s: %s, one more in %s of %s", kind.getKey(), length.what(), changed.part(), changed.stem())
                    .extracting(Difference::document, Difference::part)
                    .containsExactly(tuple(changed.stem(), changed.part() + (length.within().isEmpty() ? ""
                            : DocxPackageComparison.WITHIN + length.within())));
        }
    }

    @Test
    void aLengthThePartDoesNotHoldRefusesToChange() {
        byte[] empty = "<w:document/>".getBytes(StandardCharsets.UTF_8);
        for (Map.Entry<String, Length> kind : A_LENGTH_OF.entrySet()) {
            assertThatThrownBy(() -> kind.getValue().change().apply(empty)).as(kind.getKey())
                    .isInstanceOf(NoSuchLength.class);
        }
        // And a kind whose length no part of it holds refuses, rather than being passed over.
        assertThatThrownBy(() -> changedFirst("word/settings.xml", A_LENGTH_OF.get("word/document.xml")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("word/settings.xml");
    }

    @Test
    void thePartsWithoutALengthUseTheNamesListedAndNoOther() throws Exception {
        Map<String, Set<String>> used = new TreeMap<>();
        for (Map.Entry<String, byte[]> document : firstPass.entrySet()) {
            for (Entry part : DocxPackageComparison.entries(document.getKey(), document.getValue())) {
                String kind = kind(part.name());
                if (NO_LENGTH_IN.containsKey(kind)) {
                    assertThat(namesNotKnown(part)).as("%s, %s: names nobody has said hold no length",
                            document.getKey(), part.name()).isEmpty();
                    used.computeIfAbsent(kind, name -> new TreeSet<>()).addAll(names(part));
                }
            }
        }
        assertThat(used).as("the names each kind uses, none listed that is gone").isEqualTo(NO_LENGTH_IN);
    }

    @Test
    void aLengthWrittenIntoAPartWithoutOneIsNamed() throws Exception {
        String settings = "<w:settings xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                          + "<w:embedTrueTypeFonts/><w:defaultTabStop w:val=\"720\"/></w:settings>";

        assertThat(namesNotKnown(new Entry("word/settings.xml", null, settings.getBytes(StandardCharsets.UTF_8))))
                .containsExactly("@val", "defaultTabStop");
    }

    @Test
    void aByteOfAPartWithoutALengthIsFoundAllTheSame() throws Exception {
        UnaryOperator<byte[]> lastByte = part -> {
            byte[] other = part.clone();
            other[other.length - 1]++;
            return other;
        };
        for (String kind : NO_LENGTH_IN.keySet()) {
            Changed changed = changedFirst(kind, new Length("the last byte", "", lastByte));

            assertThat(DocxPackageComparison.between(changed.stem(), firstPass.get(changed.stem()), changed.docx()))
                    .as(kind).extracting(Difference::part).containsExactly(changed.part());
        }
    }

    /**
     * How many notes each pass has of a document and the first place they differ, or nothing when they
     * are the same in the same order. Not both lists: one field left standing can change the notes of
     * most of the corpus, and all of those printed whole are a message of megabytes.
     */
    private static Optional<String> firstOtherNote(List<DocxExportReport.Note> first, List<DocxExportReport.Note> second) {
        int at = 0;
        while (at < first.size() && at < second.size() && first.get(at).equals(second.get(at))) {
            at++;
        }
        if (at == first.size() && at == second.size()) {
            return Optional.empty();
        }
        return Optional.of(first.size() + " notes in the first pass and " + second.size() + " in the second; number "
                           + (at + 1) + " is now " + (at < second.size() ? second.get(at) : "missing")
                           + ", and was " + (at < first.size() ? first.get(at) : "missing"));
    }

    private static DocxExportReport.Note note(String detail) {
        return new DocxExportReport.Note(DocxExportReport.Severity.DROPPED, "probe", null, detail);
    }

    /** What one export gave: the document's DOCX, and the notes of its report. */
    private record Exported(byte[] docx, List<DocxExportReport.Note> notes) {
    }

    /** One backend, for one corpus document or for any number of them one after another. */
    private static final class Exporter {

        private final AtomicReference<DocxExportReport> report = new AtomicReference<>();
        private final DocxSemanticBackend backend =
                DocxSemanticBackend.builder().deterministic(true).reportSink(report::set).build();

        /** Exports a corpus document, and checks by the report of this very export that it had its layout. */
        Exported export(DocxCorpusDocument document) throws Exception {
            // Emptied first: an export that hands over no report would be judged by the one before it.
            report.set(null);
            byte[] docx;
            try (DocumentSession session = DocxFidelityCorpusTest.composed(document)) {
                docx = session.export(backend);
            }
            assertThat(report.get()).as("%s: the report of its export", document.stem()).isNotNull();
            assertLaidOut(document.stem(), report.get());
            return new Exported(docx, report.get().notes());
        }
    }

    /** A corpus document with one part changed. */
    private record Changed(String stem, String part, byte[] docx) {
    }

    /**
     * The corpus with one length one more: in the first part of the kind that holds it. Refuses a
     * kind of which no part does.
     */
    private Changed changedFirst(String kind, Length length) throws IOException {
        for (Map.Entry<String, byte[]> document : firstPass.entrySet()) {
            for (Entry part : DocxPackageComparison.entries(document.getKey(), document.getValue())) {
                if (!kind(part.name()).equals(kind)) {
                    continue;
                }
                byte[] changed;
                try {
                    changed = length.change().apply(part.bytes());
                } catch (NoSuchLength another) {
                    continue;
                }
                return new Changed(document.getKey(), part.name(),
                        changed(document.getValue(), parts -> parts.put(part.name(), changed)));
            }
        }
        throw new IllegalStateException("no " + kind + " of the corpus holds " + length.what());
    }

    private static byte[] changed(byte[] docx, DocxTamper.Edit edit) throws IOException {
        return new DocxTamper("one-length", DocxTamper.Cost.ANY, edit).applyTo(docx);
    }

    /** The part does not hold the length to be changed. */
    private static final class NoSuchLength extends RuntimeException {
        NoSuchLength(String what) {
            super("the part does not hold " + what);
        }
    }

    /** The number {@code number}'s group finds first in an XML part, one more in its last place. */
    private static Length inXml(String what, String number) {
        Pattern pattern = Pattern.compile(number, Pattern.DOTALL);
        return new Length(what, "", part -> {
            String xml = new String(part, StandardCharsets.UTF_8);
            Matcher found = pattern.matcher(xml);
            if (!found.find()) {
                throw new NoSuchLength(what);
            }
            BigDecimal length = new BigDecimal(found.group(1));
            return (xml.substring(0, found.start(1)) + length.add(length.ulp()).toPlainString()
                    + xml.substring(found.end(1))).getBytes(StandardCharsets.UTF_8);
        });
    }

    /** The same in one part of a package within the package. */
    private static Length inWorkbook(String what, String within, String number) {
        Length inPart = inXml(what, number);
        return new Length(what, within, workbook -> {
            try {
                return changed(workbook, parts -> {
                    if (parts.computeIfPresent(within, (name, xml) -> inPart.change().apply(xml)) == null) {
                        throw new NoSuchLength(what);
                    }
                });
            } catch (IOException unreadable) {
                throw new UncheckedIOException(unreadable);
            }
        });
    }

    /**
     * An embedded font whose second glyph is one unit wider. The export hides the first 32 bytes of
     * a font, its header and the start of its table list; the list's entry for the widths stands
     * behind them, since the list is sorted by name.
     */
    private static byte[] withAWiderGlyph(byte[] font) {
        for (int entry = 44; entry + 16 <= Math.min(font.length, 1024); entry += 16) {
            if (new String(font, entry, 4, StandardCharsets.ISO_8859_1).equals("hmtx")) {
                byte[] wider = font.clone();
                ByteBuffer widths = ByteBuffer.wrap(wider);
                int second = widths.getInt(entry + 8) + 4;
                widths.putShort(second, (short) (widths.getShort(second) + 1));
                return wider;
            }
        }
        throw new NoSuchLength("a glyph's advance");
    }

    /** A picture with one pixel more to the metre across; most pictures of the corpus do not say how many. */
    private static byte[] withDenserPixels(byte[] png) {
        ByteBuffer chunks = ByteBuffer.wrap(png.clone());
        for (int chunk = 8; chunk + 12 <= png.length; chunk += 12 + chunks.getInt(chunk)) {
            if (new String(png, chunk + 4, 4, StandardCharsets.ISO_8859_1).equals("pHYs")) {
                chunks.putInt(chunk + 8, chunks.getInt(chunk + 8) + 1);
                return chunks.array();
            }
        }
        throw new NoSuchLength("how many of its pixels a metre holds");
    }

    /** The kind of a part: its name with every number in it read as one. */
    private static String kind(String part) {
        return part.replaceAll("\\d+", "N");
    }

    private static Set<String> kinds(Map<String, byte[]> documents) throws IOException {
        Set<String> kinds = new TreeSet<>();
        for (Map.Entry<String, byte[]> document : documents.entrySet()) {
            DocxPackageComparison.entries(document.getKey(), document.getValue())
                    .forEach(part -> kinds.add(kind(part.name())));
        }
        return kinds;
    }

    /** The kinds of part the documents hold that stand in neither list. */
    private static Set<String> unlisted(Map<String, byte[]> documents) throws IOException {
        Set<String> kinds = kinds(documents);
        kinds.removeAll(A_LENGTH_OF.keySet());
        kinds.removeAll(NO_LENGTH_IN.keySet());
        return kinds;
    }

    /** The elements and attributes of a part without a length that its list does not hold. */
    private static Set<String> namesNotKnown(Entry part) throws XMLStreamException {
        Set<String> names = names(part);
        names.removeAll(NO_LENGTH_IN.get(kind(part.name())));
        return names;
    }

    /** Every element an XML part uses, and every attribute, with an {@code @} before it. */
    private static Set<String> names(Entry part) throws XMLStreamException {
        Set<String> names = new TreeSet<>();
        XMLStreamReader xml = XMLInputFactory.newInstance().createXMLStreamReader(new ByteArrayInputStream(part.bytes()));
        while (xml.hasNext()) {
            if (xml.next() == XMLStreamConstants.START_ELEMENT) {
                names.add(xml.getLocalName());
                for (int i = 0; i < xml.getAttributeCount(); i++) {
                    names.add("@" + xml.getAttributeLocalName(i));
                }
            }
        }
        return names;
    }
}
