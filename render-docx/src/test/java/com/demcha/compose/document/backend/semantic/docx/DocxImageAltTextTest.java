package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.ImageBuilder;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.image.DocumentImageData;
import com.demcha.compose.document.node.InlineImageAlignment;
import com.demcha.compose.document.node.InlineImageRun;
import com.demcha.compose.document.node.LayerAlign;
import com.demcha.compose.document.node.ListMarker;
import com.demcha.compose.document.output.DocumentHeaderFooterZone;
import com.demcha.compose.document.output.DocumentPageZone;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.table.DocumentTableCell;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.xmlbeans.XmlCursor;
import org.apache.xmlbeans.XmlObject;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import javax.xml.namespace.QName;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A picture's alternative text is written as its description — {@code wp:docPr/@descr} and
 * {@code pic:cNvPr/@descr}, which Word shows as the picture's Alt Text and a screen reader reads
 * out — on every path the export writes an author's picture by: a block picture in the flow, in a
 * table cell and with no layout behind it; one drawn where the page puts it, beside the text it
 * labels; a page zone's picture; an inline picture in a paragraph, a list item and a list's marker.
 *
 * <p>A picture with none is written as before: a block picture keeps the name POI describes it
 * by, a drawn one stays undescribed, a zone's and an inline one keep an empty description.</p>
 */
class DocxImageAltTextTest {

    private static final String ALT = "Quarterly revenue, up 12%";
    private static final byte[] PNG = png(40, 20);
    private static final String DOCX_PICTURE = "http://schemas.openxmlformats.org/drawingml/2006/picture";
    private static final String DRAWING = "http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing";

    @Test
    void aBlockPictureInTheFlowIsDescribedByItsAltText() throws Exception {
        Exported exported = export(page -> page.addImage(image -> picture(image).altText(ALT)));

        assertThat(exported.descriptions()).containsExactly(new Described(ALT, ALT));
    }

    @Test
    void aBlockPictureWithNoAltTextKeepsTheNamePoiGivesIt() throws Exception {
        Exported exported = export(page -> page.addImage(image -> picture(image)));

        assertThat(exported.descriptions()).containsExactly(new Described("image", "image"));
    }

    @Test
    void aBlockPictureWithNoLayoutBehindItIsDescribedByItsAltText() throws Exception {
        XWPFDocument document = DocxExports.withoutLayout(400, 600, 20,
                page -> page.addImage(image -> picture(image).altText(ALT)));

        assertThat(descriptions(document.getDocument())).containsExactly(new Described(ALT, ALT));
    }

    @Test
    void aBlockPictureInATableCellIsDescribedByItsAltText() throws Exception {
        Exported exported = export(page -> page.addTable(table -> table.columns(
                        com.demcha.compose.document.table.DocumentTableColumn.fixed(120))
                .rowCells(DocumentTableCell.node(picture(new ImageBuilder()).altText(ALT).build()))));

        assertThat(exported.descriptions()).containsExactly(new Described(ALT, ALT));
    }

    @Test
    void aPictureDrawnBesideItsLabelIsDescribedOnTheDrawingAndThePicture() throws Exception {
        Exported exported = export(page -> labelled(page, ALT));

        assertThat(exported.report().notes())
                .anySatisfy(note -> assertThat(note.detail()).startsWith("drawn beside the text it labels"));
        assertThat(exported.anchoredDescriptions()).containsExactly(new Described(ALT, ALT));
    }

    @Test
    void aPictureDrawnInFrontOfAPanelsFillKeepsItsDescription() throws Exception {
        Exported exported = export(page -> page.addSection(panel -> panel
                .fillColor(com.demcha.compose.document.style.DocumentColor.rgb(238, 243, 249))
                .padding(DocumentInsets.of(6))
                .addLayerStack(stack -> stack
                        .layer(picture(new ImageBuilder()).size(12, 12).altText(ALT).build(), LayerAlign.CENTER_LEFT)
                        .layer(new ParagraphBuilder().text("Label").margin(new DocumentInsets(0, 0, 0, 18)).build(),
                                LayerAlign.CENTER_LEFT))));

        assertThat(exported.anchoredInFront()).as("drawn in front of the panel's fill").isNotEmpty();
        assertThat(exported.anchoredDescriptions()).containsExactly(new Described(ALT, ALT));
    }

    @Test
    void aDrawnPicturesCopiesKeepItsDescription() {
        DocxDrawings.Shape picture = DocxDrawings.Shape.picture(10, 10, 20, 20, 0, "rId9", ALT);

        assertThat(List.of(picture.inFront(), picture.holding("<w:p/>", 0, 0),
                picture.strokedWith(null, null), picture.dashedWith(null)))
                .extracting(DocxDrawings.Shape::description).containsOnly(ALT);
    }

    @Test
    void aPictureDrawnBesideItsLabelWithNoAltTextStaysUndescribed() throws Exception {
        Exported exported = export(page -> labelled(page, null));

        assertThat(exported.anchoredDescriptions()).containsExactly(new Described(null, null));
    }

    @Test
    void aPageZonesPictureIsDescribedByItsAltText() throws Exception {
        XWPFDocument described = exportWithHeader(ALT).document();
        XWPFDocument plain = exportWithHeader(null).document();

        assertThat(descriptions(described.getHeaderList().get(0)._getHdrFtr())).containsExactly(new Described(ALT, ALT));
        assertThat(descriptions(plain.getHeaderList().get(0)._getHdrFtr())).containsExactly(new Described("", ""));
    }

    @Test
    void anInlinePictureIsDescribedByItsAltText() throws Exception {
        Exported exported = export(page -> page.addParagraph(paragraph -> paragraph.text("Sales ")
                .inlineImage(DocumentImageData.fromBytes(PNG), 16, 8, InlineImageAlignment.CENTER, 0, null, ALT)
                .inlineImage(DocumentImageData.fromBytes(PNG), 16, 8)));

        assertThat(exported.descriptions()).containsExactly(new Described(ALT, ALT), new Described("", ""));
        assertThat(exported.report().notes()).as("an author's picture is not reported as an icon")
                .noneSatisfy(note -> assertThat(note.subject()).isEqualTo("inline icon"));
    }

    @Test
    void aListItemsAndAMarkersInlinePicturesAreDescribedByTheirAltText() throws Exception {
        Exported exported = export(page -> page.addList(list -> list.hangingIndent(true)
                .item(item -> item.marker(ListMarker.ofRuns(List.of(new InlineImageRun(
                                DocumentImageData.fromBytes(PNG), 8, 8, InlineImageAlignment.CENTER, 0, null,
                                "Done"))))
                        .rich(text -> text.plain("Ship ")
                                .image(DocumentImageData.fromBytes(PNG), 16, 8, InlineImageAlignment.CENTER, 0,
                                        null, ALT)))));

        assertThat(exported.descriptions()).containsExactlyInAnyOrder(new Described("Done", "Done"),
                new Described(ALT, ALT));
    }

    @Test
    void anAltTextIsWrittenAsTheAttributesItHoldsAndWithoutCharactersThatDrawNothing() throws Exception {
        // An attribute's line break is read as a space, as Word reads it: the same on every path.
        String alt = "R&D <chart> \"2026\"\u0007, first\nsecond";
        String kept = "R&D <chart> \"2026\", first second";
        Exported block = export(page -> page.addImage(image -> picture(image).altText(alt)));
        Exported drawn = export(page -> labelled(page, alt));
        Exported inline = export(page -> page.addParagraph(paragraph -> paragraph.text("Sales ")
                .inlineImage(DocumentImageData.fromBytes(PNG), 16, 8, InlineImageAlignment.CENTER, 0, null, alt)));

        assertThat(block.descriptions()).containsExactly(new Described(kept, kept));
        assertThat(drawn.anchoredDescriptions()).containsExactly(new Described(kept, kept));
        assertThat(inline.descriptions()).containsExactly(new Described(kept, kept));
    }

    @Test
    void anAltTextOfOnlyCharactersThatDrawNothingIsNone() throws Exception {
        String nothing = "\u0007\u0008";
        Exported block = export(page -> page.addImage(image -> picture(image).altText(nothing)));
        Exported drawn = export(page -> labelled(page, nothing));
        Exported inline = export(page -> page.addParagraph(paragraph -> paragraph.text("Sales ")
                .inlineImage(DocumentImageData.fromBytes(PNG), 16, 8, InlineImageAlignment.CENTER, 0, null,
                        nothing)));

        assertThat(block.descriptions()).containsExactly(new Described("image", "image"));
        assertThat(drawn.anchoredDescriptions()).containsExactly(new Described(null, null));
        assertThat(inline.descriptions()).containsExactly(new Described("", ""));
    }

    @Test
    void aDrawnPicturesDescriptionIsCleanedWhereItIsWritten() {
        org.openxmlformats.schemas.wordprocessingml.x2006.main.CTDrawing drawing = DocxDrawings.drawingInParagraph(
                DocxDrawings.Shape.picture(10, 10, 20, 20, 0, "rId9", "Chart\u0007 of sales"), 1, 0, 0, 0);

        assertThat(descriptions(drawing)).containsExactly(new Described("Chart of sales", "Chart of sales"));
    }

    /** A picture beside the paragraph it labels, in a layer stack: drawn where the page puts it. */
    private static void labelled(PageFlowBuilder page, String alt) {
        page.addLayerStack(stack -> stack
                .layer(picture(new ImageBuilder()).size(12, 12).altText(alt).build(), LayerAlign.CENTER_LEFT)
                .layer(new ParagraphBuilder().text("Label").margin(new DocumentInsets(0, 0, 0, 18)).build(),
                        LayerAlign.CENTER_LEFT));
    }

    private static ImageBuilder picture(ImageBuilder image) {
        return image.source(DocumentImageData.fromBytes(PNG)).size(40, 20);
    }

    /** A picture's description on its drawing and on the picture itself; {@code null} where absent. */
    record Described(String drawing, String picture) {
    }

    /** The descriptions of the pictures a part holds, in order: each drawing's and its picture's. */
    private static List<Described> descriptions(XmlObject part) {
        List<String> drawings = attributes(part, "declare namespace wp='" + DRAWING + "' .//wp:docPr");
        List<String> pictures = attributes(part, "declare namespace pic='" + DOCX_PICTURE + "' .//pic:cNvPr");
        assertThat(pictures).as("a picture for every drawing").hasSameSizeAs(drawings);
        List<Described> described = new ArrayList<>();
        for (int index = 0; index < drawings.size(); index++) {
            described.add(new Described(drawings.get(index), pictures.get(index)));
        }
        return described;
    }

    private static List<String> attributes(XmlObject part, String path) {
        List<String> values = new ArrayList<>();
        for (XmlObject element : part.selectPath(path)) {
            try (XmlCursor cursor = element.newCursor()) {
                values.add(cursor.getAttributeText(new QName("descr")));
            }
        }
        return values;
    }

    private record Exported(XWPFDocument document, DocxExportReport report) {

        List<Described> descriptions() {
            return DocxImageAltTextTest.descriptions(document.getDocument());
        }

        /** The descriptions of the pictures drawn where the page puts them, anchored rather than inline. */
        List<Described> anchoredDescriptions() {
            List<Described> described = new ArrayList<>();
            for (XmlObject anchor : document.getDocument().selectPath(
                    "declare namespace wp='" + DRAWING + "' .//wp:anchor")) {
                if (anchor.selectPath("declare namespace pic='" + DOCX_PICTURE + "' .//pic:pic").length > 0) {
                    described.addAll(DocxImageAltTextTest.descriptions(anchor));
                }
            }
            return described;
        }

        /** The anchored pictures drawn in front of the text. */
        List<XmlObject> anchoredInFront() {
            List<XmlObject> inFront = new ArrayList<>();
            for (XmlObject anchor : document.getDocument().selectPath(
                    "declare namespace wp='" + DRAWING + "' .//wp:anchor")) {
                try (XmlCursor cursor = anchor.newCursor()) {
                    if ("0".equals(cursor.getAttributeText(new QName("behindDoc")))
                        && anchor.selectPath("declare namespace pic='" + DOCX_PICTURE + "' .//pic:pic").length > 0) {
                        inFront.add(anchor);
                    }
                }
            }
            return inFront;
        }
    }

    private static Exported export(Consumer<PageFlowBuilder> content) throws Exception {
        return export(session -> { }, content);
    }

    private static Exported exportWithHeader(String alt) throws Exception {
        DocumentPageZone header = DocumentPageZone.builder().zone(DocumentHeaderFooterZone.HEADER).height(40)
                .padding(new DocumentInsets(10, 0, 0, 0))
                .content(context -> picture(new ImageBuilder()).name("Logo").altText(alt).build()).build();
        return export(session -> session.chrome().zone(header), page -> page.addParagraph(p -> p.text("Body")));
    }

    private static Exported export(Consumer<DocumentSession> chrome, Consumer<PageFlowBuilder> content)
            throws Exception {
        AtomicReference<DocxExportReport> report = new AtomicReference<>();
        byte[] docx;
        try (DocumentSession session = GraphCompose.document()
                .pageSize(400, 600)
                .margin(DocumentInsets.of(72))
                .create()) {
            chrome.accept(session);
            session.pageFlow(content::accept);
            docx = session.export(new DocxSemanticBackend(report::set));
        }
        assertThat(report.get().notes()).as("laid out: the export reads the layout")
                .noneSatisfy(note -> assertThat(note.subject()).isEqualTo("measured geometry"));
        return new Exported(new XWPFDocument(new ByteArrayInputStream(docx)), report.get());
    }

    private static byte[] png(int width, int height) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", out);
            return out.toByteArray();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
