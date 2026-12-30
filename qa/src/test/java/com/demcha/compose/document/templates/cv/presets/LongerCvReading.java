package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.backend.semantic.docx.DocxSemanticBackend;
import com.demcha.compose.document.backend.fixed.pptx.PptxFixedLayoutBackend;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvEntry;
import com.demcha.compose.document.templates.cv.data.CvIdentity;
import com.demcha.compose.document.templates.cv.data.CvName;
import com.demcha.compose.document.templates.cv.data.CvSection;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.apache.poi.xwpf.usermodel.IBody;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STBrType;

import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the tests of the presets that go on to more pages with two columns on each, {@link NavySidebar}, {@link CharcoalGold}
 * and {@link MidnightNavy}, share: how they change a sample, and how they read its layout, its PDF, its DOCX and its PPTX.
 */
final class LongerCvReading {

    private LongerCvReading() {
    }

    // -- the CV ----------------------------------------------------------

    static CvEntry job(String title, int bullets) {
        return CvEntry.builder(title).subtitle("Harbour Office").date("2020").body(lines(bullets)).build();
    }

    static String lines(int count) {
        return String.join("\n", Collections.nCopies(count, "Kept the books."));
    }

    static CvDocument called(CvDocument cv, CvName name) {
        CvIdentity who = cv.identity();
        return new CvDocument(new CvIdentity(name, who.jobTitle(), who.contact(), who.links(), who.portrait()), cv.placements());
    }

    /** The CV with this section in place of the one with its title. */
    static CvDocument with(CvDocument cv, CvSection section) {
        assertThat(cv.sections()).extracting(CvSection::title).contains(section.title());
        return new CvDocument(cv.identity(), cv.placements().stream()
                .map(placement -> placement.section().title().equals(section.title())
                        ? new CvDocument.Placement(placement.slot(), section) : placement).toList());
    }

    static <T extends CvSection> T section(CvDocument cv, Class<T> type, String title) {
        return cv.sections().stream().filter(section -> section.title().equals(title)).map(type::cast).findFirst().orElseThrow();
    }

    static List<String> codes(String text) {
        return text.chars().mapToObj(character -> String.format("U+%04X", character)).toList();
    }

    // -- its layout ------------------------------------------------------

    static PlacedNode named(LayoutGraph layout, String name) {
        return layout.nodes().stream().filter(node -> name.equals(node.semanticName())).findFirst()
                .orElseThrow(() -> new AssertionError("no node named " + name));
    }

    /** What is drawn and where, to a hundredth of a point; not the boxes the layout keeps for itself. */
    static List<String> drawn(LayoutGraph layout) {
        return layout.fragments().stream().filter(fragment -> !fragment.payload().getClass().getSimpleName().equals("LayoutAnchorPayload"))
                .map(fragment -> String.format(Locale.ROOT, "%s %.2f %.2f %.2f %.2f", fragment.payload().getClass().getSimpleName(),
                        fragment.x(), fragment.y(), fragment.width(), fragment.height())).toList();
    }

    static List<PlacedFragment> texts(LayoutGraph layout, String column) {
        return layout.fragments().stream().filter(fragment -> fragment.payload() instanceof ParagraphFragmentPayload
                && fragment.path().contains("/" + column + "[")).toList();
    }

    static String widthAndPlace(PlacedFragment fragment) {
        return String.format(Locale.ROOT, "%s %.2f %.2f %.2f", fragment.path().replaceAll(".*/|\\[\\d+]$", ""), fragment.x(),
                fragment.width(), fragment.height());
    }

    static List<PlacedFragment> rails(LayoutGraph layout, int page, double width) {
        return layout.fragments().stream().filter(fragment -> fragment.pageIndex() == page
                && Math.abs(fragment.width() - width) < 0.001 && fragment.height() > 1).toList();
    }

    static double middle(PlacedNode node) {
        return node.placementY() + node.placementHeight() / 2;
    }

    static List<String> blocksByPage(LayoutGraph layout) {
        return layout.nodes().stream().filter(node -> node.semanticName() != null)
                .map(node -> node.semanticName() + " on " + node.startPage()).toList();
    }

    /** Where every node of the CV stands under the stacks or rows of this name, on pages counted from this one. */
    static List<String> placed(LayoutGraph layout, String grid, int from) {
        return layout.nodes().stream().filter(node -> node.path().contains("/" + grid))
                .map(node -> String.format(Locale.ROOT, "%s %d %.2f %.2f %.2f %.2f", node.semanticName(), node.startPage() - from,
                        node.placementX(), node.placementY(), node.placementWidth(), node.placementHeight())).toList();
    }

    // -- its files -------------------------------------------------------

    /** A page's text in the order of its content stream, without spaces. */
    static String says(PDDocument pdf, int page) throws Exception {
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setSortByPosition(false);
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        return stripper.getText(pdf).replaceAll("\\s+", "");
    }

    static XWPFDocument docx(DocumentSession session) throws Exception {
        return new XWPFDocument(new ByteArrayInputStream(session.export(new DocxSemanticBackend())));
    }

    /** The letters and digits of the slides, in the order of the file. */
    static String pptx(DocumentSession session) throws Exception {
        StringBuilder slides = new StringBuilder();
        try (XMLSlideShow show = new XMLSlideShow(new ByteArrayInputStream(session.render(new PptxFixedLayoutBackend())))) {
            for (XSLFSlide slide : show.getSlides()) {
                slide.getShapes().stream().filter(XSLFTextShape.class::isInstance)
                        .forEach(shape -> slides.append(((XSLFTextShape) shape).getText()));
            }
        }
        return letters(slides.toString());
    }

    /** The letters and digits of what stands in a body or a cell, in the order of the file. */
    static String text(IBody body) {
        StringBuilder text = new StringBuilder();
        for (IBodyElement element : body.getBodyElements()) {
            if (element instanceof XWPFParagraph paragraph) {
                text.append(paragraph.getText());
            } else if (element instanceof XWPFTable table) {
                table.getRows().forEach(row -> row.getTableCells().forEach(cell -> text.append(text(cell))));
            }
        }
        return letters(text.toString());
    }

    static String letters(String text) {
        return text.replaceAll("[^\\p{L}\\p{N}]+", "").toLowerCase(Locale.ROOT);
    }

    static boolean breaksThePage(XWPFParagraph paragraph) {
        return paragraph.getCTP().getRList().stream().flatMap(run -> run.getBrList().stream())
                .anyMatch(each -> each.getType() == STBrType.PAGE);
    }

    static long twips(Object value) {
        return value == null ? 0 : ((BigInteger) value).longValue();
    }
}
