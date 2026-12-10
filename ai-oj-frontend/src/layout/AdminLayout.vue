<template>
  <el-container class="admin-layout">
    <!-- 侧边栏 -->
    <el-aside
      :width="collapsed ? '64px' : '220px'"
      class="admin-aside"
      :class="{ 'is-open': mobileNavOpen }"
    >
      <div class="aside-logo" @click="$router.push('/admin')">
        <img src="/favicon.svg" alt="AI-OJ" class="logo-icon" />
        <span v-show="!collapsed" class="logo-text">管理后台</span>
      </div>

      <el-menu
        :default-active="activeMenu"
        :collapse="collapsed"
        :collapse-transition="false"
        router
        class="aside-menu"
        @select="mobileNavOpen = false"
      >
        <el-menu-item index="/admin/dashboard">
          <el-icon><Odometer /></el-icon>
          <template #title>总览</template>
        </el-menu-item>
        <el-menu-item index="/admin/problem">
          <el-icon><Collection /></el-icon>
          <template #title>题目管理</template>
        </el-menu-item>
        <el-menu-item index="/admin/contest">
          <el-icon><Trophy /></el-icon>
          <template #title>比赛管理</template>
        </el-menu-item>
        <el-menu-item index="/admin/user">
          <el-icon><User /></el-icon>
          <template #title>用户管理</template>
        </el-menu-item>
        <el-menu-item index="/admin/role">
          <el-icon><Key /></el-icon>
          <template #title>角色权限</template>
        </el-menu-item>
        <el-menu-item index="/admin/log">
          <el-icon><Document /></el-icon>
          <template #title>操作日志</template>
        </el-menu-item>
      </el-menu>

      <div class="aside-footer" @click="collapsed = !collapsed">
        <el-icon>
          <Expand v-if="collapsed" />
          <Fold v-else />
        </el-icon>
      </div>
    </el-aside>

    <!-- 移动端抽屉遮罩：点击关闭侧栏 -->
    <div v-if="mobileNavOpen" class="nav-mask" @click="mobileNavOpen = false"></div>

    <el-container>
      <!-- 顶栏 -->
      <el-header class="admin-header" height="56px">
        <div class="header-left">
          <el-button
            class="nav-toggle"
            text
            circle
            aria-label="打开菜单"
            @click="mobileNavOpen = true"
          >
            <el-icon :size="18"><Menu /></el-icon>
          </el-button>
          <el-breadcrumb separator="/">
            <el-breadcrumb-item :to="{ path: '/admin/dashboard' }">管理后台</el-breadcrumb-item>
            <el-breadcrumb-item v-if="route.meta.title">{{ route.meta.title }}</el-breadcrumb-item>
          </el-breadcrumb>
        </div>

        <div class="header-right">
          <el-tooltip :content="isDark ? '切换到明亮模式' : '切换到暗黑模式'" placement="bottom">
            <el-button circle text @click="themeStore.toggle()">
              <el-icon :size="18">
                <Sunny v-if="isDark" />
                <Moon v-else />
              </el-icon>
            </el-button>
          </el-tooltip>

          <el-button text @click="$router.push('/')">
            <el-icon><HomeFilled /></el-icon>
            <span class="back-text">返回前台</span>
          </el-button>

          <el-dropdown trigger="click" @command="onUserCommand">
            <span class="user-entry">
              <el-avatar :size="30" :src="userStore.userInfo?.avatar">
                {{ userStore.nickname.charAt(0).toUpperCase() }}
              </el-avatar>
              <span class="user-name">{{ userStore.nickname }}</span>
              <el-icon><ArrowDown /></el-icon>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="profile">
                  <el-icon><User /></el-icon>个人中心
                </el-dropdown-item>
                <el-dropdown-item divided command="logout">
                  <el-icon><SwitchButton /></el-icon>退出登录
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>

      <el-main class="admin-main">
        <router-view v-slot="{ Component }">
          <transition name="fade" mode="out-in">
            <component :is="Component" />
          </transition>
        </router-view>
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import {
  Odometer, Collection, Trophy, User, Key, Sunny, Moon,
  ArrowDown, SwitchButton, HomeFilled, Expand, Fold, Document, Menu
} from '@element-plus/icons-vue'
import { useThemeStore } from '@/stores/theme'
import { useUserStore } from '@/stores/user'

const route = useRoute()
const router = useRouter()
const themeStore = useThemeStore()
const userStore = useUserStore()

const collapsed = ref(false)
// 移动端抽屉侧栏开关
const mobileNavOpen = ref(false)
const isDark = computed(() => themeStore.isDark)

// 路由切换后自动收起移动端抽屉
watch(
  () => route.path,
  () => {
    mobileNavOpen.value = false
  }
)

// 高亮当前菜单（编辑页等深层路由归到所属列表菜单）
const activeMenu = computed(() => {
  const path = route.path
  if (path.startsWith('/admin/problem')) return '/admin/problem'
  if (path.startsWith('/admin/contest')) return '/admin/contest'
  if (path.startsWith('/admin/user')) return '/admin/user'
  if (path.startsWith('/admin/role')) return '/admin/role'
  if (path.startsWith('/admin/log')) return '/admin/log'
  return '/admin/dashboard'
})

function onUserCommand(command) {
  if (command === 'profile') {
    router.push('/user/profile')
  } else if (command === 'logout') {
    ElMessageBox.confirm('确定退出登录吗？', '提示', { type: 'warning' }).then(() => {
      userStore.logout()
      router.push('/login')
    }).catch(() => {})
  }
}
</script>

<style scoped>
.admin-layout {
  min-height: 100vh;
}

.admin-aside {
  background: var(--oj-bg-raised);
  border-right: 1px solid var(--oj-border);
  display: flex;
  flex-direction: column;
  transition: width 0.2s ease;
  position: sticky;
  top: 0;
  height: 100vh;
}

.aside-logo {
  height: 56px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  border-bottom: 1px solid var(--oj-divider);
  cursor: pointer;
  flex-shrink: 0;
}

.logo-icon {
  width: 26px;
  height: 26px;
}

.logo-text {
  font-size: 15px;
  font-weight: 600;
  color: var(--oj-text-primary);
  letter-spacing: 0.5px;
  white-space: nowrap;
}

.aside-menu {
  flex: 1;
  border-right: none;
  background: transparent;
  padding: 8px;
  --el-menu-text-color: var(--oj-text-regular);
  --el-menu-active-color: var(--oj-primary);
  --el-menu-hover-bg-color: var(--oj-bg-fill);
}

.aside-menu:not(.el-menu--collapse) {
  width: 100%;
}

/* 激活项：品牌色文字 + 淡底纹 + 左侧指示条，取代默认纯文字高亮 */
.aside-menu :deep(.el-menu-item) {
  background: transparent;
  border-radius: var(--oj-radius);
  margin-bottom: 2px;
  font-size: 14px;
  height: 42px;
}

.aside-menu :deep(.el-menu-item.is-active) {
  background: var(--oj-primary-soft);
  font-weight: 500;
  position: relative;
}

.aside-menu :deep(.el-menu-item.is-active::before) {
  content: '';
  position: absolute;
  left: 0;
  top: 25%;
  height: 50%;
  width: 3px;
  border-radius: 0 3px 3px 0;
  background: var(--oj-primary);
}

.aside-footer {
  height: 44px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-top: 1px solid var(--oj-divider);
  cursor: pointer;
  color: var(--oj-text-secondary);
  flex-shrink: 0;
  transition: color 0.15s ease;
}

.aside-footer:hover {
  color: var(--oj-primary);
}

.admin-header {
  background: var(--oj-bg-raised);
  border-bottom: 1px solid var(--oj-border);
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 20px;
  position: sticky;
  top: 0;
  z-index: 100;
}

.header-right {
  display: flex;
  align-items: center;
  gap: 10px;
}

.back-text {
  margin-left: 4px;
}

.user-entry {
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  color: var(--oj-text-primary);
  outline: none;
}

.user-name {
  max-width: 120px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.admin-main {
  padding: 24px;
  background: var(--oj-bg-page);
}

.header-left {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
  overflow: hidden;
}

/* 移动端抽屉：默认隐藏，桌面不显示 */
.nav-toggle,
.nav-mask {
  display: none;
}

@media (max-width: 768px) {
  .nav-toggle {
    display: inline-flex;
  }

  /* 遮罩层：盖住内容，点击关闭 */
  .nav-mask {
    display: block;
    position: fixed;
    inset: 0;
    z-index: 150;
    background: rgba(0, 0, 0, 0.42);
  }

  /* 侧栏改为离屏抽屉，展开时滑入 */
  .admin-aside {
    position: fixed;
    top: 0;
    left: 0;
    bottom: 0;
    height: 100vh;
    width: 220px !important;
    z-index: 200;
    transform: translateX(-100%);
    transition: transform 0.25s var(--oj-ease);
    box-shadow: var(--oj-shadow-pop);
  }

  .admin-aside.is-open {
    transform: translateX(0);
  }

  .admin-main {
    padding: 14px 12px 28px;
  }

  .admin-header {
    padding: 0 12px;
  }

  /* 顶栏收紧：隐藏返回文字、用户名与下拉箭头，仅保留头像 */
  .back-text,
  .user-name,
  .user-entry > .el-icon {
    display: none;
  }
}

.fade-enter-active,
.fade-leave-active {
  transition: opacity 0.15s ease;
}

.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}
</style>
