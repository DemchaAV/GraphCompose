package com.demcha.compose.document.templates.fidelity;

import com.demcha.compose.document.templates.fidelity.DocxPackageComparison.Difference;
import com.demcha.compose.document.templates.fidelity.DocxPackageComparison.Entry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * The comparison finds each way two packages can differ on its own, and names the part it is in:
 * packages put together by hand, alike but for one thing.
 */
class DocxPackageComparisonTest {

    private static final LocalDateTime DATE = LocalDateTime.of(2000, 1, 1, 0, 0);

    private static final Entry BODY = xml("word/document.xml", "<w:p><w:spacing w:before=\"240\"/></w:p>");
    private static final Entry HEADER = xml("word/header1.xml", "<w:hdr/>");
    private static final Entry STYLES = xml("word/styles.xml", "<w:styles/>");

    @Test
    void theSameBytesDoNotDiffer() throws Exception {
        assertThat(DocxPackageComparison.between("probe", packed(BODY, HEADER), packed(BODY, HEADER))).isEmpty();
    }

    @Test
    void aTwipIsNamedWithItsDocumentItsPartAndTheTextAroundIt() throws Exception {
        Entry moved = xml(BODY.name(), "<w:p><w:spacing w:before=\"241\"/></w:p>");

        List<Difference> differences =
                DocxPackageComparison.between("probe", packed(BODY, HEADER), packed(moved, HEADER));

        assertThat(differences).singleElement().satisfies(difference -> assertThat(difference.toString())
                .startsWith("probe, word/document.xml: first at byte 28, of 38 before and 38 now")
                .contains("\"<w:p><w:spacing w:before=\"240\"/></w:p>\" became "
                          + "\"<w:p><w:spacing w:before=\"241\"/></w:p>\""));
    }

    @Test
    void onlyTheTextNearTheDifferenceIsShown() throws Exception {
        String far = "<w:t>" + "a".repeat(500) + "</w:t>";
        Entry before = xml(BODY.name(), far + "<w:ind w:left=\"10\"/>" + far);
        Entry now = xml(BODY.name(), far + "<w:ind w:left=\"11\"/>" + far);

        assertThat(DocxPackageComparison.between("probe", packed(before), packed(now))).singleElement()
                .satisfies(difference -> assertThat(difference.what())
                        .contains("<w:ind w:left=\"10\"/>").contains("<w:ind w:left=\"11\"/>")
                        .contains("\"...a").contains("a...\"").hasSizeLessThan(400));
    }

    @Test
    void everyPartThatDiffersIsNamedWhereverItStands() throws Exception {
        byte[] before = packed(BODY, HEADER, STYLES);
        for (Entry part : List.of(BODY, HEADER, STYLES)) {
            List<Entry> now = new ArrayList<>(List.of(BODY, HEADER, STYLES));
            now.replaceAll(entry -> entry == part ? xml(part.name(), "<other/>") : entry);
            assertThat(DocxPackageComparison.between("probe", before, packed(now))).extracting(Difference::part)
                    .containsExactly(part.name());
        }
        assertThat(DocxPackageComparison.between("probe", before, packed(xml(BODY.name(), "<b/>"),
                xml(HEADER.name(), "<h/>"), xml(STYLES.name(), "<s/>")))).extracting(Difference::part)
                .containsExactly(BODY.name(), HEADER.name(), STYLES.name());
    }

    @Test
    void anotherOrderIsNamed() throws Exception {
        assertThat(DocxPackageComparison.between("probe", packed(BODY, HEADER, STYLES), packed(BODY, STYLES, HEADER)))
                .containsExactly(new Difference("probe", STYLES.name(),
                        "stands in the package where word/header1.xml stood before"));
        // Seen beside a part that is new, too, which alone puts nothing out of order.
        Entry added = xml("word/footer1.xml", "<w:ftr/>");
        assertThat(DocxPackageComparison.between("probe", packed(BODY, HEADER, STYLES),
                packed(added, BODY, STYLES, HEADER))).extracting(Difference::part)
                .containsExactly(added.name(), STYLES.name());
    }

    @Test
    void aPartAddedOrGoneIsNamedAndNothingElse() throws Exception {
        assertThat(DocxPackageComparison.between("probe", packed(BODY, STYLES), packed(BODY, HEADER, STYLES)))
                .containsExactly(new Difference("probe", HEADER.name(), "in the package 0 times before and 1 now"));
        assertThat(DocxPackageComparison.between("probe", packed(BODY, HEADER, STYLES), packed(BODY, STYLES)))
                .containsExactly(new Difference("probe", HEADER.name(), "in the package 1 times before and 0 now"));
    }

    @Test
    void aRepeatedNameIsNamedAndEachOfItsPartsRead() throws Exception {
        byte[] twice = named(packed(HEADER, xml("word/headerX.xml", "<w:hdr/>")), "word/headerX.xml", HEADER.name());
        byte[] twiceOther = named(packed(HEADER, xml("word/headerX.xml", "<w:hdr />")), "word/headerX.xml", HEADER.name());
        assertThat(DocxPackageComparison.entries("probe", twice)).extracting(Entry::name)
                .as("the fixture holds the name twice").containsExactly(HEADER.name(), HEADER.name());

        assertThat(DocxPackageComparison.between("probe", packed(HEADER), twice))
                .containsExactly(new Difference("probe", HEADER.name(), "in the package 1 times before and 2 now"));
        assertThat(DocxPackageComparison.between("probe", twice, twice)).isEmpty();
        assertThat(DocxPackageComparison.between("probe", twice, twiceOther)).as("the second of the two differs")
                .singleElement().satisfies(difference -> assertThat(difference.what()).startsWith("first at byte 6"));
    }

    @Test
    void anotherDateIsNamed() throws Exception {
        assertThat(DocxPackageComparison.between("probe", packed(BODY, HEADER),
                packed(BODY, new Entry(HEADER.name(), DATE.plusDays(1), HEADER.bytes()))))
                .containsExactly(new Difference("probe", HEADER.name(),
                        "dated 2000-01-01T00:00 before and 2000-01-02T00:00 now"));
    }

    @Test
    void aPartThatIsNoTextIsNamedByPlaceAndLength() throws Exception {
        Entry before = new Entry("word/media/image1.png", DATE, new byte[]{1, 2, 3, 4});
        Entry now = new Entry("word/media/image1.png", DATE, new byte[]{1, 2, 9, 4, 5});

        assertThat(DocxPackageComparison.between("probe", packed(before), packed(now)))
                .containsExactly(new Difference("probe", before.name(), "first at byte 2, of 4 before and 5 now"));
    }

    @Test
    void aPartThatOnlyGrewAtItsEndIsNamedAndNotTheArchive() throws Exception {
        Entry longer = xml(HEADER.name(), "<w:hdr/><!---->");

        assertThat(DocxPackageComparison.between("probe", packed(BODY, HEADER), packed(BODY, longer)))
                .containsExactly(new Difference("probe", HEADER.name(),
                        "first at byte 8, of 8 before and 15 now: \"<w:hdr/>\" became \"<w:hdr/><!---->\""));
        assertThat(DocxPackageComparison.between("probe", packed(BODY, longer), packed(BODY, HEADER)))
                .as("and one that lost its end").extracting(Difference::part).containsExactly(HEADER.name());
    }

    @Test
    void aPackageWithinThePackageIsReadToItsOwnPart() throws Exception {
        String workbook = "word/embeddings/Microsoft_Excel_Worksheet1.xlsx";
        Entry sheet = xml("xl/worksheets/sheet1.xml", "<v>1</v>");
        Entry strings = xml("xl/sharedStrings.xml", "<sst/>");
        byte[] before = packed(BODY, new Entry(workbook, DATE, packed(sheet, strings)));
        byte[] now = packed(BODY, new Entry(workbook, DATE, packed(xml(sheet.name(), "<v>2</v>"), strings)));

        assertThat(DocxPackageComparison.between("probe", before, now)).extracting(Difference::document, Difference::part)
                .containsExactly(tuple("probe", workbook + "!/xl/worksheets/sheet1.xml"));
        assertThat(DocxPackageComparison.between("probe", before,
                packed(BODY, new Entry(workbook, DATE, packedAt(Deflater.NO_COMPRESSION, sheet, strings)))))
                .extracting(Difference::part).containsExactly(workbook + "!/" + DocxPackageComparison.ARCHIVE);
    }

    @Test
    void theSamePartsPackedOtherwiseAreNotTheSameFile() throws Exception {
        assertThat(DocxPackageComparison.between("probe", packed(BODY), packedAt(Deflater.NO_COMPRESSION, BODY)))
                .singleElement().satisfies(difference -> {
                    assertThat(difference.part()).isEqualTo(DocxPackageComparison.ARCHIVE);
                    assertThat(difference.what()).startsWith("every part is alike and the file is not: first at byte ");
                });
    }

    @Test
    void aFileThatIsNoPackageIsRefusedEvenAgainstItself() {
        byte[] none = "not a package".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> DocxPackageComparison.between("probe", none, none))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("probe");
    }

    @Test
    void aFileCutShortIsRefusedByItsName() throws Exception {
        byte[] whole = packed(BODY, HEADER);
        byte[] cut = Arrays.copyOf(whole, BODY.name().length() + 40);

        assertThatThrownBy(() -> DocxPackageComparison.between("probe", whole, cut))
                .isInstanceOf(IOException.class).hasMessageStartingWith("probe cannot be read after 0 of its parts");
    }

    @Test
    void twoFoldersAreComparedDocumentByDocumentAndEachOneMissingIsNamed(@TempDir Path before, @TempDir Path now)
            throws Exception {
        Entry other = xml(BODY.name(), "<w:p/>");
        write(before, "alike", packed(BODY));
        write(now, "alike", packed(BODY));
        write(before, "changed", packed(BODY));
        write(now, "changed", packed(other));
        write(before, "gone", packed(BODY));
        write(now, "new", packed(BODY));

        assertThat(DocxPackageComparison.betweenFolders(before, now)).extracting(Difference::document, Difference::part)
                .containsExactly(tuple("changed.docx", BODY.name()), tuple("gone.docx", DocxPackageComparison.DOCUMENT),
                        tuple("new.docx", DocxPackageComparison.DOCUMENT));
    }

    @Test
    void aFolderThatIsMissingOrHoldsNoDocumentIsRefused(@TempDir Path before, @TempDir Path now) throws Exception {
        write(now, "probe", packed(BODY));
        Files.writeString(before.resolve("probe.pdf"), "a PDF is no document to compare");

        assertThatThrownBy(() -> DocxPackageComparison.betweenFolders(before, now))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("holds no exported document");
        assertThatThrownBy(() -> DocxPackageComparison.betweenFolders(now, before))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("holds no exported document");
        assertThatThrownBy(() -> DocxPackageComparison.betweenFolders(before.resolve("missing"), now))
                .isInstanceOf(IllegalStateException.class).hasMessageStartingWith("no folder of exported documents");
    }

    private static void write(Path folder, String stem, byte[] docx) throws IOException {
        Files.write(folder.resolve(stem + ".docx"), docx);
    }

    private static Entry xml(String name, String content) {
        return new Entry(name, DATE, content.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] packed(Entry... entries) throws IOException {
        return packed(List.of(entries));
    }

    private static byte[] packed(List<Entry> entries) throws IOException {
        return packedAt(Deflater.DEFAULT_COMPRESSION, entries.toArray(Entry[]::new));
    }

    private static byte[] packedAt(int level, Entry... entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.setLevel(level);
            for (Entry entry : entries) {
                ZipEntry written = new ZipEntry(entry.name());
                written.setTimeLocal(entry.time());
                zip.putNextEntry(written);
                zip.write(entry.bytes());
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    /** An archive with an entry's name written over by another of its length, which the zip writer would refuse. */
    private static byte[] named(byte[] archive, String name, String other) {
        assertThat(other).hasSameSizeAs(name);
        return new String(archive, StandardCharsets.ISO_8859_1).replace(name, other).getBytes(StandardCharsets.ISO_8859_1);
    }
}
