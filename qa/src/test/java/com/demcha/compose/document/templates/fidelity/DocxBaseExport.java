package com.demcha.compose.document.templates.fidelity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * An earlier export of the corpus, which the documents this tree exports must equal to the byte.
 *
 * <p>Asked for with {@link #PROPERTY} beside the corpus test's {@code export} mode, the one mode
 * that reads it: set in any other, or without a mode, it fails the run rather than being ignored.
 * The two exports must have been made in one environment ({@link DocxExportEnvironment}), so that it
 * is not what a difference comes from.</p>
 *
 * <p>Only the documents are compared. An export's report is not kept beside them, so a note lost or
 * added between the two builds is not seen here.</p>
 *
 * @param folder the folder of the earlier export: a copy of its {@code target/docx-fidelity/engine}
 */
record DocxBaseExport(Path folder) {

    /** The system property naming the folder of the earlier export. */
    static final String PROPERTY = "graphcompose.docxFidelity.base";

    /**
     * The earlier export a run is to be held to, or none when the property is not set.
     *
     * @param reads whether the run's mode reads the property
     * @param given the property's value, or {@code null} when it is not set
     * @param work  the folder the run writes to and empties
     */
    static Optional<DocxBaseExport> asked(boolean reads, String given, Path work) throws IOException {
        if (given == null) {
            return Optional.empty();
        }
        if (!reads) {
            throw new IllegalStateException("-D" + PROPERTY + " is read only with -Dgraphcompose.docxFidelity=export, "
                                            + "and would be ignored in this run");
        }
        if (given.isBlank()) {
            throw new IllegalStateException("-D" + PROPERTY + " names no folder");
        }
        Path folder = Path.of(given).toAbsolutePath().normalize();
        // The run empties its own folders first: an earlier export kept in one would be gone, and
        // this run's documents compared with themselves. The names are compared as well as the places,
        // since neither folder need exist yet.
        boolean within = folder.startsWith(work.toAbsolutePath().normalize())
                         || Files.exists(folder) && Files.exists(work)
                            && folder.toRealPath().startsWith(work.toRealPath());
        if (within) {
            throw new IllegalStateException("-D" + PROPERTY + " names " + folder + ", which this run writes over: copy "
                                            + "the earlier export out of " + work + " first");
        }
        return Optional.of(new DocxBaseExport(folder));
    }

    /**
     * Fails unless the documents in {@code export} are, to the byte, the ones of this earlier
     * export: neither side has a document more, and none differs in any part.
     *
     * @return how many documents it compared, for the run to say: one that finds nothing would
     *         otherwise read like one that compared nothing
     */
    int assertSameAs(Path export) throws IOException {
        List<String> environments = DocxExportEnvironment.readFrom(export)
                .differencesFrom(DocxExportEnvironment.readFrom(folder));
        if (Files.isSameFile(folder, export)) {
            throw new IllegalStateException("the earlier export and this one are the same folder: " + folder);
        }
        if (!environments.isEmpty()) {
            throw new IllegalStateException("the export in " + folder + " was made in another environment, so a "
                                            + "difference would not have to be the code's: "
                                            + String.join("; ", environments));
        }
        List<DocxPackageComparison.Difference> differences = DocxPackageComparison.betweenFolders(folder, export);
        if (!differences.isEmpty()) {
            StringBuilder message = new StringBuilder("the documents in " + export + " differ from the earlier export in "
                                                      + folder + " in " + differences.size() + " places:");
            differences.forEach(difference -> message.append(System.lineSeparator()).append("  ").append(difference));
            throw new AssertionError(message.toString());
        }
        return DocxPackageComparison.documents(export).size();
    }
}
