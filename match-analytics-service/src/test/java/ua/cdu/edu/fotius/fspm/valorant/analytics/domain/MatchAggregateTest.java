package ua.cdu.edu.fotius.fspm.valorant.analytics.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.Match;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchResult;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.PlayerId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.PlayerMatchStats;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.RatingOutcome;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.RosterId;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Pure Domain Unit Tests: Match Aggregate & Value Objects")
class MatchAggregateTest {

    @Test
    @DisplayName("GIVEN PlayerMatchStats Value Object WHEN any stat is negative THEN throws INVALID_MATCH_STATS")
    void shouldRejectNegativeMatchStats() {
        DomainException ex = assertThrows(DomainException.class,
            () -> new PlayerMatchStats(-1, 10, 5, 250));
        assertEquals("INVALID_MATCH_STATS", ex.getCode());
    }

    @Test
    @DisplayName("GIVEN two identical PlayerMatchStats instances WHEN compared THEN are equal by value")
    void shouldComparePlayerMatchStatsByValue() {
        var stats1 = new PlayerMatchStats(22, 12, 5, 310);
        var stats2 = new PlayerMatchStats(22, 12, 5, 310);
        assertEquals(stats1, stats2);
        assertEquals(stats1.hashCode(), stats2.hashCode());
    }

    @Test
    @DisplayName("GIVEN RosterId or PlayerId WHEN blank THEN throws DomainException")
    void shouldRejectBlankIdentifiers() {
        DomainException rosterEx = assertThrows(DomainException.class, () -> new RosterId("   "));
        assertEquals("INVALID_ROSTER_ID", rosterEx.getCode());

        DomainException playerEx = assertThrows(DomainException.class, () -> new PlayerId(""));
        assertEquals("INVALID_PLAYER_ID", playerEx.getCode());

        DomainException matchEx = assertThrows(DomainException.class, () -> new MatchId(null));
        assertEquals("INVALID_MATCH_ID", matchEx.getCode());
    }

    @Test
    @DisplayName("GIVEN RatingOutcome WHEN tierStatus is blank THEN throws INVALID_RATING_OUTCOME")
    void shouldRejectBlankTierStatus() {
        DomainException ex = assertThrows(DomainException.class,
            () -> new RatingOutcome(25, "  "));
        assertEquals("INVALID_RATING_OUTCOME", ex.getCode());
    }

    @Test
    @DisplayName("GIVEN Match.record WHEN mapName is blank THEN throws INVALID_MAP_NAME")
    void shouldRejectBlankMapName() {
        DomainException ex = assertThrows(DomainException.class, () -> Match.record(
            new RosterId("r-101"),
            "   ",
            true,
            5,
            new PlayerId("p-001"),
            new PlayerMatchStats(20, 10, 4, 290),
            new RatingOutcome(25, "PROMOTED")
        ));
        assertEquals("INVALID_MAP_NAME", ex.getCode());
    }

    @Test
    @DisplayName("GIVEN valid inputs WHEN Match.record is called THEN creates Match with generated ID and trimmed mapName")
    void shouldCreateValidMatchAggregate() {
        Match match = Match.record(
            new RosterId(" r-101 "),
            " Ascent ",
            true,
            5,
            new PlayerId(" p-001 "),
            new PlayerMatchStats(22, 12, 5, 310),
            new RatingOutcome(25, " PROMOTED ")
        );

        assertNotNull(match.getId());
        assertEquals("r-101", match.getRosterId().value());
        assertEquals("Ascent", match.getMapName());
        assertEquals(MatchResult.WIN, match.getResult());
        assertEquals(5, match.getRoundMargin());
        assertEquals("p-001", match.getPlayerId().value());
        assertEquals(25, match.getRating().deltaRR());
        assertEquals("PROMOTED", match.getRating().tierStatus());
    }
}
