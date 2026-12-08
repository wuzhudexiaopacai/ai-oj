package com.github.wuzhudexiaopacai.oj.common.web.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.wuzhudexiaopacai.oj.common.core.constant.CommonConstants;
import com.github.wuzhudexiaopacai.oj.common.core.constant.RedisKeys;
import com.github.wuzhudexiaopacai.oj.common.core.dto.LoginUser;
import com.github.wuzhudexiaopacai.oj.common.core.util.JwtUtils;
import com.github.wuzhudexiaopacai.oj.common.web.config.SecurityProperties;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JwtAuthenticationFilterTest {

    @Mock
    private JwtUtils jwtUtils;
    @Mock
    private StringRedisTemplate stringRedisTemplate;

    private JwtAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        SecurityProperties properties = new SecurityProperties();
        properties.setWhiteList(List.of("/api/problem/**", "/api/contest/**", "/api/auth/login"));
        filter = new JwtAuthenticationFilter(jwtUtils, stringRedisTemplate, properties, new ObjectMapper());
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void protectedRequestWithoutTokenShouldReturn401() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/user/me");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("\"code\":401"));
        assertNull(chain.getRequest());
    }

    @Test
    void publicRequestShouldIgnoreForgedIdentityHeaders() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/problem/1");
        request.addHeader(CommonConstants.HEADER_USER_ID, "1");
        request.addHeader(CommonConstants.HEADER_AUTHORITIES, "problem:manage");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertNotNull(chain.getRequest());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void validTokenShouldBuildSecurityContextFromJwtOnly() throws Exception {
        when(jwtUtils.parseToken("token")).thenReturn(LoginUser.builder()
                .id(9L).username("bob").nickname("bob").authorities(List.of("user")).tokenId("jti").build());
        when(stringRedisTemplate.hasKey(RedisKeys.TOKEN_BLACKLIST + "jti")).thenReturn(false);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/contest/1");
        request.addHeader(CommonConstants.TOKEN_HEADER, CommonConstants.TOKEN_PREFIX + "token");
        request.addHeader(CommonConstants.HEADER_USER_ID, "1");
        request.addHeader(CommonConstants.HEADER_AUTHORITIES, "contest:manage");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        LoginUser principal = (LoginUser) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        assertEquals(9L, principal.getId());
        assertEquals(List.of("user"), principal.getAuthorities());
        assertEquals(1, SecurityContextHolder.getContext().getAuthentication().getAuthorities().size());
        assertNotNull(chain.getRequest());
    }

    @Test
    void invalidTokenOnPublicPathShouldContinueAsAnonymous() throws Exception {
        when(jwtUtils.parseToken("bad")).thenThrow(new JwtException("bad"));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/problem/1");
        request.addHeader(CommonConstants.TOKEN_HEADER, CommonConstants.TOKEN_PREFIX + "bad");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertNotNull(chain.getRequest());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void blacklistedTokenShouldReturn401() throws Exception {
        when(jwtUtils.parseToken("token")).thenReturn(LoginUser.builder()
                .id(9L).authorities(List.of("user")).tokenId("jti").build());
        when(stringRedisTemplate.hasKey(RedisKeys.TOKEN_BLACKLIST + "jti")).thenReturn(true);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/user/me");
        request.addHeader(CommonConstants.TOKEN_HEADER, CommonConstants.TOKEN_PREFIX + "token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("令牌已注销"));
        assertNull(chain.getRequest());
    }
}
