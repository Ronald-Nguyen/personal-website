package dev.ronaldnguyen.portfolio.github;

import dev.ronaldnguyen.portfolio.config.AppConfig;
import dev.ronaldnguyen.portfolio.dto.ProjectDto;
import dev.ronaldnguyen.portfolio.entity.GithubRepo;
import dev.ronaldnguyen.portfolio.rag.ChunkDraft;
import dev.ronaldnguyen.portfolio.rag.IndexService;
import dev.ronaldnguyen.portfolio.rag.TextChunker;
import dev.ronaldnguyen.portfolio.repository.ChunkRepository;
import dev.ronaldnguyen.portfolio.repository.GithubRepoRepository;
import dev.ronaldnguyen.portfolio.entity.KnowledgeChunk;
import jakarta.annotation.Resource;
import jakarta.enterprise.concurrent.ManagedScheduledExecutorService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.json.Json;
import jakarta.json.JsonArray;
import jakarta.json.JsonObject;
import jakarta.json.JsonReader;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;
import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Fetches public repositories from the GitHub REST API, caches them in
 * PostgreSQL and indexes everything worth knowing about each project into the
 * knowledge base: an overview, the README, the technology stack (languages,
 * dependencies, tooling), the file structure and the recent commits.
 */
@ApplicationScoped
public class GithubService {

    public static final String SOURCE_TYPE = "github";

    private static final Logger LOG = Logger.getLogger(GithubService.class.getName());
    /** Chunk indexes of one repository: overview, README passages 1..n, then the extra facts. */
    public static final int OVERVIEW_INDEX = 0;
    public static final int TECH_INDEX = 100;
    public static final int STRUCTURE_INDEX = 101;
    public static final int ACTIVITY_INDEX = 102;

    private static final int MAX_README_CHARS = 40_000;
    private static final int MAX_README_CHUNKS = 12;
    private static final int MAX_MANIFEST_CHARS = 60_000;
    private static final int FORK_MIN_STARS = 3;
    private static final Duration FORK_MIN_OWN_ACTIVITY = Duration.ofDays(1);

    @Inject
    AppConfig config;

    @Inject
    GithubRepoRepository repos;

    @Inject
    ChunkRepository chunks;

    @Inject
    IndexService index;

    @Resource
    ManagedScheduledExecutorService scheduler;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private volatile boolean started;
    private volatile Instant lastSuccess;
    private volatile Instant lastAttempt;
    private volatile String lastError;
    /** Set when GitHub says the API rate limit is used up; stops the optional extra requests of this run. */
    private boolean rateLimited;

    /** Repository facts that only the list response carries. */
    public record RepoFacts(String createdAt, String license, String defaultBranch, int sizeKb, boolean archived) {
    }

    /** Starts the periodic refresh (first run immediately). Idempotent. */
    public synchronized void start() {
        if (started) {
            return;
        }
        started = true;
        long hours = config.githubRefreshHours();
        scheduler.scheduleWithFixedDelay(this::refreshQuietly, 0, hours, TimeUnit.HOURS);
    }

    public List<ProjectDto> projects() {
        List<GithubRepo> cached = repos.findAllOrdered();
        if (cached.isEmpty() && lastSuccess == null
                && (lastAttempt == null || lastAttempt.isBefore(Instant.now().minusSeconds(60)))) {
            // First request before the background sync finished: fetch now (throttled).
            refreshQuietly();
            cached = repos.findAllOrdered();
        }
        return cached.stream().map(GithubService::toDto).toList();
    }

    public String lastError() {
        return lastError;
    }

    public Instant lastSuccess() {
        return lastSuccess;
    }

    private void refreshQuietly() {
        lastAttempt = Instant.now();
        try {
            refresh();
        } catch (Exception e) {
            lastError = e.getMessage();
            LOG.log(Level.WARNING, "GitHub refresh failed (serving cached projects): " + e.getMessage());
        }
    }

    public synchronized void refresh() throws IOException, InterruptedException {
        String user = config.githubUsername();
        String url = config.githubApiBase() + "/users/" + URLEncoder.encode(user, StandardCharsets.UTF_8)
                + "/repos?sort=updated&per_page=" + config.githubRepoLimit();
        HttpResponse<String> response = send(url, "application/vnd.github+json");
        if (response.statusCode() != 200) {
            throw new IOException("GitHub API returned HTTP " + response.statusCode() + " for " + url);
        }

        JsonArray array;
        try (JsonReader reader = Json.createReader(new StringReader(response.body()))) {
            array = reader.readArray();
        }

        Instant now = Instant.now();
        rateLimited = false;
        Map<Long, GithubRepo> cached = new HashMap<>();
        repos.findAllOrdered().forEach(r -> cached.put(r.getId(), r));
        Map<String, Map<Integer, ChunkDraft>> storedExtras = storedExtras();
        List<String> excluded = config.githubExcludedRepos();
        Map<String, String> demoOverrides = config.githubDemoOverrides();
        List<GithubRepo> result = new ArrayList<>();
        Map<Long, RepoFacts> facts = new HashMap<>();
        Map<String, Map<Integer, ChunkDraft>> extras = new HashMap<>();
        for (JsonValue value : array) {
            JsonObject json = value.asJsonObject();
            if (isExcluded(json, excluded) || !include(json)) {
                continue;
            }
            GithubRepo repo = new GithubRepo();
            repo.setId(json.getJsonNumber("id").longValue());
            repo.setName(json.getString("name"));
            repo.setFullName(json.getString("full_name"));
            repo.setDescription(json.getString("description", null));
            repo.setHtmlUrl(json.getString("html_url"));
            repo.setHomepage(demoOverrides.getOrDefault(repo.getName().toLowerCase(Locale.ROOT),
                    emptyToNull(json.getString("homepage", null))));
            repo.setLanguage(json.getString("language", null));
            repo.setStars(json.getInt("stargazers_count", 0));
            repo.setForks(json.getInt("forks_count", 0));
            repo.setFork(json.getBoolean("fork", false));
            repo.setTopics(String.join(",", topics(json)));
            repo.setPushedAt(instant(json.getString("pushed_at", null)));
            repo.setUpdatedAt(instant(json.getString("updated_at", null)));
            JsonObject license = json.containsKey("license") && !json.isNull("license")
                    ? json.getJsonObject("license") : null;
            RepoFacts repoFacts = new RepoFacts(json.getString("created_at", null),
                    license == null ? null : license.getString("name", null),
                    emptyToNull(json.getString("default_branch", null)), json.getInt("size", 0),
                    json.getBoolean("archived", false));
            facts.put(repo.getId(), repoFacts);

            // A repository nobody pushed to since the last run keeps its README and extra facts:
            // that spares the GitHub rate limit (60 requests/hour without a token).
            GithubRepo before = cached.get(repo.getId());
            boolean unchanged = before != null && Objects.equals(before.getPushedAt(), repo.getPushedAt());
            repo.setReadme(unchanged && before.getReadme() != null ? before.getReadme()
                    : fetchReadme(repo.getFullName()));
            Map<Integer, ChunkDraft> old = storedExtras.getOrDefault(sourceKey(repo), Map.of());
            boolean complete = old.containsKey(TECH_INDEX) && old.containsKey(STRUCTURE_INDEX)
                    && old.containsKey(ACTIVITY_INDEX);
            Map<Integer, ChunkDraft> fresh = unchanged && complete ? Map.of() : fetchExtras(repo, repoFacts);
            Map<Integer, ChunkDraft> merged = new TreeMap<>(old);
            merged.putAll(fresh);
            extras.put(sourceKey(repo), merged);

            repo.setSortOrder(result.size());
            repo.setFetchedAt(now);
            result.add(repo);
        }

        repos.replaceAll(result);
        boolean changed = chunks.sync(SOURCE_TYPE, toChunks(result, facts, extras));
        if (changed) {
            index.reindex();
        }
        lastSuccess = now;
        lastError = null;
        LOG.info(() -> "GitHub sync done: " + result.size() + " repositories" + (changed ? ", knowledge base updated" : ""));
    }

    static boolean isExcluded(JsonObject json, List<String> excluded) {
        String name = json.getString("name", "");
        return excluded.stream().anyMatch(name::equalsIgnoreCase);
    }

    /** Non-forks always; forks only with notable stars or own commits after forking. */
    static boolean include(JsonObject json) {
        if (json.getBoolean("archived", false) && json.getString("description", null) == null) {
            return false;
        }
        if (!json.getBoolean("fork", false)) {
            return true;
        }
        if (json.getInt("stargazers_count", 0) >= FORK_MIN_STARS) {
            return true;
        }
        Instant created = instant(json.getString("created_at", null));
        Instant pushed = instant(json.getString("pushed_at", null));
        return created != null && pushed != null && pushed.isAfter(created.plus(FORK_MIN_OWN_ACTIVITY));
    }

    private String fetchReadme(String fullName) {
        return fetchText(config.githubApiBase() + "/repos/" + fullName + "/readme", MAX_README_CHARS);
    }

    /** Languages, file structure, build files and commits of one repository; each part may be missing. */
    private Map<Integer, ChunkDraft> fetchExtras(GithubRepo repo, RepoFacts facts) {
        String api = config.githubApiBase() + "/repos/" + repo.getFullName();
        String languages = ProjectFacts.languages(fetchObject(api + "/languages"));
        ProjectFacts.TreeSummary tree = null;
        if (facts.defaultBranch() != null) {
            JsonObject json = fetchObject(api + "/git/trees/"
                    + URLEncoder.encode(facts.defaultBranch(), StandardCharsets.UTF_8) + "?recursive=1");
            tree = json == null ? null : ProjectFacts.tree(json);
        }
        List<String> dependencies = new ArrayList<>();
        if (tree != null) {
            for (String path : tree.manifests()) {
                String content = fetchText(api + "/contents/" + encodePath(path), MAX_MANIFEST_CHARS);
                String declared = ProjectFacts.dependencies(path, content);
                if (declared != null) {
                    dependencies.add(declared);
                }
            }
        }
        JsonArray commits = fetchArray(api + "/commits?per_page=15");

        Map<Integer, ChunkDraft> result = new TreeMap<>();
        addExtra(result, repo, TECH_INDEX, " (technologies)",
                ProjectFacts.techText(repo.getName(), languages, tree, dependencies));
        addExtra(result, repo, STRUCTURE_INDEX, " (structure)", ProjectFacts.structureText(repo.getName(), tree));
        addExtra(result, repo, ACTIVITY_INDEX, " (recent activity)",
                ProjectFacts.activityText(repo.getName(), commits));
        return result;
    }

    private static void addExtra(Map<Integer, ChunkDraft> into, GithubRepo repo, int index, String titleSuffix,
                                 String content) {
        if (content != null) {
            into.put(index, new ChunkDraft(SOURCE_TYPE, sourceKey(repo), "Projects",
                    "GitHub project: " + repo.getName() + titleSuffix, repo.getHtmlUrl(), index, content));
        }
    }

    /** The extra-fact chunks of the last run, so a failed or skipped request does not delete them. */
    private Map<String, Map<Integer, ChunkDraft>> storedExtras() {
        Map<String, Map<Integer, ChunkDraft>> result = new HashMap<>();
        for (KnowledgeChunk c : chunks.findAll()) {
            if (SOURCE_TYPE.equals(c.getSourceType()) && c.getChunkIndex() >= TECH_INDEX) {
                result.computeIfAbsent(c.getSourceKey(), k -> new TreeMap<>()).put(c.getChunkIndex(),
                        new ChunkDraft(c.getSourceType(), c.getSourceKey(), c.getSection(), c.getTitle(),
                                c.getUrl(), c.getChunkIndex(), c.getContent()));
            }
        }
        return result;
    }

    private JsonObject fetchObject(String url) {
        String body = fetchText(url, Integer.MAX_VALUE, "application/vnd.github+json");
        if (body == null) {
            return null;
        }
        try (JsonReader reader = Json.createReader(new StringReader(body))) {
            return reader.readObject();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private JsonArray fetchArray(String url) {
        String body = fetchText(url, Integer.MAX_VALUE, "application/vnd.github+json");
        if (body == null) {
            return null;
        }
        try (JsonReader reader = Json.createReader(new StringReader(body))) {
            return reader.readArray();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String fetchText(String url, int maxChars) {
        return fetchText(url, maxChars, "application/vnd.github.raw+json");
    }

    /** The response body, or null on any failure (the extra facts are optional). */
    private String fetchText(String url, int maxChars, String accept) {
        if (rateLimited) {
            return null;
        }
        try {
            HttpResponse<String> response = send(url, accept);
            if (response.statusCode() == 403 || response.statusCode() == 429) {
                rateLimited = true;
                LOG.warning("GitHub rate limit reached; skipping the remaining detail requests until the next run."
                        + " A GITHUB_TOKEN raises the limit.");
                return null;
            }
            if (response.statusCode() != 200) {
                return null;
            }
            String body = response.body();
            return body.length() > maxChars ? body.substring(0, maxChars) : body;
        } catch (IOException e) {
            LOG.fine(() -> url + " unavailable: " + e.getMessage());
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    private static String encodePath(String path) {
        return Arrays.stream(path.split("/"))
                .map(segment -> URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20"))
                .collect(java.util.stream.Collectors.joining("/"));
    }

    private static String sourceKey(GithubRepo repo) {
        return "github:" + repo.getFullName();
    }

    private HttpResponse<String> send(String url, String accept) throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("Accept", accept)
                .header("User-Agent", "portfolio-backend")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .GET();
        config.githubToken().ifPresent(token -> builder.header("Authorization", "Bearer " + token));
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    public static List<ChunkDraft> toChunks(List<GithubRepo> repos, Map<Long, RepoFacts> facts,
                                            Map<String, Map<Integer, ChunkDraft>> extras) {
        List<ChunkDraft> drafts = new ArrayList<>();
        for (GithubRepo repo : repos) {
            String key = sourceKey(repo);
            String title = "GitHub project: " + repo.getName();
            drafts.add(new ChunkDraft(SOURCE_TYPE, key, "Projects", title, repo.getHtmlUrl(), OVERVIEW_INDEX,
                    overview(repo, facts.get(repo.getId()))));

            List<String> readmeChunks = TextChunker.chunk(ReadmeCleaner.clean(repo.getReadme()), 700, 100);
            for (int i = 0; i < Math.min(MAX_README_CHUNKS, readmeChunks.size()); i++) {
                String content = "From the README of " + repo.getName() + ". " + readmeChunks.get(i);
                drafts.add(new ChunkDraft(SOURCE_TYPE, key, "Projects", title + " (README)",
                        repo.getHtmlUrl(), i + 1, content));
            }
            drafts.addAll(extras.getOrDefault(key, Map.of()).values());
        }
        return drafts;
    }

    /** One paragraph that names everything the list response knows about a project. */
    static String overview(GithubRepo repo, RepoFacts facts) {
        StringBuilder sb = new StringBuilder();
        sb.append("Ronald's GitHub project \"").append(repo.getName()).append("\"");
        if (repo.getDescription() != null && !repo.getDescription().isBlank()) {
            sb.append(" is described as: ").append(repo.getDescription().trim());
            if (!repo.getDescription().trim().matches("(?s).*[.!?]$")) {
                sb.append('.');
            }
        } else {
            sb.append(" is a public repository on GitHub.");
        }
        if (repo.getLanguage() != null) {
            sb.append(" Its primary programming language is ").append(repo.getLanguage()).append('.');
        }
        if (repo.getTopics() != null && !repo.getTopics().isBlank()) {
            sb.append(" Topics: ").append(repo.getTopics().replace(",", ", ")).append('.');
        }
        if (repo.isFork()) {
            sb.append(" It is a fork of another repository that Ronald contributed to.");
        }
        if (facts != null) {
            if (facts.createdAt() != null && facts.createdAt().length() >= 10) {
                sb.append(" The repository was created on ").append(facts.createdAt(), 0, 10).append('.');
            }
            if (facts.archived()) {
                sb.append(" It is archived and no longer developed.");
            }
            if (facts.license() != null) {
                sb.append(" License: ").append(facts.license()).append('.');
            }
        }
        if (repo.getPushedAt() != null) {
            sb.append(" The last push was on ").append(repo.getPushedAt().toString(), 0, 10).append('.');
        }
        if (repo.getHomepage() != null) {
            sb.append(repo.getHomepage().startsWith("/")
                    ? " A live demo of this project is hosted on this website (see the Demos section)."
                    : " The project has a live demo or homepage.");
        }
        sb.append(" The repository has ").append(repo.getStars()).append(repo.getStars() == 1 ? " star" : " stars")
                .append(" and ").append(repo.getForks()).append(repo.getForks() == 1 ? " fork." : " forks.");
        return sb.toString();
    }

    static ProjectDto toDto(GithubRepo r) {
        List<String> topics = r.getTopics() == null || r.getTopics().isBlank()
                ? List.of() : Arrays.asList(r.getTopics().split(","));
        return new ProjectDto(r.getId(), r.getName(), r.getDescription(), r.getHtmlUrl(), r.getHomepage(),
                r.getLanguage(), r.getStars(), r.getForks(), topics, r.isFork(),
                r.getPushedAt() == null ? null : r.getPushedAt().toString());
    }

    private static List<String> topics(JsonObject json) {
        JsonArray topics = json.getJsonArray("topics");
        if (topics == null) {
            return List.of();
        }
        return topics.getValuesAs(JsonString.class).stream().map(JsonString::getString).toList();
    }

    private static Instant instant(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
