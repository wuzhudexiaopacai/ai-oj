import request from '../request'

/** 认证与用户接口 */
export function getCaptcha() {
  return request.get('/auth/captcha')
}

export function login(data) {
  return request.post('/auth/login', data)
}

export function register(data) {
  return request.post('/auth/register', data)
}

export function getUserInfo() {
  // 注意：/user/info 由 UserController 提供，不是 /auth/user/info
  return request.get('/user/info')
}

export function logout() {
  return request.post('/auth/logout')
}

export function updateProfile(data) {
  // 同 getUserInfo：资料接口由 UserController 提供，路径为 /user/profile
  return request.put('/user/profile', data)
}

export function updatePassword(data) {
  return request.put('/user/password', data)
}
