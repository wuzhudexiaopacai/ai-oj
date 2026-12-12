import request from '../request'

/** 比赛接口 */
export function pageContests(params) {
  return request.get('/contest/page', { params })
}

export function getContestDetail(id) {
  return request.get(`/contest/${id}`)
}

/** 我报名的比赛（个人中心「我的比赛」） */
export function getMyContests() {
  return request.get('/contest/mine')
}

export function registerContest(id, password) {
  // 密码必须放在请求体：后端 @RequestBody 读取，放 query 会导致私有赛必然报名失败，
  // 且密码会进入访问日志/浏览器历史
  return request.post(`/contest/${id}/register`, password ? { password } : {})
}

export function getContestRank(id, params) {
  return request.get(`/contest/${id}/rank`, { params })
}
