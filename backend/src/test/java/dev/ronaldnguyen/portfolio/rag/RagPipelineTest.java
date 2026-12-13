package dev.ronaldnguyen.portfolio.rag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ronaldnguyen.portfolio.entity.GithubRepo;
import dev.ronaldnguyen.portfolio.entity.KnowledgeChunk;
import dev.ronaldnguyen.portfolio.github.GithubService;
import dev.ronaldnguyen.portfolio.github.ProjectFacts;
import dev.ronaldnguyen.portfolio.github.ReadmeCleaner;
import jakarta.json.Json;
import jakarta.json.JsonArray;
import jakarta.json.JsonObject;
import java.io.StringReader;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Runs the full local RAG pipeline on a small, realistic set of projects
 * (built through the same code that indexes the real GitHub repositories),
 * with an in-memory cosine search that mirrors the pgvector query.
 */
class RagPipelineTest {

    private static final String POKEDEX = "github:Ronald-Nguyen/Pokedex-Angular";
    private static final String COUPLE = "github:Ronald-Nguyen/CoupleBubble";
    private static final String SITE = "github:Ronald-Nguyen/personal-website";

    private static List<KnowledgeChunk> chunks;
    private static List<float[]> vectors;
    private static LocalEmbedder model;

    private static JsonObject json(String text) {
        return Json.createReader(new StringReader(text)).readObject();
    }

    private static GithubRepo repo(long id, String name, String description, String language, String topics,
                                   String homepage, String readme) {
        GithubRepo r = new GithubRepo();
        r.setId(id);
        r.setName(name);
        r.setFullName("Ronald-Nguyen/" + name);
        r.setDescription(description);
        r.setHtmlUrl("https://github.com/Ronald-Nguyen/" + name);
        r.setLanguage(language);
        r.setTopics(topics);
        r.setHomepage(homepage);
        r.setReadme(readme);
        r.setStars(1);
        r.setPushedAt(Instant.parse("2026-11-02T10:00:00Z"));
        return r;
    }

    private static ChunkDraft extra(GithubRepo repo, int index, String suffix, String content) {
        return new ChunkDraft(GithubService.SOURCE_TYPE, "github:" + repo.getFullName(), "Projects",
                "GitHub project: " + repo.getName() + suffix, repo.getHtmlUrl(), index, content);
    }

    private static Map<Integer, ChunkDraft> extras(GithubRepo repo, String languages, String tree, String manifestPath,
                                                   String manifest, String commits) {
        ProjectFacts.TreeSummary summary = ProjectFacts.tree(json(tree));
        Map<Integer, ChunkDraft> result = new TreeMap<>();
        result.put(GithubService.TECH_INDEX, extra(repo, GithubService.TECH_INDEX, " (technologies)",
                ProjectFacts.techText(repo.getName(), ProjectFacts.languages(json(languages)), summary,
                        List.of(ProjectFacts.dependencies(manifestPath, manifest)))));
        result.put(GithubService.STRUCTURE_INDEX, extra(repo, GithubService.STRUCTURE_INDEX, " (structure)",
                ProjectFacts.structureText(repo.getName(), summary)));
        JsonArray array = Json.createReader(new StringReader(commits)).readArray();
        result.put(GithubService.ACTIVITY_INDEX, extra(repo, GithubService.ACTIVITY_INDEX, " (recent activity)",
                ProjectFacts.activityText(repo.getName(), array)));
        return result;
    }

    @BeforeAll
    static void index() {
        GithubRepo pokedex = repo(1, "Pokedex-Angular", "A Pokédex built with Angular and NgRx", "TypeScript",
                "angular,ngrx,pokeapi", "/demos/pokedex/",
                "# Pokédex\n\nBrowse all Pokémon, search them by name and filter by type. The data comes from the "
                        + "public PokéAPI. State is managed with NgRx and the layout is responsive.\n");
        GithubRepo couple = repo(2, "CoupleBubble", "A shared calendar app for couples", "Kotlin", "android,compose",
                null, "# CoupleBubble\n\nCouples share events, photos and notes in one private bubble. "
                        + "The Android app is written with Jetpack Compose and syncs through Firebase.\n");
        GithubRepo site = repo(3, "personal-website", "My personal website with a project assistant", "Java",
                "jakarta-ee,react", null, "# Personal website\n\nA React frontend and a Jakarta EE backend on "
                        + "Open Liberty with PostgreSQL and pgvector for retrieval-augmented generation.\n");

        Map<String, Map<Integer, ChunkDraft>> extras = new HashMap<>();
        extras.put("github:" + pokedex.getFullName(), extras(pokedex,
                "{\"TypeScript\": 80000, \"HTML\": 15000, \"SCSS\": 5000}",
                "{\"tree\":[{\"path\":\"angular.json\",\"type\":\"blob\"},{\"path\":\"package.json\",\"type\":\"blob\"},"
                        + "{\"path\":\"src\",\"type\":\"tree\"},{\"path\":\"src/app/app.component.ts\",\"type\":\"blob\"},"
                        + "{\"path\":\"src/app/app.component.spec.ts\",\"type\":\"blob\"}]}",
                "package.json",
                "{\"dependencies\":{\"@angular/core\":\"^17\",\"@ngrx/store\":\"^17\",\"rxjs\":\"^7\"},"
                        + "\"devDependencies\":{\"jasmine-core\":\"^5\"}}",
                "[{\"commit\":{\"message\":\"Add type filter to the list\\n\\nbody\",\"author\":{\"date\":\"2026-11-02T10:00:00Z\"}}},"
                        + "{\"commit\":{\"message\":\"Initial Pokédex\",\"author\":{\"date\":\"2026-10-01T10:00:00Z\"}}}]"));
        extras.put("github:" + couple.getFullName(), extras(couple,
                "{\"Kotlin\": 90000, \"Java\": 1000}",
                "{\"tree\":[{\"path\":\"app\",\"type\":\"tree\"},{\"path\":\"build.gradle.kts\",\"type\":\"blob\"},"
                        + "{\"path\":\"settings.gradle.kts\",\"type\":\"blob\"}]}",
                "build.gradle.kts",
                "dependencies {\n    implementation(\"androidx.compose.ui:ui:1.6.0\")\n"
                        + "    implementation(\"com.google.firebase:firebase-auth:22.0\")\n}",
                "[{\"commit\":{\"message\":\"Fix photo upload crash\",\"author\":{\"date\":\"2026-09-20T10:00:00Z\"}}}]"));
        extras.put("github:" + site.getFullName(), extras(site,
                "{\"Java\": 60000, \"TypeScript\": 40000}",
                "{\"tree\":[{\"path\":\"backend\",\"type\":\"tree\"},{\"path\":\"backend/pom.xml\",\"type\":\"blob\"},"
                        + "{\"path\":\"docker-compose.yml\",\"type\":\"blob\"},"
                        + "{\"path\":\".github/workflows/deploy.yml\",\"type\":\"blob\"}]}",
                "backend/pom.xml",
                "<project><dependencies><dependency><groupId>x</groupId><artifactId>hibernate-core</artifactId>"
                        + "</dependency></dependencies></project>",
                "[{\"commit\":{\"message\":\"Index commits and file structure\",\"author\":{\"date\":\"2026-12-01T10:00:00Z\"}}}]"));

        List<GithubRepo> repos = List.of(pokedex, couple, site);
        Map<Long, GithubService.RepoFacts> facts = new HashMap<>();
        repos.forEach(r -> facts.put(r.getId(),
                new GithubService.RepoFacts("2026-01-05T08:00:00Z", "MIT License", "main", 120, false)));

        chunks = new ArrayList<>();
        for (ChunkDraft d : GithubService.toChunks(repos, facts, extras)) {
            KnowledgeChunk c = new KnowledgeChunk();
            c.setSourceType(d.sourceType());
            c.setSourceKey(d.sourceKey());
            c.setSection(d.section());
            c.setTitle(d.title());
            c.setUrl(d.url());
            c.setChunkIndex(d.chunkIndex());
            c.setContent(d.content());
            chunks.add(c);
        }
        List<List<String>> tokens = chunks.stream().map(c -> Tokenizer.tokenize(IndexService.documentText(c))).toList();
        model = LocalEmbedder.fit(tokens);
        vectors = tokens.stream().map(model::embedDocument).toList();
    }

    private static List<ScoredChunk> search(String question) {
        float[] q = model.embed(RagService.queryFeatures(question));
        List<ScoredChunk> hits = new ArrayList<>();
        if (q != null) {
            for (int i = 0; i < chunks.size(); i++) {
                if (vectors.get(i) != null) {
                    hits.add(new ScoredChunk(chunks.get(i), LocalEmbedder.cosine(q, vectors.get(i))));
                }
            }
        }
        hits.sort(Comparator.comparingDouble(ScoredChunk::score).reversed());
        return hits;
    }

    private static AnswerComposer.Answer ask(String question) {
        Map<String, Double> features = RagService.queryFeatures(question);
        List<ScoredChunk> hits = search(question);
        AnswerComposer.Answer answer = AnswerComposer.compose(features, hits.subList(0, Math.min(6, hits.size())),
                model, "ronaldnguyen314@gmail.com");
        System.out.println("Q: " + question);
        hits.stream().limit(3).forEach(h -> System.out.printf("   %.3f %s #%d%n", h.score(),
                h.chunk().getSourceKey(), h.chunk().getChunkIndex()));
        System.out.println(answer.text() + "\n");
        return answer;
    }

    private static String topKey(AnswerComposer.Answer answer) {
        return answer.sources().get(0).chunk().getSourceKey();
    }

    @Test
    void everyProjectGetsOverviewReadmeAndFactChunks() {
        assertTrue(chunks.stream().allMatch(c -> GithubService.SOURCE_TYPE.equals(c.getSourceType())),
                "the knowledge base holds projects only");
        for (String key : List.of(POKEDEX, COUPLE, SITE)) {
            List<Integer> indexes = chunks.stream().filter(c -> c.getSourceKey().equals(key))
                    .map(KnowledgeChunk::getChunkIndex).toList();
            assertTrue(indexes.containsAll(List.of(GithubService.OVERVIEW_INDEX, 1, GithubService.TECH_INDEX,
                    GithubService.STRUCTURE_INDEX, GithubService.ACTIVITY_INDEX)), key + " " + indexes);
        }
        String overview = chunks.stream().filter(c -> c.getSourceKey().equals(POKEDEX)
                && c.getChunkIndex() == GithubService.OVERVIEW_INDEX).findFirst().orElseThrow().getContent();
        assertTrue(overview.contains("created on 2026-01-05"), overview);
        assertTrue(overview.contains("MIT License"), overview);
        assertTrue(overview.contains("live demo"), overview);
    }

    @Test
    void whichProjectUsesAFramework() {
        AnswerComposer.Answer angular = ask("Which project uses Angular?");
        assertTrue(angular.found());
        assertEquals(POKEDEX, topKey(angular));
        AnswerComposer.Answer compose = ask("Does he build anything with Jetpack Compose?");
        assertTrue(compose.found());
        assertEquals(COUPLE, topKey(compose));
    }

    @Test
    void dependenciesComeFromTheBuildFiles() {
        AnswerComposer.Answer a = ask("Which libraries does the Pokédex project declare as dependencies?");
        assertTrue(a.found());
        assertTrue(a.text().contains("@ngrx/store"), a.text());
        assertTrue(ask("What does the personal website use for persistence, hibernate?").text().contains("hibernate-core"));
    }

    @Test
    void languageShares() {
        AnswerComposer.Answer a = ask("Which languages are used in CoupleBubble?");
        assertTrue(a.found());
        assertEquals(COUPLE, topKey(a));
        assertTrue(a.text().contains("Kotlin 99%"), a.text());
    }

    @Test
    void structureAndTooling() {
        AnswerComposer.Answer a = ask("How is the personal website structured? Does it use Docker?");
        assertTrue(a.found());
        assertEquals(SITE, topKey(a));
        assertTrue(a.text().contains("Docker"), a.text());
    }

    @Test
    void recentActivity() {
        AnswerComposer.Answer a = ask("What were the latest commits in CoupleBubble?");
        assertTrue(a.found());
        assertTrue(a.text().contains("Fix photo upload crash"), a.text());
    }

    @Test
    void germanQuestionsFindEnglishProjectData() {
        AnswerComposer.Answer a = ask("Welche Technologien nutzt das Pokédex Projekt?");
        assertTrue(a.found());
        assertEquals(POKEDEX, topKey(a));
    }

    @Test
    void contextHasEveryProjectProfileAndOnlyMatchingPassages() {
        List<ScoredChunk> hits = search("What was changed recently in CoupleBubble?");
        List<ScoredChunk> context = RagService.buildContext(chunks, hits.subList(0, 5));
        List<KnowledgeChunk> used = context.stream().map(ScoredChunk::chunk).toList();
        for (KnowledgeChunk c : chunks) {
            if (c.getChunkIndex() == GithubService.OVERVIEW_INDEX || c.getChunkIndex() == GithubService.TECH_INDEX) {
                assertTrue(used.contains(c), "profile chunk always included: " + c.getTitle());
            }
        }
        assertTrue(used.stream().anyMatch(c -> c.getSourceKey().equals(COUPLE)
                && c.getChunkIndex() == GithubService.ACTIVITY_INDEX));
        assertTrue(chunks.stream().anyMatch(c -> !used.contains(c)), "unrelated passages stay out");
        assertEquals(GithubService.OVERVIEW_INDEX, used.get(0).getChunkIndex(), "overviews come first");
    }

    @Test
    void questionWithoutSearchableWordsGetsTheProjects() {
        AnswerComposer.Answer a = ask("what does he build");
        assertTrue(a.found());
    }

    @Test
    void tokenizerKeepsTechTerms() {
        List<String> tokens = Tokenizer.tokenize("C#/ASP.NET, C++ and full-stack .NET with R and C");
        assertTrue(tokens.containsAll(List.of("csharp", "aspnet", "cplusplus", "fullstack", "dotnet", "r", "c")),
                tokens.toString());
    }

    @Test
    void offTopicAndCvQuestionsFindNothing() {
        assertFalse(ask("What's the weather like in Paris tomorrow?").found());
        assertFalse(ask("asdfgh qwertz").found());
        assertFalse(ask("Where did he go to university and what was his GPA?").found());
        assertFalse(ask("Welchen Abschluss hat er und wo wohnt er?").found());
    }

    @Test
    void readmeCleaning() {
        String md = "# My App\n\n![badge](http://x/y.svg) A **cool** [tool](http://x) for `devs`.\n\n```java\ncode();\n```\n- item one\n";
        String clean = ReadmeCleaner.clean(md);
        assertFalse(clean.contains("code()"));
        assertFalse(clean.contains("badge"));
        assertTrue(clean.contains("A cool tool for devs."), clean);
        assertTrue(TextChunker.chunk("a ".repeat(1000), 700, 100).size() > 1);
    }
}
