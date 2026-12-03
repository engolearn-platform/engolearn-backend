package fit.iuh.engolearn.user.infra.security;

import fit.iuh.engolearn.shared.enums.UserRole;
import fit.iuh.engolearn.shared.security.impl.AuthenticatedUserPrincipal;
import fit.iuh.engolearn.shared.security.impl.JwtTokenService;
import fit.iuh.engolearn.user.model.RefreshSession;
import fit.iuh.engolearn.user.model.User;
import fit.iuh.engolearn.user.repository.RefreshSessionRepository;
import fit.iuh.engolearn.user.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@RequiredArgsConstructor
public class AccessCookieAuthFilter extends OncePerRequestFilter {
    private final JwtTokenService tokens;
    private final UserRepository users;
    private final RefreshSessionRepository sessions;
    private final SecurityContextRepository securityContextRepository;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() == null && request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if (!"ACCESS_TOKEN".equals(cookie.getName())) continue;
                JwtTokenService.Claims claims;
                try {
                    claims = tokens.verify(cookie.getValue(), "access");
                } catch (IllegalArgumentException invalidToken) {
                    break;
                }
                try {
                    RefreshSession session =
                            sessions.findBySessionId(claims.sessionId()).orElse(null);
                    User user = users.findById(claims.accountId()).orElse(null);
                    if (session != null
                            && user != null
                            && !session.isRevoked()
                            && session.getExpiresAt() != null
                            && session.getExpiresAt().isAfter(Instant.now())
                            && claims.accountId().equals(session.getAccountId())
                            && user.active()
                            && session.getAccountSessionEpoch() == user.getSessionEpoch()) {
                        UserRole role = user.getRole() == null ? UserRole.USER : user.getRole();
                        var principal = new AuthenticatedUserPrincipal(
                                user.getId(), user.getEmail(), role, session.getSessionId(), user.getSessionEpoch());
                        SecurityContext context = SecurityContextHolder.createEmptyContext();
                        context.setAuthentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
                        SecurityContextHolder.setContext(context);
                        securityContextRepository.saveContext(context, request, response);
                    }
                } catch (DataAccessException unavailable) {
                    response.sendError(
                            HttpServletResponse.SC_SERVICE_UNAVAILABLE, "Authentication service unavailable");
                    return;
                }
                break;
            }
        }
        chain.doFilter(request, response);
    }
}
