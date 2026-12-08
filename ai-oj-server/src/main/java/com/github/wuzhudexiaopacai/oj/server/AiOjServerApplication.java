package com.github.wuzhudexiaopacai.oj.server;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * AI-OJ 单体服务启动类（monolith 分支）
 *
 * 业务代码保留原 oj.auth/problem/judge/contest/file/ai/log 包结构，
 * 统一在本进程内装配，中间件仅依赖 MySQL + Redis。
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@EnableAsync
@EnableScheduling
@MapperScan({
        "com.github.wuzhudexiaopacai.oj.auth.mapper",
        "com.github.wuzhudexiaopacai.oj.problem.mapper",
        "com.github.wuzhudexiaopacai.oj.judge.mapper",
        "com.github.wuzhudexiaopacai.oj.contest.mapper",
        "com.github.wuzhudexiaopacai.oj.file.mapper",
        "com.github.wuzhudexiaopacai.oj.ai.mapper",
        "com.github.wuzhudexiaopacai.oj.log.mapper"
})
@SpringBootApplication(scanBasePackages = "com.github.wuzhudexiaopacai.oj")
public class AiOjServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiOjServerApplication.class, args);
    }
}
