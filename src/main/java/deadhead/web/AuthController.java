package deadhead.web;

import deadhead.user.CurrentUser;
import deadhead.user.UserAccount;
import deadhead.user.UserRepo;
import deadhead.user.UserService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Sign up, and "who am I". Signing in and out is Spring Security's own filter. */
@RestController
public class AuthController {

    private final UserService users;
    private final CurrentUser current;
    private final deadhead.FlightStore store;
    private final deadhead.PlanService planner;
    private final deadhead.user.UserSettings settings;

    public AuthController(UserService users, CurrentUser current, deadhead.FlightStore store,
                          deadhead.PlanService planner, deadhead.user.UserSettings settings) {
        this.users = users;
        this.current = current;
        this.store = store;
        this.planner = planner;
        this.settings = settings;
    }

    public record Registration(String email, String password) {}

    /**
     * Create the account and sign the browser straight in — a new pilot should
     * land on their empty schedule, not back on a login form.
     */
    @PostMapping(path = "/api/register", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, String> register(@RequestBody Registration body, HttpServletRequest req) {
        UserAccount account;
        try {
            account = users.register(body.email(), body.password());
        } catch (UserRepo.DuplicateEmailException taken) {
            throw new IllegalArgumentException(taken.getMessage());
        }
        boolean imported = importGuestWeek(account.id(), req);
        try {
            // Same servlet-container login the form uses, so the session and
            // its CSRF token are established exactly as they would be normally.
            req.login(account.email(), body.password());
        } catch (Exception signInFailed) {
            // The account exists; they can sign in by hand.
            return Map.of("email", account.email(), "signedIn", "false",
                          "importedGuestWeek", String.valueOf(imported));
        }
        return Map.of("email", account.email(), "signedIn", "true",
                      "importedGuestWeek", String.valueOf(imported));
    }

    /**
     * A guest who planned a week before signing up keeps it: the file from
     * their session goes through the normal import (specs/001-guest-plan-preview).
     * A failure here never blocks the new account.
     */
    private boolean importGuestWeek(long userId, HttpServletRequest req) {
        jakarta.servlet.http.HttpSession session = req.getSession(false);
        if (session == null) return false;
        Object week = session.getAttribute(GuestController.SESSION_WEEK);
        Object home = session.getAttribute(GuestController.SESSION_HOME);
        if (!(week instanceof String content) || !(home instanceof String code)) return false;
        try {
            store.importIcs(userId, content, planner.airport(code), null);
            settings.update(userId, Map.of("home", code));
            session.removeAttribute(GuestController.SESSION_WEEK);
            session.removeAttribute(GuestController.SESSION_HOME);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    @GetMapping("/api/me")
    public Map<String, Object> me() {
        UserAccount a = current.account();
        return Map.of("email", a.email(), "since", a.createdAt());
    }
}
