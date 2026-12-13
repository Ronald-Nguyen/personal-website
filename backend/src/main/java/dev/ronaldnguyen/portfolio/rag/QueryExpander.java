package dev.ronaldnguyen.portfolio.rag;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Adds related terms to a query so that, for example, "Does he know .NET?"
 * still finds the C# chunks. Expanded terms get a lower weight than
 * the words the visitor actually typed.
 */
public final class QueryExpander {

    static final double EXPANSION_WEIGHT = 0.4;

    private static final Map<String, String> RAW = new LinkedHashMap<>();

    static {
        RAW.put("thesis", "bachelorarbeit masterarbeit thesis");
        RAW.put("bachelorarbeit", "bachelor thesis");
        RAW.put("masterarbeit", "master thesis");
        RAW.put("fullstack", "frontend backend web application angular aspnet");
        RAW.put("frontend", "angular react tailwind ngrx typescript vite");
        RAW.put("backend", "aspnet jakarta java spring sql server api");
        RAW.put("web", "angular react aspnet fullstack frontend");
        RAW.put("csharp", "dotnet aspnet wpf");
        RAW.put("dotnet", "csharp aspnet wpf");
        RAW.put("ai", "llm machine learning rag prompt");
        RAW.put("ki", "ai llm machine learning");
        RAW.put("llm", "llm ai rag prompt");
        RAW.put("ml", "machine learning ai");
        RAW.put("language", "programming languages share code");
        RAW.put("skill", "technologies frameworks libraries tools");
        RAW.put("tech", "technologies languages frameworks libraries dependencies");
        RAW.put("technology", "technologies languages frameworks libraries dependencies");
        RAW.put("stack", "technologies frameworks libraries languages dependencies");
        RAW.put("framework", "technologies libraries dependencies");
        RAW.put("library", "dependencies declared technologies");
        RAW.put("dependency", "dependencies declared libraries");
        RAW.put("use", "technologies dependencies declared");
        RAW.put("built", "technologies structure dependencies");
        RAW.put("build", "technologies structure dependencies setup");
        RAW.put("architecture", "structure folders technologies");
        RAW.put("structure", "folders files layout top-level");
        RAW.put("folder", "structure folders files layout");
        RAW.put("test", "automated tests tooling");
        RAW.put("deploy", "docker ci tooling");
        RAW.put("docker", "docker tooling containers");
        RAW.put("ci", "github actions ci tooling");
        RAW.put("recent", "latest commit activity development");
        RAW.put("latest", "recent commit activity development");
        RAW.put("newest", "latest recent commit activity");
        RAW.put("commit", "activity development messages recent");
        RAW.put("update", "recent commit activity development");
        RAW.put("active", "recent commit activity development push");
        RAW.put("started", "created repository");
        RAW.put("old", "created repository");
        RAW.put("license", "license repository");
        RAW.put("demo", "live demo hosted website homepage");
        RAW.put("live", "live demo hosted website homepage");
        RAW.put("star", "stars forks repository");
        RAW.put("project", "github repository projects");
        RAW.put("repo", "github repository");
        RAW.put("repository", "github project");
        RAW.put("devops", "docker kubernetes azure git ci");
        RAW.put("database", "postgresql sql server supabase firebase");
        RAW.put("mobile", "jetpack compose kotlin multiplatform android");
        RAW.put("android", "jetpack compose kotlin");

        // German questions against the English project data: map common words to its vocabulary.
        RAW.put("programmiersprache", "programming languages share code");
        RAW.put("programmiersprachen", "programming languages share code");
        RAW.put("sprache", "programming languages share code");
        RAW.put("sprachen", "programming languages share code");
        RAW.put("technologien", "technologies frameworks libraries languages dependencies");
        RAW.put("bibliothek", "libraries dependencies declared");
        RAW.put("bibliotheken", "libraries dependencies declared");
        RAW.put("werkzeuge", "tools tooling frameworks");
        RAW.put("aufgebaut", "technologies structure dependencies");
        RAW.put("gebaut", "technologies structure dependencies");
        RAW.put("verwendet", "technologies dependencies declared");
        RAW.put("nutzt", "technologies dependencies declared");
        RAW.put("struktur", "structure folders files layout");
        RAW.put("ordner", "structure folders files layout");
        RAW.put("aktuell", "recent latest commit activity");
        RAW.put("zuletzt", "recent latest commit activity");
        RAW.put("neueste", "latest recent commit activity");
        RAW.put("änderungen", "commit activity recent");
        RAW.put("projekte", "github repository projects");
        RAW.put("projekt", "github repository project");
        RAW.put("datenbank", "database postgresql sql server");
        RAW.put("datenbanken", "database postgresql sql server");
        RAW.put("künstliche", "ai llm machine learning");
        RAW.put("intelligenz", "ai llm machine learning");
        RAW.put("thema", "thesis title topic");
    }

    private static final Map<String, List<String>> EXPANSIONS = new HashMap<>();

    static {
        RAW.forEach((key, value) -> {
            List<String> keyTokens = Tokenizer.tokenize(key);
            if (!keyTokens.isEmpty()) {
                EXPANSIONS.put(keyTokens.get(0), Tokenizer.tokenize(value));
            }
        });
    }

    private QueryExpander() {
    }

    /** Weighted query features: typed words (count) plus expansions (low weight). */
    public static Map<String, Double> expand(List<String> tokens) {
        Map<String, Double> features = LocalEmbedder.features(tokens);
        for (String token : tokens) {
            for (String extra : EXPANSIONS.getOrDefault(token, List.of())) {
                features.merge(extra, EXPANSION_WEIGHT, Math::max);
            }
        }
        return features;
    }
}
