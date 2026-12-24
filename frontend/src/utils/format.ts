export function formatDateTime(raw?: string | null): string {
  if (!raw) return '—'
  const cleaned = String(raw).replace('T', ' ').split('.')[0]
  return cleaned.length > 16 ? cleaned.slice(0, 16) : cleaned
}

export function formatLocation(province?: string | null, city?: string | null): string {
  const c = (city || '').trim()
  const p = (province || '').replace(/省|市|自治区|回族|维吾尔|壮族|特别行政区/g, '').trim()
  if (!c && !p) return '全国'
  if (!p) return c
  if (!c) return p
  if (c === p || c.startsWith(p) || p.startsWith(c)) return c
  return `${p} · ${c}`
}

export function formatShortTitle(title?: string | null, maxLen = 46): string {
  const t = (title || '').trim()
  if (!t) return '校招岗位'
  return t.length > maxLen ? `${t.slice(0, maxLen)}…` : t
}
