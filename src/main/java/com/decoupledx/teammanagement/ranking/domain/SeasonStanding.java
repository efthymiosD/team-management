package com.decoupledx.teammanagement.ranking.domain;

/**
 * The minimal season-standing shape the comparator and rank walk consume.
 */
public interface SeasonStanding {

    int points();

    int roundedWinRatePermille();

    long registrationOrder();
}
