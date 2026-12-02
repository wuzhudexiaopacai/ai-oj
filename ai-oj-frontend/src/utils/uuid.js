/**
 * 生成 UUID v4
 *
 * crypto.randomUUID 仅在安全上下文（HTTPS 或 localhost）可用，
 * 通过局域网 IP 以 http 访问时它是 undefined，提交会在发请求前直接抛错。
 * 此处不可用时降级为 crypto.getRandomValues（非安全上下文同样可用）手拼 v4。
 */
export function uuid() {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  const bytes = new Uint8Array(16)
  crypto.getRandomValues(bytes)
  // 按 RFC 4122 设置版本号（4）与变体位（10xx）
  bytes[6] = (bytes[6] & 0x0f) | 0x40
  bytes[8] = (bytes[8] & 0x3f) | 0x80
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`
}
