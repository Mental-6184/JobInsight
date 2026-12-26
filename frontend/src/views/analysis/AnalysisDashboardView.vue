<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import * as echarts from '@/utils/echarts'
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
  const highestPayCity = [...(d.citySalaryTop || [])]
    .filter((c) => c.avgSalary && Number(c.avgSalary) > 0)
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
      tag: '高薪密度领先',
      value: highestPayCity ? `${highestPayCity.name} · ¥${(Number(highestPayCity.avgSalary) / 1000).toFixed(1)}K` : '—',
      desc: '基于可解析月薪样本统计的均薪领跑城市',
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
    const cityRows = (d.citySalaryTop && d.citySalaryTop.length ? d.citySalaryTop : d.cityTop15.map((c) => ({ name: c.name, jobCount: c.value, avgSalary: null }))).slice(0, 12)

    const maxJobCount = Math.max(100, ...cityRows.map((i) => Number(i.jobCount || 0)))
    const maxAvgSalK = Math.max(15, ...cityRows.map((i) => (i.avgSalary ? Number(i.avgSalary) / 1000 : 0)))

    // 1. 城市机会密度 vs 参考平均月薪双轴图（动态上限防止柱条/折线裁切）
    initChart(
      citySalaryRef.value,
      {
        tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
        legend: { top: 0, right: 10, textStyle: { color: '#5e5d59', fontSize: 12 } },
        grid: { left: 56, right: 56, top: 44, bottom: 38 },
        xAxis: { type: 'category', data: cityRows.map((i) => i.name), axisLabel: { color: '#5e5d59', rotate: 20 } },
        yAxis: [
          {
            type: 'value',
            name: '岗位数',
            max: Math.ceil((maxJobCount * 1.15) / 500) * 500,
            splitLine: { lineStyle: { color: 'rgba(20,20,19,0.06)' } }
          },
          {
            type: 'value',
            name: '均薪(K)',
            max: Math.ceil((maxAvgSalK * 1.25) / 5) * 5,
            axisLabel: { formatter: (v: number) => `${v}K` },
            splitLine: { show: false }
          }
        ],
        series: [
          {
            name: '在招岗位数',
            type: 'bar',
            barMaxWidth: 26,
            data: cityRows.map((i) => i.jobCount),
            itemStyle: {
              borderRadius: [6, 6, 0, 0],
              color: '#141413'
            }
          },
          {
            name: '参考月薪(K)',
            type: 'line',
            yAxisIndex: 1,
            smooth: true,
            connectNulls: true,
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

    // 2. 企业性质分布与均薪对比（高区分度编辑色板，无重复蓝色）
    const typeRows = (d.companyTypeDistribution?.length ? d.companyTypeDistribution : d.topIndustries).slice(0, 6)
    initChart(compTypeRef.value, {
      tooltip: {
        trigger: 'item',
        formatter: (p: any) => {
          const sal = p.data?.avgSalary ? `<br/>参考均薪：¥${(p.data.avgSalary / 1000).toFixed(1)}K` : ''
          return `<strong>${p.name}</strong><br/>岗位数：${p.value} (${p.percent}%)${sal}`
        }
      },
      legend: { bottom: 0, textStyle: { fontSize: 11.5, color: '#5e5d59' } },
      color: ['#141413', '#2563eb', '#0f766e', '#c96442', '#7c3aed', '#b45309'],
      series: [
        {
          type: 'pie',
          radius: ['46%', '72%'],
          center: ['50%', '43%'],
          itemStyle: { borderRadius: 4, borderColor: '#fff', borderWidth: 2 },
          label: { show: false },
          data: typeRows.map((i: any) => ({ name: i.name, value: i.value, avgSalary: i.avgSalary }))
        }
      ]
    })

    // 3. 月薪区间金字塔柱状图
    initChart(
      salaryRef.value,
      {
        tooltip: { trigger: 'axis' },
        grid: { left: 48, right: 20, top: 24, bottom: 32 },
        xAxis: { type: 'category', data: d.salaryDistribution.map((i) => i.name), axisLabel: { color: '#4b5563' } },
        yAxis: { type: 'value', splitLine: { lineStyle: { color: '#f1f5f9' } } },
        series: [
          {
            type: 'bar',
            barMaxWidth: 36,
            data: d.salaryDistribution.map((i) => i.value),
            itemStyle: {
              borderRadius: [10, 10, 0, 0],
              color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
                { offset: 0, color: '#4f46e5' },
                { offset: 1, color: '#818cf8' }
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
        tooltip: { trigger: 'axis' },
        grid: { left: 94, right: 24, top: 10, bottom: 25 },
        xAxis: { type: 'value', splitLine: { lineStyle: { color: '#f1f5f9' } } },
        yAxis: { type: 'category', data: skills.map((i) => i.name), axisLabel: { color: '#374151' } },
        series: [
          {
            type: 'bar',
            barMaxWidth: 16,
            data: skills.map((i) => i.value),
            itemStyle: { borderRadius: [0, 8, 8, 0], color: '#0284c7' }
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
        tooltip: { trigger: 'item' },
        legend: { bottom: 0, textStyle: { fontSize: 11.5, color: '#5e5d59' } },
        color: ['#141413', '#2563eb', '#0f766e', '#c96442', '#7c3aed', '#b45309', '#64748b', '#059669'],
        series: [
          {
            type: 'pie',
            radius: ['42%', '70%'],
            center: ['50%', '44%'],
            itemStyle: { borderRadius: 6, borderColor: '#fff', borderWidth: 2 },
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
      tooltip: { trigger: 'axis' },
      grid: { left: 48, right: 20, top: 24, bottom: 32 },
      xAxis: { type: 'category', data: d.dailyTrend.map((i) => i.date), axisLabel: { color: '#5f6368' } },
      yAxis: { type: 'value', splitLine: { lineStyle: { color: '#f1f5f9' } } },
      series: [
        {
          type: 'line',
          smooth: true,
          symbolSize: 7,
          data: d.dailyTrend.map((i) => i.count),
          lineStyle: { width: 3, color: '#0f9d58' },
          itemStyle: { color: '#0f9d58' },
          areaStyle: {
            color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
              { offset: 0, color: 'rgba(15, 157, 88, 0.25)' },
              { offset: 1, color: 'rgba(15, 157, 88, 0.01)' }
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
  <div class="ji-container dash-wrap">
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
              <h3>城市机会密度 vs 参考平均月薪</h3>
              <small>柱状为城市在招岗位数，折线为参考平均月薪 · 点击城市直达岗位列表</small>
            </div>
            <span class="cc-badge">联动筛选</span>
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
  padding-top: 24px;
  padding-bottom: 64px;
}
.dash-hero {
  background: #141413;
  color: #faf9f5;
  border-radius: 18px;
  padding: 28px 32px;
  margin-bottom: 18px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 20px;
  flex-wrap: wrap;
}
.dash-eyebrow {
  display: inline-block;
  font-size: 10.5px;
  font-weight: 700;
  letter-spacing: 0.14em;
  color: #93c5fd;
  margin-bottom: 6px;
}
.dash-hero h1 {
  margin: 0 0 6px;
  font-size: 26px;
}
.sub-note {
  margin: 0;
  font-size: 13px;
  color: #cbd5e1;
}
.dash-actions {
  display: flex;
  gap: 10px;
}
.da-btn {
  height: 36px;
  padding: 0 15px;
  border-radius: 8px;
  border: 1px solid rgba(255, 255, 255, 0.22);
  background: rgba(255, 255, 255, 0.08);
  color: #ffffff;
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.15s ease, border-color 0.15s ease;
}
.da-btn:hover {
  background: rgba(255, 255, 255, 0.16);
}
.da-btn.primary {
  background: #ffffff;
  color: #141413;
  border-color: #ffffff;
  font-weight: 600;
}
.da-btn.primary:hover {
  background: #f2f0ea;
}

.kpi-row {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}
.kpi-card {
  background: var(--ji-surface);
  border-radius: 22px;
  border: 1px solid var(--ji-border);
  box-shadow: var(--ji-shadow-sm);
  padding: 18px 20px;
}
.kpi-v {
  font-size: 28px;
  font-weight: 700;
  color: var(--ji-ink);
  font-variant-numeric: tabular-nums;
}
.kpi-k {
  font-size: 12.5px;
  color: #5f6368;
  margin-top: 4px;
}

.insight-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}
.insight-card {
  background: var(--ji-surface-soft);
  border: 1px solid var(--ji-border);
  border-radius: 14px;
  padding: 18px 20px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  transition: border-color 0.16s ease;
}
.insight-card.clickable {
  cursor: pointer;
}
.insight-card.clickable:hover {
  border-color: var(--ji-border-strong);
}
.ins-tag {
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.04em;
  color: #c96442;
}
.ins-val {
  font-size: 17px;
  color: #111827;
}
.ins-desc {
  margin: 0;
  font-size: 12px;
  color: #4b5563;
  line-height: 1.5;
}

.pulse-strips {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-bottom: 18px;
}
.pulse-box {
  background: #ffffff;
  border-radius: 18px;
  border: 1px solid var(--ji-border);
  padding: 12px 18px;
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.pb-label {
  font-size: 12.5px;
  font-weight: 700;
  color: #111827;
}
.pb-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.pb-chip {
  border: 1px solid rgba(20, 20, 19, 0.09);
  padding: 4px 10px;
  border-radius: 6px;
  background: #faf9f5;
  color: #141413;
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.14s ease, color 0.14s ease, border-color 0.14s ease;
}
.pb-chip:hover {
  background: #141413;
  border-color: #141413;
  color: #faf9f5;
}
.pb-note {
  font-size: 12.5px;
  color: #5f6368;
}

.chart-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 16px;
}
.chart-card {
  background: var(--ji-surface);
  border-radius: 24px;
  border: 1px solid var(--ji-border);
  box-shadow: var(--ji-shadow-sm);
  padding: 22px 24px;
  min-width: 0;
}
.chart-card.span-2 {
  grid-column: span 2;
}
.cc-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 10px;
  margin-bottom: 14px;
}
.cc-head h3 {
  margin: 0 0 3px;
  font-size: 16.5px;
  color: #111827;
}
.cc-head small {
  font-size: 12px;
  color: #5f6368;
}
.cc-badge {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 5px;
  background: var(--ji-surface-soft);
  color: var(--ji-text-secondary);
  white-space: nowrap;
}
.chart-box {
  height: 300px;
  width: 100%;
}
.chart-box.tall {
  height: 330px;
}

@media (max-width: 980px) {
  .kpi-row,
  .insight-grid,
  .chart-grid {
    grid-template-columns: 1fr;
  }
  .chart-card.span-2 {
    grid-column: span 1;
  }
}
</style>
