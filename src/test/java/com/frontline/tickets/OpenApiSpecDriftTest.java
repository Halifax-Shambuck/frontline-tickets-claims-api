package com.frontline.tickets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Keeps docs/openapi.yaml identical to the spec the code generates. Runs inside a normal
 * `mvn test` against the test context, so no running server is needed. To regenerate after an
 * intended API change: mvn test -Dtest=OpenApiSpecDriftTest -Dopenapi.update=true
 */
@SpringBootTest
@AutoConfigureMockMvc
class OpenApiSpecDriftTest {

    private static final Path COMMITTED_SPEC = Path.of("docs", "openapi.yaml");
    private static final String UPDATE_PROPERTY = "openapi.update";
    private static final String REGENERATE =
            "mvn test -Dtest=OpenApiSpecDriftTest -D" + UPDATE_PROPERTY + "=true";

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisabledIfSystemProperty(named = UPDATE_PROPERTY, matches = "true")
    void committedSpecMatchesTheGeneratedSpec() throws Exception {
        assertTrue(Files.exists(COMMITTED_SPEC),
                COMMITTED_SPEC + " is missing; generate it with: " + REGENERATE);

        assertEquals(normalised(Files.readString(COMMITTED_SPEC, StandardCharsets.UTF_8)),
                normalised(generatedSpec()),
                COMMITTED_SPEC + " is out of date with the code; if the API change is intended,"
                        + " regenerate it with: " + REGENERATE);
    }

    @Test
    @EnabledIfSystemProperty(named = UPDATE_PROPERTY, matches = "true")
    void writeTheGeneratedSpec() throws Exception {
        String spec = generatedSpec();
        Files.createDirectories(COMMITTED_SPEC.getParent());
        Files.writeString(COMMITTED_SPEC, spec, StandardCharsets.UTF_8, StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);

        assertEquals(spec, Files.readString(COMMITTED_SPEC, StandardCharsets.UTF_8));
    }

    private String generatedSpec() throws Exception {
        return mockMvc.perform(get("/v3/api-docs.yaml"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    // git may check the file out with CRLF line endings on Windows; content is what matters.
    private static String normalised(String spec) throws IOException {
        return spec.replace("\r\n", "\n").strip();
    }
}
