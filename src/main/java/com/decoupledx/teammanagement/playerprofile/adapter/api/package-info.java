/**
 * The playerprofile module's API surface (the one sanctioned export): the
 * person's profile — self-service editing, the me-provisioning seam, the
 * claim onboarding edges consumed by the team module's registration/claim
 * flows, and the batched profile reads the team roster views use. Power
 * score + career stats land here with their subtasks.
 */
@org.springframework.modulith.NamedInterface("api")
package com.decoupledx.teammanagement.playerprofile.adapter.api;
