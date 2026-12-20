package com.frontline.tickets.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    private static final String TITLE = "Frontline Tickets API";
    private static final String VERSION = "1.1.0";
    private static final String DESCRIPTION = "Events, ticket types (tiers) and retry-safe ticket"
            + " claims. Errors share one shape, ApiError, whose `code` tells apart outcomes that"
            + " share a status.";
    // A fixed relative server keeps the exported spec identical wherever it is generated.
    private static final String SERVER_URL = "/";

    @Bean
    public OpenAPI frontlineTicketsOpenApi() {
        return new OpenAPI()
                .info(new Info().title(TITLE).version(VERSION).description(DESCRIPTION))
                .servers(List.of(new Server().url(SERVER_URL)));
    }
}
