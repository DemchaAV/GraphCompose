package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.document.backend.fixed.pdf.PdfProtectionExport.ExportPath;
import com.demcha.compose.document.backend.fixed.pdf.PdfProtectionExport.Kind;
import com.demcha.compose.document.backend.fixed.pdf.PdfProtectionExport.Text;
import com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.PageContent;
import com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.Permission;
import com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.Protection;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import static com.demcha.compose.document.backend.fixed.pdf.LetterSpacedPdf.letterSpacedResources;
import static com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.OTHER_OWNER_PASSWORD;
import static com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.OTHER_USER_PASSWORD;
import static com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.OWNER_PASSWORD;
import static com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.USER_PASSWORD;
import static com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.assertCarries;
import static com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.contentOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * The PDF exports of a session, of {@code documents()} and of a backend called directly, against
 * the protections that can be set on them.
 *
 * <p>A protection that does not arrive leaves a file that opens for anyone and says nothing
 * about it, so each file is opened the way its receivers would open it: with no password, a
 * wrong one, the user's and the owner's. What is asked for has to be what the file carries,
 * whichever call wrote it and in whichever of its places the protection was set.</p>
 *
 * <p>Every row is held to its right outcome. The warning for a protection that keeps nobody out
 * is tested in {@link PdfProtectionWarningTest}.</p>
 */
class PdfProtectionPathsTest {

    /** Unprotected renders to compare with, kept by what was exported: they depend on nothing else. */
    private static final Map<List<Object>, List<PageContent>> UNPROTECTED_PAGES = new HashMap<>();
    private static final Map<Text, byte[]> UNPROTECTED_PICTURES = new HashMap<>();

    @TempDir
    Path folder;

    // --- the table ------------------------------------------------------------------------------

    static Stream<Cell> cells() {
        return Stream.of(everyPathPlaceAndProtection(), weakerSettingsWritten(), strongerSettingsWritten(),
                permissionsOneAtATime(), keyLengths(), passwordsThatAddNothing()).flatMap(List::stream);
    }

    /**
     * Every path, with one protection set in each place the path has. The texts that are saved
     * twice ask whether the encryption waited, which one protection with both passwords answers.
     */
    private static List<Cell> everyPathPlaceAndProtection() {
        Map<String, Protection> protections = new LinkedHashMap<>();
        protections.put("user password", Protection.of(USER_PASSWORD, null));
        protections.put("owner password", Protection.of(null, OWNER_PASSWORD));
        protections.put("user and owner password", Protection.of(USER_PASSWORD, OWNER_PASSWORD));
        protections.put("permissions without a password", Protection.of(null, null));
        List<Cell> cells = new ArrayList<>();
        for (Text text : Text.values()) {
            Set<String> asked = text == Text.PLAIN ? protections.keySet() : Set.of("user and owner password");
            for (ExportPath path : ExportPath.values()) {
                cells.add(new Cell(path, "nowhere", "no protection", null, null, null, text, false));
                for (String label : asked) {
                    Protection set = protections.get(label);
                    if (path.kind.combinesSections) {
                        cells.add(new Cell(path, "first section", label, set, null, null, text, false));
                        cells.add(new Cell(path, "second section", label, null, set, null, text, false));
                        cells.add(new Cell(path, "both sections", label, set, set, null, text, false));
                    } else {
                        cells.add(new Cell(path, "session", label, set, null, null, text, false));
                    }
                    if (path.kind.takesBackend) {
                        cells.add(new Cell(path, "backend", label, null, null, set, text, false));
                    }
                    if (path.kind == Kind.DOCUMENTS_WITH_BACKEND) {
                        cells.add(new Cell(path, "first section and backend", label, set, null, set, text, false));
                        cells.add(new Cell(path, "second section and backend", label, null, set, set, text, false));
                    } else if (path.kind.takesBackend) {
                        cells.add(new Cell(path, "session and backend", label, set, null, set, text, false));
                    }
                }
            }
        }
        return cells;
    }

    /** Two places that differ, where writing the one that wins gives away what the other keeps. */
    private static List<Cell> weakerSettingsWritten() {
        Protection both = Protection.of(USER_PASSWORD, OWNER_PASSWORD);
        Protection userOnly = Protection.of(USER_PASSWORD, null);
        Protection ownerOnly = Protection.of(null, OWNER_PASSWORD);
        Protection neither = Protection.of(null, null);
        List<Cell> cells = new ArrayList<>();
        addDiffering(cells, "another user password", Protection.of(OTHER_USER_PASSWORD, OWNER_PASSWORD), both, true);
        addDiffering(cells, "another owner password", Protection.of(USER_PASSWORD, OTHER_OWNER_PASSWORD), both, true);
        addDiffering(cells, "owner password instead of user password", ownerOnly, userOnly, true);
        addDiffering(cells, "user password without the owner password", userOnly, both, true);
        addDiffering(cells, "no password instead of user password", neither, userOnly, true);
        addDiffering(cells, "no password instead of owner password", neither, ownerOnly, true);
        for (Permission permission : Permission.values()) {
            addDiffering(cells, permission + ", which the other denies", both.granting(EnumSet.of(permission)),
                    both.granting(EnumSet.noneOf(Permission.class)), true);
        }
        addDiffering(cells, "a shorter key", both.withKeyLength(40), both, true);
        return cells;
    }

    /** Two places that differ, where the one that wins keeps all the other asked for: no conflict. */
    private static List<Cell> strongerSettingsWritten() {
        Protection both = Protection.of(USER_PASSWORD, OWNER_PASSWORD);
        List<Cell> cells = new ArrayList<>();
        addDiffering(cells, "both passwords over none", both, Protection.of(null, null), false);
        addDiffering(cells, "an owner password added", both, Protection.of(USER_PASSWORD, null), false);
        addDiffering(cells, "an unset password over an empty one",
                Protection.of(USER_PASSWORD, null), Protection.of(USER_PASSWORD, ""), false);
        addDiffering(cells, "every permission denied", both.granting(EnumSet.noneOf(Permission.class)), both, false);
        addDiffering(cells, "a longer key", both, both.withKeyLength(40), false);
        return cells;
    }

    /** One row for each pair of places that can differ, with {@code written} in the one that wins. */
    private static void addDiffering(List<Cell> cells, String label, Protection written, Protection other,
                                     boolean weakened) {
        for (ExportPath path : ExportPath.values()) {
            if (path.kind.combinesSections) {
                cells.add(new Cell(path, "first section, differing from the second", label,
                        written, other, null, Text.PLAIN, weakened));
            }
            if (path.kind == Kind.DOCUMENTS_WITH_BACKEND) {
                cells.add(new Cell(path, "first section, differing from the backend", label,
                        written, null, other, Text.PLAIN, weakened));
                cells.add(new Cell(path, "second section, differing from the backend", label,
                        null, written, other, Text.PLAIN, weakened));
                cells.add(new Cell(path, "both sections, differing from the backend", label,
                        written, written, other, Text.PLAIN, weakened));
            } else if (path.kind == Kind.RENDER) {
                cells.add(new Cell(path, "backend, differing from the session", label,
                        other, null, written, Text.PLAIN, weakened));
            } else if (path.kind == Kind.BACKEND_ALONE && !path.pictures) {
                // The session is not involved, so nothing it asked for is weakened.
                cells.add(new Cell(path, "backend, differing from the session", label,
                        other, null, written, Text.PLAIN, false));
            }
        }
    }

    /** One permission granted at a time, so two that were exchanged cannot hide each other. */
    private static List<Cell> permissionsOneAtATime() {
        List<Cell> cells = new ArrayList<>();
        for (Permission permission : Permission.values()) {
            addOnSessionAndOnBackend(cells, "only " + permission,
                    Protection.of(USER_PASSWORD, OWNER_PASSWORD).granting(EnumSet.of(permission)));
        }
        return cells;
    }

    /** The weakest and the strongest key; the main table asks for 128 bits. */
    private static List<Cell> keyLengths() {
        List<Cell> cells = new ArrayList<>();
        for (int bits : new int[]{40, 256}) {
            addOnSessionAndOnBackend(cells, bits + "-bit key",
                    Protection.of(USER_PASSWORD, OWNER_PASSWORD).withKeyLength(bits));
        }
        return cells;
    }

    /** An empty password is worth what an unset one is; so is an owner password that is the user's too. */
    private static List<Cell> passwordsThatAddNothing() {
        List<Cell> cells = new ArrayList<>();
        addOnSessionAndOnBackend(cells, "both passwords empty", Protection.of("", ""));
        addOnSessionAndOnBackend(cells, "empty owner password", Protection.of(USER_PASSWORD, ""));
        addOnSessionAndOnBackend(cells, "empty user password", Protection.of("", OWNER_PASSWORD));
        addOnSessionAndOnBackend(cells, "one password for both", Protection.of(USER_PASSWORD, USER_PASSWORD));
        return cells;
    }

    private static void addOnSessionAndOnBackend(List<Cell> cells, String label, Protection set) {
        cells.add(new Cell(ExportPath.TO_PDF_BYTES, "session", label, set, null, null, Text.PLAIN, false));
        cells.add(new Cell(ExportPath.RENDER_TO_BYTES, "backend", label, null, null, set, Text.PLAIN, false));
    }

    // --- the tests ------------------------------------------------------------------------------

    @ParameterizedTest(name = "{0}")
    @MethodSource("cells")
    void theFileCarriesTheProtectionThatWasAskedFor(Cell cell) throws Exception {
        try (PdfProtectionExport export = cell.open(folder)) {
            // Twice from the same open document: a first export must leave nothing behind.
            for (String turn : List.of("first export", "second export")) {
                try {
                    assertRightOutcome(export, cell);
                } catch (Exception | AssertionError failure) {
                    throw new AssertionError(turn + " of [" + cell + "]: " + failure, failure);
                }
            }
        }
    }

    /**
     * The corrections made between the two saves have to show in the unprotected files, or the
     * rows compared with them no longer cover that route.
     */
    @ParameterizedTest
    @MethodSource("bothBuilders")
    void theArabicAndLetterSpacedRowsTakeTheRouteWithTwoSaves(ExportPath path) throws Exception {
        for (PageContent page : contentOf(unprotected(path, Text.ARABIC))) {
            assertThat(page.glyphMaps()).isNotEmpty().allSatisfy(map -> assertThat(map)
                    .as("letters, not the shaped forms the first save writes")
                    .doesNotContainPattern("<FE[0-9A-Fa-f]{2}>")
                    .containsPattern("<06[0-9A-Fa-f]{2}>"));
        }
        try (PDDocument spaced = Loader.loadPDF(unprotected(path, Text.LETTER_SPACED));
             PDDocument plain = Loader.loadPDF(unprotected(path, Text.PLAIN))) {
            for (PDPage page : spaced.getPages()) {
                assertThat(letterSpacedResources(page)).as("the letter-spaced font, completed").isNotEmpty();
            }
            for (PDPage page : plain.getPages()) {
                assertThat(letterSpacedResources(page)).as("plain text is saved once").isEmpty();
            }
        }
    }

    /** One session and several sections are built, and put off their encryption, by separate code. */
    static Stream<ExportPath> bothBuilders() {
        return Stream.of(ExportPath.TO_PDF_BYTES, ExportPath.DOCUMENTS_TO_BYTES);
    }

    // --- judging one row ------------------------------------------------------------------------

    /**
     * A weaker protection is refused, pictures show the pages of the unprotected document, and a
     * file carries the protection that wins, whole.
     */
    private void assertRightOutcome(PdfProtectionExport export, Cell cell) throws Exception {
        if (cell.weakened()) {
            assertRefused(export);
        } else if (cell.path().pictures) {
            assertThat(Arrays.equals(export.write(), unprotectedPictures(cell)))
                    .as("the pictures are those of the unprotected document").isTrue();
        } else {
            assertCarries(export.write(), cell.written(), unprotectedPages(cell));
        }
    }

    private void assertRefused(PdfProtectionExport export) {
        Throwable thrown = catchThrowable(export::write);
        assertThat(thrown).as("the refusal itself, not a wrapper").isInstanceOf(IllegalStateException.class);
        assertThat(thrown.getMessage()).as("what was refused").containsIgnoringCase("protect");
        List<Throwable> causes = Stream.iterate(thrown, Objects::nonNull, Throwable::getCause).toList();
        assertThat(causes).as("no password in a message").allSatisfy(cause ->
                assertThat(String.valueOf(cause.getMessage())).doesNotContain(
                        USER_PASSWORD, OWNER_PASSWORD, OTHER_USER_PASSWORD, OTHER_OWNER_PASSWORD));
        assertThat(folder).as("the files a refused export leaves").isEmptyDirectory();
    }

    private List<PageContent> unprotectedPages(Cell cell) throws Exception {
        boolean sections = cell.path().kind.combinesSections;
        List<Object> key = List.of(sections, cell.text());
        if (!UNPROTECTED_PAGES.containsKey(key)) {
            List<PageContent> pages = contentOf(unprotected(
                    sections ? ExportPath.DOCUMENTS_TO_BYTES : ExportPath.TO_PDF_BYTES, cell.text()));
            assertThat(pages).hasSize(sections ? 2 : 1)
                    .extracting(PageContent::text).containsOnly(cell.text().content);
            UNPROTECTED_PAGES.put(key, pages);
        }
        return UNPROTECTED_PAGES.get(key);
    }

    private byte[] unprotectedPictures(Cell cell) throws Exception {
        if (!UNPROTECTED_PICTURES.containsKey(cell.text())) {
            byte[] pictures = unprotected(ExportPath.TO_IMAGES, cell.text());
            IntBuffer pixels = ByteBuffer.wrap(pictures).asIntBuffer();
            int[] colours = new int[pixels.remaining()];
            pixels.get(colours);
            assertThat(Arrays.stream(colours).distinct().count()).as("colours in the picture").isGreaterThan(1);
            UNPROTECTED_PICTURES.put(cell.text(), pictures);
        }
        return UNPROTECTED_PICTURES.get(cell.text());
    }

    private byte[] unprotected(ExportPath path, Text text) throws Exception {
        try (PdfProtectionExport export = new PdfProtectionExport(folder, path, text, null, null, null)) {
            return export.write();
        }
    }

    // --- vocabulary -----------------------------------------------------------------------------

    /**
     * One row: a path, and what is asked for in each place it could be set. {@code first} is the
     * session, or the first of two sections; {@code later} is the second section. A row is
     * {@code weakened} when what {@link #written()} answers gives away something another place asked
     * to keep; the right outcome is then to refuse the export.
     */
    record Cell(ExportPath path, String place, String asked, Protection first, Protection later,
                Protection backend, Text text, boolean weakened) {

        /**
         * The protection that wins, or {@code null} for a file that is not encrypted: the
         * backend's when a session renders through one, the first a section declares in
         * {@code documents()}. A backend called directly is never given the session, so what was
         * set there is not its to carry.
         */
        Protection written() {
            return switch (path.kind) {
                case BACKEND_ALONE -> backend;
                case SESSION, RENDER -> backend != null ? backend : first;
                case DOCUMENTS, DOCUMENTS_WITH_BACKEND -> first != null ? first : later != null ? later : backend;
            };
        }

        private PdfProtectionExport open(Path folder) {
            return new PdfProtectionExport(folder, path, text, first, later, backend);
        }

        @Override
        public String toString() {
            return path.label + " | set on: " + place + " | " + asked + " | " + text.label;
        }
    }
}
