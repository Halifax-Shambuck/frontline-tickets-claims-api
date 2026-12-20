package com.frontline.tickets;

import com.frontline.tickets.model.IdempotencyScope;
import com.frontline.tickets.model.RequestFingerprint;
import com.frontline.tickets.repository.IdempotencyRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.hamcrest.Matchers.endsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The claim contract over HTTP. Each test gets a freshly seeded context, so the capacity-5
 * "Conference pass" (event 2, ticket type 3) starts with zero claims in every test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class ClaimApiTest {

    private static final String CLAIMS = "/api/events/2/ticket-types/3/claims";
    private static final String KEY_HEADER = "Idempotency-Key";
    private static final String REPLAYED_HEADER = "Idempotent-Replayed";
    private static final String AMA = "{\"buyerEmail\":\"ama@example.com\"}";
    private static final String KOFI = "{\"buyerEmail\":\"kofi@example.com\"}";
    private static final int CONFERENCE_PASS_CAPACITY = 5;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private IdempotencyRepository idempotencyKeys;

    @Test
    void claimReturns201WithLocationAndTheIssuedClaim() throws Exception {
        claim(newKey(), AMA)
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith(CLAIMS + "/1")))
                .andExpect(header().doesNotExist(REPLAYED_HEADER))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.eventId").value(2))
                .andExpect(jsonPath("$.ticketTypeId").value(3))
                .andExpect(jsonPath("$.buyerEmail").value("ama@example.com"))
                .andExpect(jsonPath("$.status").value("ISSUED"))
                .andExpect(jsonPath("$.history.length()").value(1));
    }

    @Test
    void buyerEmailIsStoredLowercased() throws Exception {
        claim(newKey(), "{\"buyerEmail\":\"Ama@Example.COM\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.buyerEmail").value("ama@example.com"));

        mockMvc.perform(get(CLAIMS + "/1"))
                .andExpect(jsonPath("$.buyerEmail").value("ama@example.com"));
    }

    @Test
    void responseNeverExposesIdempotencyInternals() throws Exception {
        claim(newKey(), AMA)
                .andExpect(jsonPath("$.idempotencyKey").doesNotExist())
                .andExpect(jsonPath("$.fingerprint").doesNotExist());
    }

    @Test
    void identicalRetryReplaysTheSameClaimAndCreatesNoDuplicate() throws Exception {
        String key = newKey();
        claim(key, AMA).andExpect(status().isCreated());

        claim(key, AMA)
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith(CLAIMS + "/1")))
                .andExpect(header().string(REPLAYED_HEADER, "true"))
                .andExpect(jsonPath("$.id").value(1));

        mockMvc.perform(get(CLAIMS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void reusingAKeyWithADifferentBodyIs422() throws Exception {
        String key = newKey();
        claim(key, AMA);

        claim(key, KOFI)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"))
                .andExpect(jsonPath("$.status").value(422));

        mockMvc.perform(get(CLAIMS)).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void sameKeyWhileTheFirstRequestIsInFlightIs409() throws Exception {
        String key = newKey();
        idempotencyKeys.reserve(new IdempotencyScope(3L, key),
                RequestFingerprint.of("3|ama@example.com"));

        claim(key, AMA)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_IN_FLIGHT"));

        mockMvc.perform(get(CLAIMS)).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void claimingASoldOutTicketTypeIs409SoldOut() throws Exception {
        fillConferencePass();

        claim(newKey(), AMA)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SOLD_OUT"))
                .andExpect(jsonPath("$.message").value("Ticket type 3 is sold out (capacity 5)"));
    }

    @ParameterizedTest(name = "POST {0} -> 404")
    @CsvSource(delimiter = ';', value = {
            "/api/events/99/ticket-types/3/claims; Event 99 not found",
            "/api/events/2/ticket-types/99/claims; Ticket type 99 not found for event 2",
            "/api/events/1/ticket-types/3/claims; Ticket type 3 not found for event 1"})
    void claimingAnUnknownOrMismatchedTicketTypeIs404(String uri, String message)
            throws Exception {
        mockMvc.perform(post(uri).contentType(MediaType.APPLICATION_JSON)
                        .header(KEY_HEADER, newKey()).content(AMA))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value(message));
    }

    @Test
    void missingIdempotencyKeyIs400WithFieldDetail() throws Exception {
        mockMvc.perform(post(CLAIMS).contentType(MediaType.APPLICATION_JSON).content(AMA))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fields['Idempotency-Key']").value("is required"));
    }

    @ParameterizedTest(name = "key \"{0}\" -> 400")
    @ValueSource(strings = {"too-short", "has spaces in the key 123", "under_score_is_not_allowed"})
    void malformedIdempotencyKeyIs400(String key) throws Exception {
        claim(key, AMA)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['Idempotency-Key']").exists());
    }

    @Test
    void idempotencyKeyLongerThan128CharactersIs400() throws Exception {
        claim("k".repeat(129), AMA)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['Idempotency-Key']").exists());
    }

    @ParameterizedTest(name = "body {0} -> 400")
    @ValueSource(strings = {"{}", "{\"buyerEmail\":\"\"}", "{\"buyerEmail\":\"not-an-email\"}"})
    void invalidBuyerEmailIs400WithFieldDetail(String body) throws Exception {
        claim(newKey(), body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fields.buyerEmail").exists());
    }

    @Test
    void headerAndBodyErrorsAreReportedTogether() throws Exception {
        claim("short", "{\"buyerEmail\":\"nope\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['Idempotency-Key']").exists())
                .andExpect(jsonPath("$.fields.buyerEmail").exists());
    }

    @Test
    void getReturnsAClaimWithItsHistory() throws Exception {
        claim(newKey(), AMA);

        mockMvc.perform(get(CLAIMS + "/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.buyerEmail").value("ama@example.com"))
                .andExpect(jsonPath("$.history[0].status").value("ISSUED"));
    }

    @Test
    void listReturnsClaimsOldestFirstWithoutRequiringAKey() throws Exception {
        claim(newKey(), AMA);
        claim(newKey(), KOFI);

        mockMvc.perform(get(CLAIMS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].buyerEmail").value("ama@example.com"))
                .andExpect(jsonPath("$[1].buyerEmail").value("kofi@example.com"));
    }

    @ParameterizedTest(name = "GET {0} -> 404")
    @ValueSource(strings = {CLAIMS + "/42", "/api/events/2/ticket-types/99/claims"})
    void readingAnUnknownClaimOrTicketTypeIs404(String uri) throws Exception {
        mockMvc.perform(get(uri))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void cancelReturns200WithTheClaimCancelled() throws Exception {
        claim(newKey(), AMA);

        mockMvc.perform(put(CLAIMS + "/1/cancellation"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.history.length()").value(2))
                .andExpect(jsonPath("$.history[0].status").value("ISSUED"))
                .andExpect(jsonPath("$.history[1].status").value("CANCELLED"));
    }

    @Test
    void repeatedCancelReturnsTheSame200BodyAndDoesNotGrowHistory() throws Exception {
        claim(newKey(), AMA);
        String first = mockMvc.perform(put(CLAIMS + "/1/cancellation"))
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(put(CLAIMS + "/1/cancellation"))
                .andExpect(status().isOk())
                .andExpect(content().json(first, JsonCompareMode.STRICT))
                .andExpect(jsonPath("$.history.length()").value(2));

        mockMvc.perform(get(CLAIMS + "/1")).andExpect(jsonPath("$.history.length()").value(2));
    }

    @Test
    void cancelledClaimsStayInTheHistoryList() throws Exception {
        claim(newKey(), AMA);
        mockMvc.perform(put(CLAIMS + "/1/cancellation"));

        mockMvc.perform(get(CLAIMS))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("CANCELLED"));
    }

    @ParameterizedTest(name = "PUT {0} -> 404")
    @ValueSource(strings = {CLAIMS + "/42/cancellation",
            "/api/events/2/ticket-types/99/claims/1/cancellation"})
    void cancellingAnUnknownClaimOrTicketTypeIs404(String uri) throws Exception {
        mockMvc.perform(put(uri))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void cancellingOnASoldOutTicketTypeLetsANewBuyerClaim() throws Exception {
        fillConferencePass();
        claim(newKey(), AMA).andExpect(status().isConflict());

        mockMvc.perform(put(CLAIMS + "/1/cancellation")).andExpect(status().isOk());

        claim(newKey(), AMA)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(CONFERENCE_PASS_CAPACITY + 1));
        claim(newKey(), KOFI).andExpect(status().isConflict());
    }

    @Test
    void capacityRaisedThroughTheExistingEndpointIsUsedByTheNextClaim() throws Exception {
        fillConferencePass();

        updateConferencePassCapacity(CONFERENCE_PASS_CAPACITY + 1);

        claim(newKey(), AMA).andExpect(status().isCreated());
        claim(newKey(), KOFI).andExpect(jsonPath("$.code").value("SOLD_OUT"));
    }

    @Test
    void capacityLoweredBelowIssuedRefusesNewClaimsButKeepsExistingOnes() throws Exception {
        fillConferencePass();

        updateConferencePassCapacity(2);

        claim(newKey(), AMA).andExpect(jsonPath("$.code").value("SOLD_OUT"));
        mockMvc.perform(get(CLAIMS)).andExpect(jsonPath("$.length()").value(5));
    }

    private void fillConferencePass() throws Exception {
        for (int i = 0; i < CONFERENCE_PASS_CAPACITY; i++) {
            claim(newKey(), "{\"buyerEmail\":\"buyer" + i + "@example.com\"}")
                    .andExpect(status().isCreated());
        }
    }

    private void updateConferencePassCapacity(int capacity) throws Exception {
        mockMvc.perform(put("/api/events/2/ticket-types/3").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Conference pass\",\"price\":300.00,\"capacity\":"
                                + capacity + "}"))
                .andExpect(status().isOk());
    }

    private ResultActions claim(String key, String body) throws Exception {
        return mockMvc.perform(post(CLAIMS).contentType(MediaType.APPLICATION_JSON)
                .header(KEY_HEADER, key).content(body));
    }

    private static String newKey() {
        return UUID.randomUUID().toString();
    }
}
