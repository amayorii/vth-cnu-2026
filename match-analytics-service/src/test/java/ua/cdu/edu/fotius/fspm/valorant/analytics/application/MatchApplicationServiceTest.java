package ua.cdu.edu.fotius.fspm.valorant.analytics.application;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import ua.cdu.edu.fotius.fspm.valorant.analytics.application.MatchSubmissionException.ErrorType;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.Match;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchHistoryItem;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchResult;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.PlayerId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.repository.MatchRepository;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.RankCalculatorClient;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.RosterServiceClient;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("Unit Tests: MatchApplicationService Orchestration & Saga Compensation")
class MatchApplicationServiceTest {

    private MatchRepository matchRepository;
    private RankCalculatorClient rankClient;
    private RosterServiceClient rosterClient;
    private MatchApplicationService service;

    @BeforeEach
    void setUp() {
        matchRepository = Mockito.mock(MatchRepository.class);
        rankClient = Mockito.mock(RankCalculatorClient.class);
        rosterClient = Mockito.mock(RosterServiceClient.class);
        service = new MatchApplicationService(matchRepository, rankClient, rosterClient);
    }

    @Test
    @DisplayName("GIVEN LOCKED roster WHEN submitMatch succeeds THEN archives roster and saves match")
    void shouldOrchestrateMatchSubmissionSuccessfully() {
        when(rosterClient.getRoster("r-101", "Bearer token"))
            .thenReturn(new RosterServiceClient.RosterResponse("r-101", "p-001", "Ascent", "LOCKED", null, null));
        when(rankClient.calculateRating(any()))
            .thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));

        var cmd = new SubmitMatchCommand("r-101", "p-001", "Ascent", true, 5, 22, 12, 5, 310, false);
        Match result = service.submitMatch(cmd, "Bearer token");

        assertNotNull(result.getId());
        assertEquals(25, result.getRating().deltaRR());
        assertEquals("PROMOTED", result.getRating().tierStatus());

        verify(rosterClient).archiveRoster("r-101", "Bearer token");
        verify(matchRepository).save(any(Match.class));
        verify(rosterClient, never()).unarchiveRoster(any(), any());
    }

    @Test
    @DisplayName("GIVEN persistence fails after archive WHEN submitMatch runs THEN compensates by unarchiving roster")
    void shouldCompensateWithUnarchiveWhenPersistenceFails() {
        when(rosterClient.getRoster("r-101", "Bearer token"))
            .thenReturn(new RosterServiceClient.RosterResponse("r-101", "p-001", "Ascent", "LOCKED", null, null));
        when(rankClient.calculateRating(any()))
            .thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));
        doThrow(new RuntimeException("DB connection lost"))
            .when(matchRepository).save(any(Match.class));

        var cmd = new SubmitMatchCommand("r-101", "p-001", "Ascent", true, 5, 22, 12, 5, 310, false);
        MatchSubmissionException ex = assertThrows(MatchSubmissionException.class,
            () -> service.submitMatch(cmd, "Bearer token"));

        assertEquals(ErrorType.PERSISTENCE_ERROR, ex.getErrorType());
        verify(rosterClient).archiveRoster("r-101", "Bearer token");
        verify(rosterClient).unarchiveRoster("r-101", "Bearer token");
    }

    @Test
    @DisplayName("GIVEN playerId WHEN getMatchHistory called THEN delegates to MatchRepository")
    void shouldDelegateMatchHistoryToRepository() {
        var items = List.of(new MatchHistoryItem(new MatchId("m-1"), "Ascent", MatchResult.WIN, 25, "PROMOTED"));
        when(matchRepository.findHistoryByPlayerId(new PlayerId("p-001"))).thenReturn(items);

        var result = service.getMatchHistory(new PlayerId("p-001"));

        assertEquals(1, result.size());
        assertEquals("Ascent", result.getFirst().mapName());
        verify(matchRepository).findHistoryByPlayerId(new PlayerId("p-001"));
    }
}
