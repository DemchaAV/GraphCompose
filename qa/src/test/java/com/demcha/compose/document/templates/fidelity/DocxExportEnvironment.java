package com.demcha.compose.document.templates.fidelity;

import com.demcha.compose.engine.components.content.header_footer.HeaderFooterConfig;

import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * What the bytes of an export depend on besides the code: the JDK, the operating system, the
 * locale, the time zone, the default encoding, the date a {@code {date}} token prints, and the
 * bundled fonts and emoji. Written beside the exported documents, so that two exports are compared
 * only when none of these can be what a difference between them comes from.
 *
 * <p>What changes from one run of the same code to the next is no fact recorded here, such as the
 * order in which {@code Map.copyOf} hands out its entries: a difference nobody can explain is
 * looked for first between two exports of the earlier commit.</p>
 *
 * <p>The commit is no part of it: it is what two exports differ in on purpose.</p>
 *
 * <p>The fonts and the emoji are told by a SHA-256 of the files the classpath holds, by name and
 * content, not of the jar around them: in a reactor build there is no jar but a folder of classes,
 * and a jar packed twice from the same files carries other dates.</p>
 *
 * @param facts each thing the export depends on, by its name
 */
record DocxExportEnvironment(Map<String, String> facts) {

    /** The file an export writes its environment to, beside its documents. */
    static final String FILE = "environment.txt";

    private static final String RENDER_DATE = "graphcompose.renderDate";

    /** The environment of this run. */
    static DocxExportEnvironment ofThisRun() throws IOException {
        Map<String, String> facts = new TreeMap<>();
        facts.put("JDK", System.getProperty("java.vendor") + " " + System.getProperty("java.runtime.version"));
        facts.put("operating system", System.getProperty("os.name") + " " + System.getProperty("os.version")
                                      + " " + System.getProperty("os.arch"));
        facts.put("locale", Locale.getDefault().toLanguageTag()
                            + ", formats " + Locale.getDefault(Locale.Category.FORMAT).toLanguageTag()
                            + ", display " + Locale.getDefault(Locale.Category.DISPLAY).toLanguageTag());
        facts.put("time zone", TimeZone.getDefault().getID());
        facts.put("default encoding", Charset.defaultCharset().name());
        facts.put(RENDER_DATE, System.getProperty(RENDER_DATE, "not set"));
        // Without the property the token prints today, so two runs that both leave it out can still
        // print two dates.
        facts.put("day a {date} token prints", HeaderFooterConfig.resolvePlaceholders("{date}", 1, 1));
        facts.put("fonts", digestOf("fonts/graph-compose-fonts.properties"));
        facts.put("emoji", digestOf("emoji/emoji-index.properties"));
        return new DocxExportEnvironment(facts);
    }

    /** Writes the environment beside the documents in {@code folder}. */
    void writeTo(Path folder) throws IOException {
        Files.write(folder.resolve(FILE), facts.entrySet().stream()
                .map(fact -> fact.getKey() + "=" + fact.getValue()).toList());
    }

    /** The environment recorded in {@code folder}; refuses a folder without one. */
    static DocxExportEnvironment readFrom(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) {
            throw new IllegalStateException("no folder of exported documents at " + folder);
        }
        Path file = folder.resolve(FILE);
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException("the export in " + folder + " does not say which environment made it: no "
                                            + FILE);
        }
        Map<String, String> facts = new TreeMap<>();
        for (String line : Files.readAllLines(file)) {
            int equals = line.indexOf('=');
            if (equals < 0) {
                throw new IllegalStateException(file + " holds a line that names nothing: " + line);
            }
            facts.put(line.substring(0, equals), line.substring(equals + 1));
        }
        return new DocxExportEnvironment(facts);
    }

    /** What differs from an earlier export's environment, by name; a fact only one of them has included. */
    List<String> differencesFrom(DocxExportEnvironment earlier) {
        TreeSet<String> names = new TreeSet<>(facts.keySet());
        names.addAll(earlier.facts.keySet());
        List<String> differences = new ArrayList<>();
        for (String name : names) {
            String was = earlier.facts.getOrDefault(name, "not recorded");
            String is = facts.getOrDefault(name, "not recorded");
            if (!was.equals(is)) {
                differences.add(name + ": " + was + " before, " + is + " now");
            }
        }
        return differences;
    }

    /**
     * The SHA-256 of the folder a resource stands in, for each place of the classpath that holds it,
     * in the classpath's order.
     */
    private static String digestOf(String marker) throws IOException {
        List<URL> places = Collections.list(DocxExportEnvironment.class.getClassLoader().getResources(marker));
        if (places.isEmpty()) {
            throw new IllegalStateException("the classpath holds no " + marker);
        }
        String folder = marker.substring(0, marker.indexOf('/'));
        List<String> digests = new ArrayList<>();
        for (URL place : places) {
            try {
                if (place.openConnection() instanceof JarURLConnection jar) {
                    try (FileSystem files = FileSystems.newFileSystem(Path.of(jar.getJarFileURL().toURI()))) {
                        digests.add(digestOf(files.getPath(folder)));
                    }
                } else {
                    digests.add(digestOf(Path.of(place.toURI()).getParent()));
                }
            } catch (URISyntaxException unreadable) {
                throw new IllegalStateException(unreadable);
            }
        }
        return String.join(", ", digests);
    }

    /** The SHA-256 of a folder's files: each one's name and its own SHA-256, in the names' order. */
    static String digestOf(Path folder) throws IOException {
        TreeMap<String, String> files = new TreeMap<>();
        try (var paths = Files.walk(folder)) {
            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                try (InputStream content = Files.newInputStream(path)) {
                    files.put(folder.relativize(path).toString().replace('\\', '/'),
                            WordConversion.sha256(content.readAllBytes()));
                }
            }
        }
        return WordConversion.sha256(files.toString().getBytes(StandardCharsets.UTF_8));
    }
}
