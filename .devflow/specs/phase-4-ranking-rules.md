# Spec companion — Ranking rules (legacy ranking workbook) (strength source for Phase 4)

> Owner-provided 2026-12-22 (from the owner's legacy ranking workbook export — Config,
> Players, Match_Log, Player_Stats, Player_Ranking, Instructions). Owner directive:
> implement THIS for the MVP as the strength input for balancing; later extension with
> goals/assists/GK saves for finer matchmaking. Verbatim rules below (§1–§7); §6 items
> are migration/application recommendations (owner-provided), not workbook rules.

## 1. Match outcome and scoring

Each match row represents two teams with up to six player slots each. Empty slots are ignored. Tournament games are individual match rows, even when date and time coincide.

| Result | Points per participating player |
|---|---:|
| Win | 3 |
| Draw | 1 |
| Loss | 0 |

Outcome is A when scoreA > scoreB, B when scoreB > scoreA, otherwise D. All participants on the winning side receive win points; all participants on the losing side receive loss points; both sides receive draw points for a tie. Points are configurable in Config. No goal-difference bonus or individual goal/assist scoring exists.

## 2. Player statistics

The workbook counts occurrences of a player's name across all 12 participant columns. Wins count occurrences on the winning side; draws count occurrences on either side when outcome is D. Losses are derived as games minus wins minus draws.

```text
games = wins + draws + losses
points = 3 * wins + draws
winRate = games == 0 ? 0 : wins / games
```

The equations above assume completed matches and unique participants. The workbook actually counts slots even in unfinished matches and treats unmatched outcomes as losses; its outcome formula checks only whether scoreA is blank. Recommended application validation: require both nonnegative integer scores, disallow duplicate participants across both teams, and count only finalized matches. This is a proposed safeguard, not an existing workbook rule.

Use decimal or rational arithmetic for ranking; do not rank using a formatted percentage. Win rate excludes draws from the numerator, but includes them in the denominator.

## 3. Ranking eligibility and order

The actual Player_Stats formulas rank named players from Players column A with at least one game, regardless of Active Y/N. Zero-game players have null rank and tier. Gone players in column F are not ranked unless also present in column A. The Instructions sheet suggests Active=Y controls inclusion, but the formulas do not implement that filter.

Sort eligible players by:

1. Points descending.
2. Win rate rounded to three decimal places (fraction), descending. Excel ROUND uses half-up for nonnegative values.
3. Original roster row ascending (earlier registered row wins ties).

Assign one-based sequential ranks. Preserve original roster order during migration. For new players, a stable increasing registration sequence is a proposed replacement for the spreadsheet row number.

Actual SortKey formula (row r):

```text
points * 100000 + ROUND(winRate * 1000, 0) + (400 - r) / 1000000
```

Rank is RANK.EQ on SortKey descending. The separate Key (helper) column uses a different row tie-break direction and is not used by Rank. Do not use it for the application.

Suggested implementation comparator (equivalent for this dataset): points DESC, roundedWinRatePermille DESC, registrationOrder ASC. Example: Player A and Player B both have 7 points and 2 wins in 6 games; Player A ranks 18 and Player B 19 due to registration order.

## 4. Tiers

| Tier | Points inclusive |
|---|---:|
| BRONZE | 0–9 |
| SILVER | 10–19 |
| GOLD | 20–29 |
| PLATINUM | 30–39 |
| LEGEND | 40+ |

Tier is null for zero games, even with zero points. A player with one loss and zero points is BRONZE. Tier depends on points, not rank or win rate.

## 5. Leaderboard

The Player_Ranking sheet displays Top 20 (the Instructions sheet still says Top 15). Use the actual Top 20 sheet as the source behavior. Show rank, player, tier, points, win percentage and games. Full ranking is available from Player_Stats. No season reset, decay, Elo, attendance penalty or team balancing rule is specified by this workbook.

## 6. Application migration recommendations (not workbook rules)

- Use stable player IDs and match IDs; names are source identifiers only. Preserve source roster row as a registration sequence and source match row as a migration identifier.
- Keep player membership/active status separate from historical participation and ranking eligibility. Historical-only players should remain outside the legacy leaderboard unless explicitly reinstated.
- Prefer importing completed matches and participants as the source of truth, then deriving statistics. Alternatively import aggregate baseline counters and apply only new matches; never replay imported history on top of imported totals.
- Recalculate affected statistics and ranks after result edits or deletions. Make import idempotent by source row and source dataset identity.
- Store games/wins/draws/losses as integers, points as integer under current configuration, win rate as derived decimal, rank/tier nullable. No app-specific schema or IDs were supplied.
- The Config sheet says 100 match rows and 100 players, but formulas scan Match_Log rows 2–1000 and rank rows 2–400. These are spreadsheet limits, not recommended domain limits.

## 7. Regression checks

Player identities are anonymized in this repository copy (neutral labels); the owner
holds the name↔label mapping outside the codebase. The NUMBERS are the oracle.

| Player | Games | Wins | Draws | Losses | Points | Rank | Tier |
|---|---:|---:|---:|---:|---:|---:|---|
| Player 01 | 21 | 12 | 3 | 6 | 39 | 1 | PLATINUM |
| Player 02 | 19 | 12 | 1 | 6 | 37 | 2 | PLATINUM |
| Player 03 | 19 | 7 | 1 | 11 | 22 | 7 | GOLD |
| Player 04 | 1 | 0 | 0 | 1 | 0 | 28 | BRONZE |
| Player 05 | 0 | 0 | 0 | 0 | 0 | null | null |

All 32 roster player statistics and all 31 eligible ranks were verified against replay of 28 completed matches. The unfinished 4 November 2026 row is excluded.
