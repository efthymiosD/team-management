package com.decoupledx.teammanagement.competition.domain;

/**
 * The minimal season-standing shape the comparator and rank walk consume.
 */
public interface SeasonStanding {

    int points();

    int roundedWinRatePermille();

    int registrationOrder();
}
