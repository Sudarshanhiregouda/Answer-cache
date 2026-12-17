package io.answercache.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Boots the app with the real embedding model and walks the lookup, model call, record loop. */
@SpringBootTest
@AutoConfigureMockMvc
class CacheControllerIT {
    @Autowired
    MockMvc mvc;

    @Test
    void missThenRecordThenStats() throws Exception {
        String body = "{\"context\":[\"how do I sort a list in Python\"],\"query\":\"and in Go?\"}";
        mvc.perform(post("/api/cache/lookup").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hit").value(false))
                .andExpect(jsonPath("$.decision").value("miss"));

        mvc.perform(post("/api/cache/record").contentType(MediaType.APPLICATION_JSON).content("""
                        {"context":["how do I sort a list in Python"],"query":"and in Go?",
                         "answer":"Use slices.Sort(xs)"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inserted").value(true));

        // a fresh cache has no evidence yet, so even an exact repeat is checked against the model
        mvc.perform(post("/api/cache/lookup").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hit").value(false))
                .andExpect(jsonPath("$.nearestEntryId").exists());

        mvc.perform(get("/api/cache/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.strategy").value("blend"))
                .andExpect(jsonPath("$.entries").value(1));
    }

    @Test
    void rejectsBadInput() throws Exception {
        mvc.perform(post("/api/cache/lookup").contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/cache/record").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\":\"q\",\"answer\":\"a\",\"nearestEntryId\":999}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Unknown entry 999"));
    }
}
