package deadhead.web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** specs/002-cold-start-error: a health check that needs no sign-in and no database. */
@SpringBootTest
@AutoConfigureMockMvc
class HealthCheckTest {

    @Autowired MockMvc mvc;

    @Test
    void healthCheckIsOpenAndPlain() throws Exception {
        mvc.perform(get("/healthz"))
           .andExpect(status().isOk())
           .andExpect(content().string("ok"));
    }
}
