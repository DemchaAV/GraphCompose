package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.Permission;
import com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.Protection;
import com.demcha.compose.document.backend.fixed.pdf.options.PdfProtectionOptions;
import com.demcha.compose.document.output.DocumentMetadata;
import com.demcha.compose.document.output.DocumentProtection;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;

import static com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.OTHER_OWNER_PASSWORD;
import static com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.OTHER_USER_PASSWORD;
import static com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.OWNER_PASSWORD;
import static com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.USER_PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * What a caller learns, and keeps, when {@code session.render(backend)} refuses a backend whose
 * protection is weaker than the session's; and that a session with other options but no protection
 * is neither refused nor changed. Which pairs are refused is the business of
 * {@link PdfProtectionPathsTest}; what {@code documents()} says is in
 * {@link PdfProtectionInSectionsTest}.
 */
class PdfProtectionRefusalTest {

    private static final String PUBLISHED = "the report published yesterday";

    @TempDir
    Path folder;

    private Path file;
    private DocumentSession session;

    @BeforeEach
    void openASessionWithPasswordsOnly() {
        file = folder.resolve("report.pdf");
        session = GraphCompose.document(file).create();
        session.pageFlow(page -> page.addParagraph("Quarterly report"));
        session.protect(DocumentProtection.builder()
                .userPassword(USER_PASSWORD)
                .ownerPassword(OWNER_PASSWORD)
                .build());
    }

    @AfterEach
    void closeTheSession() {
        session.close();
    }

    @Test
    void aPermissionLeftAtItsDefaultIsNamedWithBothPlacesAndTheWayOut() {
        // The session never mentioned modifying: its default denies it, which the caller cannot
        // be expected to guess.
        assertThat(refusal(samePasswords().canModify(true)))
                .contains("the PDF backend", "the session", "weaker: canModify is true, not false.")
                .contains("Set the same values everywhere you set a protection", "in one place only")
                .contains("that was not set counts with its default")
                .doesNotContain("userPassword", "ownerPassword", "keyLength");
    }

    @Test
    void everySettingThatIsWeakerIsNamedAtOnce() {
        assertThat(refusal(PdfProtectionOptions.builder().canModify(true).canAssemble(true).keyLength(40)))
                .contains("userPassword is not set; ownerPassword is not set; canModify is true, not false; "
                          + "canAssemble is true, not false; keyLength is 40, not 128.");
    }

    @ParameterizedTest
    @CsvSource({"PRINT, canPrint", "COPY_CONTENT, canCopyContent", "MODIFY, canModify", "FILL_FORMS, canFillForms",
            "EXTRACT_FOR_ACCESSIBILITY, canExtractForAccessibility", "ASSEMBLE, canAssemble",
            "PRINT_HIGH_QUALITY, canPrintHighQuality"})
    void eachPermissionGoesByTheNameOfItsSetting(Permission granted, String setting) {
        Protection nothingGranted = Protection.of(USER_PASSWORD, OWNER_PASSWORD).granting(EnumSet.noneOf(Permission.class));
        session.protect(nothingGranted.forSession());

        assertThat(refusal(nothingGranted.granting(EnumSet.of(granted)).forBackend().toBuilder()))
                .contains("weaker: " + setting + " is true, not false. Set");
    }

    @Test
    void aDifferentPasswordIsNamedButNotShown() {
        assertThat(refusal(PdfProtectionOptions.builder()
                .userPassword(OTHER_USER_PASSWORD)
                .ownerPassword(OTHER_OWNER_PASSWORD)))
                .contains("userPassword is a different one; ownerPassword is a different one.");
    }

    @Test
    void aRefusedRenderLeavesTheFileThatWasThere() throws Exception {
        PdfFixedLayoutBackend weaker = backend(samePasswords().canModify(true));
        Files.writeString(file, PUBLISHED);

        assertThat(catchThrowable(() -> session.render(weaker, file))).isInstanceOf(IllegalStateException.class);
        assertThat(catchThrowable(() -> session.render(weaker))).isInstanceOf(IllegalStateException.class);

        assertThat(file).hasContent(PUBLISHED);
        assertThat(folder.toFile().list()).as("files in the folder").containsExactly("report.pdf");
    }

    @Test
    void aRefusedRenderWritesNoFileAndTheSessionCanStillBeRendered() throws Exception {
        assertThat(catchThrowable(() -> session.render(backend(samePasswords().canModify(true)), file)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(folder).isEmptyDirectory();

        session.render(backend(samePasswords()), file);

        try (PDDocument written = Loader.loadPDF(file.toFile(), USER_PASSWORD)) {
            assertThat(written.isEncrypted()).isTrue();
            assertThat(written.getNumberOfPages()).isEqualTo(1);
        }
    }

    @Test
    void aSessionWithATitleButNoProtectionAddsNothingToTheBackendsOwnSettings() throws Exception {
        session.protect(null);
        session.metadata(DocumentMetadata.builder().title("Quarterly report").build());

        try (PDDocument open = Loader.loadPDF(session.render(new PdfFixedLayoutBackend(), null))) {
            assertThat(open.isEncrypted()).isFalse();
            assertThat(open.getDocumentInformation().getTitle()).as("metadata stays the backend's").isNull();
        }
        try (PDDocument locked = Loader.loadPDF(session.render(backend(samePasswords()), null), USER_PASSWORD)) {
            assertThat(locked.isEncrypted()).isTrue();
        }
    }

    /** The message of the refusal, which never holds a password. */
    private String refusal(PdfProtectionOptions.PdfProtectionOptionsBuilder onBackend) {
        Throwable refused = catchThrowable(() -> session.render(backend(onBackend), null));
        assertThat(refused).isInstanceOf(IllegalStateException.class).hasNoCause();
        assertThat(refused.getMessage()).doesNotContain(
                USER_PASSWORD, OWNER_PASSWORD, OTHER_USER_PASSWORD, OTHER_OWNER_PASSWORD);
        return refused.getMessage();
    }

    private static PdfProtectionOptions.PdfProtectionOptionsBuilder samePasswords() {
        return PdfProtectionOptions.builder().userPassword(USER_PASSWORD).ownerPassword(OWNER_PASSWORD);
    }

    private static PdfFixedLayoutBackend backend(PdfProtectionOptions.PdfProtectionOptionsBuilder protection) {
        return PdfFixedLayoutBackend.builder().protect(protection.build()).build();
    }
}
