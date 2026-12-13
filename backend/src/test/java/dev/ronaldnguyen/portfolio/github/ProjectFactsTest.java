package dev.ronaldnguyen.portfolio.github;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.json.Json;
import jakarta.json.JsonObject;
import java.io.StringReader;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProjectFactsTest {

    private static JsonObject json(String text) {
        return Json.createReader(new StringReader(text)).readObject();
    }

    @Test
    void languagesAreSortedByShare() {
        assertEquals("Java 75%, HTML 25%", ProjectFacts.languages(json("{\"HTML\": 250, \"Java\": 750}")));
        assertNull(ProjectFacts.languages(json("{}")));
    }

    @Test
    void treeFindsManifestsToolingAndLayout() {
        ProjectFacts.TreeSummary tree = ProjectFacts.tree(json("""
                {"truncated": false, "tree": [
                  {"path": "src", "type": "tree"},
                  {"path": "src/Main.java", "type": "blob"},
                  {"path": "src/MainTest.java", "type": "blob"},
                  {"path": "node_modules/x/package.json", "type": "blob"},
                  {"path": "pom.xml", "type": "blob"},
                  {"path": "Dockerfile", "type": "blob"},
                  {"path": ".github/workflows/ci.yml", "type": "blob"}
                ]}"""));
        assertEquals(5, tree.fileCount(), "ignored folders do not count");
        assertEquals(List.of("pom.xml"), tree.manifests());
        assertTrue(tree.tooling().containsAll(List.of("Docker", "GitHub Actions CI", "automated tests")),
                tree.tooling().toString());
        assertTrue(tree.topLevel().contains("src/"));
        assertTrue(ProjectFacts.structureText("demo", tree).contains("Top-level folders and files"));
    }

    @Test
    void dependenciesFromCommonBuildFiles() {
        assertEquals("Dependencies declared in package.json: react, vite. Development dependencies: vitest.",
                ProjectFacts.dependencies("package.json",
                        "{\"dependencies\":{\"react\":\"1\",\"vite\":\"2\"},\"devDependencies\":{\"vitest\":\"3\"}}"));
        assertEquals("Dependencies declared in pom.xml: jakarta.jakartaee-api, junit-jupiter.",
                ProjectFacts.dependencies("pom.xml", """
                        <project><!-- <dependency><artifactId>commented</artifactId></dependency> -->
                        <dependencies>
                          <dependency><groupId>a</groupId><artifactId>jakarta.jakartaee-api</artifactId></dependency>
                          <dependency><groupId>b</groupId><artifactId>junit-jupiter</artifactId></dependency>
                        </dependencies></project>"""));
        assertEquals("Dependencies declared in app/build.gradle.kts: io.ktor:ktor-server-core.",
                ProjectFacts.dependencies("app/build.gradle.kts",
                        "dependencies {\n  implementation(\"io.ktor:ktor-server-core:2.3\")\n}"));
        assertEquals("Dependencies declared in requirements.txt: flask, requests.",
                ProjectFacts.dependencies("requirements.txt", "# web\nflask==3.0\nrequests>=2 ; python_version>'3'\n"));
        assertNull(ProjectFacts.dependencies("package.json", "not json"));
        assertNull(ProjectFacts.dependencies("README.md", "react"));
    }

    @Test
    void activityListsTheNewestCommitsFirstLineOnly() {
        String text = ProjectFacts.activityText("demo", Json.createReader(new StringReader("""
                [{"commit": {"message": "Add search\\n\\nlong body", "author": {"date": "2026-11-02T10:00:00Z"}}},
                 {"commit": {"message": "Initial commit", "author": {"date": "2026-10-01T10:00:00Z"}}}]""")).readArray());
        assertTrue(text.contains("latest commit is from 2026-11-02"), text);
        assertTrue(text.contains("\"Add search\" (2026-11-02); \"Initial commit\" (2026-10-01)"), text);
        assertTrue(!text.contains("long body"));
        assertNull(ProjectFacts.activityText("demo", Json.createArrayBuilder().build()));
    }
}
