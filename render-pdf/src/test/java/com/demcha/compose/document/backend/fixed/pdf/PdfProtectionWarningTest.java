package com.demcha.compose.document.backend.fixed.pdf;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.demcha.compose.document.backend.fixed.pdf.PdfProtectionExport.ExportPath;
import com.demcha.compose.document.backend.fixed.pdf.PdfProtectionExport.Kind;
import com.demcha.compose.document.backend.fixed.pdf.PdfProtectionExport.Text;
import com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.Protection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.OWNER_PASSWORD;
import static com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.USER_PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * A protection without any password gives an encrypted file that opens for anyone, so the log
 * has to say so: once for each file, whichever call wrote it, and only then. What such a file
 * carries is the business of {@link PdfProtectionPathsTest}.
 */
class PdfProtectionWarningTest {

    private static final Protection USER = Protection.of(USER_PASSWORD, null);
    private static final Protection OWNER = Protection.of(null, OWNER_PASSWORD);
    private static final Protection BOTH = Protection.of(USER_PASSWORD, OWNER_PASSWORD);
    private static final Protection NO_PASSWORD = Protection.of(null, null);
    private static final Protection EMPTY_PASSWORDS = Protection.of("", "");

    /** Captures the warnings of every library logger that is on, not only of the one below. */
    private final Logger library = (Logger) LoggerFactory.getLogger("com.demcha.compose");
    /** Off in this module's test configuration. */
    private final Logger render = (Logger) LoggerFactory.getLogger("com.demcha.compose.engine.render");
    private final ListAppender<ILoggingEvent> log = new ListAppender<>();
    private Level renderLevel;

    @TempDir
    Path folder;

    @BeforeEach
    void captureTheLog() {
        renderLevel = render.getLevel();
        render.setLevel(Level.WARN);
        log.start();
        library.addAppender(log);
    }

    @AfterEach
    void releaseTheLog() {
        library.detachAppender(log);
        render.setLevel(renderLevel);
    }

    /** Every path that writes a file, with the protection in each place the path has. */
    static Stream<Cell> filesThatOpenForAnyone() {
        List<Cell> cells = new ArrayList<>();
        for (ExportPath path : ExportPath.values()) {
            if (!path.pictures) {
                addInEachPlace(cells, path, "no password", NO_PASSWORD, Text.PLAIN);
                addInEachPlace(cells, path, "both passwords empty", EMPTY_PASSWORDS, Text.PLAIN);
                addInEachPlace(cells, path, "one password empty", Protection.of("", null), Text.PLAIN);
                // Saved twice, and still one file.
                addInEachPlace(cells, path, "no password", NO_PASSWORD, Text.ARABIC);
                addInEachPlace(cells, path, "no password", NO_PASSWORD, Text.LETTER_SPACED);
            }
        }
        return cells.stream();
    }

    /** Files with a password or without a protection, and pictures of any document. */
    static Stream<Cell> nothingToWarnAbout() {
        List<Cell> cells = new ArrayList<>();
        for (ExportPath path : ExportPath.values()) {
            cells.add(new Cell(path, "nowhere", "no protection", null, null, null, Text.PLAIN));
            addInEachPlace(cells, path, "user password", USER, Text.PLAIN);
            addInEachPlace(cells, path, "owner password", OWNER, Text.PLAIN);
            addInEachPlace(cells, path, "user and owner password", BOTH, Text.PLAIN);
            if (path.pictures) {
                addInEachPlace(cells, path, "no password", NO_PASSWORD, Text.PLAIN);
            }
            // The protection that is written has a password; the one it replaces does not matter.
            if (path.kind == Kind.RENDER) {
                cells.add(new Cell(path, "backend, over a session without a password", "both",
                        NO_PASSWORD, null, BOTH, Text.PLAIN));
            } else if (path.kind.combinesSections) {
                cells.add(new Cell(path, "first section, over a second without a password", "both",
                        BOTH, NO_PASSWORD, null, Text.PLAIN));
            }
        }
        return cells.stream();
    }

    /** The protection that wins has no password, but another place has one. */
    static Stream<Cell> refusedExports() {
        List<Cell> cells = new ArrayList<>();
        for (ExportPath path : ExportPath.values()) {
            if (path.kind == Kind.RENDER) {
                cells.add(new Cell(path, "backend", "no password", USER, null, NO_PASSWORD, Text.PLAIN));
            } else if (path.kind.combinesSections) {
                cells.add(new Cell(path, "first section", "no password", NO_PASSWORD, USER, null, Text.PLAIN));
            }
        }
        return cells.stream();
    }

    private static void addInEachPlace(List<Cell> cells, ExportPath path, String label, Protection set, Text text) {
        if (path.kind.combinesSections) {
            cells.add(new Cell(path, "first section", label, set, null, null, text));
            cells.add(new Cell(path, "second section", label, null, set, null, text));
        } else if (path.kind != Kind.BACKEND_ALONE) {
            cells.add(new Cell(path, "session", label, set, null, null, text));
        }
        if (path.kind.takesBackend) {
            cells.add(new Cell(path, "backend", label, null, null, set, text));
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("filesThatOpenForAnyone")
    void eachFileThatOpensForAnyoneIsNamedOnceInTheLog(Cell cell) throws Exception {
        try (PdfProtectionExport export = cell.open(folder)) {
            export.write();
            assertThat(log.list).as("warnings for the first file of [%s]", cell).hasSize(1);
            export.write();
        }
        assertThat(log.list).as("warnings for two files of [%s]", cell).hasSize(2).allSatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage())
                    .contains("the PDF opens for anyone", "its permissions cannot be relied on", "has no password")
                    .contains("Set ownerPassword to put the permissions in force, "
                              + "and userPassword as well if the file must ask for a password");
        });
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("nothingToWarnAbout")
    void noOtherExportIsWarnedAbout(Cell cell) throws Exception {
        try (PdfProtectionExport export = cell.open(folder)) {
            assertThat(export.write()).isNotEmpty();
        }
        assertThat(log.list).as("warnings for [%s]", cell).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("refusedExports")
    void aRefusedExportWritesNoFileToWarnAbout(Cell cell) throws Exception {
        try (PdfProtectionExport export = cell.open(folder)) {
            assertThat(catchThrowable(export::write)).isInstanceOf(IllegalStateException.class);
        }
        assertThat(log.list).as("warnings for [%s]", cell).isEmpty();
    }

    /** One export; the places are those of {@link PdfProtectionExport}. */
    record Cell(ExportPath path, String place, String asked, Protection first, Protection later,
                Protection backend, Text text) {

        private PdfProtectionExport open(Path folder) {
            return new PdfProtectionExport(folder, path, text, first, later, backend);
        }

        @Override
        public String toString() {
            return path.label + " | set on: " + place + " | " + asked + " | " + text.label;
        }
    }
}
