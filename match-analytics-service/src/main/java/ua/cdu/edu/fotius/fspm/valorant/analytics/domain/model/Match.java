package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;

import java.util.Objects;

public class Match {
    private final MatchId id;
    private final RosterId rosterId;
    private final String mapName;
    private final MatchResult result;
    private final int roundMargin;
    private final PlayerId playerId;
    private final PlayerMatchStats stats;
    private final RatingOutcome rating;

    public Match(
        MatchId id,
        RosterId rosterId,
        String mapName,
        MatchResult result,
        int roundMargin,
        PlayerId playerId,
        PlayerMatchStats stats,
        RatingOutcome rating
    ) {
        if (mapName == null || mapName.isBlank()) {
            throw new DomainException("INVALID_MAP_NAME", "Map name is required");
        }
        this.id = Objects.requireNonNull(id, "MatchId cannot be null");
        this.rosterId = Objects.requireNonNull(rosterId, "RosterId cannot be null");
        this.mapName = mapName.trim();
        this.result = Objects.requireNonNull(result, "MatchResult cannot be null");
        this.roundMargin = roundMargin;
        this.playerId = Objects.requireNonNull(playerId, "PlayerId cannot be null");
        this.stats = Objects.requireNonNull(stats, "PlayerMatchStats cannot be null");
        this.rating = Objects.requireNonNull(rating, "RatingOutcome cannot be null");
    }

    public static Match record(
        RosterId rosterId,
        String mapName,
        boolean isWin,
        int roundMargin,
        PlayerId playerId,
        PlayerMatchStats stats,
        RatingOutcome rating
    ) {
        return new Match(
            MatchId.generate(),
            rosterId,
            mapName,
            MatchResult.fromWin(isWin),
            roundMargin,
            playerId,
            stats,
            rating
        );
    }

    public MatchId getId() { return id; }
    public RosterId getRosterId() { return rosterId; }
    public String getMapName() { return mapName; }
    public MatchResult getResult() { return result; }
    public int getRoundMargin() { return roundMargin; }
    public PlayerId getPlayerId() { return playerId; }
    public PlayerMatchStats getStats() { return stats; }
    public RatingOutcome getRating() { return rating; }
}
