package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.document.backend.fixed.pdf.options.PdfProtectionOptions;
import com.demcha.compose.document.output.DocumentProtection;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.pdmodel.encryption.PDEncryption;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Asks a produced PDF what its protection is worth: which passwords open it, with whose
 * rights, what it then permits, and whether its content survived the encryption.
 */
final class PdfProtectionReading {

    static final String USER_PASSWORD = "user-key";
    static final String OWNER_PASSWORD = "owner-key";
    static final String OTHER_USER_PASSWORD = "other-user-key";
    static final String OTHER_OWNER_PASSWORD = "other-owner-key";
    private static final String WRONG_PASSWORD = "not-a-key";
    private static final String NO_PASSWORD = "";

    private PdfProtectionReading() {
    }

    /** The permissions a caller can grant, each with the way PDFBox reads it back. */
    enum Permission {
        PRINT(AccessPermission::canPrint),
        COPY_CONTENT(AccessPermission::canExtractContent),
        MODIFY(AccessPermission::canModify),
        FILL_FORMS(AccessPermission::canFillInForm),
        EXTRACT_FOR_ACCESSIBILITY(AccessPermission::canExtractForAccessibility),
        ASSEMBLE(AccessPermission::canAssembleDocument),
        PRINT_HIGH_QUALITY(AccessPermission::canPrintFaithful);

        private final Predicate<AccessPermission> granted;

        Permission(Predicate<AccessPermission> granted) {
            this.granted = granted;
        }

        static Set<Permission> grantedBy(AccessPermission access) {
            return Arrays.stream(values())
                    .filter(permission -> permission.granted.test(access))
                    .collect(Collectors.toCollection(() -> EnumSet.noneOf(Permission.class)));
        }
    }

    /**
     * One protection, stated once and handed to a session or to a backend.
     */
    record Protection(String userPassword, String ownerPassword, Set<Permission> permissions, int keyLength) {

        /** Not the defaults: copying is denied and modifying is allowed. */
        private static final Set<Permission> PERMISSIONS =
                EnumSet.of(Permission.PRINT, Permission.MODIFY, Permission.FILL_FORMS);

        static Protection of(String userPassword, String ownerPassword) {
            return new Protection(userPassword, ownerPassword, PERMISSIONS, 128);
        }

        Protection granting(Set<Permission> granted) {
            return new Protection(userPassword, ownerPassword, granted, keyLength);
        }

        Protection alsoGranting(Permission permission) {
            Set<Permission> granted = EnumSet.copyOf(permissions);
            granted.add(permission);
            return granting(granted);
        }

        boolean hasUserPassword() {
            return isSet(userPassword);
        }

        Protection withKeyLength(int bits) {
            return new Protection(userPassword, ownerPassword, permissions, bits);
        }

        DocumentProtection forSession() {
            return DocumentProtection.builder()
                    .userPassword(userPassword)
                    .ownerPassword(ownerPassword)
                    .canPrint(permissions.contains(Permission.PRINT))
                    .canCopyContent(permissions.contains(Permission.COPY_CONTENT))
                    .canModify(permissions.contains(Permission.MODIFY))
                    .canFillForms(permissions.contains(Permission.FILL_FORMS))
                    .canExtractForAccessibility(permissions.contains(Permission.EXTRACT_FOR_ACCESSIBILITY))
                    .canAssemble(permissions.contains(Permission.ASSEMBLE))
                    .canPrintHighQuality(permissions.contains(Permission.PRINT_HIGH_QUALITY))
                    .keyLength(keyLength)
                    .build();
        }

        PdfProtectionOptions forBackend() {
            return PdfProtectionOptions.builder()
                    .userPassword(userPassword)
                    .ownerPassword(ownerPassword)
                    .canPrint(permissions.contains(Permission.PRINT))
                    .canCopyContent(permissions.contains(Permission.COPY_CONTENT))
                    .canModify(permissions.contains(Permission.MODIFY))
                    .canFillForms(permissions.contains(Permission.FILL_FORMS))
                    .canExtractForAccessibility(permissions.contains(Permission.EXTRACT_FOR_ACCESSIBILITY))
                    .canAssemble(permissions.contains(Permission.ASSEMBLE))
                    .canPrintHighQuality(permissions.contains(Permission.PRINT_HIGH_QUALITY))
                    .keyLength(keyLength)
                    .build();
        }

        /**
         * Whose rights each password gives. An empty password is no password. Without an owner
         * password the user password is written as both, so whoever opens the file with it is
         * its owner and no permission binds them; without any password that is everybody.
         */
        private Access accessWith(String password) {
            boolean hasUser = hasUserPassword();
            boolean hasOwner = isSet(ownerPassword);
            String opensAsOwner = hasOwner ? ownerPassword : hasUser ? userPassword : NO_PASSWORD;
            String opensAsUser = hasUser ? userPassword : NO_PASSWORD;
            if (password.equals(opensAsOwner)) {
                return Access.AS_OWNER;
            }
            return password.equals(opensAsUser) ? Access.AS_USER : Access.REFUSED;
        }

        private static boolean isSet(String password) {
            return password != null && !password.isEmpty();
        }
    }

    enum Access {
        REFUSED, AS_USER, AS_OWNER
    }

    /** What a page says once decrypted: its text, its drawing operators, its glyph maps. */
    record PageContent(String text, String operators, List<String> glyphMaps) {
    }

    /** The content of a file that opens without a password. */
    static List<PageContent> contentOf(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return contentOf(document);
        }
    }

    /**
     * {@code pdf} carries {@code protection} whole, or none at all when that is {@code null}:
     * every password gives the access it should, the permissions and the key length are the ones
     * asked for, and what opens reads exactly like {@code content}, the unprotected render. The
     * last part is what shows a document encrypted twice, or before its glyph maps were finished.
     */
    static void assertCarries(byte[] pdf, Protection protection, List<PageContent> content) throws IOException {
        Map<String, Access> expected = new LinkedHashMap<>();
        Map<String, Access> actual = new LinkedHashMap<>();
        for (String password : List.of(NO_PASSWORD, WRONG_PASSWORD, USER_PASSWORD, OWNER_PASSWORD,
                OTHER_USER_PASSWORD, OTHER_OWNER_PASSWORD)) {
            expected.put(password, protection == null ? Access.AS_OWNER : protection.accessWith(password));
            actual.put(password, open(pdf, password, protection, content));
        }
        assertThat(actual).as("the access each password gives").isEqualTo(expected);
    }

    private static Access open(byte[] pdf, String password, Protection protection, List<PageContent> content)
            throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf, password)) {
            assertThat(document.isEncrypted()).as("the file is encrypted").isEqualTo(protection != null);
            AccessPermission access = document.getCurrentAccessPermission();
            if (protection != null) {
                PDEncryption encryption = document.getEncryption();
                assertThat(Permission.grantedBy(new AccessPermission(encryption.getPermissions())))
                        .as("the permissions the file states").isEqualTo(protection.permissions());
                assertThat(encryption.getLength()).as("the key length").isEqualTo(protection.keyLength());
                assertThat(Permission.grantedBy(access))
                        .as("the permissions in force for whoever opened it with \"%s\"", password)
                        .isEqualTo(access.isOwnerPermission()
                                ? EnumSet.allOf(Permission.class)
                                : protection.permissions());
            }
            assertThat(contentOf(document)).as("the content, decrypted").isEqualTo(content);
            return access.isOwnerPermission() ? Access.AS_OWNER : Access.AS_USER;
        } catch (InvalidPasswordException refused) {
            return Access.REFUSED;
        }
    }

    private static List<PageContent> contentOf(PDDocument document) throws IOException {
        List<PageContent> pages = new ArrayList<>();
        for (int index = 0; index < document.getNumberOfPages(); index++) {
            PDPage page = document.getPage(index);
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setStartPage(index + 1);
            stripper.setEndPage(index + 1);
            pages.add(new PageContent(stripper.getText(document).trim(), read(page.getContents()), glyphMaps(page)));
        }
        return pages;
    }

    private static List<String> glyphMaps(PDPage page) throws IOException {
        List<String> maps = new ArrayList<>();
        PDResources resources = page.getResources();
        for (COSName name : resources.getFontNames()) {
            if (resources.getFont(name).getCOSObject().getDictionaryObject(COSName.TO_UNICODE)
                    instanceof COSStream map) {
                maps.add(read(map.createInputStream()));
            }
        }
        return maps;
    }

    private static String read(InputStream stream) throws IOException {
        try (InputStream in = stream) {
            return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        }
    }
}
