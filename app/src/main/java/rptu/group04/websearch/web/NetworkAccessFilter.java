package rptu.group04.websearch.web;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class NetworkAccessFilter implements Filter {
    private final List<String> allowedIpPrefixes = new ArrayList<>();

    @Override
    public void init(FilterConfig filterConfig) throws ServletException {
        // read allowed ips from web.xml
        String allowedIpsParam = filterConfig.getInitParameter("allowedIPs");

        if (allowedIpsParam != null && !allowedIpsParam.isBlank()) {
            String[] ips = allowedIpsParam.split(",");
            for (String ip : ips) {
                allowedIpPrefixes.add(ip.trim());
            }
        }

        // Additional: always allow localhost
        // IPv4
        if (!allowedIpPrefixes.contains("127.0.0.1")) allowedIpPrefixes.add("127.0.0.1");
        // IPv6
        if (!allowedIpPrefixes.contains("0:0:0:0:0:0:0:1")) allowedIpPrefixes.add("0:0:0:0:0:0:0:1");

        System.out.println("[NetworkAccessFilter] Initialized. Allowed IP Addresses: " + allowedIpPrefixes);
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain) throws ServletException, IOException {
        if (!(request instanceof HttpServletRequest req) || !(response instanceof HttpServletResponse res)) {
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

        // check if ip is allowed
        boolean isAllowed = false;
        for (String prefix : allowedIpPrefixes) {
            if (clientIp.startsWith(prefix)) {
                isAllowed = true;
                break;
            }
        }

        if (!isAllowed) {
            System.out.println("[NetworkAccessFilter] IP address " + clientIp + " is not allowed");
            res.sendError(HttpServletResponse.SC_FORBIDDEN,
                    "Access Denied. This search engine is only accessible from within the university network.");
            return;
        }

        chain.doFilter(request, response);
    }
}
