export interface CalendarExportEvent {
  uid: string
  title: string
  date: string // YYYY-MM-DD
  startTime?: string // HH:mm
  endTime?: string // HH:mm
  location?: string
  description?: string
  url?: string
}

function escapeIcsText(val = ''): string {
  return val
    .replace(/\\/g, '\\\\')
    .replace(/;/g, '\\;')
    .replace(/,/g, '\\,')
    .replace(/\r?\n/g, '\\n')
}

function formatIcsDate(dateStr: string, timeStr?: string): string {
  const cleanDate = dateStr.replace(/-/g, '').slice(0, 8)
  if (!timeStr) return cleanDate
  const [hh = '09', mm = '00'] = timeStr.split(':')
  return `${cleanDate}T${hh.padStart(2, '0')}${mm.padStart(2, '0')}00`
}

function nextDayStr(dateStr: string): string {
  const [y, m, d] = dateStr.slice(0, 10).split('-').map(Number)
  const dt = new Date(y, (m || 1) - 1, (d || 1) + 1)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${dt.getFullYear()}${pad(dt.getMonth() + 1)}${pad(dt.getDate())}`
}

function nowUtcStamp(): string {
  return new Date().toISOString().replace(/[-:]/g, '').replace(/\.\d+Z$/, 'Z')
}

export function buildIcsContent(events: CalendarExportEvent[], calendarName = 'JobInsight 校招日历'): string {
  const lines = [
    'BEGIN:VCALENDAR',
    'VERSION:2.0',
    'PRODID:-//JobInsight//Campus Recruiting Calendar//ZH',
    'CALSCALE:GREGORIAN',
    'METHOD:PUBLISH',
    `X-WR-CALNAME:${escapeIcsText(calendarName)}`,
    'X-WR-TIMEZONE:Asia/Shanghai'
  ]

  const stamp = nowUtcStamp()
  for (const ev of events) {
    lines.push('BEGIN:VEVENT')
    lines.push(`UID:${escapeIcsText(ev.uid)}@jobinsight.local`)
    lines.push(`DTSTAMP:${stamp}`)
    if (ev.startTime) {
      lines.push(`DTSTART;TZID=Asia/Shanghai:${formatIcsDate(ev.date, ev.startTime)}`)
      lines.push(`DTEND;TZID=Asia/Shanghai:${formatIcsDate(ev.date, ev.endTime || '20:30')}`)
    } else {
      lines.push(`DTSTART;VALUE=DATE:${formatIcsDate(ev.date)}`)
      lines.push(`DTEND;VALUE=DATE:${nextDayStr(ev.date)}`)
    }
    lines.push(`SUMMARY:${escapeIcsText(ev.title)}`)
    if (ev.location) lines.push(`LOCATION:${escapeIcsText(ev.location)}`)
    if (ev.description) lines.push(`DESCRIPTION:${escapeIcsText(ev.description)}`)
    if (ev.url) lines.push(`URL:${escapeIcsText(ev.url)}`)
    lines.push('BEGIN:VALARM')
    lines.push('TRIGGER:-P1D')
    lines.push('ACTION:DISPLAY')
    lines.push(`DESCRIPTION:${escapeIcsText(`明天：${ev.title}`)}`)
    lines.push('END:VALARM')
    lines.push('END:VEVENT')
  }

  lines.push('END:VCALENDAR')
  return lines.join('\r\n')
}

export function downloadIcsFile(events: CalendarExportEvent[], filename = 'jobinsight-calendar.ics', calendarName = 'JobInsight 校招日历') {
  if (!events.length) return false
  const content = buildIcsContent(events, calendarName)
  const blob = new Blob([content], { type: 'text/calendar;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename.endsWith('.ics') ? filename : `${filename}.ics`
  document.body.appendChild(a)
  a.click()
  document.body.removeChild(a)
  window.setTimeout(() => URL.revokeObjectURL(url), 1000)
  return true
}
