package io.answercache.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Boots the app with the real embedding model and walks the lookup, model call, record loop. */
@SpringBootTest(properties = {
        "app.api-keys=acme:acme-test-key-0001,globex:globex-test-key-0002",
        "app.max-request-size=256KB"})
@AutoConfigureMockMvc
class CacheControllerIT {
    static final String ACME = "acme-test-key-0001";
    static final String GLOBEX = "globex-test-key-0002";

    @Autowired
    MockMvc mvc;

    @Autowired
    CacheRegistry caches;

    static MockHttpServletRequestBuilder call(String key, String path, String body) {
        return post("/api/cache/" + path).header("X-API-Key", key).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void missThenRecordThenStats() throws Exception {
        String body = "{\"context\":[\"how do I sort a list in Python\"],\"query\":\"and in Go?\"}";
        mvc.perform(call(ACME, "lookup", body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hit").value(false))
                .andExpect(jsonPath("$.decision").value("miss"));

        mvc.perform(call(ACME, "record", """
                        {"context":["how do I sort a list in Python"],"query":"and in Go?",
                         "answer":"Use slices.Sort(xs)"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inserted").value(true));

        // a fresh cache has no evidence yet, so even an exact repeat is checked against the model
        mvc.perform(call(ACME, "lookup", body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hit").value(false))
                .andExpect(jsonPath("$.nearestEntryId").exists());

        mvc.perform(get("/api/cache/stats").header("X-API-Key", ACME))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.strategy").value("blend"))
                .andExpect(jsonPath("$.entries").value(1));
    }

    @Test
    void tenantsHaveSeparateCaches() throws Exception {
        String record = "{\"query\":\"what is the capital of France\",\"answer\":\"Paris\"}";
        mvc.perform(call(GLOBEX, "record", record)).andExpect(status().isOk());
        mvc.perform(call(ACME, "lookup", "{\"query\":\"what is the capital of France\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nearestEntryId").doesNotExist());
    }

    @Test
    void similarityIsComputedByTheServer() throws Exception {
        mvc.perform(call(GLOBEX, "record", "{\"query\":\"how tall is Everest\",\"answer\":\"8849 m\"}"))
                .andExpect(status().isOk());
        String id = com.jayway.jsonpath.JsonPath.read(mvc.perform(call(GLOBEX, "lookup",
                "{\"query\":\"how tall is Everest\"}")).andReturn().getResponse().getContentAsString(), "$.nearestEntryId")
                .toString();
        // a forged similarity in the body is ignored rather than trusted
        mvc.perform(call(GLOBEX, "record", "{\"query\":\"best pizza in Naples\",\"answer\":\"Da Michele\","
                        + "\"nearestEntryId\":" + id + ",\"similarity\":0.99}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inserted").value(true));
        double learned = caches.forTenant("globex").find(Long.parseLong(id)).observations().get(0).similarity();
        assertThat(learned).isLessThan(0.9);
    }

    @Test
    void rejectsBadInput() throws Exception {
        mvc.perform(call(ACME, "lookup", "{\"query\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0]").exists());
        mvc.perform(call(ACME, "record", "{\"query\":\"q\",\"answer\":\"a\",\"nearestEntryId\":999}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Unknown entry 999"));
        mvc.perform(call(ACME, "lookup", "{\"query\":\"" + "x".repeat(300_000) + "\"}"))
                .andExpect(status().isPayloadTooLarge());
    }

    @Test
    void requestsNeedAValidKey() throws Exception {
        mvc.perform(post("/api/cache/lookup").contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"q\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(call("not-a-real-key-at-all", "lookup", "{\"query\":\"q\"}")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}
