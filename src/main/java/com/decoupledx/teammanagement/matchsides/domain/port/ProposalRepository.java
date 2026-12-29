package com.decoupledx.teammanagement.matchsides.domain.port;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProposalRepository {

    Optional<ProposalStateDataValue> find(UUID teamId, UUID matchId);

    boolean lock(UUID teamId, UUID matchId, boolean write);

    Optional<ProposalInputsDataValue> inputs(UUID matchId);

    void insertInputs(ProposalInputsDataValue inputs);

    Optional<ShadowObservationDataValue> shadowObservation(UUID teamId, UUID matchId);

    void insertShadowObservation(UUID teamId, UUID matchId, ShadowObservationDataValue observation);

    ProposalGenerationDataValue generation(ProposalStateDataValue state);

    List<ProposalStrengthDataValue> strengths(ProposalStateDataValue state);

    boolean insert(ProposalStateDataValue state);

    boolean update(ProposalStateDataValue state, long expectedVersion);

    void insertGeneration(UUID proposalId, ProposalGenerationDataValue generation, List<ProposalStrengthDataValue> strengths);

    void deleteGeneration(UUID proposalId, int generation);

    void replaceLineup(ProposalStateDataValue state, List<ProposalStrengthDataValue> strengths);

}
