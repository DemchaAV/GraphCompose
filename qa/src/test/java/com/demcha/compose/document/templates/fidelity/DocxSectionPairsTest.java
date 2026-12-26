package com.demcha.compose.document.templates.fidelity;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.MultiSectionDocument;
import com.demcha.compose.document.backend.semantic.docx.DocxExportReport;
import com.demcha.compose.document.backend.semantic.docx.DocxSemanticBackend;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.node.DocumentLinkOptions;
import com.demcha.compose.document.output.DocumentHeaderFooter;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.templates.fidelity.DocxDefaultTextRecord.Kind;
import com.demcha.compose.document.templates.fidelity.DocxSectionReading.Runs;
import com.demcha.compose.document.templates.fidelity.DocxSectionReading.WithoutACharacter;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A section of a DOCX comes out the same whatever section stands before it.
 *
 * <p>The export writes the sections of a document one after another through one object, and starts
 * each by putting back what the last one left in it. What is not put back shows only behind some
 * section that leaves something: space owed below a paragraph, a list's number, a header. So every
 * kind of {@link DocxSectionKinds} is exported behind every kind, 441 pairs, and the second section
 * is compared with the same section behind a paragraph: all it writes, read by
 * {@link DocxSectionReading}, and all the export says of it, {@link DocxSectionNotes}.</p>
 *
 * <p>What the 441 show is that nothing of the first section is left in the second. What holds a
 * character is set the same in all of them. What holds none is written the same, and takes its size
 * from a default text that the other sections have a say in: a known defect, held where it stands by
 * {@link DocxDefaultTextRecord}. Text states whatever differs from that default, so behind another
 * default it is written otherwise and set the same; which pairs those are is held too, and all the
 * others are the same as written.</p>
 *
 * <p>What they do not show of every kind is that its text keeps its look when the default is another
 * one. Seven kinds have more text than the timeline, the one kind set in a style of its own, and are
 * their own default behind every kind: text of theirs that stated nothing would come out the same.
 * That is what {@link #everySectionKeepsItsLookBehindALongParagraphInAnotherStyle} shows, in 21 more.</p>
 *
 * <p>None of the kinds has a picture, a link out of the document or a header and footer, and all
 * have the same page. The code that keeps those apart from section to section would be run by none of
 * the pairs, so a few beside the 441 have them, and every kind stands behind a page of another size
 * once.</p>
 *
 * <p>Not seen here: a section that is none of the kinds; what every kind, the paragraph too, leaves
 * behind alike; a document of three sections and what a later section does to an earlier one; and what
 * the file states for the document as a whole, such as its settings and its fonts.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DocxSectionPairsTest {

    private static final int KINDS = 21;
    /** The kind each section is first exported behind, which leaves the least. */
    private static final String PARAGRAPH = "paragraph";
    /** How many pairs the record has differ in what holds no character. */
    private static final int RECORDED = 52;
    /** How many pairs have text that states another part of what it is set in, and is set the same. */
    private static final int WRITTEN_OTHERWISE = 14;

    /** Where a section's header, footer and page margins are read. */
    private static final String HEADER = "section/w:sectPr[1]/w:headerReference[1]";
    private static final String FOOTER = "section/w:sectPr[1]/w:footerReference[1]";
    private static final String MARGINS = "section/w:sectPr[1]/w:pgMar[1]";

    private static final Map<String, Consumer<PageFlowBuilder>> FIRST = DocxSectionKinds.marked("A");
    private static final Map<String, Consumer<PageFlowBuilder>> SECOND = DocxSectionKinds.marked("B");

    private final Map<String, Exported> behindAParagraph = new LinkedHashMap<>();

    @BeforeAll
    void exportEveryKindBehindAParagraph() throws Exception {
        for (String second : SECOND.keySet()) {
            behindAParagraph.put(second, export(PARAGRAPH, second));
        }
    }

    static Set<String> kinds() {
        return FIRST.keySet();
    }

    @ParameterizedTest(name = "behind a {0}")
    @MethodSource("kinds")
    void everySectionIsTheSameBehindThisOneAsBehindAParagraph(String first) throws Exception {
        List<String> differences = new ArrayList<>();
        int compared = 0;
        for (String second : SECOND.keySet()) {
            Exported now = export(first, second);
            differences.addAll(differencesAndTheRecord(DocxDefaultTextRecord.of(first), second,
                    behindAParagraph.get(second), now));
            compared++;
        }
        assertThat(compared).as("the kinds of section compared behind a %s", first).isEqualTo(KINDS);
        assertThat(differences).as("what a section's place behind a %s changes in it", first).isEmpty();
    }

    /**
     * Every kind behind a text longer than its own, in another font, size and colour, which the whole
     * document takes for its default text.
     *
     * <p>Seven kinds have more text than the timeline: the list, the row, the stack, the canvas and the
     * three with text on the next page. In all 441 they bring the default they are set in, and state
     * nothing of it. Here every kind meets a default that is not its own. What holds a character has to
     * state its look and be set the same; what holds none is held to the record, with this default for
     * the one it takes.</p>
     *
     * <p>That the long paragraph is still the longest is held too: the default of each document has to
     * be its style ({@link DocxDefaultTextRecord#LONG_PARAGRAPH}), so a kind that outgrows it is red.</p>
     */
    @Test
    void everySectionKeepsItsLookBehindALongParagraphInAnotherStyle() throws Exception {
        List<String> differences = new ArrayList<>();
        int compared = 0;
        for (String second : SECOND.keySet()) {
            Exported now = export("a " + second + " behind a long paragraph", DocxSectionKinds.longParagraph(),
                    SECOND.get(second));
            differences.addAll(differencesAndTheRecord(DocxDefaultTextRecord.LONG_PARAGRAPH, second,
                    behindAParagraph.get(second), now));
            compared++;
        }
        assertThat(compared).as("the kinds of section compared behind a long paragraph").isEqualTo(KINDS);
        assertThat(differences).as("what a default text in another style changes in a section").isEmpty();
    }

    @Test
    void everyKindStandsInFrontOnce() {
        assertThat(kinds()).hasSize(KINDS).isEqualTo(SECOND.keySet()).isEqualTo(DocxDefaultTextRecord.recorded());
    }

    /** The sections of the pairs all have one page, so what a page's size leaves behind shows in none of them. */
    @Test
    void everySectionIsTheSameBehindAPageOfAnotherSize() throws Exception {
        List<String> differences = new ArrayList<>();
        for (String second : SECOND.keySet()) {
            Exported before = behindAParagraph.get(second);
            Exported now = export("a " + second + " behind a wider page",
                    onAWiderPage(FIRST.get(PARAGRAPH)), session(SECOND.get(second), DocxSectionNotes.SECOND_FLOW));
            differences.addAll(differences(before, now));
            before.asWritten().firstDifference(now.asWritten())
                    .ifPresent(written -> differences.add(now.pair() + ", as written: " + written));
            if (!before.resolved().withoutACharacter().equals(now.resolved().withoutACharacter())) {
                differences.add(now.pair() + ": what holds no character is set otherwise: "
                                + before.resolved().withoutACharacter() + " became " + now.resolved().withoutACharacter());
            }
        }
        assertThat(differences).isEmpty();
    }

    /** The pairs themselves are held to the record one by one; this holds how far the record reaches. */
    @Test
    void theRecordedDefectReachesNoFurtherThanItDid() {
        Kind paragraph = DocxDefaultTextRecord.of(PARAGRAPH);

        assertThat(pairs((first, second) -> DocxDefaultTextRecord.differs(first, second, paragraph)))
                .as("differ in what holds no character").isEqualTo(RECORDED);
        assertThat(pairs((first, second) -> DocxDefaultTextRecord.isWrittenOtherwise(first, second, paragraph)))
                .as("have their text written otherwise").isEqualTo(WRITTEN_OTHERWISE);
    }

    private static long pairs(BiPredicate<Kind, Kind> which) {
        return kinds().stream().map(DocxDefaultTextRecord::of).mapToLong(first -> SECOND.keySet().stream()
                .map(DocxDefaultTextRecord::of).filter(second -> which.test(first, second)).count()).sum();
    }

    /**
     * A timeline's titles bring the document another default text than a paragraph's, so the
     * paragraph behind it states the size it took from the default before. An editor sets it the same.
     */
    @Test
    void aParagraphThatStatesWhatItTookFromTheDefaultTextIsTheSame() throws Exception {
        Exported before = behindAParagraph.get(PARAGRAPH);
        Exported now = export("timeline", PARAGRAPH);

        assertThat(before.asWritten().firstDifference(now.asWritten())).as("as written").isPresent();
        assertThat(before.resolved().firstDifference(now.resolved())).as("with its styles followed").isEmpty();
    }

    @Test
    void aPictureAndALinkAreTheSectionsOwn() throws Exception {
        Consumer<PageFlowBuilder> second = pictureAndLink("B", 0x1A5694, "https://example.org/second");
        Exported before = export("a picture behind a paragraph", FIRST.get(PARAGRAPH), second);
        Exported now = export("a picture behind another",
                pictureAndLink("A", 0xC83C3C, "https://example.org/first"), second);

        assertThat(differences(before, now)).isEmpty();
    }

    @Test
    void aHeaderAndAFooterAreTheSectionsOwn() throws Exception {
        Consumer<DocumentSession> second = headerAndFooter("B");
        Exported before = export("a header behind none", session(FIRST.get(PARAGRAPH), DocxSectionNotes.FIRST_FLOW),
                with(second, session(SECOND.get(PARAGRAPH), DocxSectionNotes.SECOND_FLOW)));
        // On another page than the second's: the right-hand text of both stands by the page's width.
        Exported now = export("a header behind another on a wider page",
                with(headerAndFooter("A"), onAWiderPage(FIRST.get(PARAGRAPH))),
                with(second, session(SECOND.get(PARAGRAPH), DocxSectionNotes.SECOND_FLOW)));

        assertThat(differences(before, now)).isEmpty();
    }

    /**
     * An editor repeats a section's header and footer in the sections after it that have none, so the
     * export gives such a section empty ones: a paragraph without a character on a line of an exact
     * height, at no distance from the page's edge. Nothing else of the section changes.
     */
    @Test
    void aSectionWithoutAHeaderAndAFooterDoesNotTakeTheOnesBefore() throws Exception {
        Exported before = behindAParagraph.get(PARAGRAPH);
        Exported now = export("no header behind one",
                with(headerAndFooter("A"), session(FIRST.get(PARAGRAPH), DocxSectionNotes.FIRST_FLOW)),
                session(SECOND.get(PARAGRAPH), DocxSectionNotes.SECOND_FLOW));
        DocxSectionReading section = now.resolved();

        assertThat(section.withoutACharacter()).allMatch(held -> held.mark() && held.exact())
                .extracting(WithoutACharacter::place)
                .containsExactlyInAnyOrder(HEADER + "/w:p[1]/mark", FOOTER + "/w:p[1]/mark");
        assertThat(lines(section, place -> place.startsWith(HEADER) || place.startsWith(FOOTER)))
                .as("the header and the footer").contains("<w:headerReference r:id=\"what follows\" w:type=\"default\">",
                        "<w:footerReference r:id=\"what follows\" w:type=\"default\">")
                .noneMatch(line -> line.startsWith("\""));
        String margins = String.join("", lines(section, MARGINS::equals));
        assertThat(margins).contains(" w:header=\"0\"", " w:footer=\"0\"");
        assertThat(margins.replace(" w:header=\"0\"", "").replace(" w:footer=\"0\"", "")).as("the other margins")
                .isEqualTo(String.join("", lines(before.resolved(), MARGINS::equals)));

        Predicate<String> besideThem = place -> !place.startsWith(HEADER) && !place.startsWith(FOOTER)
                                                && !place.equals(MARGINS);
        assertThat(lines(section, besideThem)).as("the rest of the section")
                .isEqualTo(lines(before.resolved(), besideThem));
        assertThat(now.notes().ofTheSecond()).isEqualTo(before.notes().ofTheSecond());
        assertThat(now.notes().refused()).isEmpty();
    }

    private static List<String> lines(DocxSectionReading section, Predicate<String> places) {
        return section.lines().stream().filter(line -> places.test(line.place())).map(line -> line.text().strip()).toList();
    }

    /**
     * The {@link #differences} of a kind behind another from itself behind a paragraph, and where the
     * two do not match the record of the default text.
     *
     * @param behind what stands before it in {@code now}
     * @param second the kind
     */
    private static List<String> differencesAndTheRecord(Kind behind, String second, Exported before, Exported now) {
        Kind own = DocxDefaultTextRecord.of(second);
        Kind paragraph = DocxDefaultTextRecord.of(PARAGRAPH);
        List<String> differences = differences(before, now);
        DocxDefaultTextRecord.broken(behind, own, paragraph, before.resolved(), now.resolved())
                .forEach(broken -> differences.add(now.pair() + ": " + broken));
        Optional<String> written = before.asWritten().firstDifference(now.asWritten());
        if (written.isPresent() != DocxDefaultTextRecord.isWrittenOtherwise(behind, own, paragraph)) {
            differences.add(now.pair() + ": " + DocxDefaultTextRecord.NAME + written
                    .map(place -> "is written otherwise, and has no text or the same default text: " + place)
                    .orElse("is written the same, and the default text is another"));
        }
        return differences;
    }

    /** What a section is in one export and is not in another, and what neither section can be charged with. */
    private static List<String> differences(Exported before, Exported now) {
        List<String> differences = new ArrayList<>();
        before.resolved().firstDifference(now.resolved())
                .ifPresent(first -> differences.add(now.pair() + ": " + first));
        if (!before.notes().ofTheSecond().equals(now.notes().ofTheSecond())) {
            differences.add(now.pair() + ": its notes " + before.notes().ofTheSecond() + " became "
                            + now.notes().ofTheSecond());
        }
        before.notes().refused().forEach(refused -> differences.add(before.pair() + ": " + refused));
        now.notes().refused().forEach(refused -> differences.add(now.pair() + ": " + refused));
        return differences;
    }

    /**
     * What an export of two sections wrote for the second of them, and said of it.
     *
     * @param pair      what the sections are, for a message
     * @param asWritten the section with its runs as they state themselves
     * @param resolved  the section with its runs as an editor sets them
     */
    private record Exported(String pair, DocxSectionReading asWritten, DocxSectionReading resolved,
                            DocxSectionNotes notes) {
    }

    private static Exported export(String first, String second) throws Exception {
        return export("a " + second + " behind a " + first, FIRST.get(first), SECOND.get(second));
    }

    private static Exported export(String pair, Consumer<PageFlowBuilder> first, Consumer<PageFlowBuilder> second)
            throws Exception {
        return export(pair, session(first, DocxSectionNotes.FIRST_FLOW), session(second, DocxSectionNotes.SECOND_FLOW));
    }

    /**
     * Exports two sections through a backend of their own, checks both had their layout, and closes them.
     *
     * <p>A section that is a page break or a spacer alone is laid out, and the layout places nothing.
     * The export takes that for no layout and says that the section could not be laid out, which is
     * false. That message is held here to those sections as a known defect, so that of every other one
     * it still means what it says.</p>
     */
    private static Exported export(String pair, DocumentSession first, DocumentSession second) throws Exception {
        List<String> placingNothing = new ArrayList<>();
        AtomicReference<DocxExportReport> report = new AtomicReference<>();
        DocxSemanticBackend backend = DocxSemanticBackend.builder().deterministic(true).reportSink(report::set).build();
        byte[] docx;
        try (first; second; MultiSectionDocument document = GraphCompose.documents().section(first).section(second)
                .create()) {
            if (first.layoutGraph().fragments().isEmpty()) {
                placingNothing.add("section 1");
            }
            if (second.layoutGraph().fragments().isEmpty()) {
                placingNothing.add("section 2");
            }
            docx = document.export(backend);
        }
        assertThat(report.get()).as("%s: the export's report", pair).isNotNull();
        assertThat(report.get().notes().stream().filter(note -> note.subject().equals("measured geometry"))
                .map(DocxExportReport.Note::path)).as("%s: the sections exported without a layout", pair)
                .containsExactlyElementsOf(placingNothing);
        return new Exported(pair, DocxSectionReading.ofTheSecond(pair, docx, Runs.AS_WRITTEN),
                DocxSectionReading.ofTheSecond(pair, docx, Runs.RESOLVED),
                DocxSectionNotes.of(pair, report.get().notes(), docx));
    }

    private static DocumentSession session(Consumer<PageFlowBuilder> content, String flow) {
        return session(content, flow, 360, 340, DocumentInsets.of(24));
    }

    /** A first section on a page wider and taller than every other session's, each margin another. */
    private static DocumentSession onAWiderPage(Consumer<PageFlowBuilder> content) {
        return session(content, DocxSectionNotes.FIRST_FLOW, 500, 420, new DocumentInsets(30, 50, 40, 60));
    }

    private static DocumentSession session(Consumer<PageFlowBuilder> content, String flow, double width, double height,
                                           DocumentInsets margin) {
        DocumentSession session = GraphCompose.document().pageSize(width, height).margin(margin).create();
        session.pageFlow(page -> {
            page.name(flow);
            content.accept(page);
        });
        return session;
    }

    private static DocumentSession with(Consumer<DocumentSession> more, DocumentSession session) {
        more.accept(session);
        return session;
    }

    private static Consumer<DocumentSession> headerAndFooter(String mark) {
        return session -> {
            session.header(DocumentHeaderFooter.builder().leftText(mark + " header").build());
            session.footer(DocumentHeaderFooter.builder().rightText(mark + " footer {page}").build());
        };
    }

    private static Consumer<PageFlowBuilder> pictureAndLink(String mark, int colour, String address) {
        byte[] picture = picture(colour);
        return page -> page.addImage(image -> image.source(picture).size(40, 20))
                .addParagraph(paragraph -> paragraph.inlineText(mark + " ")
                        .inlineLink("a link", new DocumentLinkOptions(address)));
    }

    private static byte[] picture(int colour) {
        BufferedImage image = new BufferedImage(8, 4, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < image.getWidth(); x++) {
            for (int y = 0; y < image.getHeight(); y++) {
                image.setRGB(x, y, colour);
            }
        }
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "png", png);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return png.toByteArray();
    }
}
