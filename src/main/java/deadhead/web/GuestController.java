package deadhead.web;

import deadhead.Airport;
import deadhead.FlightStore;
import deadhead.PlanService;
import deadhead.Trip;
import deadhead.user.UserSettings;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Try Deadhead without an account (specs/001-guest-plan-preview). Plans the
 * sample week, or the visitor's own .ics / .csv, entirely in memory: no user
 * row, no flight rows, so guest traffic never wakes or fills the database.
 * The file is kept in the browser's session so registering can import it.
 * No plane locator, calendar sync or Claude for guests.
 */
@RestController
public class GuestController {

    /** Session key for the guest's file, read by AuthController on register. */
    public static final String SESSION_WEEK = "deadhead.guestWeek";
    public static final String SESSION_HOME = "deadhead.guestHome";
    static final long MAX_GUEST_BYTES = 1024 * 1024;
    static final int MAX_GUEST_FLIGHTS = 200;
    static final int PLANS_PER_HOUR = 20;

    private final FlightStore store;
    private final PlanService planner;
    private final UserSettings settings;
    private final Map<String, Deque<Instant>> recent = new ConcurrentHashMap<>();

    public GuestController(FlightStore store, PlanService planner, UserSettings settings) {
        this.store = store;
        this.planner = planner;
        this.settings = settings;
    }

    /** The same three South Florida flights as "Try a sample week", dated next week. */
    static String sampleWeek() {
        LocalDate monday = LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        return String.join("\n",
            "TMB,EYW," + monday + ",09:00",
            "EYW,APF," + monday.plusDays(2) + ",10:00",
            "APF,TMB," + monday.plusDays(4) + ",15:00");
    }

    @PostMapping("/api/guest/plan")
    public Map<String, Object> plan(@RequestParam(name = "file", required = false) MultipartFile file,
                                    @RequestParam(name = "home", defaultValue = "") String home,
                                    HttpServletRequest request) throws java.io.IOException {
        if (!allow(request.getRemoteAddr())) {
            throw new IllegalArgumentException(
                "That's a lot of plans from this network. Create a free account to keep planning.");
        }
        boolean sample = file == null || file.isEmpty();
        if (!sample && file.getSize() > MAX_GUEST_BYTES) {
            throw new IllegalArgumentException(
                "Without an account, files up to 1 MB work. Create a free account for bigger calendars.");
        }
        String content = sample ? sampleWeek() : new String(file.getBytes(), StandardCharsets.UTF_8);
        FlightStore.Preview preview = store.preview(content, MAX_GUEST_FLIGHTS);
        if (preview.trips().isEmpty()) throw new IllegalArgumentException("No flights found in that file.");

        Properties cfg = settings.defaultsOnly();
        String code = !home.isBlank() ? home.trim()
            : !planner.defaultHome(cfg).isBlank() ? planner.defaultHome(cfg)
            : preview.trips().get(0).from().code();
        Airport homeBase = planner.airport(code);
        List<Trip> trips = preview.trips();
        Map<String, String> labels = new java.util.HashMap<>();
        for (FlightStore.FlightView f : preview.flights()) labels.put(f.id(), f.text());
        planner.precheck(trips, id -> labels.getOrDefault(id, id), homeBase, cfg);
        PlanService.Result result = planner.plan(trips, homeBase, homeBase, cfg);

        HttpSession session = request.getSession(true);
        session.setAttribute(SESSION_WEEK, content);
        session.setAttribute(SESSION_HOME, homeBase.code());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sample", sample);
        out.put("home", homeBase.code());
        out.put("flights", preview.flights());
        out.put("plan", result);
        return out;
    }

    private boolean allow(String address) {
        Instant now = Instant.now();
        Deque<Instant> q = recent.computeIfAbsent(address == null ? "?" : address, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && q.peekFirst().isBefore(now.minus(Duration.ofHours(1)))) q.pollFirst();
            if (q.size() >= PLANS_PER_HOUR) return false;
            q.addLast(now);
        }
        if (recent.size() > 10_000) recent.clear();
        return true;
    }
}
