package com.github.wuzhudexiaopacai.oj.judge.sandbox.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

/**
 * 沙箱自测运行响应
 *
 * @param status       状态字符串
 * @param output       程序输出（沙箱 /run 返回键为 stdout，此处显式映射）
 * @param errorMessage 运行错误信息（沙箱 /run 返回键为 stderr，此处显式映射）
 * @param timeMs       耗时（毫秒）
 * @param memoryKb     内存（KB）
 * @param compileLog   编译日志（沙箱 /run 返回键为 compile_log；编译失败时错误内容只在此字段，
 *                     stdout/stderr 均为空，调用方需用它回退填充错误信息）
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record SandboxRunResponse(String status,
                                 @JsonProperty("stdout") String output,
                                 @JsonProperty("stderr") String errorMessage,
                                 Integer timeMs,
                                 Integer memoryKb,
                                 @JsonProperty("compile_log") String compileLog) {
}
