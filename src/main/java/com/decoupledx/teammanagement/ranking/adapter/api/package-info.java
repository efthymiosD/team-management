/**
 * The ranking module's API surface. The facade over the module's use-case
 * and query ports is named {@code RankingApi} (impl {@code RankingApiImpl},
 * wiring {@code RankingApiConfig}) — the bean other modules (incl. the
 * webui) use for this module.
 */
@org.springframework.modulith.NamedInterface("api")
package com.decoupledx.teammanagement.ranking.adapter.api;
