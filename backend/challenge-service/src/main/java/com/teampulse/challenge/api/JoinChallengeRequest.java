package com.teampulse.challenge.api;

public record JoinChallengeRequest(Boolean leaderboardOptIn) {
    public boolean optIn() { return Boolean.TRUE.equals(leaderboardOptIn); }
}
