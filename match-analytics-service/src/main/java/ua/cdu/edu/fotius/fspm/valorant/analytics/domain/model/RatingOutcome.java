package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;

public record RatingOutcome(int deltaRR, String tierStatus) {
    public RatingOutcome {
        if (tierStatus == null || tierStatus.isBlank()) {
            throw new DomainException("INVALID_RATING_OUTCOME", "Tier status cannot be null or blank");
        }
        tierStatus = tierStatus.trim();
    }
}
