<template>
  <div class="oj-page">
    <div class="oj-container">
      <div class="oj-page-header oj-reveal">
        <div>
          <h2 class="oj-page-title">我的提交记录</h2>
          <p class="oj-page-desc">可按状态、语言与时间范围检索历史提交，点击行查看判题详情</p>
        </div>
      </div>

      <div class="oj-card table-card oj-reveal" style="--reveal-delay: 0.08s">
        <SubmissionFilter @search="onFilterSearch" />
        <el-table
          v-loading="loading"
          :data="list"
          size="small"
          class="sub-table s-table"
          row-class-name="clickable-row"
          @row-click="openDetail"
        >
          <!-- 提交 ID 是 36 位 UUID，列宽留足并禁止换行，避免折成两行把行高撑高 -->
          <el-table-column label="提交 ID" prop="submitId" width="290">
            <template #default="{ row }">
              <span class="oj-muted mono">{{ row.submitId || row.id }}</span>
            </template>
          </el-table-column>
          <el-table-column label="题目" min-width="200">
            <template #default="{ row }">
              <router-link class="link" :to="`/problem/${row.problemId}`">
                {{ row.problemKey ? row.problemKey + ' ' : '' }}{{ row.problemTitle || '题目 #' + row.problemId }}
              </router-link>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="120">
            <template #default="{ row }">
              <JudgeStatusTag :status="row.status" />
            </template>
          </el-table-column>
          <el-table-column label="得分" prop="score" width="70" align="center" />
          <el-table-column label="语言" width="100">
            <template #default="{ row }">{{ languageOf(row.language).label }}</template>
          </el-table-column>
          <el-table-column label="耗时 / 内存" width="150">
            <template #default="{ row }">
              <span class="oj-muted">
                {{ row.timeUsed != null ? row.timeUsed + ' ms' : '-' }} /
                {{ formatMemory(row.memoryUsed) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="提交时间" width="170">
            <template #default="{ row }">
              <span class="oj-muted">{{ formatTime(row.createTime) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="80" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" @click.stop="openDetail(row)">详情</el-button>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty description="暂无提交记录" />
          </template>
        </el-table>

        <!-- 移动端：卡片式提交记录（≤768px 替代表格） -->
        <div v-loading="loading" class="mobile-cards">
          <div v-for="row in list" :key="row.id" class="s-card" @click="openDetail(row)">
            <div class="s-card-head">
              <span class="s-card-title">
                {{ row.problemKey ? row.problemKey + ' ' : '' }}{{ row.problemTitle || '题目 #' + row.problemId }}
              </span>
              <JudgeStatusTag :status="row.status" />
            </div>
            <div class="s-card-meta">
              <span>{{ languageOf(row.language).label }}</span>
              <span v-if="row.score != null">得分 {{ row.score }}</span>
              <span class="oj-muted">
                {{ row.timeUsed != null ? row.timeUsed + ' ms' : '-' }} / {{ formatMemory(row.memoryUsed) }}
              </span>
            </div>
            <div class="s-card-time oj-muted">{{ formatTime(row.createTime) }}</div>
          </div>
          <el-empty v-if="!loading && !list.length" description="暂无提交记录" />
        </div>

        <div class="pager">
          <!-- 每页条数单独用下拉控制，分页器只保留基础布局，避免带 sizes 布局在生产构建下不渲染 -->
          <el-select v-model="query.pageSize" class="page-size" @change="load(1)">
            <el-option :value="10" label="10 条/页" />
            <el-option :value="20" label="20 条/页" />
            <el-option :value="50" label="50 条/页" />
          </el-select>
          <el-pagination
            v-model:current-page="query.pageNum"
            :page-size="query.pageSize"
            :total="total"
            layout="total, prev, pager, next"
            background
            @current-change="load()"
          />
        </div>
      </div>
    </div>

    <!-- 提交详情抽屉：展示判题结果、编译错误、用例明细与源代码 -->
    <SubmissionDetailDrawer v-model="detailVisible" :submit-id="currentSubmitId" />
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { pageSubmissions } from '@/api/modules/judge'
import { languageOf } from '@/utils/oj'
import { formatTime, formatMemory } from '@/utils/format'
import JudgeStatusTag from '@/components/JudgeStatusTag.vue'
import SubmissionFilter from '@/components/SubmissionFilter.vue'
import SubmissionDetailDrawer from '@/components/SubmissionDetailDrawer.vue'

const loading = ref(false)
const list = ref([])
const total = ref(0)

const detailVisible = ref(false)
const currentSubmitId = ref('')

const query = reactive({
  pageNum: 1,
  pageSize: 10
})

/** 筛选条件（状态 / 语言 / 时间范围 / 关键字），由 SubmissionFilter 组件回传 */
const filters = ref({})

/** 打开提交详情抽屉（详情拉取由抽屉组件内部完成） */
function openDetail(row) {
  const id = row?.submitId
  if (!id) {
    return
  }
  currentSubmitId.value = id
  detailVisible.value = true
}

async function load(resetPage) {
  if (resetPage) query.pageNum = 1
  loading.value = true
  try {
    // 后端 /submission/page 固定查询当前登录用户的提交，无需 mine 参数
    const data = await pageSubmissions({
      pageNum: query.pageNum,
      pageSize: query.pageSize,
      ...filters.value
    })
    list.value = data.records || []
    // 后端 Long 会序列化成字符串，el-pagination 的 total 必须是 number
    total.value = Number(data.total) || 0
  } finally {
    loading.value = false
  }
}

/** 筛选条件变化：回到第一页重新查询 */
function onFilterSearch(params) {
  filters.value = params
  load(1)
}

onMounted(() => load())
</script>

<style scoped>
.table-card {
  padding: 8px 12px 16px;
}

.link {
  color: var(--oj-text-primary);
  font-weight: 500;
}

.link:hover {
  color: var(--oj-primary);
}

.mono {
  font-family: Consolas, Menlo, monospace;
  font-size: 12px;
  white-space: nowrap;
}

/* 行内容紧凑一些，避免表格显得空旷 */
.table-card :deep(.el-table) {
  font-size: 13px;
}

.table-card :deep(.el-table .cell) {
  line-height: 1.4;
}

.pager {
  display: flex;
  justify-content: flex-end;
  align-items: center;
  gap: 12px;
  margin-top: 16px;
}

.page-size {
  width: 110px;
}

/* ================= 移动端：卡片式提交记录 ================= */
.mobile-cards {
  display: none;
}

@media (max-width: 768px) {
  .s-table {
    display: none;
  }

  .mobile-cards {
    display: block;
    min-height: 80px;
  }

  .table-card {
    padding: 4px 12px 12px;
  }

  .s-card {
    padding: 12px 2px;
    border-bottom: 1px solid var(--oj-divider);
    cursor: pointer;
  }

  .s-card:last-child {
    border-bottom: none;
  }

  .s-card:active {
    background: var(--oj-bg-fill);
  }

  .s-card-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 10px;
  }

  .s-card-title {
    flex: 1;
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    font-weight: 500;
    color: var(--oj-text-primary);
  }

  .s-card-meta {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 12px;
    margin-top: 8px;
    font-size: 12px;
    color: var(--oj-text-regular);
  }

  .s-card-time {
    margin-top: 4px;
    font-size: 12px;
  }

  .pager {
    justify-content: center;
  }

  .page-size {
    display: none;
  }
}
</style>
