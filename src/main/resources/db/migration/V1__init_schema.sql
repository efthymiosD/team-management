-- Team Management baseline schema (single migration — pre-release app, no
-- deployed history to evolve: all tables ship together and later features
-- EXTEND this file while the app stays unpublished). The event_publication
-- registry is the only auto-DDL table (created by Spring Modulith, never by
-- Flyway). FK constraints are INTRA-module only: cross-module references are
-- plain typed columns whose integrity the owning domain enforces.

-- ---------------------------------------------------------------------------
-- Internal, application-owned account identity.
-- Decouples the domain's AccountId from the external IdP (Keycloak).
-- `idp_subject` binds the external identity (Keycloak `sub` claim) to the
-- stable internal UUID. Auto-provisioned on first authenticated request.
-- `email` mirrors the IdP's (required at registration) address — the app's
-- unique player identifier, displayed read-only on the profile.
-- ---------------------------------------------------------------------------
CREATE TABLE accounts
(
    account_id   UUID         NOT NULL PRIMARY KEY,
    idp_subject  VARCHAR(128) NOT NULL UNIQUE,
    display_name VARCHAR(255) NULL,
    email        VARCHAR(255) NULL UNIQUE,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- ---------------------------------------------------------------------------
-- Teams: a group that organizes matches. Names are globally unique so an
-- invite can be spoken as "join <name>". Logo is an optional web path.
-- ---------------------------------------------------------------------------
CREATE TABLE teams
(
    id         UUID         NOT NULL PRIMARY KEY,
    name       VARCHAR(200) NOT NULL,
    logo_path  TEXT         NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL,
    version    BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT teams_name_length CHECK (char_length(name) BETWEEN 1 AND 200)
);
CREATE UNIQUE INDEX teams_name_unique ON teams (name);

-- ---------------------------------------------------------------------------
-- Player profiles: a person who participates in games. A profile may exist
-- without an account (admin-created); account linking is optional and unique
-- (one profile per account). The self-service contact set is a VALIDATED
-- phone number (required on save) plus an optional birthday; nationality is
-- an ISO 3166-1 alpha-2 country code (flag rendering is presentation-only).
-- The preferred positions are an ORDERED multi-selection (child table below):
-- primary first; at least one is required on self-service save. Registration
-- and legacy import permit absent positions.
-- photo_path is the uploaded photo's web path. claim_token_hash stores the
-- SHA-256 of the single-use claim token — the RAW token appears exactly once
-- (in the admin registration response / minted link) and never at rest
-- (decoupledx-common ADR-0003).
-- ---------------------------------------------------------------------------
CREATE TABLE player_profiles
(
    id              UUID         NOT NULL PRIMARY KEY,
    full_name       VARCHAR(200) NOT NULL,
    phone           VARCHAR(32)  NULL,
    birth_date      DATE         NULL,
    nationality     VARCHAR(2)   NULL,
    photo_path      TEXT         NULL,
    account_id      UUID         NULL,
    claim_token_hash VARCHAR(64) NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL,
    version     BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT player_profiles_name_length CHECK (char_length(full_name) BETWEEN 1 AND 200),
    CONSTRAINT player_profiles_nationality_check CHECK (nationality ~ '^[A-Z]{2}$'),
    CONSTRAINT player_profiles_phone_check CHECK (phone ~ '^\+[0-9]{7,20}$')
);
CREATE UNIQUE INDEX player_profiles_account_unique ON player_profiles (account_id);
CREATE UNIQUE INDEX player_profiles_claim_token_unique ON player_profiles (claim_token_hash);
-- FEAT-003 (plan v2, decision D7): the phone is the app-wide honest identity
-- of a profile — the partial-unique index is the DB backstop behind the
-- import lock; historical profiles (phone NULL) are unaffected.
CREATE UNIQUE INDEX player_profiles_phone_unique ON player_profiles (phone)
    WHERE phone IS NOT NULL;

-- ---------------------------------------------------------------------------
-- Preferred positions (per profile): the ORDERED multi-selection —
-- `sort_order` 1..n is the list order (primary first). At least one entry is
-- required on self-service save and duplicates are rejected (domain rule,
-- not DB-enforceable with this shape); imported players may carry none.
-- ---------------------------------------------------------------------------
CREATE TABLE player_preferred_positions
(
    profile_id UUID         NOT NULL REFERENCES player_profiles (id),
    position   VARCHAR(16)  NOT NULL,
    sort_order INT          NOT NULL,
    CONSTRAINT player_preferred_positions_pk PRIMARY KEY (profile_id, position),
    CONSTRAINT player_preferred_positions_position_check
        CHECK (position IN ('GK', 'DEFENDER', 'MIDFIELDER', 'ATTACKER'))
);

-- ---------------------------------------------------------------------------
-- One-time team join invites (the open join link
-- was exploitable). The RAW token appears exactly once — in the minted link;
-- storage holds the SHA-256 hash only (decoupledx-common ADR-0003). Single
-- use via an atomic guarded UPDATE; revocation = DELETE (no expiry).
-- ---------------------------------------------------------------------------
CREATE TABLE team_invites
(
    id         UUID        NOT NULL PRIMARY KEY,
    team_id    UUID        NOT NULL REFERENCES teams (id),
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    created_by UUID        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    used_at    TIMESTAMPTZ NULL,
    used_by    UUID        NULL
);
CREATE INDEX team_invites_team_idx ON team_invites (team_id);

-- ---------------------------------------------------------------------------
-- Memberships: the relationship between a team and a player profile, with the
-- member's role. Removal DELETES the row (participation/results reference the
-- profile, so history survives); the at-least-one-admin invariant is enforced
-- in the domain service under a locking read (and covered by a concurrency
-- spec). Unclaimed profiles removed from their last team are hard-deleted
-- together with their invitation.
-- ---------------------------------------------------------------------------
CREATE TABLE team_memberships
(
    team_id    UUID        NOT NULL REFERENCES teams (id),
    profile_id UUID        NOT NULL,
    role       VARCHAR(16) NOT NULL,
    joined_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    version    BIGINT      NOT NULL DEFAULT 0,
    CONSTRAINT team_membership_role_check CHECK (role IN ('ADMIN', 'PLAYER')),
    CONSTRAINT team_memberships_unique_per_team UNIQUE (team_id, profile_id)
);
CREATE INDEX team_memberships_profile_idx ON team_memberships (profile_id);

-- ---------------------------------------------------------------------------
-- Matches: announced games for a team with a participation ballot.
-- Voting opens immediately at creation and closes at `voting_closes_at` =
-- `starts_at` minus the creator's close preset (`closes_preset` — the
-- audit of the choice; KICKOFF closes at kick-off itself). The ballot closes
-- at that instant regardless of the vote count.
-- Match lifecycle: `status` DRAFT / CONFIRMED / CANCELLED / COMPLETED
-- (CANCELLED and COMPLETED are immutable). Ballot state: OPEN / SOFT_LOCKED
-- (a preset is met — over-voting stays possible) / CLOSED. `confirmed_size`
-- (NULL while unconfirmed) always equals one active preset — the largest
-- met — with `confirmed_at` + `confirmation_source` (AUTO at close time,
-- MANUAL by an admin); `cancelled_at` stamps the cancel (admin or
-- automatic at start). Member removals are BLOCKED while a match is
-- unresolved (DRAFT/CONFIRMED), so a confirmed match never re-opens.
-- `duration_minutes` is the REQUIRED announced game duration (one of the
-- configured presets); the card's end instant derives as start + duration.
-- `locked_at` is the kick-off finalization marker: the first access at/after
-- start writes the final participant snapshot (confirmed matches only).
-- ---------------------------------------------------------------------------
CREATE TABLE matches
(
    id                  UUID         NOT NULL PRIMARY KEY,
    team_id             UUID         NOT NULL,
    label               VARCHAR(200) NULL,
    starts_at           TIMESTAMPTZ  NOT NULL,
    voting_closes_at    TIMESTAMPTZ  NOT NULL,
    closes_preset       VARCHAR(24)  NOT NULL DEFAULT 'KICKOFF',
    status              VARCHAR(16)  NOT NULL DEFAULT 'DRAFT',
    ballot_state        VARCHAR(16)  NOT NULL DEFAULT 'OPEN',
    confirmed_size      INT          NULL,
    duration_minutes    INT          NOT NULL,
    confirmed_at        TIMESTAMPTZ  NULL,
    confirmation_source VARCHAR(16)  NULL,
    cancelled_at        TIMESTAMPTZ  NULL,
    first_result_at     TIMESTAMPTZ NULL,
    created_by          UUID         NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    locked_at           TIMESTAMPTZ  NULL,
    CONSTRAINT matches_label_length CHECK (label IS NULL OR char_length(label) BETWEEN 1 AND 200),
    CONSTRAINT matches_closes_preset_check
        CHECK (closes_preset IN ('KICKOFF', 'ONE_HOUR', 'TWO_HOURS', 'SIX_HOURS', 'TWENTY_FOUR_HOURS')),
    CONSTRAINT matches_status_check
        CHECK (status IN ('DRAFT', 'CONFIRMED', 'CANCELLED', 'COMPLETED')),
    CONSTRAINT matches_ballot_state_check
        CHECK (ballot_state IN ('OPEN', 'SOFT_LOCKED', 'CLOSED')),
    CONSTRAINT matches_confirmation_source_check CHECK (confirmation_source IN ('AUTO', 'MANUAL'))
);
CREATE INDEX matches_team_idx ON matches (team_id);
CREATE INDEX matches_ballot_close_due ON matches (voting_closes_at, id)
    WHERE ballot_state <> 'CLOSED' AND status IN ('DRAFT', 'CONFIRMED');
CREATE INDEX matches_auto_cancel_due ON matches (starts_at, id) WHERE status = 'DRAFT';

-- Ballot close records: the roster captured when a ballot CLOSES — at the
-- close time or at an early manual confirm (SOFT_LOCKED required). A
-- re-close (a fill-in confirmation or a roster replacement on a confirmed
-- match) REPLACES the record with a NEW closedAt and re-publishes the
-- close event. Roster entries: {profileId, fullName, votedAt, role}
-- with role SQUAD (the N earliest votes, N = the largest met preset),
-- QUEUE (the waiting queue, vote-time order) or GUEST (fill-in, no profile).
CREATE TABLE match_ballot_closes
(
    match_id             UUID PRIMARY KEY REFERENCES matches (id) ON DELETE CASCADE,
    closed_at            TIMESTAMPTZ NOT NULL,
    roster               JSONB NOT NULL
);

-- ---------------------------------------------------------------------------
-- Ballots: a member's current opt-in state per match, one row per (match,
-- member). Opting in inserts, opting out deletes — the PK is the duplicate /
-- unknown-ballot guard. Rows cascade on match deletion and on profile
-- deletion; member removals are blocked while a match is unresolved, so a
-- closed ballot's rows are retained for the historical record. `voted_at`
-- is the queue order — votes are ordered by vote time.
-- ---------------------------------------------------------------------------
CREATE TABLE match_ballots
(
    match_id   UUID        NOT NULL REFERENCES matches (id) ON DELETE CASCADE,
    profile_id UUID        NOT NULL,
    voted_at   TIMESTAMPTZ NOT NULL,
    CONSTRAINT match_ballots_pk PRIMARY KEY (match_id, profile_id)
);
CREATE INDEX match_ballots_order ON match_ballots (match_id, voted_at);

-- ---------------------------------------------------------------------------
-- Final participant snapshots, written lazily at first post-kick-off access
-- and never mutated afterwards. `full_name` is denormalized at snapshot time
-- so history survives profile edits and profile deletion (no profile FK by
-- design); `profile_id` stays stable for cross-referencing.
-- ---------------------------------------------------------------------------
CREATE TABLE match_participant_snapshots
(
    match_id   UUID         NOT NULL REFERENCES matches (id) ON DELETE CASCADE,
    profile_id UUID         NOT NULL,
    full_name  VARCHAR(200) NOT NULL,
    voted_at   TIMESTAMPTZ  NOT NULL,
    CONSTRAINT match_participant_snapshots_pk PRIMARY KEY (match_id, profile_id)
);

-- ---------------------------------------------------------------------------
-- Seasons (per team): every team has AT MOST ONE OPEN season —
-- created lazily as Season 1 on the first stats write/import; a team admin
-- ENDS the season (archive → close → the next season auto-opens in one
-- transaction). The partial-unique index enforces the one-open-per-team
-- invariant at the database level; `ended_at`/`ended_by` are set together
-- on close.
-- ---------------------------------------------------------------------------
CREATE TABLE seasons
(
    id         UUID        NOT NULL PRIMARY KEY,
    team_id    UUID        NOT NULL,
    sequence   INT         NOT NULL,
    started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ended_at   TIMESTAMPTZ NULL,
    ended_by   UUID        NULL,
    CONSTRAINT seasons_unique_per_team UNIQUE (team_id, sequence)
);
CREATE UNIQUE INDEX seasons_one_open_per_team ON seasons (team_id) WHERE ended_at IS NULL;

-- ---------------------------------------------------------------------------
-- TrueSkill rating is global per profile. An unrated player has no served row;
-- the classic comparison projection is never used as a fallback.
-- ---------------------------------------------------------------------------
CREATE TABLE player_ratings
(
    profile_id        UUID             NOT NULL,
    projection        TEXT             NOT NULL CHECK (projection IN ('SERVED', 'CLASSIC_COMPARISON')),
    mean              DOUBLE PRECISION NOT NULL CHECK (mean > '-Infinity' AND mean < 'Infinity'),
    variance          DOUBLE PRECISION NOT NULL CHECK (variance > 0 AND variance < 'Infinity'),
    rated_appearances BIGINT           NOT NULL CHECK (rated_appearances > 0),
    last_played_at    TIMESTAMPTZ      NOT NULL CHECK (isfinite(last_played_at)),
    revision          BIGINT           NOT NULL CHECK (revision >= 0),
    model_identifier  TEXT             NOT NULL CHECK (model_identifier <> ''),
    parameter_version TEXT             NOT NULL CHECK (parameter_version <> ''),
    PRIMARY KEY (profile_id, projection)
);

-- Rating identities survive a profile merge or removal until the next publication.
CREATE TABLE player_rating_identity_revision
(
    singleton BOOLEAN PRIMARY KEY DEFAULT true CHECK (singleton),
    revision  BIGINT NOT NULL DEFAULT 0 CHECK (revision >= 0)
);
INSERT INTO player_rating_identity_revision DEFAULT VALUES;

CREATE TABLE player_rating_aliases
(
    former_id    UUID PRIMARY KEY,
    canonical_id UUID NOT NULL REFERENCES player_profiles (id),
    CHECK (former_id <> canonical_id)
);
CREATE INDEX player_rating_aliases_canonical ON player_rating_aliases (canonical_id);

CREATE TABLE player_rating_publication
(
    singleton           BOOLEAN PRIMARY KEY DEFAULT true CHECK (singleton),
    revision            BIGINT NOT NULL DEFAULT 0 CHECK (revision >= 0),
    result_revision     BIGINT,
    identity_revision   BIGINT,
    model_version       TEXT,
    eligibility_version TEXT,
    published_at        TIMESTAMPTZ
);
INSERT INTO player_rating_publication DEFAULT VALUES;

CREATE TABLE player_rating_exclusions
(
    source_key TEXT PRIMARY KEY,
    reason     TEXT NOT NULL
);

-- ---------------------------------------------------------------------------
-- Player stats (season-scoped): the ranking counters
-- per (team, season, player) — recomputed after each committed result
-- write/edit/delete (results are the single
-- source of truth). `registration_order` is the per-(team, player) lifetime
-- tiebreaker of the ranking comparator.
-- ---------------------------------------------------------------------------
CREATE TABLE player_registration_orders
(
    team_id            UUID   NOT NULL,
    profile_id         UUID   NOT NULL,
    registration_order BIGINT NOT NULL CHECK (registration_order > 0),
    historical_season_id UUID NULL,
    historical_name VARCHAR(200) NULL,
    CHECK ((historical_season_id IS NULL) = (historical_name IS NULL)),
    PRIMARY KEY (team_id, profile_id),
    UNIQUE (team_id, registration_order)
);

-- ---------------------------------------------------------------------------
-- Import batches (FEAT-003, plan v2): an AUDIT record of every import
-- submission — one row per import, committed with the import transaction.
-- `batch_hash` is the canonical content hash and `batch_ref` the OPTIONAL
-- client note — both stored for REFERENCE only: duplicate identity is
-- decided by the kick-off instant (D12), so identical content re-submissions
-- are legitimate audit rows and nothing here is unique.
-- ---------------------------------------------------------------------------
CREATE TABLE import_batches
(
    id         UUID   NOT NULL PRIMARY KEY,
    team_id    UUID   NOT NULL,
    batch_hash TEXT   NOT NULL,
    batch_ref  TEXT   NULL,
    game_count INT    NOT NULL CHECK (game_count > 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX import_batches_team_created ON import_batches (team_id, created_at);

CREATE TABLE player_stats
(
    team_id            UUID         NOT NULL,
    season_id          UUID         NOT NULL,
    profile_id         UUID         NOT NULL,
    games              INT          NOT NULL,
    wins               INT          NOT NULL,
    draws              INT          NOT NULL,
    losses             INT          NOT NULL,
    points             INT          NOT NULL,
    full_name          VARCHAR(200) NOT NULL,
    registration_order BIGINT       NOT NULL,
    version            BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT player_stats_pk PRIMARY KEY (team_id, season_id, profile_id),
    CONSTRAINT player_stats_registration_order_unique UNIQUE (team_id, season_id, registration_order)
);

-- ---------------------------------------------------------------------------
-- Career stats (per team + player): the CROSS-SEASON
-- accumulator behind the persistent tier — recomputed from the team's
-- recorded results across all seasons in the projection transaction. The tier is
-- derived read-time from `points` and therefore persists across seasons.
-- ---------------------------------------------------------------------------
CREATE TABLE career_stats
(
    team_id    UUID         NOT NULL,
    profile_id UUID         NOT NULL,
    games      INT          NOT NULL,
    wins       INT          NOT NULL,
    draws      INT          NOT NULL,
    losses     INT          NOT NULL,
    points     INT          NOT NULL,
    full_name  VARCHAR(200) NOT NULL,
    version    BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT career_stats_pk PRIMARY KEY (team_id, profile_id)
);

-- ---------------------------------------------------------------------------
-- Match results: the final score of a played match, recorded by a
-- team admin AFTER kick-off with the snapshot sides. Exactly ONE of
-- (app match row, dataset identity) is present: app-recorded results carry
-- `match_id`; imported ones carry the `dataset_id` + `source_row` batch
-- identity plus the content `import_fingerprint` (provenance reference —
-- plan v2 retired fingerprint identity; the kick-off instant IS the
-- identity, enforced team-scoped by the partial-unique kickoff index).
-- `import_label` is the history label of an imported row (NULL on app rows).
-- `season_id` is the team's open season at WRITE time — a result recorded
-- after a season boundary belongs to the new season (recorded consequence).
-- One result per match is enforced by the partial-unique index.
-- ---------------------------------------------------------------------------
CREATE TABLE match_results
(
    id          UUID         NOT NULL PRIMARY KEY,
    match_id    UUID         NULL REFERENCES matches (id),
    team_id     UUID         NOT NULL,
    score_a     INT          NOT NULL,
    score_b     INT          NOT NULL,
    season_id   UUID         NOT NULL,
    dataset_id  VARCHAR      NULL,
    source_row  INT          NULL,
    import_label VARCHAR(200) NULL,
    import_fingerprint TEXT NULL,
    created_by  UUID         NOT NULL,
    updated_by  UUID         NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL,
    version     BIGINT       NOT NULL DEFAULT 0,
    played_at   TIMESTAMPTZ  NULL CHECK (isfinite(played_at)),
    played_source_local TEXT NULL,
    played_zone TEXT NULL,
    played_time_policy TEXT NULL,
    rating_format TEXT NOT NULL DEFAULT 'UNCLASSIFIED',
    rating_eligible BOOLEAN NOT NULL DEFAULT false,
    guests_a INT NOT NULL DEFAULT 0 CHECK (guests_a >= 0),
    guests_b INT NOT NULL DEFAULT 0 CHECK (guests_b >= 0),
    rating_source_key TEXT COLLATE "C" GENERATED ALWAYS AS
        (CASE WHEN match_id IS NOT NULL THEN 'app:' || match_id::text
              WHEN played_source_local IS NULL THEN 'dataset:' || dataset_id || ':' || source_row::text
              ELSE 'dataset:' || dataset_id || ':' || lpad(source_row::text, 10, '0') END) STORED,
    CHECK (NOT rating_eligible OR
        (played_at IS NOT NULL AND played_zone IS NOT NULL AND played_time_policy IS NOT NULL)),
    CONSTRAINT match_results_scores_check CHECK (score_a >= 0 AND score_b >= 0),
    CONSTRAINT match_results_identity_check
        CHECK ((match_id IS NOT NULL AND dataset_id IS NULL AND source_row IS NULL)
            OR (match_id IS NULL AND dataset_id IS NOT NULL AND source_row IS NOT NULL))
);
CREATE UNIQUE INDEX match_results_one_per_match ON match_results (match_id) WHERE match_id IS NOT NULL;
CREATE INDEX match_results_by_team ON match_results (team_id, created_at, id);
CREATE UNIQUE INDEX match_results_dataset_row_unique
    ON match_results (dataset_id, source_row) WHERE dataset_id IS NOT NULL AND source_row IS NOT NULL;
CREATE UNIQUE INDEX match_results_import_fingerprint_unique
    ON match_results (team_id, import_fingerprint) WHERE import_fingerprint IS NOT NULL;
-- FEAT-003 (plan v2 + owner amendment): the team-scoped kick-off instant is
-- the imported rows' IDENTITY (decision D12) — the partial-unique index is
-- the DB backstop behind the per-team import lock. App rows always carry a
-- match_id and are unaffected.
CREATE UNIQUE INDEX match_results_import_kickoff_unique
    ON match_results (team_id, played_at) WHERE match_id IS NULL;
CREATE INDEX match_results_rating_chronology ON match_results (played_at, rating_source_key)
    WHERE played_at IS NOT NULL;

CREATE TABLE match_result_rating_revision
(
    singleton BOOLEAN PRIMARY KEY DEFAULT true CHECK (singleton),
    revision  BIGINT NOT NULL DEFAULT 0 CHECK (revision >= 0)
);
INSERT INTO match_result_rating_revision DEFAULT VALUES;

-- ---------------------------------------------------------------------------
-- Result sides: the recorded side assignment per participant,
-- snapshotted from the match's final roster at result time. `full_name` is
-- denormalized so history survives profile edits/deletion (no profile FK by
-- design — same pattern as the match participant snapshots).
-- ---------------------------------------------------------------------------
CREATE TABLE result_sides
(
    result_id  UUID         NOT NULL REFERENCES match_results (id) ON DELETE CASCADE,
    profile_id UUID         NOT NULL,
    side       CHAR(1)      NOT NULL,
    full_name  VARCHAR(200) NOT NULL,
    CONSTRAINT result_sides_pk PRIMARY KEY (result_id, profile_id),
    CONSTRAINT result_sides_side_check CHECK (side IN ('A', 'B'))
);

-- ---------------------------------------------------------------------------
-- Matchsides owns the mutable draft and immutable generated evidence separately.
-- ---------------------------------------------------------------------------
CREATE TABLE assignment_proposals
(
    id            UUID        NOT NULL PRIMARY KEY,
    team_id       UUID        NOT NULL,
    match_id      UUID        NOT NULL,
    state         VARCHAR(16) NOT NULL,
    generation    INT         NOT NULL,
    evaluation    JSONB       NOT NULL,
    proposed_by   UUID        NULL,
    adjusted_by   UUID        NULL,
    finalized_by  UUID        NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    adjusted_at   TIMESTAMPTZ NULL,
    finalized_at  TIMESTAMPTZ NULL,
    updated_at    TIMESTAMPTZ NOT NULL,
    version       BIGINT      NOT NULL DEFAULT 0,
    CONSTRAINT assignment_proposals_match_unique UNIQUE (match_id),
    CONSTRAINT assignment_proposals_state_check CHECK (
        (state = 'DRAFT' AND finalized_at IS NULL AND finalized_by IS NULL) OR
        (state = 'FINALIZED' AND finalized_at IS NOT NULL AND finalized_by IS NOT NULL)),
    CONSTRAINT assignment_proposals_adjustment_check CHECK ((adjusted_at IS NULL) = (adjusted_by IS NULL)),
    CHECK (generation > 0),
    CHECK (version >= 0)
);

CREATE TABLE proposal_input_snapshots
(
    match_id     UUID PRIMARY KEY,
    team_id      UUID NOT NULL,
    captured_at  TIMESTAMPTZ NOT NULL,
    cutoff_at    TIMESTAMPTZ NOT NULL,
    inputs       JSONB NOT NULL,
    origin       TEXT NOT NULL DEFAULT 'AUTOMATIC' CHECK (origin IN ('AUTOMATIC', 'MANUAL')),
    CHECK (captured_at >= cutoff_at AND (origin = 'MANUAL' OR captured_at <= cutoff_at + INTERVAL '1 minute'))
);

CREATE TABLE proposal_shadow_observations
(
    match_id    UUID PRIMARY KEY REFERENCES matches (id) ON DELETE CASCADE,
    team_id     UUID NOT NULL,
    observation JSONB NOT NULL
);

CREATE TABLE proposal_generations
(
    proposal_id UUID  NOT NULL REFERENCES assignment_proposals (id) ON DELETE CASCADE,
    generation  INT   NOT NULL CHECK (generation > 0),
    evidence    JSONB NOT NULL,
    PRIMARY KEY (proposal_id, generation)
);

-- ---------------------------------------------------------------------------
-- Proposal sides: the proposed side per roster player — side A /
-- side B / BENCH (the remainder when the roster doesn't split evenly).
-- `full_name` is denormalized (same pattern as the other audit snapshots).
-- ---------------------------------------------------------------------------
CREATE TABLE assignment_sides
(
    proposal_id UUID         NOT NULL REFERENCES assignment_proposals (id) ON DELETE CASCADE,
    profile_id  UUID         NOT NULL,
    side        VARCHAR(8)   NOT NULL,
    full_name   VARCHAR(200) NOT NULL,
    CONSTRAINT assignment_sides_pk PRIMARY KEY (proposal_id, profile_id),
    CONSTRAINT assignment_sides_side_check CHECK (side IN ('A', 'B', 'BENCH'))
);

-- ---------------------------------------------------------------------------
-- Frozen, full-precision roster strengths for each generation; never returned raw.
-- ---------------------------------------------------------------------------
CREATE TABLE proposal_strengths
(
    proposal_id UUID  NOT NULL,
    generation  INT   NOT NULL,
    profile_id  UUID  NOT NULL,
    snapshot    JSONB NOT NULL,
    PRIMARY KEY (proposal_id, generation, profile_id),
    FOREIGN KEY (proposal_id, generation) REFERENCES proposal_generations (proposal_id, generation) ON DELETE CASCADE
);

-- ---------------------------------------------------------------------------
-- Assignment history: the all-time record of which side a player
-- was finally assigned to per match — the pairing/rotation memory the
-- balancer consumes (persists across seasons by design). `full_name` is
-- denormalized; historic rows do not depend on other modules' tables.
-- ---------------------------------------------------------------------------
CREATE TABLE assignment_history
(
    team_id    UUID         NOT NULL,
    match_id   UUID         NOT NULL,
    profile_id UUID         NOT NULL,
    side       VARCHAR(8)   NOT NULL,
    full_name  VARCHAR(200) NOT NULL,
    CONSTRAINT assignment_history_pk PRIMARY KEY (team_id, match_id, profile_id),
    CONSTRAINT assignment_history_side_check CHECK (side IN ('A', 'B', 'BENCH'))
);

CREATE INDEX assignment_history_player ON assignment_history (team_id, profile_id, match_id) INCLUDE (side);

-- ---------------------------------------------------------------------------
-- Season ranking rows: the ARCHIVED ranking projection,
-- materialized after season end, including unranked rows. The archive header
-- also marks a completed snapshot when the full standings are empty.
-- ---------------------------------------------------------------------------
CREATE TABLE season_ranking_archives
(
    season_id UUID PRIMARY KEY,
    team_id   UUID NOT NULL
);

CREATE TABLE season_ranking_rows
(
    season_id        UUID         NOT NULL REFERENCES season_ranking_archives (season_id),
    profile_id       UUID         NOT NULL,
    games            INT          NOT NULL,
    wins             INT          NOT NULL,
    draws            INT          NOT NULL,
    losses           INT          NOT NULL,
    points           INT          NOT NULL,
    win_rate_permille INT         NOT NULL,
    rank             INT          NULL,
    career_points    INT          NOT NULL,
    career_tier      VARCHAR      NULL,
    full_name        VARCHAR(200) NOT NULL,
    CONSTRAINT season_ranking_rows_pk PRIMARY KEY (season_id, profile_id)
);
