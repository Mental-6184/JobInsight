const VISITOR_ID_KEY = 'ji_vid_v1'
const NOTICE_CHANNEL_NAME = 'ji_notices_sync'
export const NOTICE_UPDATED_EVENT = 'ji-notices-updated'

let cachedVisitorId = ''

export function getOrCreateVisitorId(): string {
  if (cachedVisitorId) return cachedVisitorId
  try {
    const existing = localStorage.getItem(VISITOR_ID_KEY)
    if (existing && /^[A-Za-z0-9_-]{8,64}$/.test(existing)) {
      cachedVisitorId = existing
      return existing
    }
    const generated =
      typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
        ? crypto.randomUUID().replace(/-/g, '')
        : `${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 12)}`
    localStorage.setItem(VISITOR_ID_KEY, generated)
    cachedVisitorId = generated
    return generated
  } catch {
    return ''
  }
}

export function reportPageVisit(path: string) {
  if (!path || path.startsWith('/admin')) return
  const visitorId = getOrCreateVisitorId()
  try {
    const payload = JSON.stringify({ path, visitorId })
    const headers: Record<string, string> = { 'Content-Type': 'application/json' }
    if (visitorId) headers['X-Visitor-Id'] = visitorId
    void fetch('/api/v1/stats/visit', {
      method: 'POST',
      headers,
      body: payload,
      keepalive: true
    }).catch(() => {
      // 埋点上报失败时静默忽略，绝不影响页面交互
    })
  } catch {
    // ignore
  }
}

export function broadcastNoticesUpdated() {
  window.dispatchEvent(new CustomEvent(NOTICE_UPDATED_EVENT))
  try {
    if (typeof BroadcastChannel !== 'undefined') {
      const ch = new BroadcastChannel(NOTICE_CHANNEL_NAME)
      ch.postMessage({ type: 'updated', ts: Date.now() })
      ch.close()
    }
  } catch {
    // ignore
  }
}

export function subscribeNoticesUpdated(handler: () => void): () => void {
  const onLocal = () => handler()
  window.addEventListener(NOTICE_UPDATED_EVENT, onLocal)
  let ch: BroadcastChannel | null = null
  try {
    if (typeof BroadcastChannel !== 'undefined') {
      ch = new BroadcastChannel(NOTICE_CHANNEL_NAME)
      ch.onmessage = () => handler()
    }
  } catch {
    ch = null
  }
  return () => {
    window.removeEventListener(NOTICE_UPDATED_EVENT, onLocal)
    try {
      ch?.close()
    } catch {
      // ignore
    }
  }
}
