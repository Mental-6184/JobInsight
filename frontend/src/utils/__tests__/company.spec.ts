import { describe, expect, it, vi } from 'vitest'

vi.mock('@/utils/sanitize', () => ({
  sanitizeHtml: (dirty: string) => dirty
}))

import { getQichachaUrl, getTianyanchaUrl, getAiqichaUrl, renderRichMarkdown } from '../company'

describe('company utils', () => {
  it('builds valid qcc.com search url instead of legacy 405 domain', () => {
    expect(getQichachaUrl('华为技术有限公司')).toBe(
      `https://www.qcc.com/web/search?key=${encodeURIComponent('华为技术有限公司')}`
    )
    expect(getTianyanchaUrl('腾讯')).toContain('www.tianyancha.com/search?key=')
    expect(getAiqichaUrl('字节跳动')).toContain('aiqicha.baidu.com/s?q=')
  })

  it('escapes raw HTML tags before sanitization when rendering rich markdown', () => {
    const html = renderRichMarkdown('### 标题\n<script>alert(1)</script><img src=x onerror=alert(2)>\n**加粗**')
    expect(html).toContain('<h3')
    expect(html).toContain('<strong>加粗</strong>')
    expect(html).not.toContain('<script>')
    expect(html).not.toContain('<img ')
    expect(html).toContain('&lt;script&gt;')
  })

  it('renders markdown tables cleanly', () => {
    const md = '| 城市 | 均薪 |\n| --- | --- |\n| 上海 | 18K |'
    const html = renderRichMarkdown(md)
    expect(html).toContain('<table')
    expect(html).toContain('<th>城市</th>')
    expect(html).toContain('<td>18K</td>')
  })
})
