package ch.bonflow.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.bonflow.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/** The browser build of the app needs CORS; it is allowed only for configured origins. */
@SpringBootTest(properties = {
        "bonflow.security.jwt-secret=test-secret-test-secret-test-secret-0123",
        "bonflow.api.allowed-origins=http://localhost:*"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ApiCorsTests {

    @Autowired
    MockMvc mvc;

    @Test
    void preflightFromAllowedOriginIsAnswered() throws Exception {
        mvc.perform(options("/api/v1/auth/waiters")
                        .header("Origin", "http://localhost:51234")
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers", "authorization"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:51234"));
    }

    @Test
    void otherOriginsGetNoCorsHeaders() throws Exception {
        mvc.perform(options("/api/v1/auth/waiters")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden());
    }
}
