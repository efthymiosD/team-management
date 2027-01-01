package com.decoupledx.teammanagement.webui;

/// One standings row as the leaderboard page renders it: all numbers
/// pre-formatted server-side (the page never computes). Unranked rows show
/// "—" rank/tier; zero-games rows show "—" win% (owner-resolved); the power
/// cell is the payload's server-computed value or "—" when hidden.
record LeaderboardRowView(String rank, String name, String tier, int games,
        String record, int points, String winRate, Integer power) {
}
