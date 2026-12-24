package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.MultiSectionDocument;
import com.demcha.compose.document.api.MultiSectionDocumentBuilder;
import com.demcha.compose.document.backend.fixed.pdf.options.PdfMetadataOptions;
import com.demcha.compose.document.backend.fixed.pdf.options.PdfProtectionOptions;
import com.demcha.compose.document.output.DocumentMetadata;
import com.demcha.compose.document.output.DocumentProtection;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.OTHER_USER_PASSWORD;
import static com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.OWNER_PASSWORD;
import static com.demcha.compose.document.backend.fixed.pdf.PdfProtectionReading.USER_PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * What a caller of {@code documents()} learns, and keeps, when the protections of its sections and
 * of the backend do not go together; and where the metadata comes from when they do. Which pairs
 * are refused is the business of {@link PdfProtectionPathsTest}.
 */
class PdfProtectionInSectionsTest {

    private static final String PUBLISHED = "the report published yesterday";

    @TempDir
    Path folder;

    @Test
    void sectionsThatDifferGoByTheirNumbersAndTheWayOutIsGiven() throws Exception {
        // The first section has no protection and still counts: the caller finds section 2 by
        // counting the sections, not the protected ones.
        try (MultiSectionDocument document = documents(
                section(null), section(passwords().canModify(true)), section(passwords()))) {
            assertThat(refusal(document::toPdfBytes)).isEqualTo(
                    "The protection set on section 2 would replace the one set on section 3, and it is weaker: "
                    + "canModify is true, not false. Set the same values everywhere you set a protection, or set it "
                    + "in one place only. A permission or key length that was not set counts with its default.");
        }
    }

    @Test
    void aThirdSectionIsComparedAndNamedByItsOwnNumber() throws Exception {
        try (MultiSectionDocument document = documents(section(passwords()), section(passwords()),
                section(DocumentProtection.builder().userPassword(OTHER_USER_PASSWORD).ownerPassword(OWNER_PASSWORD)))) {
            assertThat(refusal(document::toPdfBytes))
                    .contains("set on section 1 would replace the one set on section 3, "
                              + "and it is weaker: userPassword is a different one. Set");
        }
    }

    @Test
    void aSectionWithoutTheUserPasswordOfTheBackendIsRefused() throws Exception {
        try (MultiSectionDocument document = documents(
                section(null), section(DocumentProtection.builder().ownerPassword(OWNER_PASSWORD)))) {
            assertThat(refusal(() -> document.toPdfBytes(backend(samePasswords()))))
                    .contains("set on section 2 would replace the one set on the PDF backend, "
                              + "and it is weaker: userPassword is not set. Set");
        }
    }

    @Test
    void aPermissionTheBackendLeftAtItsDefaultIsRefused() throws Exception {
        // The backend never mentioned modifying: its default denies it, which the caller cannot
        // be expected to guess.
        try (MultiSectionDocument document = documents(section(passwords().canModify(true)))) {
            assertThat(refusal(() -> document.toPdfBytes(backend(samePasswords()))))
                    .contains("set on section 1 would replace the one set on the PDF backend, "
                              + "and it is weaker: canModify is true, not false. Set")
                    .contains("that was not set counts with its default");
        }
    }

    @Test
    void aSectionStricterThanTheBackendIsWrittenWhole() throws Exception {
        // The other way round from session.render(backend), where the backend wins and this pair
        // is refused: here the section wins, and it gives nothing away.
        try (MultiSectionDocument document = documents(section(passwords()));
             PDDocument written = Loader.loadPDF(
                     document.toPdfBytes(backend(samePasswords().canModify(true))), USER_PASSWORD)) {
            AccessPermission access = written.getCurrentAccessPermission();
            assertThat(access.isOwnerPermission()).as("opened with the user password").isFalse();
            assertThat(access.canModify()).isFalse();
        }
    }

    @Test
    void placesThatAreNotWrittenAreNotComparedWithEachOther() throws Exception {
        // Section 2 alone would be refused beside section 3 and beside the backend.
        try (MultiSectionDocument document = documents(
                section(passwords()), section(passwords().canModify(true)), section(passwords()));
             PDDocument written = Loader.loadPDF(document.toPdfBytes(backend(samePasswords())), USER_PASSWORD)) {
            assertThat(written.getNumberOfPages()).isEqualTo(3);
            assertThat(written.getCurrentAccessPermission().canModify()).isFalse();
        }
    }

    @Test
    void aRefusedWriteLeavesTheStreamEmpty() throws Exception {
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        try (MultiSectionDocument document = documents(section(passwords().canModify(true)), section(passwords()))) {
            refusal(() -> document.writePdf(stream));
            refusal(() -> document.writePdf(new PdfFixedLayoutBackend(), stream));
        }
        assertThat(stream.size()).as("bytes written").isZero();
    }

    @Test
    void aRefusedBuildLeavesTheFileThatWasThere() throws Exception {
        Path file = Files.writeString(folder.resolve("report.pdf"), PUBLISHED);
        try (MultiSectionDocument document = documents(GraphCompose.documents(file),
                section(passwords().canModify(true)), section(passwords()))) {
            refusal(document::buildPdf);
            refusal(() -> document.buildPdf(file));
        }
        assertThat(file).hasContent(PUBLISHED);
        assertThat(folder.toFile().list()).as("files in the folder").containsExactly("report.pdf");
    }

    @Test
    void aRefusedBuildWritesNoFile() throws Exception {
        try (MultiSectionDocument document = documents(GraphCompose.documents(folder.resolve("report.pdf")),
                section(passwords().canModify(true)), section(passwords()))) {
            refusal(document::buildPdf);
            refusal(() -> document.buildPdf(folder.resolve("other.pdf")));
        }
        assertThat(folder).isEmptyDirectory();
    }

    @Test
    void afterARefusalTheSameDocumentIsWrittenThroughABackendThatAgrees() throws Exception {
        try (MultiSectionDocument document = documents(section(passwords()), section(passwords()))) {
            refusal(() -> document.toPdfBytes(backend(samePasswords().canPrint(false))));

            try (PDDocument written = Loader.loadPDF(document.toPdfBytes(backend(samePasswords())), USER_PASSWORD)) {
                assertThat(written.isEncrypted()).isTrue();
                assertThat(written.getNumberOfPages()).isEqualTo(2);
            }
        }
    }

    @Test
    void theMetadataIsThatOfTheFirstSectionThatHasAnyWhereverTheProtectionComesFrom() throws Exception {
        PdfFixedLayoutBackend titled = PdfFixedLayoutBackend.builder()
                .metadata(PdfMetadataOptions.builder().title("backend").build())
                .protect(samePasswords().build())
                .build();
        try (MultiSectionDocument unprotectedFirst = documents(
                section(null), titled("second", section(null)), titled("third", section(passwords())));
             MultiSectionDocument protectedFirst = documents(
                     section(passwords()), titled("second", section(passwords())), titled("third", section(null)))) {
            assertThat(titleOf(unprotectedFirst.toPdfBytes())).isEqualTo("second");
            assertThat(titleOf(unprotectedFirst.toPdfBytes(titled))).isEqualTo("second");
            assertThat(titleOf(protectedFirst.toPdfBytes())).isEqualTo("second");
            assertThat(titleOf(protectedFirst.toPdfBytes(titled))).isEqualTo("second");
        }
    }

    /** The message of the refusal, which never holds a password. */
    private static String refusal(ThrowingCallable export) {
        Throwable refused = catchThrowable(export);
        assertThat(refused).isExactlyInstanceOf(IllegalStateException.class).hasNoCause();
        assertThat(refused.getMessage()).contains("weaker")
                .doesNotContain(USER_PASSWORD, OWNER_PASSWORD, OTHER_USER_PASSWORD);
        return refused.getMessage();
    }

    /** Opens the file with the user password, which it has to ask for. */
    private static String titleOf(byte[] pdf) throws Exception {
        try (PDDocument written = Loader.loadPDF(pdf, USER_PASSWORD)) {
            assertThat(written.isEncrypted()).isTrue();
            return written.getDocumentInformation().getTitle();
        }
    }

    private static MultiSectionDocument documents(DocumentSession... sections) {
        return documents(GraphCompose.documents(), sections);
    }

    private static MultiSectionDocument documents(MultiSectionDocumentBuilder document, DocumentSession... sections) {
        for (DocumentSession section : sections) {
            document.section(section);
        }
        return document.create();
    }

    private static DocumentSession section(DocumentProtection.DocumentProtectionBuilder protection) {
        DocumentSession session = GraphCompose.document().create();
        session.pageFlow(page -> page.addParagraph("Quarterly report"));
        if (protection != null) {
            session.protect(protection.build());
        }
        return session;
    }

    private static DocumentSession titled(String title, DocumentSession section) {
        section.metadata(DocumentMetadata.builder().title(title).build());
        return section;
    }

    private static DocumentProtection.DocumentProtectionBuilder passwords() {
        return DocumentProtection.builder().userPassword(USER_PASSWORD).ownerPassword(OWNER_PASSWORD);
    }

    private static PdfProtectionOptions.PdfProtectionOptionsBuilder samePasswords() {
        return PdfProtectionOptions.builder().userPassword(USER_PASSWORD).ownerPassword(OWNER_PASSWORD);
    }

    private static PdfFixedLayoutBackend backend(PdfProtectionOptions.PdfProtectionOptionsBuilder protection) {
        return PdfFixedLayoutBackend.builder().protect(protection.build()).build();
    }
}
