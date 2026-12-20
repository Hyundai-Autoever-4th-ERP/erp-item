package erp.item.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
final class RequestTraceFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(RequestTraceFilter.class);
    private static final String HEADER = "X-Request-Id";
    private static final Pattern REQUEST_ID = Pattern.compile("[0-9a-f]{32}");

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long start = System.nanoTime();
        String id = requestId(request);
        response.setHeader(HEADER, id);
        try (var ignored = MDC.putCloseable("requestId", id)) {
            boolean completed = false;
            try {
                chain.doFilter(request, response);
                completed = true;
            } finally {
                // 실제 경로와 쿼리에는 품번과 검색어가 들어가므로 매핑 패턴만 남긴다.
                long end = System.nanoTime();
                Object route = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
                log.info("requestId={} method={} route={} status={} durationMs={}{}", id, request.getMethod(),
                        route == null ? "-" : route, completed ? response.getStatus() : 500,
                        TimeUnit.NANOSECONDS.toMillis(end - start), ItemListTiming.phases(request, start, end));
            }
        }
    }

    private String requestId(HttpServletRequest request) {
        var headers = request.getHeaders(HEADER);
        if (headers.hasMoreElements()) {
            String value = headers.nextElement();
            if (!headers.hasMoreElements() && REQUEST_ID.matcher(value).matches()) {
                return value;
            }
        }
        return UUID.randomUUID().toString().replace("-", "");
    }
}
