package ua.cdu.edu.fotius.fspm.valorant.analytics.application;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.micronaut.http.client.exceptions.HttpClientResponseException;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import ua.cdu.edu.fotius.fspm.valorant.analytics.application.MatchSubmissionException.ErrorType;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.Match;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchHistoryItem;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.PlayerId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.PlayerMatchStats;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.RatingOutcome;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.RosterId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.repository.MatchRepository;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.RankCalculatorClient;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.RosterServiceClient;

@Singleton
public class MatchApplicationService {

    private static final Logger log = LoggerFactory.getLogger(MatchApplicationService.class);

    private final MatchRepository matchRepository;
    private final RankCalculatorClient rankClient;
    private final RosterServiceClient rosterClient;

    @Inject
    public MatchApplicationService(
        MatchRepository matchRepository,
        RankCalculatorClient rankClient,
        RosterServiceClient rosterClient
    ) {
        this.matchRepository = matchRepository;
        this.rankClient = rankClient;
        this.rosterClient = rosterClient;
    }

    public Match submitMatch(SubmitMatchCommand cmd, String bearerToken) {
        RosterId rosterId = new RosterId(cmd.rosterId());
        PlayerId playerId = new PlayerId(cmd.playerId());
        PlayerMatchStats stats = new PlayerMatchStats(
            cmd.kills(), cmd.deaths(), cmd.assists(), cmd.combatScore()
        );

        verifyRosterLocked(rosterId, bearerToken);

        var rankRes = rankClient.calculateRating(new RankCalculatorClient.RankCalculationRequest(
            cmd.isWin(), cmd.roundMargin(), stats.kills(),
            stats.deaths(), stats.assists(), stats.combatScore(), cmd.isAfk()
        ));
        log.info("Rank calculated for rosterId={}: deltaRR={}, tierStatus={}",
            rosterId.value(), rankRes.deltaRR(), rankRes.tierStatus());

        RatingOutcome ratingOutcome = new RatingOutcome(rankRes.deltaRR(), rankRes.tierStatus());
        Match match = Match.record(
            rosterId,
            cmd.mapName(),
            cmd.isWin(),
            cmd.roundMargin(),
            playerId,
            stats,
            ratingOutcome
        );

        // Archive roster before DB persistence so failed archive leaves DB clean
        archiveRoster(rosterId, bearerToken);

        try {
            matchRepository.save(match);
        } catch (Exception e) {
            // Compensate: unarchive roster if DB persistence fails
            compensateUnarchive(rosterId, bearerToken);
            throw new MatchSubmissionException(
                ErrorType.PERSISTENCE_ERROR,
                "MATCH_PERSISTENCE_FAILED",
                "Failed to persist match: " + e.getMessage()
            );
        }

        log.info("Match recorded: matchId={}, rosterId={}", match.getId().value(), rosterId.value());
        return match;
    }

    public List<MatchHistoryItem> getMatchHistory(PlayerId playerId) {
        return matchRepository.findHistoryByPlayerId(playerId);
    }

    private void verifyRosterLocked(RosterId rosterId, String bearerToken) {
        try {
            var roster = rosterClient.getRoster(rosterId.value(), bearerToken);
            if ("ARCHIVED".equals(roster.status())) {
                log.warn("Roster {} is ARCHIVED (already submitted), rejecting", rosterId.value());
                throw new MatchSubmissionException(
                    ErrorType.CONFLICT,
                    "ROSTER_ALREADY_ARCHIVED",
                    "Match already submitted for roster " + rosterId.value()
                );
            }
            if (!"LOCKED".equals(roster.status())) {
                log.warn("Roster {} is {} (not LOCKED), rejecting", rosterId.value(), roster.status());
                throw new MatchSubmissionException(
                    ErrorType.BAD_REQUEST,
                    "ROSTER_NOT_LOCKED",
                    "Roster must be LOCKED before match submission (current status: " + roster.status() + ")"
                );
            }
        } catch (MatchSubmissionException e) {
            throw e;
        } catch (HttpClientResponseException e) {
            if (e.getStatus().getCode() == 404) {
                throw new MatchSubmissionException(
                    ErrorType.BAD_REQUEST,
                    "ROSTER_NOT_FOUND",
                    "Roster not found for roster " + rosterId.value()
                );
            }
            throw new MatchSubmissionException(
                ErrorType.BAD_REQUEST,
                "ROSTER_VERIFICATION_FAILED",
                "Could not verify roster status for roster " + rosterId.value() + ": " + e.getMessage()
            );
        } catch (Exception e) {
            throw new MatchSubmissionException(
                ErrorType.BAD_REQUEST,
                "ROSTER_VERIFICATION_FAILED",
                "Could not verify roster status for roster " + rosterId.value() + ": " + e.getMessage()
            );
        }
    }

    private void archiveRoster(RosterId rosterId, String bearerToken) {
        try {
            rosterClient.archiveRoster(rosterId.value(), bearerToken);
            log.info("Roster {} archived", rosterId.value());
        } catch (HttpClientResponseException e) {
            if (e.getStatus().getCode() == 409) {
                log.warn("Roster {} already archived (409), client inconsistent", rosterId.value());
                throw new MatchSubmissionException(
                    ErrorType.CONFLICT,
                    "ROSTER_ALREADY_ARCHIVED",
                    "Match already submitted for roster " + rosterId.value()
                );
            }
            log.warn("Failed to archive roster {}: {}", rosterId.value(), e.getMessage());
            throw new MatchSubmissionException(
                ErrorType.BAD_REQUEST,
                "ROSTER_ARCHIVE_FAILED",
                "Failed to archive roster " + rosterId.value() + ": " + e.getMessage()
            );
        } catch (Exception e) {
            log.warn("Failed to archive roster {}: {}", rosterId.value(), e.getMessage());
            throw new MatchSubmissionException(
                ErrorType.BAD_REQUEST,
                "ROSTER_ARCHIVE_FAILED",
                "Failed to archive roster " + rosterId.value() + ": " + e.getMessage()
            );
        }
    }

    private void compensateUnarchive(RosterId rosterId, String bearerToken) {
        try {
            rosterClient.unarchiveRoster(rosterId.value(), bearerToken);
            log.info("Compensated: roster {} unarchived", rosterId.value());
        } catch (Exception ignored) {
            log.warn("Compensation failed for roster {}: {}", rosterId.value(), ignored.getMessage());
        }
    }
}
