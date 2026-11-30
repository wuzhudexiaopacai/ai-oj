package com.github.wuzhudexiaopacai.oj.common.web.handler;

import com.github.wuzhudexiaopacai.oj.common.core.result.Result;
import com.github.wuzhudexiaopacai.oj.common.core.result.ResultCode;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 全局异常处理器测试：唯一键冲突统一返回 409
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void duplicateKeyShouldReturnConflictInsteadOfInternalError() {
        Result<Void> result = handler.handleDuplicateKey(
                new DuplicateKeyException("Duplicate entry 'x' for key 'uk_user_submit'"));

        assertEquals(ResultCode.CONFLICT.getCode(), result.getCode());
        assertEquals("数据已存在，请勿重复提交", result.getMessage());
    }
}
