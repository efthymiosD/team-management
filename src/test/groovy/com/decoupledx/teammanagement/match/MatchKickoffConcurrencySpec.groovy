package com.decoupledx.teammanagement.match

import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import java.util.concurrent.*

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box concurrency over real PostgreSQL: N parallel
 * post-kick-off readers race the finalization — the guarded locked_at UPDATE
 * decides; the winner writes the snapshot rows, the losers (blocked on the
 * row lock) read the winner's committed snapshot. Exactly one transition, no
 * duplicate rows, identical participant sets; a late ballot attempt is
 * honestly kicked off.
 */
@AutoConfigureMockMvc
class MatchKickoffConcurrencySpec extends PostgresIntegrationSpec {

    private static final int READERS = 6

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    void cleanup() {
        truncate("matches", "match_ballots", "match_participant_snapshots",
                "team_invites", "team_memberships", "player_profiles", "teams")
    }

    def "parallel post-kickoff reads: one lock, one snapshot, identical views"() {
        given: "a kicked-off match with three ballots, never read before"
        def body = mvc.perform(post("/api/teams")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"name":"FC Dynamo"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString
        def teamId = json.readTree(body).get("teamId").textValue()
        def matchId = json.readTree(mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"startsAt":"2026-09-08T15:00:00Z","durationMinutes":90}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("id").textValue()
        // Test-time clock shift ONLY (never business state is forged here):
        // the confirm columns ride along because only a CONFIRMED match
        // finalizes its kick-off snapshot.
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ?, "
                + "status = 'CONFIRMED', ballot_state = 'CLOSED', confirmed_at = ?, "
                + "confirmation_source = 'AUTO', confirmed_size = 10 WHERE id = ?",
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T18:00:00Z"), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T17:00:00Z"), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-29T18:00:00Z"), ZoneOffset.UTC),
                UUID.fromString(matchId))
        for (int i in 1..3) {
            def profileId = json.readTree(mvc.perform(post("/api/teams/" + teamId + "/members")
                    .with(JwtSupport.account("admin-1"))
                    .contentType("application/json")
                    .content('{"fullName":"Player ' + i + '","preferredPositions":["GK"],"phone":"+486000000' + i + '"}'))
                    .andExpect(status().isCreated())
                    .andReturn().response.contentAsString).get("profileId").textValue()
            jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) "
                    + "VALUES (?, ?, now())",
                    UUID.fromString(matchId), UUID.fromString(profileId))
        }
        and:
        ExecutorService pool = Executors.newFixedThreadPool(READERS)
        CountDownLatch start = new CountDownLatch(1)
        def read = {
            start.await()
            mvc.perform(get("/api/teams/" + teamId + "/matches/" + matchId)
                    .with(JwtSupport.account("admin-1"))).andReturn()
        }
        List<Future> reads = (1..READERS).collect { pool.submit(read as Callable) }
        when:
        start.countDown()
        List responses = reads.collect { it.get() }
        then: "every reader succeeded with the IDENTICAL frozen participant set"
        responses.every { it.response.status == 200 }
        responses.collect { it.response.contentAsString }.unique().size() == 1
        and: "exactly ONE locked_at transition and no duplicate snapshot rows"
        jdbc.queryForObject("SELECT count(*) FROM matches WHERE id = ? AND locked_at IS NOT NULL",
                Integer.class, UUID.fromString(matchId)) == 1
        jdbc.queryForObject(
                "SELECT count(*) FROM match_participant_snapshots WHERE match_id = ?",
                Integer.class, UUID.fromString(matchId)) == 3
        and: "a late ballot attempt is honestly kicked off"
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MATCH_KICKED_OFF"))
        mvc.perform(delete("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MATCH_KICKED_OFF"))
        cleanup:
        pool.shutdownNow()
    }
}
