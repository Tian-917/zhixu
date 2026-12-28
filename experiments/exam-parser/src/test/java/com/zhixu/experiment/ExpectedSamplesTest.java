package com.zhixu.experiment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

final class ExpectedSamplesTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Path SAMPLES = Path.of("samples");
    private static final Path ACTUAL = Path.of("target", "actual");

    @TestFactory
    List<DynamicTest> compareAllSamples() throws IOException {
        JsonNode expected = JSON.readTree(SAMPLES.resolve("expected.json").toFile());
        Set<String> names = new TreeSet<>();
        expected.fieldNames().forEachRemaining(names::add);
        try (var entries = Files.list(SAMPLES)) {
            assertEquals(entries.map(path -> path.getFileName().toString())
                    .filter(name -> name.matches(".+\\.(txt|pdf|docx)"))
                    .collect(Collectors.toSet()), names, "Every fixture needs an expected result");
        }
        assertFalse(names.isEmpty());
        Files.createDirectories(ACTUAL);
        List<DynamicTest> tests = new ArrayList<>();
        for (String name : names) {
            tests.add(dynamicTest(name, () -> compare(name, expected.get(name))));
        }
        return tests;
    }

    private void compare(String name, JsonNode expected) throws IOException {
        var parsed = ExamParser.parse(SAMPLES.resolve(name));
        JSON.writerWithDefaultPrettyPrinter().writeValue(ACTUAL.resolve(name + ".json").toFile(), parsed);
        JsonNode actual = JSON.valueToTree(parsed);
        for (JsonNode issue : actual.get("issues")) {
            assertFalse(issue.path("message").asText().isBlank(), "Review issues need an actionable message");
            ((ObjectNode) issue).remove("message");
        }
        assertEquals(expected, actual, name + " differs in structure, order, sources, answers or review flags");
    }
}
