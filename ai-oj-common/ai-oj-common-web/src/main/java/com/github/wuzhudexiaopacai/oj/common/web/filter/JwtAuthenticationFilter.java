package com.github.wuzhudexiaopacai.oj.common.web.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.wuzhudexiaopacai.oj.common.core.constant.CommonConstants;
import com.github.wuzhudexiaopacai.oj.common.core.constant.RedisKeys;
import com.github.wuzhudexiaopacai.oj.common.core.dto.LoginUser;
import com.github.wuzhudexiaopacai.oj.common.core.result.Result;
import com.github.wuzhudexiaopacai.oj.common.core.result.ResultCode;
import com.github.wuzhudexiaopacai.oj.common.core.util.JwtUtils;
import com.github.wuzhudexiaopacai.oj.common.web.config.SecurityProperties;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 单体 JWT 认证过滤器。身份只来源于经过验签的 Token，不采信外部身份请求头。
 */
@Slf4j
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtUtils jwtUtils;
    private final StringRedisTemplate stringRedisTemplate;
    private final SecurityProperties securityProperties;
    private final ObjectMapper objectMapper;
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        boolean white = isWhite(path);
        String token = resolveToken(request);
        if (!StringUtils.hasText(token)) {
            if (white) {
                filterChain.doFilter(request, response);
            } else {
                unauthorized(response, "未携带认证令牌");
            }
            return;
        }

        LoginUser loginUser;
        try {
            loginUser = jwtUtils.parseToken(token);
            if (loginUser.getId() == null || !StringUtils.hasText(loginUser.getTokenId())) {
                throw new IllegalArgumentException("Token 缺少用户或会话标识");
            }
        } catch (JwtException | IllegalArgumentException e) {
            log.warn("Token 解析失败: {}", e.getMessage());
            if (white) {
                filterChain.doFilter(request, response);
            } else {
                unauthorized(response, "令牌无效或已过期");
            }
            return;
        }

        if (Boolean.TRUE.equals(stringRedisTemplate.hasKey(RedisKeys.TOKEN_BLACKLIST + loginUser.getTokenId()))) {
            if (white) {
                filterChain.doFilter(request, response);
            } else {
                unauthorized(response, "令牌已注销");
            }
            return;
        }

        var authorities = loginUser.getAuthorities().stream()
                .filter(StringUtils::hasText)
                .map(SimpleGrantedAuthority::new)
                .toList();
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(loginUser, null, authorities);
        SecurityContextHolder.getContext().setAuthentication(authentication);
        filterChain.doFilter(request, response);
    }

    private boolean isWhite(String path) {
        String normalizedPath = stripApiPrefix(path);
        return securityProperties.getWhiteList().stream()
                .map(String::trim)
                .filter(StringUtils::hasText)
                .anyMatch(pattern -> pathMatcher.match(pattern, path)
                        || pathMatcher.match(stripApiPrefix(pattern), normalizedPath));
    }

    private String stripApiPrefix(String path) {
        if ("/api".equals(path)) {
            return "/";
        }
        return path != null && path.startsWith("/api/") ? path.substring(4) : path;
    }

    private String resolveToken(HttpServletRequest request) {
        String header = request.getHeader(CommonConstants.TOKEN_HEADER);
        if (StringUtils.hasText(header) && header.startsWith(CommonConstants.TOKEN_PREFIX)) {
            return header.substring(CommonConstants.TOKEN_PREFIX.length());
        }
        return null;
    }

    private void unauthorized(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(objectMapper.writeValueAsString(
                Result.failed(ResultCode.UNAUTHORIZED.getCode(), message)));
    }
}
