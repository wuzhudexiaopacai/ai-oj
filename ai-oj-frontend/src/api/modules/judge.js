import request from '../request'

/** 判题服务（ai-oj-judge） */
export function submitCode(data) {
  return request.post('/judge/submit', data)
}

/**
 * 自测运行（不入库、不产生提交记录）
 * 后端固定 10s 沙箱超时，沙箱按语言系数放大（Python 3x = 30s），再加编译与网络开销；
 * 前端超时放宽至 60s，避免 TLE 场景下前端先超时报「网络错误」
 *
 * @param {object} data { problemId?, language, code, input? }
 * @returns {Promise<{status,statusDesc,output,errorMessage,timeUsed,memoryUsed}>}
 */
export function runCode(data) {
  return request.post('/judge/run', data, { timeout: 60000 })
}

/**
 * 按 submitId 查询提交详情（含用例明细、编译错误信息）
 * 注意：判题服务 /submission/{id} 只接受数据库主键 ID，前端拿不到，
 * 因此统一使用 /submission/submit/{submitId}
 */
export function getSubmission(submitId) {
  return request.get(`/submission/submit/${submitId}`)
}

/** 我的提交分页（后端固定按当前登录用户过滤） */
export function pageSubmissions(params) {
  return request.get('/submission/page', { params })
}

/**
 * 当前用户的题目做题状态（题库列表标记「已通过 / 尝试过」）
 * 返回 { solvedIds: string[], attemptedIds: string[] }
 */
export function getUserProblemStatus() {
  return request.get('/submission/user-problem-status')
}

/**
 * 用例校验（AI 出题用参考代码逐组实跑，得到真实输出回填期望）
 * 10 组顺序跑，耗时较长，超时放宽至 90s
 *
 * @param {object} data { language, code, timeLimitMs?, cases:[{seq,input,expectedOutput}] }
 * @returns {Promise<{compileOk,compileLog,overallPassed,totalCount,passedCount,cases:[{seq,passed,actualOutput,expectedOutput,status,errorMessage,timeMs,memoryKb}]}>
 */
export function validateCases(data) {
  return request.post('/judge/validate-cases', data, { timeout: 90000 })
}
