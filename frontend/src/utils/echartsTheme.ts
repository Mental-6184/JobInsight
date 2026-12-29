/**
 * JobInsight 统一暖纸数据可视化色盘与 ECharts 配置工厂
 * 严格遵循 Anthropic 暖纸美学：炭黑 / 陶土 / 暖麦 / 石墨 / 松青
 */

export const JI_CHART_PALETTE = [
  '#141413', // 1. 炭黑主系列
  '#C96442', // 2. 品牌陶土强调
  '#D49A6A', // 3. 暖麦金
  '#575651', // 4. 石墨灰
  '#2B6B56', // 5. 克制松青
  '#8C5A46', // 6. 焦褐
  '#A6A298', // 7. 暖砂灰
  '#B45309'  // 8. 琥珀
]

export const JI_CHART_COLORS = {
  ink: '#141413',
  accent: '#C96442',
  accentSoft: 'rgba(201, 100, 66, 0.14)',
  sand: '#D49A6A',
  muted: '#575651',
  subtle: '#7A7870',
  emerald: '#2B6B56',
  splitLine: 'rgba(20, 20, 19, 0.075)',
  axisLine: 'rgba(20, 20, 19, 0.14)',
  paper: '#FAF9F5'
}

export function warmTooltip(trigger: 'axis' | 'item' = 'axis') {
  return {
    trigger,
    backgroundColor: '#141413',
    borderColor: 'rgba(250, 249, 245, 0.12)',
    borderWidth: 1,
    padding: [10, 14],
    textStyle: {
      color: '#FAF9F5',
      fontSize: 12.5,
      fontFamily: "'Inter', 'PingFang SC', sans-serif"
    }
  }
}

export function warmAxisLabel(extra: Record<string, unknown> = {}) {
  return {
    color: '#575651',
    fontSize: 12,
    fontFamily: "'Inter', 'PingFang SC', sans-serif",
    ...extra
  }
}

export function warmSplitLine() {
  return {
    lineStyle: {
      color: JI_CHART_COLORS.splitLine,
      type: 'dashed' as const
    }
  }
}
