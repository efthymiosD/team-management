package com.decoupledx.teammanagement.team.adapter.web;

import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.adapter.config.MemberImportProperties;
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

/**
 * The batch player import's request byte bound (FEAT-003): enforced as a
 * FILTER because the content length is only honest BEFORE the JSON body is
 * bound — an oversized payload must be rejected before any parsing or write.
 * A chunked body of unknown length falls through to the domain's
 * roster-size rule.
 */
@Component
@RequiredArgsConstructor
class MemberImportByteLimitFilter extends OncePerRequestFilter {

    private final MemberImportProperties limits;
    private final ObjectMapper json;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().matches("/api/teams/[0-9a-fA-F-]{36}/members/import");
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
