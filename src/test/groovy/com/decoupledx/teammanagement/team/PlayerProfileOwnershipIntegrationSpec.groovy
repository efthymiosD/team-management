package com.decoupledx.teammanagement.team

import com.decoupledx.common.error.BusinessException
import com.decoupledx.common.tokens.OneTimeTokens
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi
import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition
import com.decoupledx.teammanagement.team.adapter.api.TeamApi
import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import com.decoupledx.teammanagement.testinfra.WebUserSupport
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.security.core.authority.AuthorityUtils
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.test.web.servlet.MockMvc
import org.springframework.web.bind.annotation.RequestMethod
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import tools.jackson.databind.ObjectMapper

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@AutoConfigureMockMvc
class PlayerProfileOwnershipIntegrationSpec extends PostgresIntegrationSpec {
    private final java.util.concurrent.atomic.AtomicInteger phoneSeq = new java.util.concurrent.atomic.AtomicInteger()


    @Autowired MockMvc mvc
    @Autowired ObjectMapper json
    @Autowired PlayerProfileApi players
    @Autowired TeamApi teams
    @Autowired RequestMappingHandlerMapping requestMappingHandlerMapping

    void cleanup() {
        truncate("player_profiles", "team_memberships", "team_invites", "teams", "accounts")
    }

    def "BV-036: global batch reads resolve 50 without storing it and preserve ordered positions"() {
        given:
        UUID teamId = createTeam("captain", "Power team")
        UUID anotherTeam = createTeam("other-captain", "Other team")
        UUID first = UUID.fromString(register(teamId, "Positioned", ["MIDFIELDER", "GK"]).profileId)
        UUID second = UUID.fromString(register(anotherTeam, "Positionless", null, "other-captain").profileId)
        def ids = [first, second, UUID.randomUUID()]
        def expected = [(first): [50, [PreferredPosition.MIDFIELDER, PreferredPosition.GK]],
                        (second): [50, []]]

        expect:
        jdbc.queryForObject("SELECT count(*) FROM player_ratings", Integer) == 0
        players.powerProfiles(ids).collectEntries { [(it.profileId()): [it.power(), it.preferredPositions()]] } == expected
        players.powerProfiles(ids).collectEntries { [(it.profileId()): [it.power(), it.preferredPositions()]] } == expected
        players.powerProfiles([]).isEmpty()
        jdbc.queryForObject("SELECT count(*) FROM player_ratings", Integer) == 0
    }

    def "BV-035: neither module nor admin web or REST routes can set player power"() {
        given:
        UUID teamId = createTeam("captain", "Power team")
        UUID target = UUID.fromString(register(teamId, "Member", null).profileId)

        expect:
        !TeamApi.methods.any { it.name == "setPower" }
        !PlayerProfileApi.methods.any { it.name == "setPower" }
        !requestMappingHandlerMapping.handlerMethods.any { mapping, handler ->
            def methods = mapping.methodsCondition.methods
            def canWrite = methods.isEmpty() || methods.any {
                it in [RequestMethod.POST, RequestMethod.PUT, RequestMethod.PATCH, RequestMethod.DELETE]
            }
            canWrite && (mapping.patternValues.any { it =~ /(?i)(power|rating)/ } ||
                    handler.method.name =~ /(?i)(power|rating)/)
        }
        mvc.perform(post("/api/teams/{teamId}/members/{profileId}/power", teamId, target)
                .with(JwtSupport.account("captain")).contentType("application/json").content('{"power":78}'))
                .andExpect(status().isNotFound())
        mvc.perform(post("/api/teams/{teamId}/members/{profileId}/power", teamId, target)
                .with(JwtSupport.admin("platform-admin")).contentType("application/json").content('{"power":78}'))
                .andExpect(status().isNotFound())
        mvc.perform(post("/teams/{teamId}/members/{profileId}/power", teamId, target)
                .with(WebUserSupport.webUser("captain")).with(csrf()).param("power", "78"))
                .andExpect(status().isNotFound())
        mvc.perform(post("/teams/{teamId}/members/{profileId}/power", teamId, target)
                .with(WebUserSupport.webAdmin("platform-admin")).with(csrf()).param("power", "78"))
                .andExpect(status().isNotFound())
        jdbc.queryForObject("SELECT count(*) FROM player_ratings", Integer) == 0
    }

    def "batch profile contacts preserve missing emails and never expose claim tokens"() {
        given:
        UUID teamId = createTeam("captain", "Contact test team")
        createTeam("no-email", "Second test team")
        Map issued = register(teamId, "Pending player", ["GK"])
        UUID pendingId = UUID.fromString(issued.profileId)
        UUID captain = players.profileIdForAccount(accountId("captain"))
        UUID noEmail = players.profileIdForAccount(accountId("no-email"))
        UUID unknown = UUID.randomUUID()
        jdbc.update("UPDATE accounts SET email = ? WHERE account_id = ?", "captain@example.test", accountId("captain"))
        jdbc.update("UPDATE accounts SET email = NULL WHERE account_id = ?", accountId("no-email"))

        when:
        def batch = players.profilesByIds([captain, noEmail, pendingId, unknown])
                .collectEntries { [(it.profileId()): it] }

        then:
        batch.keySet() == [captain, noEmail, pendingId].toSet()
        batch[captain].email() == "captain@example.test"
        batch[noEmail].email() == null
        batch[pendingId].email() == null
        batch[pendingId].preferredPositions() == [PreferredPosition.GK]
        batch.values().every { it.claimToken() == null }
        players.profile(captain) == batch[captain]
        players.profileByClaimToken(issued.claimToken) == batch[pendingId]
        players.profile(unknown) == null
        !players.isPending(unknown)
        players.isPending(pendingId)
    }

    def "BV-038 and BV-050: register atomically with ordered, omitted or empty positions"() {
        given:
        UUID teamId = createTeam("captain", "Registration team")

        when:
        Map created = register(teamId, "Pending player", positions)
        UUID id = UUID.fromString(created.profileId)
        def member = body(mvc.perform(get("/api/teams/{teamId}", teamId).with(JwtSupport.account("captain")))
                .andExpect(status().isOk())).members.find { it.profileId == created.profileId }

        then:
        created.preferredPositions == (positions ?: [])
        created.claimToken
        member.fullName == "Pending player"
        member.preferredPositions == (positions ?: [])
        !member.claimToken
        jdbc.queryForObject("SELECT claim_token_hash FROM player_profiles WHERE id = ?", String, id)
                == OneTimeTokens.hash(created.claimToken)
        jdbc.queryForObject("SELECT count(*) FROM team_memberships WHERE team_id = ? AND profile_id = ?",
                Integer, teamId, id) == 1

        where:
        positions << [["GK", "DEFENDER"], null, []]
    }

    def "first-use identity survives a rejected registration and claim-link regeneration"() {
        given:
        UUID teamId = createTeam("captain", "Admin boundary team")
        Map pending = register(teamId, "Pending player", null)
        UUID profileId = UUID.fromString(pending.profileId)

        expect:
        businessError("first-register") {
            teams.registerMember(teamId, "Rejected player", "+48600000000", null, null, null)
        } == "NOT_TEAM_MEMBER"
        businessError("first-regenerate") {
            teams.regenerateClaimLink(teamId, profileId)
        } == "NOT_TEAM_MEMBER"

        and: "provisioning is independent of the denied work; no admin mutation happened"
        jdbc.queryForList("""
                SELECT idp_subject FROM accounts WHERE idp_subject LIKE 'first-%' ORDER BY idp_subject
                """, String) == ["first-regenerate", "first-register"]
        jdbc.queryForObject("SELECT count(*) FROM player_profiles WHERE full_name = 'Rejected player'", Integer) == 0
        jdbc.queryForObject("SELECT count(*) FROM team_memberships WHERE team_id = ?", Integer, teamId) == 2
        jdbc.queryForObject("SELECT claim_token_hash FROM player_profiles WHERE id = ?", String, profileId)
                == OneTimeTokens.hash(pending.claimToken)
    }

    def "BV-050: second-step membership failure rolls back the pending profile and its positions"() {
        given:
        UUID teamId = createTeam("captain", "Registration team")
        jdbc.execute("""
                ALTER TABLE team_memberships ADD CONSTRAINT test_reject_player_memberships
                CHECK (role <> 'PLAYER') NOT VALID
                """)

        when:
        mvc.perform(registration(teamId, "Rejected player", positions, "captain"))
                .andExpect(status().isConflict())

        then:
        jdbc.queryForObject("SELECT count(*) FROM player_profiles WHERE full_name = 'Rejected player'", Integer) == 0
        jdbc.queryForObject("SELECT count(*) FROM player_preferred_positions", Integer) == 0
        jdbc.queryForObject("SELECT count(*) FROM team_memberships WHERE team_id = ?", Integer, teamId) == 1

        cleanup:
        jdbc.execute("ALTER TABLE team_memberships DROP CONSTRAINT IF EXISTS test_reject_player_memberships")

        where:
        positions << [["GK", "DEFENDER"], null, []]
    }

    def "BV-038: invalid or repeated admin positions leave no profile or membership"() {
        given:
        UUID teamId = createTeam("captain", "Registration team")

        expect:
        mvc.perform(registration(teamId, "Rejected player", positions, "captain"))
                .andExpect(status().is4xxClientError())
        jdbc.queryForObject("SELECT count(*) FROM player_profiles WHERE full_name = 'Rejected player'", Integer) == 0
        jdbc.queryForObject("SELECT count(*) FROM team_memberships WHERE team_id = ?", Integer, teamId) == 1

        where:
        positions << [["INVALID"], ["GK", "GK"]]
    }

    private UUID createTeam(String actor, String name) {
        UUID.fromString(body(mvc.perform(post("/api/teams").with(JwtSupport.account(actor))
                .contentType("application/json").content(json.writeValueAsString([name: name])))
                .andExpect(status().isCreated())).teamId)
    }

    private UUID accountId(String actor) {
        jdbc.queryForObject("SELECT account_id FROM accounts WHERE idp_subject = ?", UUID, actor)
    }

    private Map register(UUID teamId, String name, List<String> positions, String actor = "captain") {
        body(mvc.perform(registration(teamId, name, positions, actor)).andExpect(status().isCreated()))
    }

    private def registration(UUID teamId, String name, List<String> positions, String actor) {
        def payload = [fullName: name, phone: "+486000000" + phoneSeq.incrementAndGet()]
        if (positions != null) {
            payload.preferredPositions = positions
        }
        post("/api/teams/{teamId}/members", teamId).with(JwtSupport.account(actor))
                .contentType("application/json").content(json.writeValueAsString(payload))
    }

    private Map body(def action) {
        json.readValue(action.andReturn().response.contentAsString, Map)
    }

    private static String businessError(String actor, Closure action) {
        try {
            asAccount(actor, action)
            return null
        } catch (BusinessException ex) {
            return ex.errorCode().name()
        }
    }

    private static void asAccount(String actor, Closure action) {
        def previous = SecurityContextHolder.context
        def context = SecurityContextHolder.createEmptyContext()
        def jwt = Jwt.withTokenValue("fixture").header("alg", "none").subject(actor).build()
        context.authentication = new JwtAuthenticationToken(jwt, AuthorityUtils.createAuthorityList("ROLE_MEMBER"))
        SecurityContextHolder.setContext(context)
        try {
            action.call()
        } finally {
            SecurityContextHolder.setContext(previous)
        }
    }
}
