package com.decoupledx.teammanagement.matchsides

import com.decoupledx.teammanagement.ranking.adapter.api.RankingRatingsApi
import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import tools.jackson.databind.ObjectMapper

import java.time.OffsetDateTime

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

abstract class ProposalFixtures extends PostgresIntegrationSpec {

    static final String CAPTAIN = "proposal-captain"
    static final String MEMBER = "proposal-member"
    static final String PLATFORM = "proposal-platform"
    static final String FOREIGN = "proposal-foreign"
    static final OffsetDateTime KICKOFF = OffsetDateTime.parse("2026-08-31T19:00:00Z")

    @Autowired MockMvc mvc
    @Autowired ObjectMapper json
    @Autowired RankingRatingsApi ratings

    UUID teamId
    UUID captain

    void setup() {
        resetTables()
        teamId = team("Reference squad")
        captain = player("Captain", CAPTAIN, "ADMIN")
        ratings.refresh()
    }

    void cleanup() {
        resetTables()
    }

    private void resetTables() {
        truncate("team_invites", "team_memberships", "player_profiles", "teams", "accounts")
    }

    UUID team(String name) {
        UUID id = UUID.randomUUID()
        jdbc.update("INSERT INTO teams (id, name, created_at, updated_at) VALUES (?, ?, ?, ?)", id, name, KICKOFF, KICKOFF)
        id
    }

    UUID player(String name, String subject = null, String role = "PLAYER", UUID team = teamId) {
        UUID id = UUID.randomUUID()
        UUID account = subject == null ? null : UUID.randomUUID()
        if (account != null) {
            jdbc.update("INSERT INTO accounts (account_id, idp_subject) VALUES (?, ?)", account, subject)
        }
        jdbc.update("INSERT INTO player_profiles (id, full_name, account_id, created_at, updated_at) VALUES (?, ?, ?, ?, ?)",
                id, name, account, KICKOFF, KICKOFF)
        jdbc.update("INSERT INTO team_memberships (team_id, profile_id, role) VALUES (?, ?, ?)", team, id, role)
        id
    }

    List<UUID> players(int count) {
        (1..count).collect { player("Roster ${it}".toString()) }
    }

    UUID kickoff(List<UUID> roster, int size = 10, OffsetDateTime at = KICKOFF) {
        UUID match = UUID.randomUUID()
        jdbc.update("""
                INSERT INTO matches (id, team_id, starts_at, voting_closes_at, required_team_size,
                                     duration_minutes, created_by, locked_at)
                VALUES (?, ?, ?, ?, ?, 60, ?, ?)
                """, match, teamId, at, at, size, captain, at == KICKOFF ? at : null)
        roster.eachWithIndex { id, index ->
            jdbc.update("""
                    INSERT INTO match_participant_snapshots (match_id, profile_id, full_name, voted_at)
                    SELECT ?, id, full_name, ? FROM player_profiles WHERE id = ?
                    """, match, at.minusHours(1).plusSeconds(index), id)
        }
        match
    }

    void position(UUID id, String... names) {
        jdbc.update("DELETE FROM player_preferred_positions WHERE profile_id = ?", id)
        names.eachWithIndex { name, i ->
            jdbc.update("INSERT INTO player_preferred_positions (profile_id, position, sort_order) VALUES (?, ?, ?)",
                    id, name, i + 1)
        }
    }

    String url(UUID match, String suffix = "", UUID team = teamId) {
        "/api/teams/${team}/matches/${match}/proposal${suffix}"
    }

    ResultActions submit(UUID match, String suffix = "", String subject = CAPTAIN, Map request = null) {
        def action = post(url(match, suffix)).with(JwtSupport.account(subject))
        if (request != null) {
            action.contentType("application/json").content(json.writeValueAsString(request))
        }
        mvc.perform(action)
    }

    ResultActions read(UUID match, String subject = CAPTAIN, boolean platform = false, UUID team = teamId) {
        mvc.perform(get(url(match, "", team)).with(platform ? JwtSupport.admin(subject) : JwtSupport.account(subject)))
    }

    Map proposed(UUID match) {
        body(submit(match).andExpect(status().isCreated()))
    }

    Map generation(UUID match, int number) {
        parse(jdbc.queryForObject("""
                SELECT evidence::text FROM proposal_generations g JOIN assignment_proposals p ON p.id = g.proposal_id
                WHERE p.match_id = ? AND g.generation = ?
                """, String, match, number))
    }

    List<Map> frozen(UUID match, int number) {
        jdbc.queryForList("""
                SELECT snapshot::text FROM proposal_strengths s JOIN assignment_proposals p ON p.id = s.proposal_id
                WHERE p.match_id = ? AND s.generation = ? ORDER BY s.profile_id
                """, String, match, number).collect { parse(it) }
    }

    int rows(String table) {
        jdbc.queryForObject("SELECT count(*) FROM ${table}".toString(), Integer)
    }

    Map body(ResultActions result) {
        parse(result.andReturn().response.contentAsString)
    }

    Map parse(String raw) {
        json.readValue(raw, Map)
    }
}
