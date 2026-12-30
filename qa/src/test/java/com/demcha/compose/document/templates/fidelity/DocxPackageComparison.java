package com.demcha.compose.document.templates.fidelity;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * What differs between two exports of one document, part by part: the parts each package holds,
 * how many times and in which order, the date each entry carries, and every byte of every part.
 *
 * <p>A difference names the document, the part and the first place the part reads otherwise, with
 * the text around it, so a paragraph moved by one twip comes back as the attribute that moved. A
 * package within the package, a chart's workbook, is compared the same way and names its own part.
 * Two packages whose parts are all alike and whose files are not, such as one packed at another
 * compression level, differ too: nothing passes but the same bytes.</p>
 *
 * <p>It judges no difference: whether a change was meant is for whoever made it to say. And it
 * shows only the first difference of each part, not how many there are; of an order that changed,
 * the first place another part stands in, which need not be the part that moved.</p>
 */
final class DocxPackageComparison {

    /** Where a difference is named that no part holds: the archive itself, around its entries. */
    static final String ARCHIVE = "(the archive itself)";

    /** Where a difference is named that is a document only one side has. */
    static final String DOCUMENT = "(the whole document)";

    /** Between a package's name and the name of a part within it. */
    static final String WITHIN = "!/";

    private static final byte[] ZIP = {'P', 'K', 3, 4};

    /** How much of a part is shown before the first difference, and after it. */
    private static final int AROUND = 60;

    private DocxPackageComparison() {
    }

    /** An entry of a package, as the archive holds it. */
    record Entry(String name, LocalDateTime time, byte[] bytes) {
    }

    /** One thing that differs: in which document, in which part, and what. */
    record Difference(String document, String part, String what) {

        @Override
        public String toString() {
            return document + ", " + part + ": " + what;
        }
    }

    /** What differs between a document's package before and now; empty when the two are the same bytes. */
    static List<Difference> between(String document, byte[] before, byte[] now) throws IOException {
        List<Entry> were = entries(document, before);
        List<Entry> are = entries(document, now);
        Map<String, List<Entry>> wereByName = byName(were);
        Map<String, List<Entry>> areByName = byName(are);
        List<Difference> differences = new ArrayList<>();

        Set<String> names = new TreeSet<>(wereByName.keySet());
        names.addAll(areByName.keySet());
        Set<String> inBoth = new TreeSet<>();
        for (String name : names) {
            List<Entry> then = wereByName.getOrDefault(name, List.of());
            List<Entry> here = areByName.getOrDefault(name, List.of());
            if (then.size() == here.size()) {
                inBoth.add(name);
            } else {
                differences.add(new Difference(document, name,
                        "in the package " + then.size() + " times before and " + here.size() + " now"));
            }
            for (int i = 0; i < Math.min(then.size(), here.size()); i++) {
                compare(document, then.get(i), here.get(i), differences);
            }
        }

        // The order of the parts both hold alike: a part added or gone is named above, and does not
        // count every part behind it as moved.
        List<String> order = were.stream().map(Entry::name).filter(inBoth::contains).toList();
        List<String> orderNow = are.stream().map(Entry::name).filter(inBoth::contains).toList();
        for (int i = 0; i < order.size(); i++) {
            if (!order.get(i).equals(orderNow.get(i))) {
                differences.add(new Difference(document, orderNow.get(i),
                        "stands in the package where " + order.get(i) + " stood before"));
                break;
            }
        }

        if (differences.isEmpty() && !Arrays.equals(before, now)) {
            differences.add(new Difference(document, ARCHIVE,
                    "every part is alike and the file is not: " + firstByte(before, now)));
        }
        return differences;
    }

    /**
     * What differs between the documents of two folders, a document only one of them has included.
     * Reads the {@code .docx} files directly in each, and refuses a folder that holds none.
     */
    static List<Difference> betweenFolders(Path before, Path now) throws IOException {
        Map<String, Path> were = documents(before);
        Map<String, Path> are = documents(now);
        Set<String> names = new TreeSet<>(were.keySet());
        names.addAll(are.keySet());
        List<Difference> differences = new ArrayList<>();
        for (String name : names) {
            if (!were.containsKey(name)) {
                differences.add(new Difference(name, DOCUMENT, "not there before, only in " + now));
            } else if (!are.containsKey(name)) {
                differences.add(new Difference(name, DOCUMENT, "no longer there, only in " + before));
            } else {
                differences.addAll(between(name, Files.readAllBytes(were.get(name)), Files.readAllBytes(are.get(name))));
            }
        }
        return differences;
    }

    /** The entries of a package in the order the archive holds them, a repeated name each time. */
    static List<Entry> entries(String document, byte[] archive) throws IOException {
        List<Entry> entries = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                entries.add(new Entry(entry.getName(), entry.getTimeLocal(), zip.readAllBytes()));
            }
        } catch (IOException broken) {
            throw new IOException(document + " cannot be read after " + entries.size() + " of its parts", broken);
        }
        if (entries.isEmpty()) {
            throw new IllegalStateException(document + " is no package: no part could be read from it");
        }
        return entries;
    }

    private static Map<String, List<Entry>> byName(List<Entry> entries) {
        Map<String, List<Entry>> byName = new LinkedHashMap<>();
        entries.forEach(entry -> byName.computeIfAbsent(entry.name(), name -> new ArrayList<>()).add(entry));
        return byName;
    }

    private static void compare(String document, Entry before, Entry now, List<Difference> differences)
            throws IOException {
        String part = now.name();
        if (!Objects.equals(before.time(), now.time())) {
            differences.add(new Difference(document, part, "dated " + before.time() + " before and " + now.time() + " now"));
        }
        if (Arrays.equals(before.bytes(), now.bytes())) {
            return;
        }
        if (isPackage(before.bytes()) && isPackage(now.bytes())) {
            for (Difference within : between(document, before.bytes(), now.bytes())) {
                differences.add(new Difference(document, part + WITHIN + within.part(), within.what()));
            }
            return;
        }
        boolean text = part.endsWith(".xml") || part.endsWith(".rels");
        differences.add(new Difference(document, part, firstByte(before.bytes(), now.bytes())
                + (text ? ": " + around(before.bytes(), now.bytes()) : "")));
    }

    private static boolean isPackage(byte[] bytes) {
        return bytes.length > ZIP.length && Arrays.equals(bytes, 0, ZIP.length, ZIP, 0, ZIP.length);
    }

    private static String firstByte(byte[] before, byte[] now) {
        return "first at byte " + Arrays.mismatch(before, now) + ", of " + before.length + " before and "
               + now.length + " now";
    }

    /** The first place two texts differ, with the text around it in each; they must not be equal. */
    static String around(byte[] before, byte[] now) {
        int at = Arrays.mismatch(before, now);
        return "\"" + around(before, at) + "\" became \"" + around(now, at) + "\"";
    }

    private static String around(byte[] bytes, int at) {
        int from = Math.max(0, at - AROUND);
        int to = Math.min(bytes.length, at + AROUND);
        return (from > 0 ? "..." : "") + new String(bytes, from, to - from, StandardCharsets.UTF_8)
               + (to < bytes.length ? "..." : "");
    }

    /** The {@code .docx} files directly in a folder, by name; refuses a folder that holds none. */
    static Map<String, Path> documents(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) {
            throw new IllegalStateException("no folder of exported documents at " + folder);
        }
        Map<String, Path> documents = new TreeMap<>();
        try (var files = Files.list(folder)) {
            files.filter(file -> file.getFileName().toString().endsWith(".docx"))
                    .forEach(file -> documents.put(file.getFileName().toString(), file));
        }
        if (documents.isEmpty()) {
            throw new IllegalStateException("the folder holds no exported document: " + folder);
        }
        return documents;
    }
}
