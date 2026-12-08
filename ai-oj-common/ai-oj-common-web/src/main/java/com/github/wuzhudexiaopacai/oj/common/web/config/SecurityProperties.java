package com.github.wuzhudexiaopacai.oj.common.web.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 单体 HTTP 安全配置。
 */
@Data
@Component
@ConfigurationProperties(prefix = "ai-oj.security")
public class SecurityProperties {

    /**
     * 允许匿名访问的 Ant 风格路径；/api 前缀可选
     */
    private List<String> whiteList = new ArrayList<>();
}
