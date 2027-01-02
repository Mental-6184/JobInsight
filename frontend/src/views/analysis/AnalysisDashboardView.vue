<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import * as echarts from '@/utils/echarts'
import { JI_CHART_PALETTE, JI_CHART_COLORS, warmTooltip, warmAxisLabel, warmSplitLine } from '@/utils/echartsTheme'
import { getStatsDashboardApi } from '@/api/stats'
import { formatDateTime } from '@/utils/format'
import type { StatsDashboardVO } from '@/types/api'
import SectionSubTabs from '@/components/SectionSubTabs.vue'

const analysisTabs = [
  { label: '趋势大屏', to: '/analysis' },
  { label: '热力地图', to: '/map' },
  { label: 'Offer 对比', to: '/offers', badge: 'NEW' }
]

const router = useRouter()
const loading = ref(true)
const dashboard = ref<StatsDashboardVO | null>(null)

const citySalaryRef = ref<HTMLElement | null>(null)
const compTypeRef = ref<HTMLElement | null>(null)
const salaryRef = ref<HTMLElement | null>(null)
const skillRef = ref<HTMLElement | null>(null)
const catRef = ref<HTMLElement | null>(null)
const trendRef = ref<HTMLElement | null>(null)

const charts: echarts.ECharts[] = []

const insights = computed(() => {
  const d = dashboard.value
  if (!d) return []
  const topCity = d.cityTop15?.[0]
  const totalActive = Math.max(1, d.overview?.activeJobs || d.overview?.totalJobs || 1)
  const parsedTotal = d.overview?.parsedSalaryJobs || 0
  const disclosurePct = ((parsedTotal / totalActive) * 100).toFixed(1)
  const highestPayCity = [...(d.citySalaryTop || [])]
    .filter((c) => c.avgSalary && Number(c.avgSalary) > 0 && Number((c as any).parsedCount || 0) >= 3)
    .sort((a, b) => Number(b.avgSalary || 0) - Number(a.avgSalary || 0))[0]
  const topSkills = (d.skillWordCloud || []).slice(0, 3).map((s) => s.name).join(' / ')
  const topType = d.companyTypeDistribution?.[0]
  const topHl = d.topHighlights?.[0]

  return [
    {
      tag: '最热求职城市',
      value: topCity ? `${topCity.name} (${topCity.value} 岗)` : '—',
      desc: '全国校招机会供给最集中的城市高地，点击图表柱条直达筛选',
      action: topCity ? () => router.push({ path: '/jobs', query: { city: String(topCity.name) } }) : undefined
    },
    {
      tag: '可解析月薪样本参考',
      value: highestPayCity
        ? `${highestPayCity.name} · ¥${(Number(highestPayCity.avgSalary) / 1000).toFixed(1)}K`
        : `有效月薪样本 ${parsedTotal} 条`,
      desc: highestPayCity
        ? `仅统计明确标薪岗位（该城 n=${(highestPayCity as any).parsedCount || 0}，全库标薪率 ${disclosurePct}%，仅供参考）`
        : `校招岗位普遍为薪资面议（全库明确月薪披露率 ${disclosurePct}%），不强行外推城市均薪`,
      action: highestPayCity ? () => router.push({ path: '/jobs', query: { city: String(highestPayCity.name) } }) : undefined
    },
    {
      tag: '企业供给主力',
      value: topType ? `${topType.name} (${topType.value} 岗)` : '—',
      desc: topType?.avgSalary ? `平均参考月薪 ¥${(Number(topType.avgSalary) / 1000).toFixed(1)}K` : '多元单位覆盖校招全场景',
      action: () => router.push('/companies')
    },
    {
      tag: '核心需求技能 & 亮点',
      value: topSkills || 'Java / Python / AI',
      desc: topHl ? `最高频福利亮点：「${topHl.name}」(${topHl.value} 次提及)` : '覆盖前后端、算法与工程岗',
      action: () => router.push('/jobs')
    }
  ]
})

function initChart(el: HTMLElement | null, option: echarts.EChartsOption, onClick?: (params: any) => void) {
  if (!el) return
  const inst = echarts.init(el)
  inst.setOption(option)
  if (onClick) {
    inst.on('click', onClick)
  }
  charts.push(inst)
}

function handleResize() {
  charts.forEach((c) => c.resize())
}

onMounted(async () => {
  loading.value = true
  try {
    dashboard.value = await getStatsDashboardApi()
    loading.value = false
    await nextTick()

    const d = dashboard.value
    const salaryByCity = new Map<string, { avgSalary: number | null; parsedCount: number }>()
    for (const s of d.citySalaryTop || []) {
      salaryByCity.set(String(s.name), {
        avgSalary: s.avgSalary ? Number(s.avgSalary) : null,
        parsedCount: Number((s as any).parsedCount || 0)
      })
    }
    const cityRows = (d.cityTop15 || []).slice(0, 12).map((c) => {
      const sal = salaryByCity.get(String(c.name))
      return {
        name: c.name,
        jobCount: c.value,
        avgSalary: sal && sal.parsedCount >= 3 ? sal.avgSalary : null,
        parsedCount: sal ? sal.parsedCount : 0
      }
    })
    const hasEnoughSalarySamples = cityRows.some((r) => r.avgSalary !== null)

    const maxJobCount = Math.max(100, ...cityRows.map((i) => Number(i.jobCount || 0)))
    const maxAvgSalK = Math.max(15, ...cityRows.map((i) => (i.avgSalary ? Number(i.avgSalary) / 1000 : 0)))

    // 1. 城市机会密度 vs 参考平均月薪双轴图
    initChart(
      citySalaryRef.value,
      {
        tooltip: {
          ...warmTooltip('axis'),
          axisPointer: { type: 'shadow' },
          formatter: (params: any) => {
            const list = Array.isArray(params) ? params : [params]
            const idx = list[0]?.dataIndex ?? 0
            const row = cityRows[idx]
            if (!row) return ''
            const salLine = row.avgSalary
              ? `参考月薪：<b>¥${(row.avgSalary / 1000).toFixed(1)}K</b>（有效样本 n=${row.parsedCount}）`
              : `参考月薪：样本不足（n=${row.parsedCount} &lt; 3，不参与均薪估算）`
            return `<div style="line-height:1.6"><strong>${row.name}</strong><br/>在招岗位：<b>${row.jobCount}</b> 岗<br/>${salLine}</div>`
          }
        },
        legend: { top: 0, right: 10, textStyle: { color: '#575651', fontSize: 12.5 } },
        grid: { left: 56, right: 56, top: 48, bottom: 42 },
        xAxis: { type: 'category', data: cityRows.map((i) => i.name), axisLabel: warmAxisLabel({ rotate: 18 }) },
        yAxis: [
          {
            type: 'value',
            name: '岗位数',
            nameTextStyle: { color: '#7a7870', fontSize: 12 },
            max: Math.ceil((maxJobCount * 1.15) / 500) * 500,
            axisLabel: warmAxisLabel(),
            splitLine: warmSplitLine()
          },
          {
            type: 'value',
            name: '均薪(K)',
            nameTextStyle: { color: '#7a7870', fontSize: 12 },
            max: Math.ceil((maxAvgSalK * 1.25) / 5) * 5,
            axisLabel: warmAxisLabel({ formatter: (v: number) => `${v}K` }),
            splitLine: { show: false }
          }
        ],
        series: [
          {
            name: '在招岗位数',
            type: 'bar',
            barMaxWidth: 28,
            data: cityRows.map((i) => i.jobCount),
            itemStyle: {
              borderRadius: [3, 3, 0, 0],
              color: '#141413'
            }
          },
          {
            name: hasEnoughSalarySamples ? '参考月薪(K · n≥3)' : '样本不足(n<3)',
            type: 'line',
            yAxisIndex: 1,
            smooth: true,
            connectNulls: false,
            symbolSize: 8,
            data: cityRows.map((i) => (i.avgSalary ? Number((Number(i.avgSalary) / 1000).toFixed(1)) : null)),
            itemStyle: { color: '#c96442' },
            lineStyle: { width: 2.5, color: '#c96442' }
          }
        ]
      },
      (p) => {
        if (p?.name) router.push({ path: '/jobs', query: { city: p.name } })
      }
    )

    // 2. 企业性质分布与均薪对比（暖纸出版色盘）
    const typeRows = (d.companyTypeDistribution?.length ? d.companyTypeDistribution : d.topIndustries).slice(0, 6)
    initChart(compTypeRef.value, {
      tooltip: {
        ...warmTooltip('item'),
        formatter: (p: any) => {
          const sal = p.data?.avgSalary ? `<br/>参考均薪：¥${(p.data.avgSalary / 1000).toFixed(1)}K` : ''
          return `<strong>${p.name}</strong><br/>岗位数：${p.value} (${p.percent}%)${sal}`
        }
      },
      legend: { bottom: 0, textStyle: { fontSize: 12, color: '#575651' } },
      color: JI_CHART_PALETTE,
      series: [
        {
          type: 'pie',
          radius: ['48%', '74%'],
          center: ['50%', '43%'],
          itemStyle: { borderRadius: 3, borderColor: '#fff', borderWidth: 2 },
          label: { show: false },
          data: typeRows.map((i: any) => ({ name: i.name, value: i.value, avgSalary: i.avgSalary }))
        }
      ]
    })

    // 3. 月薪区间金字塔柱状图
    initChart(
      salaryRef.value,
      {
        tooltip: warmTooltip('axis'),
        grid: { left: 52, right: 20, top: 28, bottom: 36 },
        xAxis: { type: 'category', data: d.salaryDistribution.map((i) => i.name), axisLabel: warmAxisLabel() },
        yAxis: { type: 'value', axisLabel: warmAxisLabel(), splitLine: warmSplitLine() },
        series: [
          {
            type: 'bar',
            barMaxWidth: 36,
            data: d.salaryDistribution.map((i) => i.value),
            itemStyle: {
              borderRadius: [3, 3, 0, 0],
              color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
                { offset: 0, color: '#c96442' },
                { offset: 1, color: '#e2a382' }
              ])
            }
          }
        ]
      },
      (p) => {
        const minMap: Record<string, number> = { '10K-15K': 10000, '15K-20K': 15000, '20K-30K': 20000, '30K以上': 30000 }
        if (minMap[p.name]) router.push({ path: '/jobs', query: { salaryMin: minMap[p.name] } })
      }
    )

    // 4. 热门技术栈 TOP 15（点击跳岗位筛选）
    const skills = d.skillWordCloud.slice(0, 15).reverse()
    initChart(
      skillRef.value,
      {
        tooltip: warmTooltip('axis'),
        grid: { left: 96, right: 24, top: 12, bottom: 28 },
        xAxis: { type: 'value', axisLabel: warmAxisLabel(), splitLine: warmSplitLine() },
        yAxis: { type: 'category', data: skills.map((i) => i.name), axisLabel: warmAxisLabel({ color: '#141413' }) },
        series: [
          {
            type: 'bar',
            barMaxWidth: 16,
            data: skills.map((i) => i.value),
            itemStyle: { borderRadius: [0, 3, 3, 0], color: JI_CHART_COLORS.ink }
          }
        ]
      },
      (p) => {
        if (p?.name) router.push({ path: '/jobs', query: { skill: p.name } })
      }
    )

    // 5. 岗位类别分布
    initChart(
      catRef.value,
      {
        tooltip: warmTooltip('item'),
        legend: { bottom: 0, textStyle: { fontSize: 12, color: '#575651' } },
        color: JI_CHART_PALETTE,
        series: [
          {
            type: 'pie',
            radius: ['46%', '72%'],
            center: ['50%', '43%'],
            itemStyle: { borderRadius: 3, borderColor: '#fff', borderWidth: 2 },
            label: { show: false },
            data: d.categoryDistribution.slice(0, 8)
          }
        ]
      },
      (p) => {
        if (p?.name && p.name !== '未分类') router.push({ path: '/jobs', query: { category: p.name } })
      }
    )

    // 6. 近 14 天岗位新增趋势
    initChart(trendRef.value, {
      tooltip: warmTooltip('axis'),
      grid: { left: 52, right: 24, top: 28, bottom: 36 },
      xAxis: { type: 'category', data: d.dailyTrend.map((i) => i.date), axisLabel: warmAxisLabel() },
      yAxis: { type: 'value', axisLabel: warmAxisLabel(), splitLine: warmSplitLine() },
      series: [
        {
          type: 'line',
          smooth: true,
          symbolSize: 7,
          data: d.dailyTrend.map((i) => i.count),
          lineStyle: { width: 2.5, color: '#c96442' },
          itemStyle: { color: '#c96442' },
          areaStyle: {
            color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
              { offset: 0, color: 'rgba(201, 100, 66, 0.22)' },
              { offset: 1, color: 'rgba(201, 100, 66, 0.01)' }
            ])
          }
        }
      ]
    })

    window.addEventListener('resize', handleResize)
  } finally {
    loading.value = false
  }
})

onUnmounted(() => {
  window.removeEventListener('resize', handleResize)
  charts.forEach((c) => c.dispose())
})
</script>

<template>
  <div class="ji-container--wide dash-wrap">
    <SectionSubTabs :items="analysisTabs" />
    <div class="dash-hero">
      <div>
        <span class="dash-eyebrow">JOBINSIGHT DECISION INTELLIGENCE</span>
        <h1>校招就业态势与决策分析大屏</h1>
        <p v-if="dashboard" class="sub-note">
          更新于 {{ formatDateTime(dashboard.overview.dataUpdatedAt) }} · 点击图表任意城市、技能或薪资柱条联动筛选对应岗位
        </p>
      </div>
      <div class="dash-actions">
        <button type="button" class="da-btn" @click="router.push('/map')">切换热力地图</button>
        <button type="button" class="da-btn" @click="router.push('/screen')">进入全屏大屏 ↗</button>
        <button type="button" class="da-btn primary" @click="router.push('/ai')">AI 深度研判 ↗</button>
      </div>
    </div>

    <el-skeleton v-if="loading" :rows="10" animated />
    <template v-else-if="dashboard">
      <!-- 五大关键指标 -->
      <div class="kpi-row">
        <div class="kpi-card">
          <div class="kpi-v">{{ dashboard.overview.totalJobs }}</div>
          <div class="kpi-k">累计核验岗位</div>
        </div>
        <div class="kpi-card">
          <div class="kpi-v">{{ dashboard.overview.activeJobs }}</div>
          <div class="kpi-k">当前在招机会</div>
        </div>
        <div class="kpi-card">
          <div class="kpi-v">{{ dashboard.overview.totalCompanies }}</div>
          <div class="kpi-k">覆盖重点企业</div>
        </div>
        <div class="kpi-card">
          <div class="kpi-v">{{ dashboard.overview.totalCities }}</div>
          <div class="kpi-k">覆盖核心城市</div>
        </div>
        <div class="kpi-card">
          <div class="kpi-v">{{ dashboard.overview.parsedSalaryJobs }}</div>
          <div class="kpi-k">明确月薪样本</div>
        </div>
      </div>

      <!-- 智能决策洞察卡（解决"鸡肋"痛点，直接提炼结论） -->
      <div class="insight-grid">
        <div
          v-for="item in insights"
          :key="item.tag"
          class="insight-card"
          :class="{ clickable: Boolean(item.action) }"
          @click="item.action && item.action()"
        >
          <span class="ins-tag">{{ item.tag }}</span>
          <strong class="ins-val">{{ item.value }}</strong>
          <p class="ins-desc">{{ item.desc }}</p>
        </div>
      </div>

      <!-- 福利亮点 & 批次速览 -->
      <div v-if="dashboard.topHighlights?.length || dashboard.batchDistribution?.length" class="pulse-strips">
        <div v-if="dashboard.topHighlights?.length" class="pulse-box">
          <span class="pb-label">高频福利亮点：</span>
          <div class="pb-tags">
            <button
              v-for="h in dashboard.topHighlights.slice(0, 7)"
              :key="h.name"
              type="button"
              class="pb-chip"
              @click="router.push({ path: '/jobs', query: { keyword: h.name } })"
            >
              {{ h.name }} · {{ h.value }}
            </button>
          </div>
        </div>
        <div class="pulse-box">
          <span class="pb-label">非月薪样本透明计数：</span>
          <span class="pb-note">
            日薪 {{ dashboard.salaryUnparsedSummary.dailyCount }} 条 · 面议 {{ dashboard.salaryUnparsedSummary.negotiableCount }} 条 · 未知 {{ dashboard.salaryUnparsedSummary.unknownCount }} 条
          </span>
        </div>
      </div>

      <!-- 交互式图表矩阵 -->
      <div class="chart-grid">
        <div class="chart-card span-2">
          <div class="cc-head">
            <div>
              <h3>城市机会密度与标薪参考（仅展示 n≥3 样本城市均薪）</h3>
              <small>
                柱状为在招岗位数；全库明确标薪 {{ dashboard.overview.parsedSalaryJobs }} 岗（占比
                {{ ((dashboard.overview.parsedSalaryJobs / Math.max(1, dashboard.overview.activeJobs || 1)) * 100).toFixed(1) }}%），样本不足 3 条的城市不强行绘制均薪
              </small>
            </div>
            <span class="cc-badge">样本透明</span>
          </div>
          <div ref="citySalaryRef" class="chart-box tall" />
        </div>

        <div class="chart-card">
          <div class="cc-head">
            <div>
              <h3>企业性质供给结构</h3>
              <small>央国企 / 民企 / 事业单位 / 银行占比与均薪</small>
            </div>
          </div>
          <div ref="compTypeRef" class="chart-box" />
        </div>

        <div class="chart-card">
          <div class="cc-head">
            <div>
              <h3>月薪区间分布</h3>
              <small>点击对应区间直接筛选高薪岗位</small>
            </div>
            <span class="cc-badge">可点击</span>
          </div>
          <div ref="salaryRef" class="chart-box" />
        </div>

        <div class="chart-card">
          <div class="cc-head">
            <div>
              <h3>核心技术栈需求 TOP 15</h3>
              <small>点击技能标签检索关联岗位</small>
            </div>
            <span class="cc-badge">可点击</span>
          </div>
          <div ref="skillRef" class="chart-box" />
        </div>

        <div class="chart-card">
          <div class="cc-head">
            <div>
              <h3>岗位类别分布</h3>
              <small>研发 / 算法 / 产品 / 职能 / 管培占比</small>
            </div>
          </div>
          <div ref="catRef" class="chart-box" />
        </div>

        <div class="chart-card span-2">
          <div class="cc-head">
            <div>
              <h3>近 14 天岗位上新脉冲趋势</h3>
              <small>追踪校招黄金投放窗口期与日常更新节奏</small>
            </div>
          </div>
          <div ref="trendRef" class="chart-box" />
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.dash-wrap {
  padding-top: 28px;
  padding-bottom: 84px;
}
.dash-hero {
  background: #141413;
  color: #faf9f5;
  border-radius: 12px;
  padding: 36px 40px;
  margin-bottom: 22px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 24px;
  flex-wrap: wrap;
}
.dash-eyebrow {
  display: inline-block;
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.14em;
  color: #e08b6a;
  margin-bottom: 8px;
}
.dash-hero h1 {
  margin: 0 0 8px;
  font-family: var(--ji-font-serif);
  font-size: 36px;
  font-weight: 500;
  letter-spacing: -0.025em;
  line-height: 1.15;
}
.sub-note {
  margin: 0;
  font-size: 14px;
  color: #c2bfb6;
}
.dash-actions {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}
.da-btn {
  height: 40px;
  padding: 0 18px;
  border-radius: 6px;
  border: 1px solid rgba(255, 255, 255, 0.2);
  background: rgba(255, 255, 255, 0.06);
  color: #faf9f5;
  font-size: 13.5px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.15s ease, border-color 0.15s ease;
}
.da-btn:hover {
  background: rgba(255, 255, 255, 0.14);
}
.da-btn.primary {
  background: #c96442;
  color: #ffffff;
  border-color: #c96442;
  font-weight: 600;
}
.da-btn.primary:hover {
  background: #b85334;
}

.kpi-row {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  background: var(--ji-surface);
  border-radius: 10px;
  border: 1px solid var(--ji-border);
  overflow: hidden;
  margin-bottom: 20px;
}
.kpi-card {
  padding: 24px 28px;
  border-right: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column-reverse;
  gap: 8px;
}
.kpi-card:last-child {
  border-right: 0;
}
.kpi-v {
  font-size: 38px;
  font-weight: 600;
  letter-spacing: -0.03em;
  line-height: 1.05;
  color: var(--ji-ink);
  font-variant-numeric: tabular-nums;
}
.kpi-k {
  font-size: 13px;
  font-weight: 500;
  color: var(--ji-text-secondary);
}

.insight-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
  margin-bottom: 20px;
}
.insight-card {
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  border-radius: 10px;
  padding: 22px 24px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  transition: border-color 0.16s ease, background-color 0.16s ease;
}
.insight-card.clickable {
  cursor: pointer;
}
.insight-card.clickable:hover {
  border-color: var(--ji-border-strong);
  background: #fcfbf8;
}
.ins-tag {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.04em;
  color: var(--ji-accent);
}
.ins-val {
  font-size: 20px;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--ji-ink);
  font-variant-numeric: tabular-nums;
}
.ins-desc {
  margin: 0;
  font-size: 13px;
  color: var(--ji-text-secondary);
  line-height: 1.55;
}

.pulse-strips {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-bottom: 24px;
}
.pulse-box {
  background: #ffffff;
  border-radius: 10px;
  border: 1px solid var(--ji-border);
  padding: 15px 22px;
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.pb-label {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ji-ink);
}
.pb-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.pb-chip {
  border: 1px solid var(--ji-border);
  padding: 5px 12px;
  border-radius: 4px;
  background: var(--ji-bg);
  color: var(--ji-ink);
  font-size: 13px;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
  cursor: pointer;
  transition: background-color 0.14s ease, color 0.14s ease, border-color 0.14s ease;
}
.pb-chip:hover {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #faf9f5;
}
.pb-note {
  font-family: var(--ji-font-mono);
  font-size: 13px;
  color: var(--ji-text-secondary);
}

.chart-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 20px;
}
.chart-card {
  background: var(--ji-surface);
  border-radius: 10px;
  border: 1px solid var(--ji-border);
  padding: 26px 28px;
  min-width: 0;
}
.chart-card.span-2 {
  grid-column: span 2;
}
.cc-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 18px;
}
.cc-head h3 {
  margin: 0 0 4px;
  font-size: 18px;
  font-weight: 600;
  letter-spacing: -0.015em;
  color: var(--ji-ink);
}
.cc-head small {
  font-size: 13px;
  color: var(--ji-text-secondary);
}
.cc-badge {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 600;
  padding: 3px 9px;
  border-radius: 4px;
  background: var(--ji-surface-soft);
  color: var(--ji-text-secondary);
  white-space: nowrap;
}
.chart-box {
  height: 360px;
  width: 100%;
}
.chart-box.tall {
  height: 400px;
}

@media (max-width: 1080px) {
  .kpi-row {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .kpi-card {
    border-bottom: 1px solid var(--ji-border);
  }
  .insight-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 980px) {
  .kpi-row,
  .insight-grid,
  .chart-grid {
    grid-template-columns: 1fr;
  }
  .kpi-card {
    border-right: 0;
  }
  .chart-card.span-2 {
    grid-column: span 1;
  }
}
</style>
