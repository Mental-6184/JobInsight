import request from '@/utils/request'
import type { AiAgentTrace, AiMatchVO, AiWorkspaceInfo, ApiResult, JobVO } from '@/types/api'

export function getAiWorkspaceApi() {
  return request.get<ApiResult<AiWorkspaceInfo>>('/ai/workspace').then((r) => r.data.data)
}

export function calculateMatchApi(jobId: number, data?: Record<string, unknown>) {
  return request.post<ApiResult<AiMatchVO>>(`/ai/match/${jobId}`, data || {}).then((r) => r.data.data)
}

export async function streamSsePost(
  url: string,
  body: Record<string, unknown>,
  onChunk: (text: string) => void,
  onRefs?: (refs: JobVO[]) => void,
  onDone?: () => void,
  onTrace?: (trace: AiAgentTrace) => void
) {
  const token = localStorage.getItem('ji_token')
  const resp = await fetch(`/api/v1${url}`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {})
    },
    body: JSON.stringify(body)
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
        // Spring SseEmitter sends raw newline-split lines as data:<line>
        dataLines.push(rawLine.slice(5))
      }
      if (finished) break
    }
  }

  if (finished) {
    await reader.cancel().catch(() => {})
  }
}
