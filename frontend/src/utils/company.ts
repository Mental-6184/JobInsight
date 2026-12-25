import type { CompanyVO, JobVO } from '@/types/api'
import { sanitizeHtml } from '@/utils/sanitize'

const MONOGRAM_PALETTES = [
  { bg: '#F5ECE6', fg: '#B85334', border: 'rgba(201,100,66,0.2)' },
  { bg: '#EAF2EE', fg: '#2F5E52', border: 'rgba(47,94,82,0.18)' },
  { bg: '#EBF0F7', fg: '#1E4079', border: 'rgba(30,64,121,0.18)' },
  { bg: '#F2EEF8', fg: '#5B3E8C', border: 'rgba(91,62,140,0.18)' },
  { bg: '#F7F1E3', fg: '#8C6223', border: 'rgba(140,98,35,0.18)' },
  { bg: '#EAEAE7', fg: '#141413', border: 'rgba(20,20,19,0.14)' }
]

export function getMonogramStyle(name?: string) {
  const s = name || 'J'
  let hash = 0
  for (let i = 0; i < s.length; i++) hash = (hash * 31 + s.charCodeAt(i)) % 997
  const p = MONOGRAM_PALETTES[hash % MONOGRAM_PALETTES.length]
  return { background: p.bg, color: p.fg, borderColor: p.border }
}

/** 企查查官方最新搜索域名为 www.qcc.com（旧 qichacha.com 搜索路径会返回 405） */
export function getQichachaUrl(name?: string): string {
  const q = (name || '').trim()
  if (!q) return 'https://www.qcc.com'
  return `https://www.qcc.com/web/search?key=${encodeURIComponent(q)}`
}

export function getTianyanchaUrl(name?: string): string {
  const q = (name || '').trim()
  if (!q) return 'https://www.tianyancha.com'
  return `https://www.tianyancha.com/search?key=${encodeURIComponent(q)}`
}

export function getAiqichaUrl(name?: string): string {
  const q = (name || '').trim()
  if (!q) return 'https://aiqicha.baidu.com'
  return `https://aiqicha.baidu.com/s?q=${encodeURIComponent(q)}`
}

export function getCompanyBatches(jobs: JobVO[]): string[] {
  const set = new Set<string>()
  for (const j of jobs) {
    if (j.recruitBatch) set.add(j.recruitBatch)
  }
  return Array.from(set).slice(0, 2)
}

export function getCompanySalaryHint(jobs: JobVO[]): string {
  const withSalary = jobs.find((j) => j.salaryRaw && j.salaryRaw !== '薪资面议' && j.salaryRaw !== '面议')
  if (withSalary?.salaryRaw) return withSalary.salaryRaw
  const edu = jobs.find((j) => j.educationReq)?.educationReq
  if (edu) return `${edu}及以上`
  return '薪资面议'
}

export function getCompanyCitiesLabel(company: Pick<CompanyVO, 'city'>, jobs: JobVO[]): string {
  const set = new Set<string>()
  if (company.city) set.add(company.city)
  for (const j of jobs) {
    if (j.city) set.add(j.city)
  }
  const list = Array.from(set)
  if (!list.length) return '全国多地'
  if (list.length <= 2) return list.join(' / ')
  return `${list.slice(0, 2).join(' / ')} 等 ${list.length} 城`
}

function escapeHtml(str: string): string {
  return str.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
}

function inlineMd(text: string): string {
  return text.replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>').replace(/`([^`]+)`/g, '<code>$1</code>')
}

export function renderRichMarkdown(raw: string): string {
  if (!raw) return ''
  const codeBlocks: string[] = []
  const s = raw.replace(/```([\w-]*)\n([\s\S]*?)```/g, (_m, lang, code) => {
    const idx = codeBlocks.length
    codeBlocks.push(`<pre class="md-pre"><code data-lang="${escapeHtml(lang || '')}">${escapeHtml(code.trimEnd())}</code></pre>`)
    return `\n@@CODEBLOCK_${idx}@@\n`
  })

  const lines = escapeHtml(s).split(/\r?\n/)
  const out: string[] = []
  let i = 0
  while (i < lines.length) {
    const trimmed = lines[i].trim()
    if (!trimmed) {
      i++
      continue
    }
    const cbMatch = trimmed.match(/^@@CODEBLOCK_(\d+)@@$/)
    if (cbMatch) {
      out.push(codeBlocks[Number(cbMatch[1])] || '')
      i++
      continue
    }
    if (trimmed.startsWith('|') && i + 1 < lines.length && /^\|?[\s:|-]+\|/.test(lines[i + 1].trim())) {
      const parseRow = (r: string) =>
        r.split('|').map((c) => c.trim()).filter((c, idx, arr) => !(idx === 0 && c === '') && !(idx === arr.length - 1 && c === ''))
      const headers = parseRow(trimmed)
      i += 2
      const rows: string[][] = []
      while (i < lines.length && lines[i].trim().startsWith('|')) {
        rows.push(parseRow(lines[i].trim()))
        i++
      }
      out.push(
        `<div class="md-table-wrap"><table class="md-table"><thead><tr>${headers.map((h) => `<th>${inlineMd(h)}</th>`).join('')}</tr></thead><tbody>${rows.map((r) => `<tr>${r.map((c) => `<td>${inlineMd(c)}</td>`).join('')}</tr>`).join('')}</tbody></table></div>`
      )
      continue
    }
    const hMatch = trimmed.match(/^(#{1,4})\s+(.+)$/)
    if (hMatch) {
      const level = Math.min(4, Math.max(3, hMatch[1].length))
      out.push(`<h${level} class="md-h">${inlineMd(hMatch[2])}</h${level}>`)
      i++
      continue
    }
    if (/^[-*]\s+/.test(trimmed)) {
      const items: string[] = []
      while (i < lines.length && /^[-*]\s+/.test(lines[i].trim())) {
        items.push(`<li>${inlineMd(lines[i].trim().replace(/^[-*]\s+/, ''))}</li>`)
        i++
      }
      out.push(`<ul class="md-ul">${items.join('')}</ul>`)
      continue
    }
    if (/^\d+\.\s+/.test(trimmed)) {
      const items: string[] = []
      while (i < lines.length && /^\d+\.\s+/.test(lines[i].trim())) {
        items.push(`<li>${inlineMd(lines[i].trim().replace(/^\d+\.\s+/, ''))}</li>`)
        i++
      }
      out.push(`<ol class="md-ol">${items.join('')}</ol>`)
      continue
    }
    out.push(`<p class="md-p">${inlineMd(trimmed)}</p>`)
    i++
  }
  return sanitizeHtml(out.join(''))
}
