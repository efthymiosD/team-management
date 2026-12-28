package com.decoupledx.teammanagement.matchsides.domain.port;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProposalRepository {

    Optional<ProposalStateDataValue> find(UUID teamId, UUID matchId);

    ProposalGenerationDataValue generation(ProposalStateDataValue state);

    List<ProposalStrengthDataValue> strengths(ProposalStateDataValue state);

    ProposalHistoryDataValue history(UUID teamId, List<UUID> profileIds);

    boolean insert(ProposalStateDataValue state);

    boolean update(ProposalStateDataValue state, long expectedVersion);

    void insertGeneration(UUID proposalId, ProposalGenerationDataValue generation, List<ProposalStrengthDataValue> strengths);

    void replaceLineup(ProposalStateDataValue state, List<ProposalStrengthDataValue> strengths);

    void insertHistory(ProposalStateDataValue state, List<ProposalStrengthDataValue> strengths);
}
