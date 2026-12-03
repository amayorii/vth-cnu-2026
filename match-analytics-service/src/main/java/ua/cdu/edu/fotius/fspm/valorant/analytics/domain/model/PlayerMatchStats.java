package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;

public record PlayerMatchStats(int kills, int deaths, int assists, int combatScore) {
    public PlayerMatchStats {
        if (kills < 0 || deaths < 0 || assists < 0 || combatScore < 0) {
            throw new DomainException(
                "INVALID_MATCH_STATS",
                "Match stats (kills, deaths, assists, combatScore) must be non-negative"
            );
        }
    }
}
