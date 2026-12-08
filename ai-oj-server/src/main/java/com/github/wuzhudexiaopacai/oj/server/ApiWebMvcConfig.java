package com.github.wuzhudexiaopacai.oj.server;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerTypePredicate;
import org.springframework.web.servlet.config.annotation.PathMatchConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 业务 REST API 统一使用 /api 前缀；WebSocket(/ws)与头像资源(/files)不受影响。
 */
@Configuration
public class ApiWebMvcConfig implements WebMvcConfigurer {

    @Override
    public void configurePathMatch(PathMatchConfigurer configurer) {
        configurer.addPathPrefix("/api",
                HandlerTypePredicate.forBasePackage("com.github.wuzhudexiaopacai.oj"));
    }
}
