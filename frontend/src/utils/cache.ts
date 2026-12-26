interface CacheEntry<T> {
  value: T
  expiresAt: number
}

const store = new Map<string, CacheEntry<unknown>>()
const inflight = new Map<string, Promise<unknown>>()

/**
 * 轻量内存 TTL + 并发请求去重缓存：
 * - 同一 key 并发请求复用同一个 Promise，消除重复接口风暴
 * - TTL 内路由切换瞬时返回，显著提升页面切换流畅度
 */
export function cachedFetch<T>(key: string, fetcher: () => Promise<T>, ttlMs = 90_000): Promise<T> {
  const now = Date.now()
  const hit = store.get(key)
  if (hit && hit.expiresAt > now) {
    return Promise.resolve(hit.value as T)
  }

  const pending = inflight.get(key)
  if (pending) {
    return pending as Promise<T>
  }

  const promise = fetcher()
    .then((data) => {
      if (store.size > 80) {
        const oldestKey = store.keys().next().value
        if (oldestKey) store.delete(oldestKey)
      }
      store.set(key, { value: data, expiresAt: Date.now() + ttlMs })
      return data
    })
    .finally(() => {
      inflight.delete(key)
    })

  inflight.set(key, promise)
  return promise
}

export function invalidateCache(prefix?: string) {
  if (!prefix) {
    store.clear()
    return
  }
  for (const k of store.keys()) {
    if (k.startsWith(prefix)) {
      store.delete(k)
    }
  }
}
