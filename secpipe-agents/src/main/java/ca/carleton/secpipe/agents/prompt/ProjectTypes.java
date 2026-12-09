package ca.carleton.secpipe.agents.prompt;

import ca.carleton.secpipe.contracts.spi.SourceIndex;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the project's own source files for the types a Java file uses, by name only (no type resolution): types in
 * the same package, imported types, and fully qualified names in the code. Context builders use it to show an agent
 * the helper a method calls, which a trace never cites. Deterministic: the result is sorted by path.
 */
public final class ProjectTypes {

    private static final Pattern TYPE_NAME = Pattern.compile("\\b[A-Z][A-Za-z0-9_]*\\b");
    private static final Pattern PACKAGE = Pattern.compile("^\\s*package\\s+([A-Za-z0-9_.]+)\\s*;");
    private static final Pattern QUALIFIED =
            Pattern.compile("\\b((?:[a-z][a-z0-9_]*\\.)+[A-Z][A-Za-z0-9_]*)\\b");

    private ProjectTypes() { }

    /** Indexed source files, other than {@code file}, for types named in {@code file}; empty if it is unknown. */
    public static List<String> usedBy(SourceIndex sources, String file) {
        List<String> text = sources.lines(file).orElse(List.of());
        String dir = file.contains("/") ? file.substring(0, file.lastIndexOf('/') + 1) : "";
        String root = null;
        TreeSet<String> candidates = new TreeSet<>();
        for (String line : text) {
            Matcher p = PACKAGE.matcher(line);
            if (p.find()) {
                String pkgPath = p.group(1).replace('.', '/') + "/";
                // the source root is the file's directory without its package directories
                root = dir.endsWith(pkgPath) ? dir.substring(0, dir.length() - pkgPath.length()) : null;
            }
            Matcher q = QUALIFIED.matcher(line);
            while (root != null && q.find()) {
                candidates.add(root + q.group(1).replace('.', '/') + ".java");
            }
            Matcher t = TYPE_NAME.matcher(line);
            while (t.find()) {
                candidates.add(dir + t.group() + ".java");
            }
        }
        List<String> out = new ArrayList<>();
        for (String c : candidates) {
            if (!c.equals(file) && known(sources, c)) {
                out.add(c);
            }
        }
        return List.copyOf(out);
    }

    private static boolean known(SourceIndex sources, String file) {
        try {
            return sources.exists(file);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
