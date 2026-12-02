package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;

import java.util.Objects;

public record MatchHistoryItem(
    MatchId matchId,
    String mapName,
    MatchResult result,
    int deltaRR,
    String tierStatus
) {
    public MatchHistoryItem {
        Objects.requireNonNull(matchId, "MatchId cannot be null");
        if (mapName == null || mapName.isBlank()) {
            throw new DomainException("INVALID_MAP_NAME", "Map name is required");
        }
        Objects.requireNonNull(result, "MatchResult cannot be null");
        if (tierStatus == null || tierStatus.isBlank()) {
            throw new DomainException("INVALID_RATING_OUTCOME", "Tier status cannot be null or blank");
        }
        mapName = mapName.trim();
        tierStatus = tierStatus.trim();
    }
}
