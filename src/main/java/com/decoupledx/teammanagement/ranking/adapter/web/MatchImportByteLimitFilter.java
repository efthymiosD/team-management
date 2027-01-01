package com.decoupledx.teammanagement.ranking.adapter.web;

import com.decoupledx.teammanagement.ranking.adapter.config.MatchImportProperties;
import com.decoupledx.teammanagement.shared.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

/// The batch match import's request byte bound (FEAT-003): enforced as a
/// FILTER because the content length is only honest BEFORE the JSON body is
/// bound — an oversized payload must be rejected before any parsing or write.
/// A chunked body of unknown length falls through to the domain's game-count
/// rule.
@Component
@RequiredArgsConstructor
class MatchImportByteLimitFilter extends OncePerRequestFilter {

    private final MatchImportProperties limits;
    private final ObjectMapper json;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().matches("/api/teams/[0-9a-fA-F-]{36}/matches/import");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        long bytes = request.getContentLengthLong();
        if (bytes >= 0 && bytes > limits.maxBytes()) {
            ProblemDetail problem = ProblemDetail.forStatus(ErrorCode.IMPORT_BATCH_TOO_LARGE.httpStatus());
            problem.setTitle(ErrorCode.IMPORT_BATCH_TOO_LARGE.name());
            problem.setDetail("The import payload exceeds the configured byte limit");
            problem.setProperty("instance", request.getRequestURI());
            response.setStatus(problem.getStatus());
            response.setContentType("application/problem+json");
            response.getWriter().write(json.writeValueAsString(problem));
            return;
        }
        chain.doFilter(request, response);
    }
}
