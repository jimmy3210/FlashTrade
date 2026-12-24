package com.tradex.flashtrade.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradex.flashtrade.config.SecurityConfig;
import com.tradex.flashtrade.config.ApiJsonConfig;
import com.tradex.flashtrade.entity.Role;
import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.entity.AdminUser;
import com.tradex.flashtrade.exception.GlobalExceptionHandler;
import com.tradex.flashtrade.repository.UserRepository;
import com.tradex.flashtrade.repository.AdminUserRepository;
import com.tradex.flashtrade.security.ClientIpResolver;
import com.tradex.flashtrade.security.JwtAuthenticationFilter;
import com.tradex.flashtrade.security.JwtTokenProvider;
import com.tradex.flashtrade.security.UserDetailsServiceImpl;
import com.tradex.flashtrade.service.AuthService;
import com.tradex.flashtrade.service.LoginRateLimiterService;
import com.tradex.flashtrade.service.TokenBlacklistService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import jakarta.servlet.http.Cookie;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import com.tradex.flashtrade.security.AdminUserDetailsService;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthController.class)
@Import({
        GlobalExceptionHandler.class,
        ApiJsonConfig.class,
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        UserDetailsServiceImpl.class,
        AdminUserDetailsService.class,
        AuthService.class,
        TokenBlacklistService.class,
        AuthSessionIntegrationTest.JwtTokenProviderTestConfiguration.class
})
@TestPropertySource(properties = {
        "spring.cloud.config.enabled=false",
        "app.jwt.secret=flashtrade-auth-integration-test-secret-32-bytes",
        "app.jwt.expiration-ms=3600000",
        "app.jwt.refresh-expiration-ms=604800000",
        "app.security.web-auth.refresh-cookie-secure=true"
})
class AuthSessionIntegrationTest {

    private static final String LOGIN_PATH = "/api/v1/auth/login";
    private static final String REFRESH_PATH = "/api/v1/auth/refresh";
    private static final String LOGOUT_PATH = "/api/v1/auth/logout";
    private static final String CHANGE_PASSWORD_PATH = "/api/v1/auth/change-password";
    private static final String PROFILE_PATH = "/api/v1/auth/profile";
    private static final String WEB_CSRF_PATH = "/api/v1/auth/web/csrf";
    private static final String WEB_LOGIN_PATH = "/api/v1/auth/web/login";
    private static final String WEB_REFRESH_PATH = "/api/v1/auth/web/refresh";
    private static final String WEB_LOGOUT_PATH = "/api/v1/auth/web/logout";
    private static final String REFRESH_COOKIE = "FLASH_TRADE_WEB_REFRESH";
    private static final String CSRF_COOKIE = "XSRF-TOKEN";
    private static final String USERNAME = "session-test-user";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    @Qualifier("apiObjectMapper")
    private ObjectMapper objectMapper;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private TokenBlacklistService tokenBlacklistService;

    @Value("${app.jwt.secret}")
    private String jwtSecret;

    @MockitoBean
    private AuthenticationManager authenticationManager;

    @MockitoBean
    private ClientIpResolver clientIpResolver;

    @MockitoBean
    private LoginRateLimiterService loginRateLimiter;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private AdminUserRepository adminUserRepository;

    @MockitoBean
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private RedisTemplate<String, String> redisTemplate;

    @MockitoBean
    private ValueOperations<String, String> valueOperations;

    private final Set<String> redisKeys = ConcurrentHashMap.newKeySet();
    private User testUser;

    @BeforeEach
    void setUp() {
        redisKeys.clear();

        testUser = new User();
        testUser.setId(100L);
        testUser.setUserId(USERNAME);
        testUser.setUsername(USERNAME);
        testUser.setPasswordHash("test-password-hash");
        testUser.setRole(Role.ROLE_TRADER);
        testUser.setEnabled(true);
        when(userRepository.findByUserId(USERNAME)).thenReturn(Optional.of(testUser));

        AdminUser admin = new AdminUser();
        admin.setId(200L);
        admin.setUsername(USERNAME);
        admin.setPasswordHash("test-admin-password-hash");
        admin.setRole(Role.ROLE_ADMIN);
        admin.setEnabled(true);
        when(adminUserRepository.findByUsername(USERNAME)).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches("test-password", "test-password-hash")).thenReturn(true);
        when(passwordEncoder.matches("test-password", "test-admin-password-hash")).thenReturn(true);

        when(authenticationManager.authenticate(any()))
                .thenReturn(new UsernamePasswordAuthenticationToken(
                        USERNAME,
                        null,
                        List.of(new SimpleGrantedAuthority(Role.ROLE_TRADER.name()))));
        when(clientIpResolver.resolve(any(HttpServletRequest.class))).thenReturn("192.0.2.10");

        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(), eq("1"), anyLong(), eq(TimeUnit.SECONDS)))
                .thenReturn(Boolean.TRUE);
        when(redisTemplate.hasKey(anyString()))
                .thenAnswer(invocation -> redisKeys.contains(invocation.getArgument(0)));
        when(redisTemplate.delete(anyString())).thenAnswer(invocation -> {
            redisKeys.remove(invocation.getArgument(0));
            return Boolean.TRUE;
        });
        doAnswer(invocation -> {
            redisKeys.add(invocation.getArgument(0));
            return null;
        }).when(valueOperations).set(
                anyString(), eq("1"), anyLong(), eq(TimeUnit.MILLISECONDS));
    }

    @Test
    void loginRefreshRejectsOldRefreshTokenAndLogoutRevokesSession() throws Exception {
        mockMvc.perform(post(LOGOUT_PATH))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        MvcResult loginResult = mockMvc.perform(post(LOGIN_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"user_id":"session-test-user","password":"test-password"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andReturn();

        String accessToken = tokenFrom(loginResult, "accessToken");
        String refreshToken = tokenFrom(loginResult, "refreshToken");
        assertThat(jwtTokenProvider.validateToken(accessToken)).isTrue();
        assertThat(jwtTokenProvider.validateToken(refreshToken)).isTrue();
        assertThat(jwtTokenProvider.getUsernameFromToken(refreshToken)).isEqualTo(USERNAME);
        assertThat(jwtTokenProvider.getAudience(refreshToken))
                .isEqualTo(JwtTokenProvider.TRADER_AUDIENCE);
        assertThat(jwtTokenProvider.getTokenType(refreshToken)).isEqualTo("refresh");

        MvcResult refreshResult = mockMvc.perform(post(REFRESH_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                java.util.Map.of("refreshToken", refreshToken))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andReturn();

        String rotatedAccessToken = tokenFrom(refreshResult, "accessToken");
        String rotatedRefreshToken = tokenFrom(refreshResult, "refreshToken");
        assertThat(rotatedAccessToken).isNotEqualTo(accessToken);
        assertThat(rotatedRefreshToken).isNotEqualTo(refreshToken);
        assertThat(tokenBlacklistService.isBlacklisted(refreshToken)).isTrue();

        mockMvc.perform(post(REFRESH_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                java.util.Map.of("refreshToken", refreshToken))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("TOKEN_INVALID"));

        mockMvc.perform(post(LOGOUT_PATH)
                        .header("Authorization", "Bearer " + rotatedAccessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                java.util.Map.of("refreshToken", rotatedRefreshToken))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"));

        assertThat(tokenBlacklistService.isBlacklisted(rotatedAccessToken)).isTrue();
        assertThat(tokenBlacklistService.isBlacklisted(rotatedRefreshToken)).isTrue();
        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + rotatedAccessToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void refreshRejectsExpiredRefreshToken() throws Exception {
        String expiredRefreshToken = Jwts.builder()
                .subject(USERNAME)
                .issuedAt(new Date(System.currentTimeMillis() - 10_000))
                .expiration(new Date(System.currentTimeMillis() - 1_000))
                .signWith(Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8)))
                .compact();

        mockMvc.perform(post(REFRESH_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                java.util.Map.of("refreshToken", expiredRefreshToken))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_EXPIRED"));
    }

    @Test
    void passwordChangeRequiresAuthenticationAndInvalidatesPreviousSessions() throws Exception {
        mockMvc.perform(post(CHANGE_PASSWORD_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"current_password":"test-password","new_password":"new-password"}
                                """))
                .andExpect(status().isUnauthorized());

        when(userRepository.findByUserIdForUpdate(USERNAME)).thenReturn(Optional.of(testUser));
        when(passwordEncoder.matches("New-password1!", "test-password-hash")).thenReturn(false);
        when(passwordEncoder.encode("New-password1!")).thenReturn("updated-password-hash");

        String oldAccessToken = jwtTokenProvider.generateAccessToken(
                USERNAME, JwtTokenProvider.TRADER_AUDIENCE, 0);
        String oldRefreshToken = jwtTokenProvider.generateRefreshToken(
                USERNAME, JwtTokenProvider.TRADER_AUDIENCE, 0);
        MvcResult changeResult = mockMvc.perform(post(CHANGE_PASSWORD_PATH)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + oldAccessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"current_password":"test-password","new_password":"New-password1!"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andReturn();

        String newAccessToken = tokenFrom(changeResult, "accessToken");
        String newRefreshToken = tokenFrom(changeResult, "refreshToken");
        assertThat(testUser.getPasswordHash()).isEqualTo("updated-password-hash");
        assertThat(testUser.getAuthVersion()).isEqualTo(1);
        assertThat(jwtTokenProvider.getAuthVersion(newAccessToken)).isEqualTo(1);
        assertThat(jwtTokenProvider.getAuthVersion(newRefreshToken)).isEqualTo(1);

        mockMvc.perform(post(LOGOUT_PATH)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + oldAccessToken))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(REFRESH_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                java.util.Map.of("refreshToken", oldRefreshToken))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
        mockMvc.perform(post(LOGOUT_PATH)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + newAccessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                java.util.Map.of("refreshToken", newRefreshToken))))
                .andExpect(status().isOk());
    }

    @Test
    void traderCanUpdateDisplayNameWithoutChangingLoginId() throws Exception {
        when(userRepository.findById(100L)).thenReturn(Optional.of(testUser));
        String accessToken = jwtTokenProvider.generateAccessToken(
                USERNAME, JwtTokenProvider.TRADER_AUDIENCE, 0);

        mockMvc.perform(get(PROFILE_PATH)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user_id").value(USERNAME))
                .andExpect(jsonPath("$.data.user_name").value(USERNAME));

        mockMvc.perform(patch(PROFILE_PATH)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"user_name\":\"Trader Display\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user_id").value(USERNAME))
                .andExpect(jsonPath("$.data.user_name").value("Trader Display"));

        assertThat(testUser.getUserId()).isEqualTo(USERNAME);
        assertThat(testUser.getUsername()).isEqualTo("Trader Display");
    }

    @Test
    void webSessionUsesHttpOnlyRefreshCookieAndRequiresCsrf() throws Exception {
        MvcResult csrfResult = mockMvc.perform(get(WEB_CSRF_PATH))
                .andExpect(status().isOk())
                .andReturn();
        Cookie csrfResponseCookie = csrfResult.getResponse().getCookie(CSRF_COOKIE);
        assertThat(csrfResponseCookie).isNotNull();
        assertThat(csrfResponseCookie.getSecure()).isTrue();
        assertThat(csrfResponseCookie.getAttribute("SameSite")).isEqualTo("Strict");
        String csrfToken = cookieValue(csrfResult, CSRF_COOKIE);
        Cookie csrfCookie = new Cookie(CSRF_COOKIE, csrfToken);

        mockMvc.perform(post(WEB_LOGIN_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"user_name":"session-test-user","password":"test-password"}
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(post(WEB_LOGIN_PATH)
                        .cookie(csrfCookie)
                        .header("X-XSRF-TOKEN", csrfToken + "-invalid")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"user_name":"session-test-user","password":"test-password"}
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(post(WEB_REFRESH_PATH)
                        .cookie(csrfCookie)
                        .header("X-XSRF-TOKEN", csrfToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_EXPIRED"));

        MvcResult loginResult = mockMvc.perform(post(WEB_LOGIN_PATH)
                        .cookie(csrfCookie)
                        .header("X-XSRF-TOKEN", csrfToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"user_name":"session-test-user","password":"test-password"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.refresh_token").doesNotExist())
                .andReturn();

        String accessToken = tokenFrom(loginResult, "accessToken");
        String refreshToken = cookieValue(loginResult, REFRESH_COOKIE);
        assertThat(jwtTokenProvider.getAudience(refreshToken))
                .isEqualTo(JwtTokenProvider.ADMIN_AUDIENCE);
        assertThat(jwtTokenProvider.getTokenType(refreshToken)).isEqualTo("refresh");
        String refreshSetCookie = setCookieHeader(loginResult, REFRESH_COOKIE);
        assertThat(jwtTokenProvider.validateToken(refreshToken)).isTrue();
        assertThat(refreshSetCookie)
                .contains("Secure", "HttpOnly", "SameSite=Strict", "Path=/api/v1/auth/web");

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk());

        MvcResult authenticatedCsrfResult = mockMvc.perform(get(WEB_CSRF_PATH))
                .andExpect(status().isOk())
                .andReturn();
        csrfToken = cookieValue(authenticatedCsrfResult, CSRF_COOKIE);
        csrfCookie = new Cookie(CSRF_COOKIE, csrfToken);

        MvcResult refreshResult = mockMvc.perform(post(WEB_REFRESH_PATH)
                        .cookie(csrfCookie, new Cookie(REFRESH_COOKIE, refreshToken))
                        .header("X-XSRF-TOKEN", csrfToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.refresh_token").doesNotExist())
                .andReturn();

        String rotatedAccessToken = tokenFrom(refreshResult, "accessToken");
        String rotatedRefreshToken = cookieValue(refreshResult, REFRESH_COOKIE);
        assertThat(rotatedRefreshToken).isNotEqualTo(refreshToken);
        assertThat(tokenBlacklistService.isBlacklisted(refreshToken)).isTrue();

        mockMvc.perform(post(WEB_REFRESH_PATH)
                        .cookie(csrfCookie, new Cookie(REFRESH_COOKIE, refreshToken))
                        .header("X-XSRF-TOKEN", csrfToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("TOKEN_INVALID"));

        MvcResult logoutResult = mockMvc.perform(post(WEB_LOGOUT_PATH)
                        .cookie(csrfCookie, new Cookie(REFRESH_COOKIE, rotatedRefreshToken))
                        .header("X-XSRF-TOKEN", csrfToken)
                        .header("Authorization", "Bearer " + rotatedAccessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andReturn();

        assertThat(tokenBlacklistService.isBlacklisted(rotatedAccessToken)).isTrue();
        assertThat(tokenBlacklistService.isBlacklisted(rotatedRefreshToken)).isTrue();
        assertThat(setCookieHeader(logoutResult, REFRESH_COOKIE)).contains("Max-Age=0");
    }

    private String tokenFrom(MvcResult result, String tokenName) throws Exception {
        JsonNode response = objectMapper.readTree(result.getResponse().getContentAsString());
        return response.path("data").path(ApiJsonConfig.toApiFieldName(tokenName)).asText();
    }

    private String cookieValue(MvcResult result, String cookieName) {
        String cookie = setCookieHeader(result, cookieName);
        return cookie.substring(cookieName.length() + 1, cookie.indexOf(';') < 0
                ? cookie.length()
                : cookie.indexOf(';'));
    }

    private String setCookieHeader(MvcResult result, String cookieName) {
        return result.getResponse().getHeaders(HttpHeaders.SET_COOKIE).stream()
                .filter(cookie -> cookie.startsWith(cookieName + "="))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing Set-Cookie for " + cookieName));
    }

    @TestConfiguration
    static class JwtTokenProviderTestConfiguration {

        @Bean
        TestJwtTokenProvider jwtTokenProvider(
                @Value("${app.jwt.secret}") String jwtSecret,
                @Value("${app.jwt.expiration-ms}") long jwtExpirationMs,
                @Value("${app.jwt.refresh-expiration-ms}") long refreshExpirationMs) {
            return new TestJwtTokenProvider(jwtSecret, jwtExpirationMs, refreshExpirationMs);
        }
    }

    private static class TestJwtTokenProvider extends JwtTokenProvider {

        TestJwtTokenProvider(
                String jwtSecret,
                long jwtExpirationMs,
                long refreshExpirationMs) {
            ReflectionTestUtils.setField(this, "jwtSecret", jwtSecret);
            ReflectionTestUtils.setField(this, "jwtExpirationMs", jwtExpirationMs);
            ReflectionTestUtils.setField(this, "refreshExpirationMs", refreshExpirationMs);
        }
    }
}
