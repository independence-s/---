package cn.edu.nuist.canteen.account;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

class ActiveAccountFilter extends OncePerRequestFilter {

    private final AccountMapper accounts;

    ActiveAccountFilter(AccountMapper accounts) {
        this.accounts = accounts;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath();
        return path.equals("/api/auth/csrf") || path.equals("/api/auth/login") || path.equals("/api/auth/logout")
                || path.equals("/api/health") || path.equals("/api/catalog/canteens")
                || path.startsWith("/api/catalog/canteens/") || path.startsWith("/api/catalog/stalls/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof CanteenPrincipal principal
                && !accounts.hasActiveSession(principal.accountId(), principal.sessionVersion())) {
            var session = request.getSession(false);
            if (session != null) {
                try {
                    session.invalidate();
                } catch (IllegalStateException alreadyInvalidated) {
                    // A concurrent request already invalidated this session.
                }
            }
            SecurityContextHolder.clearContext();
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        chain.doFilter(request, response);
    }
}
