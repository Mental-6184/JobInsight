import request from '@/utils/request'
import type { AiAgentTrace, AiMatchVO, AiWorkspaceInfo, ApiResult, JobVO } from '@/types/api'

export function getAiWorkspaceApi() {
  return request.get<ApiResult<AiWorkspaceInfo>>('/ai/workspace').then((r) => r.data.data)
}

export function calculateMatchApi(jobId: number, data?: Record<string, unknown>) {
  return request.post<ApiResult<AiMatchVO>>(`/ai/match/${jobId}`, data || {}).then((r) => r.data.data)
}

export interface StreamSseOptions {
  signal?: AbortSignal
  onThinking?: (text: string) => void
}

export async function streamSsePost(
  url: string,
  body: Record<string, unknown>,
  onChunk: (text: string) => void,
  onRefs?: (refs: JobVO[]) => void,
  onDone?: () => void,
  onTrace?: (trace: AiAgentTrace) => void,
  options?: StreamSseOptions
) {
  const token = sessionStorage.getItem('ji_token')
  const resp = await fetch(`/api/v1${url}`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {})
    },
    body: JSON.stringify(body),
    signal: options?.signal
  })
  if (!resp.ok || !resp.body) {
    let errText = `请求失败 (${resp.status})`
    try {
      const json = await resp.json()
      if (json?.message) errText = json.message
    } catch {
      // ignore
    }
    throw new Error(errText)
  }

  const reader = resp.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  let currentEvent = 'message'
  let dataLines: string[] = []

  let finished = false
  let doneCalled = false
  const finishOnce = () => {
    finished = true
    if (!doneCalled) {
      doneCalled = true
      onDone?.()
    }
  }

  const flushEvent = () => {
    if (!dataLines.length) return
    const data = dataLines.join('\n')
    dataLines = []
    if (currentEvent === 'done' || data.trim() === '[DONE]') {
      finishOnce()
      return
    }
    if (currentEvent === 'chunk') {
      onChunk(data)
    } else if (currentEvent === 'thinking' && options?.onThinking) {
      options.onThinking(data)
    } else if (currentEvent === 'trace' && onTrace) {
      try {
        onTrace(JSON.parse(data))
      } catch {
        // ignore
      }
    } else if (currentEvent === 'refs' && onRefs) {
      try {
        onRefs(JSON.parse(data))
      } catch {
        // ignore
      }
    }
  }

  try {
    while (!finished) {
      const { value, done } = await reader.read()
      if (done) {
        flushEvent()
        finishOnce()
        break
      }
      buffer += decoder.decode(value, { stream: true })
      const lines = buffer.split(/\r?\n/)
      buffer = lines.pop() || ''
      for (const rawLine of lines) {
        if (rawLine === '') {
          flushEvent()
          currentEvent = 'message'
        } else if (rawLine.startsWith('event:')) {
          flushEvent()
          currentEvent = rawLine.slice(6).trim()
        } else if (rawLine.startsWith('data:')) {
          dataLines.push(rawLine.slice(5))
        }
        if (finished) break
      }
    }
  } finally {
    if (finished || options?.signal?.aborted) {
      await reader.cancel().catch(() => {})
    }
  }
}
