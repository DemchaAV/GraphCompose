package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.Shipped;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.dsl.TableBuilder;
import com.demcha.compose.document.node.InlineTextRun;
import com.demcha.compose.document.node.ListMarker;
import com.demcha.compose.document.node.TextAlign;
import com.demcha.compose.document.output.DocumentHeaderFooter;
import com.demcha.compose.document.output.DocumentHeaderFooterZone;
import com.demcha.compose.document.output.DocumentPageZone;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontName;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.ASAP_ITALIC;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.ASAP_REGULAR;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.LATO_REGULAR;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.MONO_BOLD;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.MONO_ITALIC;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.PAIR_BOLD;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.PAIR_REGULAR;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.SHIPPED_ASAP;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.SHIPPED_MONO;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.SHIPPED_PAIR;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.assertCarries;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.bold;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.carries;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.exportSetIn;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.face;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.families;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.fontElements;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.fontParts;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.fontTable;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.latoRegular;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.resource;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The document ships the faces it is set in.
 *
 * <p>A face was named and never shipped, so on a machine without it installed the reader
 * saw a substituted one — measured here, where Lato is not installed, Word swapped it. A
 * substituted face has different glyph widths, so every line breaks somewhere else and the
 * geometry above it stops meaning anything.</p>
 *
 * <p>What is shipped is narrow on purpose: the faces the document uses, and only those. One
 * family's four faces are about two and a half megabytes, which is not a price a document
 * setting a single line in it should pay.</p>
 *
 * @author Artem Demchyshyn
 */
class DocxFontTableTest {

    @Test
    void aBundledFamilyTravelsWithTheDocument() throws Exception {
        try (XWPFDocument document = export(page -> page.addParagraph(p -> p
                .text("Set in Lato")
                .textStyle(DocumentTextStyle.builder().fontName(FontName.LATO).build())))) {

            String table = fontTable(document);
            assertThat(table).contains("w:name=\"Lato\"").contains("<w:embedRegular");
            assertThat(fontParts(document))
                    .as("one face used, one face shipped")
                    .hasSize(1);
        }
    }

    @Test
    void onlyTheFacesTheDocumentUsesAreShipped() throws Exception {
        try (XWPFDocument document = export(page -> page
                .addParagraph(p -> p.text("Regular")
                        .textStyle(DocumentTextStyle.builder().fontName(FontName.LATO).build()))
                .addParagraph(p -> p.text("Bold")
                        .textStyle(DocumentTextStyle.builder().fontName(FontName.LATO)
                                .decoration(DocumentTextDecoration.BOLD).build())))) {

            String table = fontTable(document);
            assertThat(table).contains("<w:embedRegular").contains("<w:embedBold");
            assertThat(table)
                    .as("nothing asked for italic, so italic does not travel")
                    .doesNotContain("<w:embedItalic");
            assertThat(fontParts(document)).hasSize(2);
        }
    }

    @Test
    void aStandardFaceShipsNothingBecauseThereIsNothingToShip() throws Exception {
        // Helvetica is a name, not a file: nothing bundles it, and a reader opening the
        // document gets Word's substitution — the same one a PDF viewer applies.
        try (XWPFDocument document = export(page -> page.addParagraph(p -> p
                .text("Set in Helvetica")
                .textStyle(DocumentTextStyle.builder().fontName(FontName.HELVETICA).build())))) {

            assertThat(fontParts(document)).isEmpty();
            assertThat(partNames(document))
                    .as("and no font table either, rather than an empty one")
                    .noneMatch(name -> name.contains("fontTable"));
        }
    }

    @Test
    void aDocumentThatShipsAFaceAsksTheEditorToSaveItBackWhole() throws Exception {
        // LibreOffice writes the faces back on save only when the settings ask for embedded fonts;
        // measured, its save of a document without the request reopened in substitutes. Subset
        // fonts are never asked for: measured, Word then saved only the characters typed so far,
        // and characters typed after a reopen fell to another face.
        try (XWPFDocument document = export(page -> page.addParagraph("Set in Lato", face(FontName.LATO)))) {
            String settings = DocxSettings.xmlOf(document);

            assertThat(settings).contains("<w:embedTrueTypeFonts/>");
            assertThat(settings).doesNotContain("saveSubsetFonts");
        }
    }

    @Test
    void aDocumentThatShipsNoFaceAsksForNoneOnSave() throws Exception {
        // The request is for the faces the document carries. With it on, an editor's save embeds
        // faces of its own as well (Word 16 added Aptos to a document that shipped faces), which a
        // document that shipped none would then carry.
        try (XWPFDocument document = export(page -> page.addParagraph("Set in Helvetica", face(FontName.HELVETICA)))) {
            assertThat(fontParts(document)).isEmpty();
            assertThat(DocxSettings.xmlOf(document)).doesNotContain("embedTrueTypeFonts");
        }
    }

    @Test
    void aFaceThatMayNotTravelLeavesNoRequestToSaveFacesEither(@TempDir Path folder) throws Exception {
        // A face that may only be previewed and printed is named and refused, so the document
        // ships nothing, and the settings say nothing about keeping it.
        byte[] font = latoRegular();
        int os2 = DocxFontEmbedding.tableOffset(font, "OS/2", 10);
        font[os2 + 8] = 0x00;
        font[os2 + 9] = 0x04;
        assertThat(DocxFontEmbedding.permissionOf(font))
                .as("the fixture's face is the preview-only one the export refuses")
                .isEqualTo(DocxFontEmbedding.Permission.PREVIEW_ONLY);
        Path previewOnly = Files.write(folder.resolve("PreviewOnly.ttf"), font);

        byte[] docx;
        AtomicReference<DocxExportReport> report = new AtomicReference<>();
        try (DocumentSession session = GraphCompose.document().pageSize(400, 600)
                .margin(DocumentInsets.of(20))
                .registerFontFamily("Preview Only", previewOnly).create()) {
            session.pageFlow(page -> page.addParagraph("Set in a face that stays home",
                    DocumentTextStyle.builder().fontName(FontName.of("Preview Only")).size(10).build()));
            docx = session.export(new DocxSemanticBackend(report::set));
        }
        // Refused, not missed: a family that never resolved would ship nothing and ask for
        // nothing as well, without passing the face's terms at all.
        assertThat(report.get().notes())
                .filteredOn(note -> note.subject().equals("embedded font"))
                .singleElement()
                .satisfies(note -> {
                    assertThat(note.severity()).isEqualTo(DocxExportReport.Severity.DROPPED);
                    assertThat(note.detail()).contains("'Preview Only'").contains("reading and printing only");
                });
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docx))) {
            assertThat(fontParts(document)).as("the face was refused").isEmpty();
            assertThat(DocxSettings.xmlOf(document)).doesNotContain("embedTrueTypeFonts");
        }
    }

    @Test
    void aFaceThatMayNotBeEmbeddedIsNamedAndNotShipped(@TempDir Path folder) throws Exception {
        // OS/2 fsType 0x0002: restricted. The page cannot measure such a face either, so the
        // document is written without a layout; the face is named, not shipped.
        byte[] font = latoRegular();
        int os2 = DocxFontEmbedding.tableOffset(font, "OS/2", 10);
        font[os2 + 8] = 0x00;
        font[os2 + 9] = 0x02;
        assertThat(DocxFontEmbedding.permissionOf(font))
                .as("the fixture's face is the restricted one the export refuses")
                .isEqualTo(DocxFontEmbedding.Permission.RESTRICTED);
        Path restricted = Files.write(folder.resolve("Restricted.ttf"), font);

        FontExport exported = exportOneFace(GraphCompose.document().registerFontFamily("Restricted", restricted),
                DocumentTextStyle.builder().fontName(FontName.of("Restricted")).size(10).build());

        assertThat(exported.layoutFailure()).as("the premise: the page could not lay the face out")
                .contains("does not permit embedding");
        assertThat(exported.fontNote()).satisfies(note -> {
            assertThat(note.severity()).isEqualTo(DocxExportReport.Severity.DROPPED);
            assertThat(note.detail()).isEqualTo("'Restricted' does not permit embedding (OS/2 fsType), so a "
                                                + "reader without it installed sees a substituted face");
        });
        assertThat(fontParts(exported.document())).as("the face was refused").isEmpty();
    }

    @Test
    void aFaceWhoseFileCannotBeReadIsNamedAndNotShipped(@TempDir Path folder) throws Exception {
        // The bold face's file is missing: the page cannot lay it out, and the export, written
        // without a layout, names the face it could not read.
        Path regular = Files.write(folder.resolve("Unread-Regular.ttf"), latoRegular());
        Path missing = folder.resolve("Unread-Bold.ttf");

        FontExport exported = exportOneFace(GraphCompose.document().registerFontFamily(
                        com.demcha.compose.font.FontFamilyDefinition.files("Unread", regular).boldPath(missing).build()),
                DocumentTextStyle.builder().fontName(FontName.of("Unread")).size(10)
                        .decoration(DocumentTextDecoration.BOLD).build());

        assertThat(exported.layoutFailure()).as("the premise: the page could not lay the face out").isNotEmpty();
        assertThat(exported.fontNote().detail()).as("the premise: the bold face's file is the one missing")
                .contains("Unread-Bold.ttf");
        assertThat(exported.fontNote()).satisfies(note -> {
            assertThat(note.severity()).isEqualTo(DocxExportReport.Severity.DROPPED);
            assertThat(note.detail()).startsWith("the embedBold face of 'Unread' could not be read (")
                    .contains(missing.toString())
                    .endsWith("), so a reader without it installed sees a substituted face");
        });
        assertThat(fontParts(exported.document())).as("the one face the text is set in, not shipped").isEmpty();
    }

    @Test
    void aFaceWhoseClasspathResourceIsMissingIsNamedAndNotShipped() throws Exception {
        // A classpath source reports a missing resource by throwing an unchecked exception, not
        // an IOException. The export names the face it could not read, as for a missing file,
        // and still writes the document.
        String resource = "fonts/absent/Absent-Regular.ttf";
        assertThat(DocxFontTableTest.class.getResource("/" + resource))
                .as("the premise: the resource is not on the test classpath")
                .isNull();

        FontExport exported = exportOneFace(GraphCompose.document().registerFontFamily(
                        com.demcha.compose.font.FontFamilyDefinition.classpath("Absent", resource).build()),
                DocumentTextStyle.builder().fontName(FontName.of("Absent")).size(10).build());

        assertThat(exported.layoutFailure()).as("the premise: the page could not lay out the missing face")
                .contains(resource);
        assertThat(exported.fontNote()).satisfies(note -> {
            assertThat(note.severity()).isEqualTo(DocxExportReport.Severity.DROPPED);
            assertThat(note.detail()).startsWith("the embedRegular face of 'Absent' could not be read (")
                    .as("the premise: the source failed unchecked, the path this test guards")
                    .contains("IllegalArgumentException")
                    .contains(resource)
                    .endsWith("), so a reader without it installed sees a substituted face");
        });
        assertThat(fontParts(exported.document())).as("the face that could not be read, not shipped").isEmpty();
        assertThat(exported.document().getParagraphs())
                .as("the text is still written")
                .anySatisfy(paragraph -> assertThat(paragraph.getText()).contains("Set in a face that stays home"));
    }

    @Test
    void aFaceOfAnotherTypefaceThanTheFamilysRegularOneIsNamedEditorByEditor() throws Exception {
        // One family, its two slots holding programs of two typefaces. LibreOffice (24.2 and 26.8)
        // draws both paragraphs from the regular program and reads the bold one for neither; Word
        // 16 draws the bold one where no font on the machine answers the name. So the document
        // says what each editor does. It still ships — the export writes the bytes it was given —
        // which is why this is APPROXIMATED and not a refusal.
        FontFamilyDefinition mixed = FontFamilyDefinition.classpath(SHIPPED_MONO, LATO_REGULAR)
                .boldResource(MONO_BOLD).wordFamily("MixedSlots").build();
        try (Shipped shipped = exportSetIn(List.of(mixed),
                List.of(face(SHIPPED_MONO), bold(SHIPPED_MONO)))) {

            // The claim the note makes, read off the two files rather than taken from the note:
            // these really are faces of two typefaces, and the note names each one as the file
            // states it.
            assertThat(typefaceOf(resource(LATO_REGULAR))).isEqualTo("Lato");
            assertThat(typefaceOf(resource(MONO_BOLD))).isEqualTo("IBM Plex Mono");

            // Both faces are in the package: nothing was refused.
            assertThat(fontElements(shipped.document())).singleElement().satisfies(element -> {
                assertThat(element.slots()).containsExactly("embedRegular", "embedBold");
                assertCarries(element.programs().get(0), resource(LATO_REGULAR));
                assertCarries(element.programs().get(1), resource(MONO_BOLD));
            });

            assertThat(shipped.report().notes())
                    .filteredOn(note -> note.subject().equals("embedded font"))
                    .singleElement()
                    .satisfies(note -> {
                        assertThat(note.severity())
                                .as("the face travels, so it is not a loss but the nearest thing "
                                    + "an editor reads")
                                .isEqualTo(DocxExportReport.Severity.APPROXIMATED);
                        assertThat(note.detail())
                                .as("both typefaces named as the two files state them")
                                .contains("the embedBold face of 'MixedSlots' is a face of "
                                          + "'IBM Plex Mono'")
                                .contains("its embedRegular face is a face of 'Lato'");
                        assertThat(note.detail())
                                .as("each editor named with what it was measured to draw")
                                .contains("LibreOffice (24.2 and 26.8) drew a program of another "
                                          + "typeface for neither paragraph")
                                .contains("Word 16 drew it where no font on the machine answered "
                                          + "the name")
                                .as("and Word not said to leave unread a program it was measured to draw")
                                .doesNotContain("neither editor")
                                .doesNotContain("an editor drew the name from the program");
                    });
        }
    }

    @Test
    void aFamilyWithNoRegularFaceOfItsOwnIsNotNamed() throws Exception {
        // The silence the measurement does not reach past: what was measured is an editor drawing
        // a family from the face it reads for the regular slot, and this family ships none — the
        // page sets its text in bold and italic and never in the plain face. Nothing is known about
        // what an editor draws then, so the export says nothing rather than guessing.
        //
        // Two faces ship, of two typefaces, so this is the branch that answers and not the one
        // that returns because there is nothing to compare at all.
        FontFamilyDefinition noPlainFace = FontFamilyDefinition.classpath(SHIPPED_PAIR, PAIR_REGULAR)
                .boldResource(PAIR_BOLD).italicResource(MONO_ITALIC).wordFamily("NoPlainFace").build();
        try (Shipped shipped = exportSetIn(List.of(noPlainFace),
                List.of(bold(SHIPPED_PAIR), italic(SHIPPED_PAIR)))) {

            assertThat(typefaceOf(resource(PAIR_BOLD)))
                    .as("the premise: the two faces that ship are of two typefaces")
                    .isNotEqualTo(typefaceOf(resource(MONO_ITALIC)));
            assertThat(fontElements(shipped.document())).singleElement()
                    .satisfies(element -> {
                        assertThat(element.slots())
                                .as("the slots the page asked for, with no regular face among them")
                                .containsExactly("embedBold", "embedItalic");
                        assertCarries(element.programs().get(0), resource(PAIR_BOLD));
                        assertCarries(element.programs().get(1), resource(MONO_ITALIC));
                    });
            assertThat(shipped.report().notes())
                    .filteredOn(note -> note.subject().equals("embedded font"))
                    .as("no regular face, so no face to say an editor draws instead")
                    .isEmpty();
        }
    }

    @Test
    void aFamilyWhoseFacesAreOfOneTypefaceIsNotNamed() throws Exception {
        // The ordinary case, and the one a wrong reading of the name table would break: the bold
        // face states the same typeface as the regular one, so there is nothing to say. Read as
        // the format means it — the typographic family where a face states one — this holds for
        // all 188 pairs of faces within the 35 bundled families.
        FontFamilyDefinition pair = FontFamilyDefinition.classpath(SHIPPED_PAIR, PAIR_REGULAR)
                .boldResource(PAIR_BOLD).wordFamily("OneTypeface").build();
        try (Shipped shipped = exportSetIn(List.of(pair),
                List.of(face(SHIPPED_PAIR), bold(SHIPPED_PAIR)))) {

            assertThat(typefaceOf(resource(PAIR_REGULAR)))
                    .as("the premise: the two files state one typeface")
                    .isEqualTo(typefaceOf(resource(PAIR_BOLD)))
                    .isEqualTo("Poppins");
            assertThat(fontElements(shipped.document())).singleElement()
                    .satisfies(element -> assertThat(element.slots())
                            .containsExactly("embedRegular", "embedBold"));
            assertThat(shipped.report().notes())
                    .filteredOn(note -> note.subject().equals("embedded font"))
                    .as("a family of one typeface draws no note")
                    .isEmpty();
        }
    }

    @Test
    void aBundledFamilyWhoseItalicStatesAnotherFamilyRecordIsNotNamed() throws Exception {
        // The bundled face that makes the reading matter: AsapCondensed-Italic states
        // 'Asap Condensed Condensed Regular' as its family (name id 1) where its three siblings
        // state 'Asap Condensed', and it is the one bundled face of 130 that states a typographic
        // family (id 16) — 'Asap Condensed'. Read as id 1, this family would be told its italic
        // face is of another typeface, which is false.
        assertThat(typefaceOf(resource(ASAP_ITALIC)))
                .as("read as the format means it, not as the broken family record says")
                .isEqualTo("Asap Condensed")
                .isEqualTo(typefaceOf(resource(ASAP_REGULAR)));

        FontFamilyDefinition asap = FontFamilyDefinition.classpath(SHIPPED_ASAP, ASAP_REGULAR)
                .italicResource(ASAP_ITALIC).wordFamily("AsapBoth").build();
        try (Shipped shipped = exportSetIn(List.of(asap),
                List.of(face(SHIPPED_ASAP), italic(SHIPPED_ASAP)))) {

            assertThat(fontElements(shipped.document())).singleElement()
                    .satisfies(element -> assertThat(element.slots())
                            .containsExactly("embedRegular", "embedItalic"));
            assertThat(shipped.report().notes())
                    .filteredOn(note -> note.subject().equals("embedded font"))
                    .as("no note about a family that is one typeface")
                    .isEmpty();
        }
    }

    /** The typeface a program states, as the export reads it. */
    private static String typefaceOf(byte[] program) {
        return DocxTypeface.typefaceOf(program);
    }

    private static DocumentTextStyle italic(FontName name) {
        return DocumentTextStyle.builder().fontName(name).size(10)
                .decoration(DocumentTextDecoration.ITALIC).build();
    }

    /**
     * A paragraph set in one face, exported: the document, the report's one note on the embedded
     * font, and the layout's failure where the page could not lay the face out, or empty.
     */
    private record FontExport(XWPFDocument document, DocxExportReport.Note fontNote, String layoutFailure) {
    }

    private static FontExport exportOneFace(GraphCompose.DocumentBuilder builder, DocumentTextStyle style) throws Exception {
        AtomicReference<DocxExportReport> report = new AtomicReference<>();
        byte[] docx;
        try (DocumentSession session = builder.pageSize(400, 600).margin(DocumentInsets.of(20)).create()) {
            session.pageFlow(page -> page.addParagraph("Set in a face that stays home", style));
            docx = session.export(new DocxSemanticBackend(report::set));
        }
        DocxExportReport.Note fontNote = report.get().notes().stream()
                .filter(note -> note.subject().equals("embedded font"))
                .reduce((one, two) -> {
                    throw new AssertionError("more than one note on the embedded font");
                })
                .orElseThrow(() -> new AssertionError("no note on the embedded font"));
        String layoutFailure = report.get().notes().stream()
                .filter(note -> note.subject().equals("measured geometry"))
                .map(DocxExportReport.Note::detail)
                .filter(detail -> detail.contains("the layout failed: "))
                .findFirst().orElse("");
        return new FontExport(new XWPFDocument(new ByteArrayInputStream(docx)), fontNote, layoutFailure);
    }

    @Test
    void aFaceSetOnlyInATablesCellBuiltFromANodeTravelsToo() throws Exception {
        // A cell built from a node keeps it in the cell, not among its table's children: read by
        // the children alone, the faces of the cells — a nested table's among them — were named on
        // their runs and never shipped.
        try (XWPFDocument document = export(page -> page
                .addParagraph("Invoice", face(FontName.LATO))
                .addTable(t -> t.autoColumns(1).rowCells(DocumentTableCell.node(new ParagraphBuilder()
                        .text("Consulting").textStyle(face(FontName.POPPINS)).build())))
                .addTable(t -> t.autoColumns(1).rowCells(DocumentTableCell.node(new TableBuilder().autoColumns(1)
                        .rowCells(DocumentTableCell.node(new ParagraphBuilder()
                                .text("Nested").textStyle(face(FontName.PT_SERIF)).build()))
                        .build()))))) {

            assertThat(families(document)).containsExactlyInAnyOrder("Lato", "Poppins", "PT Serif");
        }
    }

    @Test
    void aFaceSetOnlyInAListItemsBlockTravelsToo() throws Exception {
        // A list keeps its items' blocks in the items, not among its children: read by the children
        // alone, a face set only in a block was named on its runs and never shipped.
        try (XWPFDocument document = export(page -> page
                .addParagraph("Invoice", face(FontName.LATO))
                .addList(list -> list.hangingIndent(true).numbered()
                        .item(item -> item.text("one").blocks(b -> b.addParagraph("Consulting", face(FontName.POPPINS))))))) {

            assertThat(families(document)).containsExactlyInAnyOrder("Lato", "Poppins");
        }
    }

    @Test
    void theFacesThePageZonesAndBandsAreSetInTravelToo() throws Exception {
        // The header and footer parts are written from the zones and the bands of text, not from
        // the document's tree.
        byte[] docx;
        try (DocumentSession session = GraphCompose.document().pageSize(400, 600)
                .margin(DocumentInsets.of(20)).create()) {
            session.chrome().zone(DocumentPageZone.footer(24, page -> new ParagraphBuilder().text("Acme")
                    .textStyle(face(FontName.BARLOW)).build()));
            session.chrome().zone(DocumentPageZone.header(24, page -> page.pageNumber(face(FontName.UBUNTU))));
            session.chrome().footer(DocumentHeaderFooter.builder().zone(DocumentHeaderFooterZone.FOOTER)
                    .fontName(FontName.ARSENAL).centerText("Page {page}").build());
            session.pageFlow(page -> page.addParagraph("Invoice", face(FontName.LATO)));
            docx = session.export(new DocxSemanticBackend());
        }
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docx))) {
            assertThat(families(document)).containsExactlyInAnyOrder("Lato", "Barlow", "Ubuntu", "Arsenal");
        }
    }

    @Test
    void theFacesAZoneIsSetInOnItsFirstPageAndOnTheRestBothTravel() throws Exception {
        // Built otherwise for the first page, the zone is written into the first page's footer and
        // the others': each is set in a face of its own.
        byte[] docx;
        try (DocumentSession session = GraphCompose.document().pageSize(300, 200)
                .margin(DocumentInsets.of(30)).create()) {
            session.chrome().zone(DocumentPageZone.footer(20, page -> new ParagraphBuilder()
                    .text(page.isFirst() ? "Cover" : "Running")
                    .textStyle(face(page.isFirst() ? FontName.BARLOW : FontName.UBUNTU)).build()));
            session.pageFlow(page -> {
                for (int line = 0; line < 12; line++) {
                    page.addParagraph("Line " + line, face(FontName.LATO));
                }
            });
            docx = session.export(new DocxSemanticBackend());
        }
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docx))) {
            assertThat(families(document)).containsExactlyInAnyOrder("Lato", "Barlow", "Ubuntu");
        }
    }

    @Test
    void aPageReferenceAndTheRunsOfAListsItemsAndMarkersShipTheirFaces() throws Exception {
        try (XWPFDocument document = export(page -> page
                .addParagraph(p -> p.text("Terms").anchor("terms").textStyle(face(FontName.LATO)))
                .addPageReference("terms", face(FontName.CARLITO), TextAlign.LEFT)
                // A list of plain items keeps its marker of runs as its own; one of items made of
                // runs gives each item its marker.
                .addList(list -> list.textStyle(face(FontName.LATO)).hangingIndent(true)
                        .marker(marker -> marker.style("*", face(FontName.FIRA_SANS)))
                        .items("plain"))
                .addList(list -> list.textStyle(face(FontName.LATO)).hangingIndent(true)
                        .markerFor(1, ListMarker.ofRuns(List.of(new InlineTextRun("-", face(FontName.UBUNTU)))))
                        .addItem(item -> item.plain("plain ").style("rich", face(FontName.ARSENAL)),
                                body -> body.addItem(item -> item.style("deeper", face(FontName.CRIMSON_TEXT))))))) {

            assertThat(families(document)).containsExactlyInAnyOrder(
                    "Lato", "Carlito", "Fira Sans", "Arsenal", "Ubuntu", "Crimson Text");
        }
    }

    @Test
    void theShippedFaceIsTheRealFontBehindItsScrambledHeader() throws Exception {
        try (XWPFDocument document = export(page -> page.addParagraph(p -> p
                .text("Set in Lato")
                .textStyle(DocumentTextStyle.builder().fontName(FontName.LATO).build())))) {

            byte[] part = fontParts(document).get(0);
            byte[] source = latoRegular();

            assertThat(part).hasSameSizeAs(source);
            assertThat(java.util.Arrays.copyOfRange(part, 0, 32))
                    .as("the header is not the font's own")
                    .isNotEqualTo(java.util.Arrays.copyOfRange(source, 0, 32));
            assertThat(java.util.Arrays.copyOfRange(part, 32, part.length))
                    .as("and everything past it is, byte for byte")
                    .isEqualTo(java.util.Arrays.copyOfRange(source, 32, source.length));

            // Unscrambling with the key the table states gives the font back, which is the
            // only thing that makes the part usable.
            java.util.UUID key = java.util.UUID.fromString(
                    fontTable(document).replaceAll("(?s).*w:fontKey=\"\\{([^}]+)\\}\".*", "$1"));
            assertThat(DocxFontEmbedding.obfuscate(part, key).bytes()).isEqualTo(source);
        }
    }

    private static List<String> partNames(XWPFDocument document) throws Exception {
        return document.getPackage().getParts().stream()
                .map(part -> part.getPartName().getName())
                .toList();
    }

    private static XWPFDocument export(Consumer<PageFlowBuilder> content) throws Exception {
        return DocxExports.withLayout(400, 600, 20, content);
    }
}
