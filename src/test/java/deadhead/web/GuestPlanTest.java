package deadhead.web;

import deadhead.store.Db;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.Connection;
import java.sql.ResultSet;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** specs/001-guest-plan-preview: a planned week with no account and no database rows. */
@SpringBootTest
@AutoConfigureMockMvc
class GuestPlanTest {

    @Autowired MockMvc mvc;
    @Autowired Db db;

    private long rows(String table) throws Exception {
        try (Connection c = db.connect(); ResultSet r = c.createStatement().executeQuery("SELECT COUNT(*) FROM " + table)) {
            r.next();
            return r.getLong(1);
        }
    }

    private static String ip(int n) {
        return "10.66." + n + "." + (System.nanoTime() % 250);
    }

    @Test
    void try_page_is_open_and_login_links_to_it() throws Exception {
        mvc.perform(get("/try")).andExpect(forwardedUrl("/try.html"));
        mvc.perform(get("/try.html")).andExpect(status().isOk())
            .andExpect(content().string(containsString("/api/guest/plan")));
        mvc.perform(get("/login.html")).andExpect(content().string(containsString("href=\"/try\"")));
    }

    @Test
    void sample_week_plans_with_no_account_and_no_rows() throws Exception {
        long users = rows("users"), flights = rows("flights");
        mvc.perform(multipart("/api/guest/plan").with(r -> { r.setRemoteAddr(ip(1)); return r; }))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.sample").value(true))
            .andExpect(jsonPath("$.flights.length()").value(3))
            .andExpect(jsonPath("$.plan.optimal.total").isNumber())
            .andExpect(jsonPath("$.plan.habit.total").isNumber());
        assertEquals(users, rows("users"));
        assertEquals(flights, rows("flights"));
    }

    @Test
    void own_csv_is_planned_and_bad_files_say_why() throws Exception {
        LocalDate d = LocalDate.now().plusDays(10);
        String csv = "TMB,EYW," + d + ",09:00\nEYW,TMB," + d.plusDays(1) + ",11:00\n";
        mvc.perform(multipart("/api/guest/plan")
                .file(new MockMultipartFile("file", "week.csv", "text/csv", csv.getBytes()))
                .with(r -> { r.setRemoteAddr(ip(2)); return r; }))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.sample").value(false))
            .andExpect(jsonPath("$.flights.length()").value(2));

        mvc.perform(multipart("/api/guest/plan")
                .file(new MockMultipartFile("file", "x.csv", "text/csv", "hello".getBytes()))
                .with(r -> { r.setRemoteAddr(ip(3)); return r; }))
            .andExpect(status().isBadRequest());

        byte[] big = new byte[(int) GuestController.MAX_GUEST_BYTES + 10];
        java.util.Arrays.fill(big, (byte) '#');
        mvc.perform(multipart("/api/guest/plan")
                .file(new MockMultipartFile("file", "big.csv", "text/csv", big))
                .with(r -> { r.setRemoteAddr(ip(4)); return r; }))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.detail").value(containsString("1 MB")));
    }

    @Test
    void signing_up_after_trying_keeps_the_week() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mvc.perform(multipart("/api/guest/plan").session(session).with(r -> { r.setRemoteAddr(ip(5)); return r; }))
            .andExpect(status().isOk());
        String email = "tried-" + System.nanoTime() + "@example.com";
        mvc.perform(post("/api/register").session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.importedGuestWeek").value("true"))
            .andExpect(jsonPath("$.signedIn").value("true"));
        mvc.perform(get("/api/config").session(session))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.flights").value(3))
            .andExpect(jsonPath("$.home").value("KTMB"));
    }

    @Test
    void guest_plans_are_rate_limited_per_address() throws Exception {
        String addr = "10.99.99.99";
        for (int i = 0; i < GuestController.PLANS_PER_HOUR; i++) {
            mvc.perform(multipart("/api/guest/plan").with(r -> { r.setRemoteAddr(addr); return r; }))
                .andExpect(status().isOk());
        }
        mvc.perform(multipart("/api/guest/plan").with(r -> { r.setRemoteAddr(addr); return r; }))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.detail").value(containsString("free account")));
    }
}
