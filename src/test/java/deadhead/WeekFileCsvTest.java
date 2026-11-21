package deadhead;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The .csv the upload accepts becomes "FROM to TO" calendar events. */
class WeekFileCsvTest {

    @Test
    void csvLinesBecomeRouteEvents() {
        List<IcsParser.Event> events = WeekFile.toEvents("""
            # sample week
            TMB,EYW,2026-12-07,09:00

            EYW,APF,2026-12-09,10:00
            """);
        assertThat(events).containsExactly(
            new IcsParser.Event(LocalDateTime.of(2026, 12, 7, 9, 0), "TMB to EYW"),
            new IcsParser.Event(LocalDateTime.of(2026, 12, 9, 10, 0), "EYW to APF"));
    }

    @Test
    void badLineFailsLoudly() {
        assertThatThrownBy(() -> WeekFile.toEvents("TMB,EYW"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("TMB,EYW");
    }
}
