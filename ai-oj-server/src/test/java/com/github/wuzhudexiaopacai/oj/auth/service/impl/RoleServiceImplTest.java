package com.github.wuzhudexiaopacai.oj.auth.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.github.wuzhudexiaopacai.oj.auth.dto.RoleSaveRequest;
import com.github.wuzhudexiaopacai.oj.auth.entity.SysRole;
import com.github.wuzhudexiaopacai.oj.auth.entity.SysUserRole;
import com.github.wuzhudexiaopacai.oj.auth.mapper.SysPermissionMapper;
import com.github.wuzhudexiaopacai.oj.auth.mapper.SysRoleMapper;
import com.github.wuzhudexiaopacai.oj.auth.mapper.SysRolePermissionMapper;
import com.github.wuzhudexiaopacai.oj.auth.mapper.SysUserRoleMapper;
import com.github.wuzhudexiaopacai.oj.auth.service.TokenSessionService;
import com.github.wuzhudexiaopacai.oj.auth.service.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 角色服务测试：角色变更/删除时相关用户令牌失效
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@ExtendWith(MockitoExtension.class)
class RoleServiceImplTest {

    @Mock
    private SysRoleMapper roleMapper;

    @Mock
    private SysUserRoleMapper userRoleMapper;

    @Mock
    private SysRolePermissionMapper rolePermissionMapper;

    @Mock
    private SysPermissionMapper permissionMapper;

    @Mock
    private UserService userService;

    @Mock
    private TokenSessionService tokenSessionService;

    @InjectMocks
    private RoleServiceImpl roleService;

    private SysUserRole userRole(Long userId, Long roleId) {
        SysUserRole userRole = new SysUserRole();
        userRole.setUserId(userId);
        userRole.setRoleId(roleId);
        return userRole;
    }

    private SysRole role(Long id) {
        SysRole role = new SysRole();
        role.setId(id);
        role.setCode("ROLE_TEST");
        role.setStatus(1);
        return role;
    }

    @Test
    void updateRoleShouldRevokeTokensOfRoleUsers() {
        when(roleMapper.selectById(5L)).thenReturn(role(5L));
        when(userRoleMapper.selectList(any(Wrapper.class))).thenReturn(List.of(
                userRole(1L, 5L), userRole(2L, 5L), userRole(1L, 5L)));

        RoleSaveRequest request = new RoleSaveRequest();
        request.setId(5L);
        request.setCode("ROLE_TEST");
        request.setName("测试角色");
        request.setStatus(1);
        roleService.updateRole(request);

        // 按用户去重吊销：userId=1 只吊销一次
        verify(tokenSessionService).revokeAll(1L);
        verify(tokenSessionService).revokeAll(2L);
        verify(tokenSessionService, times(2)).revokeAll(any());
    }

    @Test
    void deleteRoleShouldRevokeTokensOfRoleUsers() {
        when(roleMapper.selectById(5L)).thenReturn(role(5L));
        when(userRoleMapper.selectList(any(Wrapper.class))).thenReturn(List.of(userRole(1L, 5L)));

        roleService.deleteRole(5L);

        verify(tokenSessionService).revokeAll(1L);
    }
}
