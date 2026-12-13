package dev.ronaldnguyen.portfolio.github;

import jakarta.json.Json;
import jakarta.json.JsonArray;
import jakarta.json.JsonException;
import jakarta.json.JsonObject;
import jakarta.json.JsonReader;
import jakarta.json.JsonValue;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the raw GitHub API payloads of one repository (language bytes, file
 * tree, build files, commits) into short, self-contained prose chunks that
 * the retrieval and the language model can work with. Pure functions, no I/O.
 */
public final class ProjectFacts {

    /** Build files whose declared dependencies are read (name in lower case). */
    private static final Set<String> MANIFESTS = Set.of(
            "package.json", "pom.xml", "build.gradle", "build.gradle.kts", "requirements.txt", "go.mod");
    private static final int MAX_MANIFESTS = 3;
    private static final int MAX_DEPENDENCIES = 30;
    private static final int MAX_COMMITS = 10;
    private static final int MAX_TOP_LEVEL = 25;
    private static final Pattern IGNORED_PATH = Pattern.compile(
            "(^|/)(node_modules|\\.git|dist|build|target|vendor|\\.idea|\\.vs|bin|obj|__pycache__)(/|$)");
    private static final Pattern TEST_PATH = Pattern.compile(
            "(^|/)(tests?|__tests__|spec|specs)(/|$)|\\.(test|spec)\\.[a-z]+$|Tests?\\.(java|cs|kt)$|_test\\.(go|py)$|(^|/)test_[^/]+\\.py$");
    private static final Pattern POM_DEPENDENCY = Pattern.compile(
            "(?s)<dependency>.*?<artifactId>\\s*([^<\\s]+)\\s*</artifactId>.*?</dependency>");
    private static final Pattern GRADLE_DEPENDENCY = Pattern.compile(
            "(?m)^\\s*(?:implementation|api|compileOnly|runtimeOnly|testImplementation|kapt|ksp)\\s*\\(?\\s*[\"']([^\"']+)[\"']");
    private static final Pattern CSPROJ_PACKAGE = Pattern.compile("<PackageReference\\s+Include=\"([^\"]+)\"");

    private ProjectFacts() {
    }

    /** What the file tree of a repository shows. */
    public record TreeSummary(int fileCount, boolean truncated, List<String> topLevel, List<String> manifests,
                              List<String> tooling, List<String> extensions) {
    }

    /** "Java 71%, TypeScript 20%": the languages of the repository by share of code, or null. */
    public static String languages(JsonObject json) {
        if (json == null) {
            return null;
        }
        Map<String, Long> bytes = new LinkedHashMap<>();
        long total = 0;
        for (Map.Entry<String, JsonValue> e : json.entrySet()) {
            if (e.getValue() instanceof jakarta.json.JsonNumber n) {
                bytes.put(e.getKey(), n.longValue());
                total += n.longValue();
            }
        }
        if (total <= 0) {
            return null;
        }
        long sum = total;
        List<String> parts = bytes.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(8)
                .map(e -> e.getKey() + " " + Math.max(1, Math.round(e.getValue() * 100.0 / sum)) + "%")
                .toList();
        return String.join(", ", parts);
    }

    public static TreeSummary tree(JsonObject json) {
        JsonArray entries = json.getJsonArray("tree");
        if (entries == null) {
            return null;
        }
        List<String> files = new ArrayList<>();
        List<String> dirs = new ArrayList<>();
        for (JsonValue value : entries) {
            JsonObject entry = value.asJsonObject();
            String path = entry.getString("path", "");
            if (path.isEmpty() || IGNORED_PATH.matcher(path).find()) {
                continue;
            }
            if ("tree".equals(entry.getString("type", ""))) {
                dirs.add(path);
            } else if ("blob".equals(entry.getString("type", ""))) {
                files.add(path);
            }
        }

        List<String> topLevel = new ArrayList<>();
        dirs.stream().filter(p -> p.indexOf('/') < 0).sorted().forEach(p -> topLevel.add(p + "/"));
        files.stream().filter(p -> p.indexOf('/') < 0).sorted().forEach(topLevel::add);

        List<String> manifests = files.stream()
                .filter(p -> p.chars().filter(c -> c == '/').count() <= 2 && isManifest(fileName(p)))
                .sorted(Comparator.comparingInt((String p) -> p.length()))
                .limit(MAX_MANIFESTS)
                .toList();

        Set<String> tooling = new LinkedHashSet<>();
        for (String p : files) {
            String name = fileName(p).toLowerCase(Locale.ROOT);
            if (name.equals("dockerfile") || name.startsWith("docker-compose") || name.endsWith(".dockerfile")) {
                tooling.add("Docker");
            } else if (p.startsWith(".github/workflows/")) {
                tooling.add("GitHub Actions CI");
            } else if (name.equals(".gitlab-ci.yml") || name.equals("jenkinsfile") || name.equals("azure-pipelines.yml")) {
                tooling.add("a CI pipeline (" + fileName(p) + ")");
            } else if (name.startsWith("license") || name.startsWith("licence")) {
                tooling.add("a license file");
            } else if (name.equals("vite.config.ts") || name.equals("vite.config.js")) {
                tooling.add("Vite");
            } else if (name.equals("tailwind.config.js") || name.equals("tailwind.config.ts")) {
                tooling.add("Tailwind CSS");
            } else if (name.equals("tsconfig.json")) {
                tooling.add("TypeScript");
            } else if (name.equals("angular.json")) {
                tooling.add("the Angular CLI");
            } else if (name.endsWith(".sln")) {
                tooling.add(".NET solution file");
            }
        }
        if (files.stream().anyMatch(p -> TEST_PATH.matcher(p).find())) {
            tooling.add("automated tests");
        }
        if (dirs.stream().anyMatch(p -> p.equals("docs") || p.equals("doc"))) {
            tooling.add("a docs folder");
        }

        Map<String, Integer> byExtension = new LinkedHashMap<>();
        for (String p : files) {
            String name = fileName(p);
            int dot = name.lastIndexOf('.');
            if (dot > 0 && dot < name.length() - 1) {
                byExtension.merge(name.substring(dot).toLowerCase(Locale.ROOT), 1, Integer::sum);
            }
        }
        List<String> extensions = byExtension.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(5)
                .map(e -> e.getKey() + " (" + e.getValue() + ")")
                .toList();

        return new TreeSummary(files.size(), json.getBoolean("truncated", false),
                topLevel.size() > MAX_TOP_LEVEL ? topLevel.subList(0, MAX_TOP_LEVEL) : topLevel,
                manifests, List.copyOf(tooling), extensions);
    }

    /** "Dependencies declared in pom.xml: …", or null when the file declares none. */
    public static String dependencies(String path, String content) {
        if (content == null || content.isBlank()) {
            return null;
        }
        String name = fileName(path).toLowerCase(Locale.ROOT);
        Set<String> runtime = new LinkedHashSet<>();
        Set<String> dev = new LinkedHashSet<>();
        switch (name) {
            case "package.json" -> {
                try (JsonReader reader = Json.createReader(new StringReader(content))) {
                    JsonObject pkg = reader.readObject();
                    keys(pkg.get("dependencies"), runtime);
                    keys(pkg.get("devDependencies"), dev);
                } catch (JsonException | ClassCastException | IllegalStateException e) {
                    return null;
                }
            }
            case "pom.xml" -> matches(POM_DEPENDENCY, stripXmlComments(content), runtime);
            case "build.gradle", "build.gradle.kts" -> {
                Matcher m = GRADLE_DEPENDENCY.matcher(content);
                while (m.find()) {
                    String[] coordinate = m.group(1).split(":");
                    runtime.add(coordinate.length >= 2 ? coordinate[0] + ":" + coordinate[1] : coordinate[0]);
                }
            }
            case "requirements.txt" -> {
                for (String line : content.split("\\R")) {
                    String dep = line.replaceAll("#.*", "").replaceAll("[=<>~!;\\[\\s].*", "").trim();
                    if (!dep.isEmpty() && !dep.startsWith("-")) {
                        runtime.add(dep);
                    }
                }
            }
            case "go.mod" -> {
                for (String line : content.split("\\R")) {
                    String trimmed = line.trim();
                    if (trimmed.matches("[\\w.-]+\\.[\\w.-]+/\\S+\\s+v\\S+.*")) {
                        runtime.add(trimmed.split("\\s+")[0]);
                    }
                }
            }
            default -> {
                if (name.endsWith(".csproj")) {
                    matches(CSPROJ_PACKAGE, content, runtime);
                } else {
                    return null;
                }
            }
        }
        if (runtime.isEmpty() && dev.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder("Dependencies declared in ").append(path).append(": ");
        sb.append(String.join(", ", limit(runtime)));
        if (!dev.isEmpty()) {
            sb.append(runtime.isEmpty() ? "" : ". Development dependencies: ").append(String.join(", ", limit(dev)));
        }
        return sb.append('.').toString();
    }

    /** The technical profile: languages, dependencies and tooling. Null if nothing is known. */
    public static String techText(String project, String languages, TreeSummary tree, List<String> dependencies) {
        StringBuilder sb = new StringBuilder();
        if (languages != null) {
            sb.append("Languages by share of code: ").append(languages).append(". ");
        }
        for (String dependency : dependencies) {
            sb.append(dependency).append(' ');
        }
        if (tree != null && !tree.tooling().isEmpty()) {
            sb.append("The repository also contains or uses ").append(String.join(", ", tree.tooling())).append('.');
        }
        String body = sb.toString().strip();
        return body.isEmpty() ? null
                : "Technologies and build setup of Ronald's project \"" + project + "\". " + body;
    }

    /** The file layout of the repository, or null when the tree is unknown or empty. */
    public static String structureText(String project, TreeSummary tree) {
        if (tree == null || tree.topLevel().isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder("Structure of Ronald's project \"").append(project)
                .append("\": the repository has ").append(tree.fileCount()).append(tree.truncated() ? "+" : "")
                .append(tree.fileCount() == 1 ? " file" : " files").append(". Top-level folders and files: ")
                .append(String.join(", ", tree.topLevel())).append('.');
        if (!tree.extensions().isEmpty()) {
            sb.append(" Most common file types: ").append(String.join(", ", tree.extensions())).append('.');
        }
        return sb.toString();
    }

    /** The latest commit messages, or null when there are none. */
    public static String activityText(String project, JsonArray commits) {
        if (commits == null || commits.isEmpty()) {
            return null;
        }
        List<String> lines = new ArrayList<>();
        String newest = null;
        String oldest = null;
        for (JsonValue value : commits) {
            JsonObject commit = value.asJsonObject().getJsonObject("commit");
            if (commit == null) {
                continue;
            }
            String message = commit.getString("message", "").lines().findFirst().orElse("").strip();
            JsonObject author = commit.getJsonObject("author");
            String date = author == null ? null : day(author.getString("date", null));
            if (date != null) {
                newest = newest == null ? date : newest;
                oldest = date;
            }
            if (!message.isEmpty() && lines.size() < MAX_COMMITS) {
                String shortened = message.length() > 110 ? message.substring(0, 107) + "..." : message;
                lines.add("\"" + shortened.replace("\"", "'") + "\"" + (date == null ? "" : " (" + date + ")"));
            }
        }
        if (lines.isEmpty()) {
            return null;
        }
        return "Recent development activity of Ronald's project \"" + project + "\"."
                + (newest == null ? "" : " The latest commit is from " + newest
                + (oldest != null && !oldest.equals(newest) ? ", the oldest of the last " + commits.size()
                + " commits from " + oldest : "") + ".")
                + " Latest commit messages, newest first: " + String.join("; ", lines) + ".";
    }

    private static boolean isManifest(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        return MANIFESTS.contains(lower) || lower.endsWith(".csproj");
    }

    private static String fileName(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private static void keys(JsonValue value, Set<String> into) {
        if (value instanceof JsonObject object) {
            into.addAll(object.keySet());
        }
    }

    private static void matches(Pattern pattern, String text, Set<String> into) {
        Matcher m = pattern.matcher(text);
        while (m.find()) {
            into.add(m.group(1));
        }
    }

    private static String stripXmlComments(String xml) {
        return xml.replaceAll("(?s)<!--.*?-->", "");
    }

    private static List<String> limit(Set<String> values) {
        List<String> list = new ArrayList<>(values);
        return list.size() > MAX_DEPENDENCIES ? list.subList(0, MAX_DEPENDENCIES) : list;
    }

    private static String day(String iso) {
        return iso == null || iso.length() < 10 ? null : iso.substring(0, 10);
    }
}
