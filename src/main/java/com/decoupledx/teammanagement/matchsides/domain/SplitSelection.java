package com.decoupledx.teammanagement.matchsides.domain;

import com.decoupledx.teammanagement.matchsides.domain.port.ProposalLineupDataValue;

record SplitSelection<T>(ProposalLineupDataValue lineup, T score) {}
