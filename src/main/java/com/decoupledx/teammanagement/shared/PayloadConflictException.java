package com.decoupledx.teammanagement.shared;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.error.ErrorCode;
import java.util.Map;

/// A business conflict that carries a STRUCTURED duplicates payload (FEAT-003
/// decisions D9/D12 — the interactive phone/kick-off resolution): the REST
/// layer renders the payload on the 409 ProblemDetail, the web UI renders it
/// as the warning that the admin confirms. Logic-free transport only.
public class PayloadConflictException extends BusinessException {

    private final Map<String, Object> payload;

    public PayloadConflictException(ErrorCode errorCode, Map<String, Object> payload) {
        super(errorCode);
        this.payload = Map.copyOf(payload);
    }

    /// The conflict details (e.g. `phoneConflicts` / `kickOffConflicts`),
    /// opaque to the transport — each surface knows its own shape.
    public Map<String, Object> payload() {
        return payload;
    }
}
