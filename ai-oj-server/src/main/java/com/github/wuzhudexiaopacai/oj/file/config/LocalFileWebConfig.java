package com.github.wuzhudexiaopacai.oj.file.config;

import com.github.wuzhudexiaopacai.oj.file.service.LocalFileStorage;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.concurrent.TimeUnit;

/**
 * 仅头像目录允许匿名静态访问，业务文件必须通过签名下载接口读取。
 */
@Configuration
@RequiredArgsConstructor
public class LocalFileWebConfig implements WebMvcConfigurer {

    private final LocalFileStorage localFileStorage;

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/files/avatar/**")
                .addResourceLocations(localFileStorage.avatarResourceLocation())
                .setCacheControl(CacheControl.maxAge(7, TimeUnit.DAYS).cachePublic());
    }
}
