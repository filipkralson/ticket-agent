package ticketagent.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * The proxy checks permissions by path, so the application must read the path the same way. Paths such as
 * {@code /api/tickets/..;/operator/tickets} are read differently by every server. Spring rejects them on
 * its own today, this is a safeguard independent of its settings. Internal addresses for evaluations are never let
 * through the proxy.
 */
@Component
class PathGuard extends OncePerRequestFilter {
    private static final Pattern PLAIN = Pattern.compile("(/[A-Za-z0-9_-]+)*/?");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI(); // as it arrived, without decoding
        boolean throughProxy = request.getHeader("X-Forwarded-For") != null;
        if (!PLAIN.matcher(path).matches() || (path.startsWith("/internal") && throughProxy)) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        chain.doFilter(request, response);
    }
}
