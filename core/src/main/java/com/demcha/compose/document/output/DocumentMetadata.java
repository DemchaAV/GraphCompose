package com.demcha.compose.document.output;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

/**
 * Backend-neutral document metadata applied to rendered output.
 *
 * <p>Mirrors the PDF information dictionary but is renderer-neutral so the
 * canonical API can apply the same value to PDF, DOCX, and any future
 * backend.</p>
 *
 * <p>Two fields have defaults; the rest are unset until given. {@code creator}
 * defaults to {@code "GraphCompose"}. {@code producer} defaults to the build
 * that renders the document, {@code "GraphCompose <version>"} (for example
 * {@code "GraphCompose 2.6.1"}), or {@code "GraphCompose"} alone when the
 * classes carry no version. A PDF rendered without any metadata still names
 * that default producer, and only it; the creator is written only once
 * metadata is set.</p>
 *
 * <p>A PDF writes a value given explicitly as given, and no default replaces
 * it. A field set to {@code null} is left out of its information dictionary,
 * which is how the defaults are turned off: {@code producer(null)} writes no
 * producer, and {@code creator(null)} no creator. Office files have no field
 * for a producer: a Word file names a single application, the creator, or the
 * producer when the creator is {@code null}; a PowerPoint file names only the
 * creator.</p>
 *
 * @author Artem Demchyshyn
 */
@Getter
@Builder(toBuilder = true)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public final class DocumentMetadata {
    private final String title;
    private final String author;
    private final String subject;
    private final String keywords;

    @Builder.Default
    private final String creator = "GraphCompose";

    @Builder.Default
    private final String producer = GraphComposeVersion.producer();

    private DocumentMetadata() {
        this.title = null;
        this.author = null;
        this.subject = null;
        this.keywords = null;
        this.creator = "GraphCompose";
        this.producer = GraphComposeVersion.producer();
    }
}
