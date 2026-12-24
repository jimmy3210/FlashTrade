package com.tradex.flashtrade.security;

import com.tradex.flashtrade.service.TokenBlacklistService;
import com.tradex.flashtrade.security.AdminUserDetailsService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider jwtTokenProvider;
    private final UserDetailsServiceImpl userDetailsService;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AdminUserDetailsService adminUserDetailsService;
    private final TokenBlacklistService tokenBlacklistService;

    public JwtAuthenticationFilter(JwtTokenProvider jwtTokenProvider,
                                    UserDetailsServiceImpl userDetailsService,
                                    TokenBlacklistService tokenBlacklistService) {
        this.jwtTokenProvider      = jwtTokenProvider;
        this.userDetailsService    = userDetailsService;
        this.tokenBlacklistService = tokenBlacklistService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                     HttpServletResponse response,
                                     FilterChain filterChain) throws ServletException, IOException {
        String token = extractToken(request);

        if (StringUtils.hasText(token)
                && jwtTokenProvider.validateToken(token)
                && !tokenBlacklistService.isBlacklisted(token)) {

            String username = jwtTokenProvider.getUsernameFromToken(token);
            String audience = jwtTokenProvider.getAudience(token);
            String tokenType = jwtTokenProvider.getTokenType(token);
            String requestPath = request.getRequestURI();
            boolean webRequest = requestPath.startsWith("/api/v1/auth/web")
                    || "/api/v1/auth/me".equals(requestPath)
                    || requestPath.startsWith("/api/v1/admin")
                    || requestPath.startsWith("/admin")
                    || requestPath.startsWith("/users")
                    || requestPath.startsWith("/positions");

            if (!"access".equals(tokenType)
                    || (webRequest && !JwtTokenProvider.ADMIN_AUDIENCE.equals(audience))
                    || (!webRequest && !JwtTokenProvider.TRADER_AUDIENCE.equals(audience))) {
                filterChain.doFilter(request, response);
                return;
            }

            if (JwtTokenProvider.ADMIN_AUDIENCE.equals(audience)
                    && adminUserDetailsService == null) {
                filterChain.doFilter(request, response);
                return;
            }
            UserDetails userDetails = JwtTokenProvider.ADMIN_AUDIENCE.equals(audience)
                    ? adminUserDetailsService.loadUserByUsername(username)
                    : userDetailsService.loadUserByUsername(username);

            if (!(userDetails instanceof JwtUserDetails jwtUserDetails)
                    || jwtTokenProvider.getAuthVersion(token) == jwtUserDetails.getAuthVersion()) {
                UsernamePasswordAuthenticationToken authentication =
                        new UsernamePasswordAuthenticationToken(
                                userDetails, null, userDetails.getAuthorities());
                authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                SecurityContextHolder.getContext().setAuthentication(authentication);
            }
        }

        filterChain.doFilter(request, response);
    }

    private String extractToken(HttpServletRequest request) {
        String bearer = request.getHeader("Authorization");
        if (StringUtils.hasText(bearer) && bearer.startsWith("Bearer ")) {
            return bearer.substring(7);
        }
        return null;
    }
}
