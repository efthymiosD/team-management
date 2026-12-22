/**
 * The matchsides module's API surface. The facade over the module's
 * use-case and query ports is named {@code MatchSidesApi} (impl
 * {@code MatchSidesApiImpl}, wiring {@code MatchSidesApiConfig}); the pure
 * balancing algorithm lives in the planned {@code matchsides/domain/balancing/}
 * subpackage.
 */
@org.springframework.modulith.NamedInterface("api")
package com.decoupledx.teammanagement.matchsides.adapter.api;
