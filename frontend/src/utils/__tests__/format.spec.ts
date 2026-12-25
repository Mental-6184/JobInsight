import { describe, expect, it } from 'vitest'
import { formatDateTime, formatLocation, formatShortTitle } from '../format'

describe('format utils', () => {
  it('formats ISO datetime cleanly and handles empty values', () => {
    expect(formatDateTime('2026-12-25T16:30:45.123Z')).toBe('2026-12-25 16:30')
    expect(formatDateTime(null)).toBe('—')
  })

  it('deduplicates province and municipality names', () => {
    expect(formatLocation('北京市', '北京')).toBe('北京')
    expect(formatLocation('山西省', '太原')).toBe('山西 · 太原')
    expect(formatLocation('', '')).toBe('全国')
  })

  it('truncates overly long titles with ellipsis', () => {
    expect(formatShortTitle('短标题', 10)).toBe('短标题')
    expect(formatShortTitle('这是一个非常非常长的校招岗位名称用于测试截断效果', 8)).toBe('这是一个非常非常…')
  })
})
