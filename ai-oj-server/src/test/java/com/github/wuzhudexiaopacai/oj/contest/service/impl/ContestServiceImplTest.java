package com.github.wuzhudexiaopacai.oj.contest.service.impl;

import com.github.wuzhudexiaopacai.oj.api.feign.JudgeFeignClient;
import com.github.wuzhudexiaopacai.oj.common.core.exception.BizException;
import com.github.wuzhudexiaopacai.oj.contest.dto.ContestProblemBindDTO;
import com.github.wuzhudexiaopacai.oj.contest.entity.Contest;
import com.github.wuzhudexiaopacai.oj.contest.entity.ContestProblem;
import com.github.wuzhudexiaopacai.oj.contest.mapper.ContestMapper;
import com.github.wuzhudexiaopacai.oj.contest.mapper.ContestProblemMapper;
import com.github.wuzhudexiaopacai.oj.contest.mapper.ContestRegistrationMapper;
import com.github.wuzhudexiaopacai.oj.contest.websocket.ContestWsPushService;
import com.github.wuzhudexiaopacai.oj.problem.service.ProblemService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.RedisTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 比赛服务测试：绑定题目 display_id 并发冲突重试
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@ExtendWith(MockitoExtension.class)
class ContestServiceImplTest {

    @Mock
    private ContestMapper contestMapper;

    @Mock
    private ContestProblemMapper contestProblemMapper;

    @Mock
    private RedisTemplate<String, Object> redisTemplate;

    @Mock
    private ContestRegistrationMapper contestRegistrationMapper;

    @Mock
    private ContestWsPushService wsPushService;

    @Mock
    private JudgeFeignClient judgeFeignClient;

    @Mock
    private ProblemService problemService;

    @InjectMocks
    private ContestServiceImpl contestService;

    @BeforeEach
    void setUp() {
        // 默认按“已上架且公开”放行，个别用例覆盖为不可见
        lenient().when(problemService.isPublicOnline(any())).thenReturn(true);
    }

    @Test
    void bindProblemShouldGenerateDisplayIdFromCount() {
        when(contestMapper.selectById(1L)).thenReturn(contest());
        // duplicate=0、count=2 → 新题 displayId='C'
        when(contestProblemMapper.selectCount(any())).thenReturn(0L, 2L);
        when(contestProblemMapper.insert(any(ContestProblem.class))).thenReturn(1);

        contestService.bindProblem(1L, bindDTO());

        ArgumentCaptor<ContestProblem> captor = ArgumentCaptor.forClass(ContestProblem.class);
        verify(contestProblemMapper).insert(captor.capture());
        assertEquals("C", captor.getValue().getDisplayId());
        assertEquals(2, captor.getValue().getSort());
    }

    @Test
    void bindProblemShouldRetryWithNextDisplayIdOnConflict() {
        when(contestMapper.selectById(1L)).thenReturn(contest());
        // duplicate=0、第一次 count=0(A)、撞唯一键后重算 count=1(B)
        when(contestProblemMapper.selectCount(any())).thenReturn(0L, 0L, 1L);
        // 第一次插入撞 uk_contest_display，第二次成功
        when(contestProblemMapper.insert(any(ContestProblem.class)))
                .thenThrow(new DuplicateKeyException("uk_contest_display"))
                .thenReturn(1);

        contestService.bindProblem(1L, bindDTO());

        ArgumentCaptor<ContestProblem> captor = ArgumentCaptor.forClass(ContestProblem.class);
        verify(contestProblemMapper, times(2)).insert(captor.capture());
        assertEquals("A", captor.getAllValues().get(0).getDisplayId());
        assertEquals("B", captor.getAllValues().get(1).getDisplayId());
    }

    @Test
    void bindProblemShouldThrowFriendlyErrorWhenRetryExhausted() {
        when(contestMapper.selectById(1L)).thenReturn(contest());
        lenient().when(contestProblemMapper.selectCount(any())).thenReturn(0L);
        when(contestProblemMapper.insert(any(ContestProblem.class))).thenThrow(new DuplicateKeyException("uk_contest_display"));

        BizException ex = assertThrows(BizException.class, () -> contestService.bindProblem(1L, bindDTO()));

        // 重试耗尽返回友好业务错误，而非 500 系统错误
        assertEquals("赛中题号分配冲突，请重试", ex.getMessage());
        verify(contestProblemMapper, times(3)).insert(any(ContestProblem.class));
    }

    @Test
    void bindProblemShouldRejectDuplicateProblem() {
        when(contestMapper.selectById(1L)).thenReturn(contest());
        when(contestProblemMapper.selectCount(any())).thenReturn(1L);

        BizException ex = assertThrows(BizException.class, () -> contestService.bindProblem(1L, bindDTO()));
        assertEquals("题目已绑定到该比赛", ex.getMessage());
        verify(contestProblemMapper, times(0)).insert(any(ContestProblem.class));
    }

    @Test
    void bindProblemShouldRejectInvisibleProblem() {
        when(contestMapper.selectById(1L)).thenReturn(contest());
        when(problemService.isPublicOnline(100L)).thenReturn(false);

        BizException ex = assertThrows(BizException.class, () -> contestService.bindProblem(1L, bindDTO()));
        assertEquals("只能绑定已上架且公开的题目", ex.getMessage());
        verify(contestProblemMapper, times(0)).insert(any(ContestProblem.class));
    }

    private Contest contest() {
        Contest contest = new Contest();
        contest.setId(1L);
        return contest;
    }

    private ContestProblemBindDTO bindDTO() {
        ContestProblemBindDTO dto = new ContestProblemBindDTO();
        dto.setProblemId(100L);
        dto.setTitle("题目标题");
        dto.setScore(100);
        return dto;
    }
}
