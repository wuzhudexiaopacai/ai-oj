<template>
  <div class="problem-page">
    <div class="split">
      <!-- 左侧：题目描述 -->
      <div class="pane pane-left oj-card oj-reveal">
        <div v-loading="loading" class="desc">
          <template v-if="problem">
            <div class="title-row">
              <h2 class="title">{{ problem.problemKey }}. {{ problem.title }}</h2>
              <DifficultyTag :difficulty="problem.difficulty" />
            </div>
            <div class="limits oj-muted">
              <span>时间限制：{{ problem.timeLimit }} ms</span>
              <el-divider direction="vertical" />
              <span>内存限制：{{ problem.memoryLimit }} MB</span>
            </div>

            <el-tabs v-model="leftTab">
              <el-tab-pane label="题目描述" name="desc">
                <MarkdownView :content="problem.description" />
                <template v-if="problem.inputDesc">
                  <h3 class="sample-title">输入格式</h3>
                  <MarkdownView :content="problem.inputDesc" />
                </template>
                <template v-if="problem.outputDesc">
                  <h3 class="sample-title">输出格式</h3>
                  <MarkdownView :content="problem.outputDesc" />
                </template>
                <template v-if="problem.samples?.length">
                  <h3 class="sample-title">示例</h3>
                  <div v-for="(s, i) in problem.samples" :key="i" class="sample">
                    <div class="sample-block">
                      <div class="sample-label oj-copy-slot">
                        <span>输入</span>
                        <CopyButton :text="s.input" />
                      </div>
                      <pre class="code-block">{{ s.input }}</pre>
                    </div>
                    <div class="sample-block">
                      <div class="sample-label oj-copy-slot">
                        <span>输出</span>
                        <CopyButton :text="s.output" />
                      </div>
                      <pre class="code-block">{{ s.output }}</pre>
                    </div>
                  </div>
                </template>
                <template v-if="problem.hint">
                  <h3 class="sample-title">提示</h3>
                  <MarkdownView :content="problem.hint" />
                </template>
              </el-tab-pane>
              <el-tab-pane label="提交记录" name="submissions">
                <MySubmissions ref="submissionsRef" :problem-id="problem.id" />
              </el-tab-pane>
              <el-tab-pane label="题解" name="solutions" lazy>
                <SolutionPanel :problem-id="problem.id" />
              </el-tab-pane>
            </el-tabs>
          </template>
          <el-empty v-else-if="!loading" description="题目不存在" />
        </div>
      </div>

      <!-- 右侧：代码编辑 + 提交 -->
      <div class="pane pane-right oj-reveal" style="--reveal-delay: 0.08s">
        <div class="oj-card editor-card">
          <div class="editor-toolbar">
            <el-select v-model="language" style="width: 150px" @change="onLanguageChange">
              <el-option v-for="l in LANGUAGES" :key="l.value" :label="l.label" :value="l.value" />
            </el-select>
            <el-button class="btn-ghost" text size="small" @click="resetCode">重置代码</el-button>
          </div>
          <CodeEditor v-model="code" :language="monacoLanguage" :height="editorHeight" />

          <!-- 自测面板：默认折叠，展开后填 stdin 点「运行」即可，不影响提交记录 -->
          <div class="run-panel">
            <div class="run-panel-header" @click="runPanelOpen = !runPanelOpen">
              <el-icon class="run-caret" :class="{ open: runPanelOpen }"><ArrowRight /></el-icon>
              <span class="run-panel-title">自测运行</span>
              <span class="run-panel-tip oj-muted">自定义输入，不产生提交记录</span>
            </div>
            <div v-show="runPanelOpen" class="run-panel-body">
              <div class="run-input-head">
                <span class="run-input-label">标准输入（stdin）</span>
                <el-button
                  v-if="problem?.samples?.length"
                  link
                  type="primary"
                  size="small"
                  @click="loadSampleInput"
                >
                  载入示例输入
                </el-button>
              </div>
              <el-input
                v-model="runInput"
                type="textarea"
                :rows="3"
                placeholder="在此输入程序运行时的标准输入，可为空"
                class="run-input"
              />
              <div class="run-actions">
                <el-button
                  class="btn-run"
                  :loading="running"
                  :disabled="!problem"
                  @click="onRun"
                >
                  {{ running ? '运行中…' : '运行' }}
                </el-button>
              </div>

              <!-- 自测结果 -->
              <div v-if="runResult" class="run-result">
                <div class="run-result-head">
                  <JudgeStatusTag :status="runResult.status" mode="run" />
                  <span v-if="runResult.timeUsed != null" class="oj-muted">耗时 {{ runResult.timeUsed }} ms</span>
                  <span v-if="runResult.memoryUsed != null" class="oj-muted">内存 {{ formatMemory(runResult.memoryUsed) }}</span>
                </div>
                <div v-if="codeChangedAfterRun" class="run-stale">
                  结果为运行时刻的代码输出，此后代码已修改，可重新运行查看最新结果
                </div>
                <div v-if="runResult.output" class="run-block">
                  <div class="case-label oj-copy-slot">
                    <span>标准输出</span>
                    <CopyButton :text="runResult.output" />
                  </div>
                  <pre class="case-pre">{{ runResult.output }}</pre>
                </div>
                <div v-if="runResult.errorMessage" class="run-block">
                  <div class="case-label oj-copy-slot">
                    <span>错误信息</span>
                    <CopyButton :text="runResult.errorMessage" />
                  </div>
                  <pre class="case-pre error">{{ runResult.errorMessage }}</pre>
                </div>
                <div v-if="!runResult.output && !runResult.errorMessage" class="oj-muted run-empty">
                  程序未产生输出，请检查是否缺少打印语句（如 printf / cout / print）
                </div>
              </div>
            </div>
          </div>

          <div class="editor-actions">
            <el-button class="btn-ai" text :icon="MagicStick" @click="assistant.show()">AI 助手</el-button>
            <el-button
              class="btn-submit"
              type="primary"
              :loading="submitting"
              :disabled="!problem"
              @click="onSubmit"
            >
              {{ submitting ? '提交评测中…' : '提交' }}
            </el-button>
          </div>
        </div>

        <!-- 评测结果 -->
        <div v-if="result" class="oj-card result-card">
          <div class="result-header">
            <span class="result-label">评测结果</span>
            <JudgeStatusTag :status="result.status" />
          </div>
          <div class="result-meta oj-muted">
            <span v-if="result.timeUsed != null">耗时 {{ result.timeUsed }} ms</span>
            <span v-if="result.memoryUsed != null">内存 {{ formatMemory(result.memoryUsed) }}</span>
            <span v-if="result.score != null">得分 {{ result.score }}</span>
          </div>
          <!-- 后端 SubmissionDetailVO 的编译/运行错误字段是 errorMessage -->
          <div v-if="result.errorMessage" class="oj-copyable">
            <pre class="compile-msg">{{ result.errorMessage }}</pre>
            <CopyButton :text="result.errorMessage" title="复制错误信息" />
          </div>

          <!-- 失败用例回显（仅普通题目提交：比赛提交后端不返回用例数据） -->
          <template v-if="failedCases.length">
            <div class="wrong-case-head">
              <span class="wrong-case-title">错误用例（共 {{ failedCases.length }} 个）</span>
              <el-button link type="primary" size="small" @click="downloadWrongCases">下载错误用例</el-button>
            </div>
            <el-collapse class="wrong-case-list">
              <el-collapse-item v-for="item in failedCases" :key="item.seq" :name="item.seq">
                <template #title>
                  <span class="wrong-case-seq">用例 #{{ item.seq }}</span>
                  <JudgeStatusTag :status="item.status" />
                </template>
                <div class="case-block">
                  <div class="case-label oj-copy-slot">
                    <span>输入</span>
                    <CopyButton :text="item.inputPreview" />
                  </div>
                  <pre class="case-pre">{{ item.inputPreview || '（空）' }}</pre>
                </div>
                <div class="case-block">
                  <div class="case-label oj-copy-slot">
                    <span>期望输出</span>
                    <CopyButton :text="item.expectedPreview" />
                  </div>
                  <pre class="case-pre">{{ item.expectedPreview || '（空）' }}</pre>
                </div>
                <div class="case-block">
                  <div class="case-label oj-copy-slot">
                    <span>你的输出</span>
                    <CopyButton :text="item.outputPreview" />
                  </div>
                  <pre class="case-pre">{{ item.outputPreview || '（空）' }}</pre>
                </div>
              </el-collapse-item>
            </el-collapse>
          </template>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { MagicStick, ArrowRight } from '@element-plus/icons-vue'
import { getProblemDetail } from '@/api/modules/problem'
import { submitCode, getSubmission, runCode } from '@/api/modules/judge'
import { LANGUAGES, CODE_TEMPLATES, languageOf, NON_TERMINAL_STATUS } from '@/utils/oj'
import { uuid } from '@/utils/uuid'
import { formatMemory } from '@/utils/format'
import { useUserStore } from '@/stores/user'
import CodeEditor from '@/components/CodeEditor.vue'
import MarkdownView from '@/components/MarkdownView.vue'
import SolutionPanel from '@/components/SolutionPanel.vue'
import DifficultyTag from '@/components/DifficultyTag.vue'
import JudgeStatusTag from '@/components/JudgeStatusTag.vue'
import CopyButton from '@/components/CopyButton.vue'
import MySubmissions from './MySubmissions.vue'
import { useAssistantStore } from '@/stores/assistant'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const assistant = useAssistantStore()

const loading = ref(false)
const problem = ref(null)
const leftTab = ref('desc')

const language = ref(localStorage.getItem('ai-oj-lang') || 'cpp')
const code = ref(CODE_TEMPLATES[language.value] || '')
const editorHeight = Math.max(320, Math.floor(window.innerHeight * 0.55))

const submitting = ref(false)
const result = ref(null)
const submissionsRef = ref(null)

// 自测面板状态（与提交结果完全独立，不污染 result/submitting）
const runPanelOpen = ref(false)
const runInput = ref('')
const running = ref(false)
const runResult = ref(null)
// 运行时提交给沙箱的代码快照，用于提示「之后又改了代码」
const runCodeSnapshot = ref('')

let pollTimer = null

const monacoLanguage = computed(() => languageOf(language.value).monaco)

/** 自测结果返回后又修改了代码：结果对应的是旧代码，提示用户重新运行 */
const codeChangedAfterRun = computed(
  () => !!runResult.value && code.value !== runCodeSnapshot.value
)

/**
 * 失败用例：后端只对普通题目（非比赛）提交回填输入/期望输出，
 * 因此用这两个字段是否存在来判断是否可回显
 */
const failedCases = computed(() =>
  (result.value?.cases || []).filter((item) => item.inputPreview != null || item.expectedPreview != null)
)

/** 下载错误用例（前端根据已获取的用例内容生成 txt，无需额外接口） */
function downloadWrongCases() {
  const text = failedCases.value
    .map((item) =>
      [
        `===== 用例 #${item.seq}（${item.statusDesc || ''}）=====`,
        '【输入】',
        item.inputPreview || '',
        '【期望输出】',
        item.expectedPreview || '',
        '【你的输出】',
        item.outputPreview || '',
        ''
      ].join('\n')
    )
    .join('\n')
  const blob = new Blob([text], { type: 'text/plain;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `错误用例-${result.value?.submitId || 'submission'}.txt`
  // 部分浏览器（Firefox / Safari）要求 <a> 在文档中才触发下载
  document.body.appendChild(a)
  a.click()
  a.remove()
  // 同步 revoke 可能让下载在部分浏览器被取消，延迟回收
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}

async function load() {
  loading.value = true
  try {
    problem.value = await getProblemDetail(route.params.id)
  } finally {
    loading.value = false
  }
}

function onLanguageChange(lang) {
  localStorage.setItem('ai-oj-lang', lang)
  // 若编辑器内容为空或仍是旧模板，则切换为新语言模板
  const values = Object.values(CODE_TEMPLATES)
  if (!code.value.trim() || values.includes(code.value)) {
    code.value = CODE_TEMPLATES[lang] || ''
  }
}

function resetCode() {
  code.value = CODE_TEMPLATES[language.value] || ''
}

/** 载入第一组示例输入到 stdin，减少手抄（已有内容时先确认，避免误覆盖） */
async function loadSampleInput() {
  const sample = problem.value?.samples?.[0]?.input || ''
  if (runInput.value.trim() && runInput.value !== sample) {
    try {
      await ElMessageBox.confirm('当前标准输入将被示例覆盖，是否继续？', '提示', {
        type: 'warning',
        confirmButtonText: '覆盖',
        cancelButtonText: '取消'
      })
    } catch {
      return
    }
  }
  runInput.value = sample
}

/** 自测运行：调用后端 /judge/run，结果只展示，不入库不刷新提交列表 */
async function onRun() {
  if (!userStore.isLogin) {
    ElMessage.warning('请先登录后再运行')
    router.push({ name: 'login', query: { redirect: route.fullPath } })
    return
  }
  if (!code.value.trim()) {
    ElMessage.warning('请先编写代码')
    return
  }
  running.value = true
  runResult.value = null
  // 记录本次运行使用的代码，结果返回后若代码已变化则提示结果对应旧代码
  runCodeSnapshot.value = code.value
  // 快照当前路由上的题目 ID（不取 problem.value.id，避免后端 Long 雪花 ID 经 JSON 解析丢精度后误判）
  // 若用户切题后请求才返回，旧结果不应写到新题目的自测面板
  const routeIdAtRun = String(route.params.id)
  try {
    const data = await runCode({
      problemId: problem.value.id,
      language: language.value,
      code: code.value,
      input: runInput.value || ''
    })
    if (String(route.params.id) === routeIdAtRun) {
      runResult.value = data
    }
  } catch {
    // 全局 request 拦截器已弹错，这里只复位 loading
  } finally {
    running.value = false
  }
}

async function onSubmit() {
  if (!userStore.isLogin) {
    ElMessage.warning('请先登录后再提交')
    router.push({ name: 'login', query: { redirect: route.fullPath } })
    return
  }
  if (!code.value.trim()) {
    ElMessage.warning('请先编写代码')
    return
  }
  submitting.value = true
  result.value = null
  // 后端要求客户端生成幂等提交标识（@NotBlank），重复提交同一 submitId 会直接命中已有记录
  // 用 uuid() 而非 crypto.randomUUID()：后者在非安全上下文（http + 局域网 IP）不可用
  const submitId = uuid()
  try {
    await submitCode({
      submitId,
      problemId: problem.value.id,
      // contestId 为雪花 ID 字符串，不能用 Number() 转换（会丢精度），后端 Jackson 支持字符串转 Long
      contestId: route.query.contestId || 0,
      language: language.value,
      code: code.value
    })
    ElMessage.success('提交成功，评测中…')
    // 提交成功后立即刷新提交记录列表，无需用户手动刷新页面
    submissionsRef.value?.refresh()
    pollResult(submitId, String(route.params.id))
  } catch {
    submitting.value = false
  }
}

/** 轮询评测结果直到终态（PENDING/COMPILING/JUDGING 为非终态）；
 * 入口快照当前路由题目 ID，结果返回时校验——切题后旧提交的轮询结果不再写入新题目的结果卡片 */
function pollResult(submitId, routeIdAtSubmit) {
  clearTimeout(pollTimer)
  pollTimer = setTimeout(async () => {
    try {
      const data = await getSubmission(submitId)
      if (String(route.params.id) !== routeIdAtSubmit) {
        // 用户已切题：静默退出，不写 result、不继续轮询；submitting 由切题 watch 复位
        return
      }
      result.value = data
      if (NON_TERMINAL_STATUS.includes(data.status)) {
        pollResult(submitId, routeIdAtSubmit)
      } else {
        submitting.value = false
        // 出终态后同步列表里的状态/耗时，避免列表仍显示「评测中」
        submissionsRef.value?.refresh()
      }
    } catch {
      submitting.value = false
    }
  }, 1500)
}

onMounted(load)
onBeforeUnmount(() => {
  clearTimeout(pollTimer)
  assistant.clearContext()
  // 离开题目页后隐藏悬浮球与面板，再次点击“AI 助手”才会出现
  assistant.hide()
})

// 将题目与编辑器实时状态同步给全局 AI 助手悬浮球
watch(
  [problem, code, language],
  () => assistant.setContext({ problem: problem.value, code: code.value, language: language.value }),
  { immediate: true }
)

watch(
  () => route.params.id,
  (id) => {
    if (id) {
      result.value = null
      runResult.value = null
      runInput.value = ''
      runCodeSnapshot.value = ''
      // 取消防旧提交的轮询：其路由校验虽能挡住写入，但没必要再发一次请求
      clearTimeout(pollTimer)
      pollTimer = null
      // 切题时复位旧提交的 loading 状态，避免新题目的「提交」按钮一直转圈；
      // 旧 pollResult 轮询拿到数据后会因路由校验失败而静默退出
      submitting.value = false
      // 同理：自测运行中切题时复位 running，否则新题目「运行」按钮会卡在 loading，
      // 必须等旧请求 finally 才能解锁（旧请求慢/挂起时一直卡）
      running.value = false
      load()
    }
  }
)
</script>

<style scoped>
.problem-page {
  display: flex;
  flex-direction: column;
  /* 固定为视口内高度：左右两栏各自内部滚动，宽屏/窄屏下代码编辑器宽度都能自适应 */
  height: calc(100vh - 104px);
  padding: 16px;
}

.split {
  flex: 1;
  min-height: 0;
  display: flex;
  gap: 16px;
  align-items: stretch;
}

.pane-left {
  flex: 0 0 46%;
  height: 100%;
  overflow: auto;
}

.pane-right {
  flex: 1;
  min-width: 0;
  height: 100%;
  overflow: auto;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.title-row {
  display: flex;
  align-items: center;
  gap: 12px;
}

.title {
  margin: 0;
  font-size: 20px;
}

.limits {
  margin: 8px 0 4px;
  font-size: 12.5px;
  color: var(--oj-text-secondary);
}

/* Tab 选中态文字高亮 + hover 平滑背景过渡 */
.desc :deep(.el-tabs__item) {
  height: 34px;
  line-height: 34px;
  padding: 0 14px;
  border-radius: var(--oj-radius);
  transition: color var(--oj-duration-fast) var(--oj-ease-out),
    background-color var(--oj-duration-fast) var(--oj-ease-out);
}
.desc :deep(.el-tabs__item:hover) {
  color: var(--oj-primary);
  background: var(--oj-bg-fill);
}
.desc :deep(.el-tabs__item.is-active) {
  color: var(--oj-primary);
  font-weight: 600;
}

.sample-title {
  margin: 16px 0 8px;
  font-size: 15px;
}

.sample {
  display: flex;
  gap: 12px;
  margin-bottom: 12px;
}

.sample-block {
  flex: 1;
  min-width: 0;
}

.sample-label {
  font-size: 12px;
  font-weight: 500;
  color: var(--oj-text-secondary);
  margin-bottom: 5px;
}

/* 示例：只读代码块，等宽字体，仅用于展示 */
.code-block {
  margin: 0;
  padding: 10px 12px;
  background: var(--oj-code-bg);
  border: 1px solid var(--oj-border);
  border-radius: var(--oj-radius);
  font-family: 'JetBrains Mono', Consolas, 'Courier New', monospace;
  font-size: 13px;
  line-height: 1.6;
  color: var(--oj-text-regular);
  white-space: pre-wrap;
  word-break: break-all;
}

.editor-card {
  padding: 12px;
}

/* ============ 自测面板 ============ */
.run-panel {
  margin-top: 10px;
  border: 1px solid var(--oj-border);
  border-radius: var(--oj-radius);
  background: var(--oj-bg-fill);
}

.run-panel-header {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 8px 12px;
  cursor: pointer;
  user-select: none;
  transition: background-color var(--oj-duration-fast) var(--oj-ease-out);
}
.run-panel-header:hover {
  background: var(--oj-code-bg);
}

.run-caret {
  transition: transform var(--oj-duration-fast) var(--oj-ease-out);
  font-size: 12px;
  color: var(--oj-text-secondary);
}
.run-caret.open {
  transform: rotate(90deg);
}

.run-panel-title {
  font-size: 13px;
  font-weight: 500;
}

.run-panel-tip {
  margin-left: auto;
  font-size: 12px;
}

.run-panel-body {
  padding: 10px 12px 12px;
  border-top: 1px solid var(--oj-border);
  background: var(--oj-card-bg, transparent);
}

.run-input-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 6px;
}

.run-input-label {
  font-size: 12px;
  color: var(--oj-text-secondary);
}

.run-input :deep(textarea) {
  font-family: 'JetBrains Mono', Consolas, 'Courier New', monospace;
  font-size: 12.5px;
}

.run-actions {
  display: flex;
  justify-content: flex-end;
  margin-top: 8px;
}

.btn-run {
  min-width: 88px;
}

.run-result {
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px dashed var(--oj-border);
}

/* 结果对应旧代码时的提示条 */
.run-stale {
  margin-top: 6px;
  padding: 5px 8px;
  font-size: 12px;
  color: var(--oj-warning);
  background: var(--oj-warning-bg, rgba(230, 162, 60, 0.12));
  border-radius: var(--oj-radius);
}

.run-result-head {
  display: flex;
  align-items: center;
  gap: 14px;
  font-size: 12px;
  margin-bottom: 8px;
}

.run-block + .run-block {
  margin-top: 10px;
}

.case-pre.error {
  color: var(--oj-danger);
}

.run-empty {
  font-size: 12px;
  padding: 4px 0;
}

.editor-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10px;
}

.editor-actions {
  display: flex;
  justify-content: flex-end;
  align-items: center;
  gap: 10px;
  margin-top: 10px;
}

/* 重置代码：视觉弱化 */
.btn-ghost {
  color: var(--oj-text-secondary);
  transition: color var(--oj-duration-fast) var(--oj-ease-out);
}
.btn-ghost:hover {
  color: var(--oj-text-regular);
}

/* AI 助手：权重低于提交（文字按钮 + 次级色） */
.btn-ai {
  color: var(--oj-text-regular);
  transition: color var(--oj-duration-fast) var(--oj-ease-out);
}
.btn-ai:hover {
  color: var(--oj-primary);
}

/* 提交：主按钮，hover 柔和过渡 */
.editor-actions :deep(.btn-submit) {
  transition: background-color var(--oj-duration-fast) var(--oj-ease-out),
    box-shadow var(--oj-duration-fast) var(--oj-ease-out),
    transform var(--oj-duration-fast) var(--oj-ease-out);
}
.editor-actions :deep(.btn-submit:hover) {
  box-shadow: var(--oj-shadow-hover);
}

.result-card {
  padding: 14px 16px;
  animation: result-in var(--oj-duration) var(--oj-ease-out) both;
}

/* 评测面板平滑向下展开入场 */
@keyframes result-in {
  from {
    opacity: 0;
    transform: translateY(-10px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

.result-header {
  display: flex;
  align-items: center;
  gap: 10px;
}

.result-label {
  font-weight: 600;
}

.result-meta {
  display: flex;
  gap: 16px;
  margin-top: 8px;
  font-size: 13px;
}

.compile-msg {
  margin: 10px 0 0;
  padding: 10px 12px;
  background: var(--oj-code-bg);
  border: 1px solid var(--oj-border);
  border-radius: 6px;
  font-size: 12px;
  white-space: pre-wrap;
  max-height: 200px;
  overflow: auto;
}

.wrong-case-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 12px;
}

.wrong-case-title {
  font-size: 13px;
  font-weight: 600;
}

.wrong-case-list {
  margin-top: 4px;
  border-top: none;
}

/* 错误用例条目 hover 背景反馈 */
.wrong-case-list :deep(.el-collapse-item__header) {
  padding: 0 10px;
  border-radius: var(--oj-radius);
  transition: background-color var(--oj-duration-fast) var(--oj-ease-out);
}
.wrong-case-list :deep(.el-collapse-item__header:hover) {
  background: var(--oj-bg-fill);
}

.wrong-case-seq {
  margin-right: 8px;
  font-size: 13px;
}

.case-block + .case-block {
  margin-top: 10px;
}

.case-label {
  margin-bottom: 4px;
  font-size: 12px;
  color: var(--oj-text-secondary);
}

.case-pre {
  margin: 0;
  padding: 8px 10px;
  background: var(--oj-code-bg);
  border: 1px solid var(--oj-border);
  border-radius: 6px;
  font-size: 12px;
  white-space: pre-wrap;
  word-break: break-all;
  max-height: 200px;
  overflow: auto;
}

@media (max-width: 960px) {
  .problem-page {
    height: auto;
  }

  .split {
    flex-direction: column;
  }

  .pane-left {
    flex: none;
    width: 100%;
    height: auto;
    max-height: none;
  }

  .pane-right {
    height: auto;
    overflow: visible;
  }
}

@media (max-width: 768px) {
  .problem-page {
    padding: 10px;
  }

  .split {
    gap: 10px;
  }

  /* 编辑器卡片与工具栏收敛留白，语言选择固定宽度，重置按钮可换行 */
  .editor-card {
    padding: 10px;
  }

  .editor-toolbar {
    flex-wrap: wrap;
  }

  .editor-toolbar :deep(.el-select) {
    width: 130px !important;
  }

  .title {
    font-size: 17px;
  }

  /* 自测标题过长时隐藏说明文案，避免挤压换行 */
  .run-panel-tip {
    display: none;
  }

  /* 描述区 Tab 允许横向滚动，防止三个标签挤出容器 */
  .desc :deep(.el-tabs__nav-wrap) {
    overflow-x: auto;
  }
}

@media (max-width: 480px) {
  /* 极窄屏：示例输入 / 输出改为上下堆叠 */
  .sample {
    flex-direction: column;
    gap: 8px;
  }
}
</style>
