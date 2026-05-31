package rptu.group04.websearch.web;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

public class RateLimitFilter implements Filter {
    // Global limit vars
    private static final int MAX_GLOBAL_QPS = 10;
    private final Queue<Long> globalRequestTimestamps = new ConcurrentLinkedQueue<>();

    // Per IP limit vars
    private static final long MIN_IP_DELAY_MS = 1000; // 1 sec
    private final Map<String, Long> ipNextAllowedTime = new ConcurrentHashMap<>();

    @Override
    public void init(FilterConfig filterConfig) throws ServletException {
        System.out.println("[RateLimitFilter] Initialized.");
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain) throws ServletException, IOException {
        if (!(request instanceof HttpServletRequest) || !(response instanceof HttpServletResponse)) {
            chain.doFilter(request, response);
            return;
        }

        HttpServletRequest req = (HttpServletRequest) request;
        HttpServletResponse res = (HttpServletResponse) response;

        // allow admin redirects
        String path = req.getRequestURI();
        if (path.contains("/admin")) {
            chain.doFilter(request, response);
            return;
        }

        // get ip address
        String clientIp = req.getRemoteAddr();

        // check for real ip in the header if proxy etc. used
        String forwardedFor = req.getHeader("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            clientIp = forwardedFor;
        }

        long now = System.currentTimeMillis();

        // check per-ip limit
        if (isIpBlocked(clientIp, now)) {
            res.setStatus(429); // = TOO MANY REQUESTS
            res.getWriter().write("Rate Limit Exceeded: Please wait 1 second.");
            return;
        }

        // check global limit
        if (isGlobalLimitExceeded(now)) {
            res.setStatus(503); // = Service Unavailable
            res.getWriter().write("Server Busy: Global Limit Exceeded. Please try again later.");
            return;
        }

        // checks over - ok to go
        // Update status of ip, next request allowed in +MIN_IP_DELAY_MS
        ipNextAllowedTime.put(clientIp, now + MIN_IP_DELAY_MS);

        // Update global status, add current timestamp
        globalRequestTimestamps.add(now);

        // cleanup storage if ip map too larg
        if (ipNextAllowedTime.size() > 10000) {
            ipNextAllowedTime.clear();
            System.out.println("[RateLimitFilter] Cleared IP-Cache.");
        }

        chain.doFilter(request, response);
    }

    private boolean isIpBlocked(String ip, long now) {
        Long nextAllowed = ipNextAllowedTime.get(ip);
        return nextAllowed != null && now < nextAllowed;
    }

    private synchronized boolean isGlobalLimitExceeded(long now) {
        // remove all timestamps older than 1 sec
        while (!globalRequestTimestamps.isEmpty()) {
            Long timestamp = globalRequestTimestamps.peek();
            if (now - timestamp > 1000) { // 1 second
                globalRequestTimestamps.poll();
            } else {
                break;
            }
        }

        // check the length of the queue
        // if < MAX_GLOBAL_QPS, we can proceed
        // -> if >= MAX_GLOBAL_QPS, limit is exceeded
        return globalRequestTimestamps.size() >= MAX_GLOBAL_QPS;
    }
}
