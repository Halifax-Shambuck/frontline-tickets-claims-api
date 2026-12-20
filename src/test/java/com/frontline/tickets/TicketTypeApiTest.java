package com.frontline.tickets;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.endsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// The current contract for ticket types. These tests must stay green.
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class TicketTypeApiTest {

    @Autowired
    private MockMvc mockMvc;

    private static final String BODY = "{\"name\":\"VIP\",\"price\":450.00,\"capacity\":40}";

    @Test
    void listsTicketTypesForAnEvent() throws Exception {
        mockMvc.perform(get("/api/events/1/ticket-types"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].capacity").value(500));
    }

    @Test
    void createsATicketType() throws Exception {
        mockMvc.perform(post("/api/events/1/ticket-types").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/api/events/1/ticket-types/4")))
                .andExpect(jsonPath("$.capacity").value(40));
    }

    @Test
    void updatesATicketType() throws Exception {
        mockMvc.perform(put("/api/events/1/ticket-types/2").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("VIP"));
    }

    @Test
    void deletesATicketType() throws Exception {
        mockMvc.perform(delete("/api/events/1/ticket-types/2")).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/events/1/ticket-types/2")).andExpect(status().isNotFound());
    }

    @Test
    void refusesATicketTypeForAnUnknownEvent() throws Exception {
        mockMvc.perform(post("/api/events/99/ticket-types").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isNotFound());
    }

    @Test
    void doesNotFindAnotherEventsTicketType() throws Exception {
        mockMvc.perform(get("/api/events/1/ticket-types/3")).andExpect(status().isNotFound());
    }

    @Test
    void rejectsAnInvalidTicketType() throws Exception {
        mockMvc.perform(post("/api/events/1/ticket-types").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Free\",\"capacity\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.price").exists())
                .andExpect(jsonPath("$.fields.capacity").exists());
    }
}
