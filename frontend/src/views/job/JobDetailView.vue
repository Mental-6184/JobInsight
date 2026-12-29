<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import * as echarts from '@/utils/echarts'
import { getJobDetailApi } from '@/api/job'
import { addFavoriteApi, removeFavoriteApi, createApplicationApi } from '@/api/track'
import { calculateMatchApi, streamSsePost } from '@/api/ai'
import { getAiqichaUrl, getQichachaUrl, getTianyanchaUrl } from '@/utils/company'
import CompanyAiModal, { type CompanyLookupTarget } from '@/components/CompanyAiModal.vue'
import JobFeedbackModal from '@/components/JobFeedbackModal.vue'
import MorphButton from '@/components/ui/MorphButton.vue'
import CopyPill from '@/components/ui/CopyPill.vue'
import RollingNumber from '@/components/ui/RollingNumber.vue'
import { useAuthStore } from '@/stores/auth'
import { sanitizeHtml } from '@/utils/sanitize'
import { formatDateTime, formatLocation } from '@/utils/format'
import { getAmapKey, loadAmap } from '@/utils/amap'
import { Search, Star, StarFilled, MagicStick, TopRight } from '@element-plus/icons-vue'
import type { AiMatchVO, JobDetailVO } from '@/types/api'
import { ElMessage, ElMessageBox } from 'element-plus'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()

const loading = ref(true)
const job = ref<JobDetailVO | null>(null)
const feedbackOpen = ref(false)
const copiedSummary = ref(false)
const favoriteLoading = ref(false)
const boardLoading = ref(false)
let copiedTimer: number | undefined
const matchResult = ref<AiMatchVO | null>(null)
const diagText = ref('')
const diagLoading = ref(false)
const commuteOrigin = ref(localStorage.getItem('ji_commute_origin') || '')

function openCommuteRoute(provider: 'amap' | 'google') {
  if (!job.value) return
  const from = commuteOrigin.value.trim() || job.value.city || '北京'
  localStorage.setItem('ji_commute_origin', from)
  const to = `${job.value.companyName || ''} ${job.value.city || ''}`.trim()
  const url =
    provider === 'amap'
      ? `https://uri.amap.com/navigation?from=,,${encodeURIComponent(from)}&to=${job.value.lng || ''},${job.value.lat || ''},${encodeURIComponent(to)}&mode=bus&policy=1`
      : `https://www.google.com/maps/dir/?api=1&origin=${encodeURIComponent(from)}&destination=${encodeURIComponent(to)}&travelmode=transit`
  window.open(url, '_blank', 'noopener,noreferrer')
}

const miniMapEl = ref<HTMLElement | null>(null)
let miniChart: echarts.ECharts | null = null
let miniAmap: any = null

const aiModalOpen = ref(false)
const aiModalCompany = computed<CompanyLookupTarget | null>(() =>
  job.value?.companyName
    ? {
        name: job.value.companyName,
        industry: job.value.industry,
        companyType: job.value.companyType,
        city: job.value.city,
        scale: job.value.companyScale
      }
    : null
)

const qichachaUrl = computed(() => getQichachaUrl(job.value?.companyName))
const tianyanchaUrl = computed(() => getTianyanchaUrl(job.value?.companyName))
const aiqichaUrl = computed(() => getAiqichaUrl(job.value?.companyName))

const amapWebUrl = computed(() => {
  if (!job.value) return '#'
  const q = `${job.value.companyName || ''} ${job.value.city || ''}`.trim()
  return `https://ditu.amap.com/search?query=${encodeURIComponent(q)}`
})

async function renderCompanyMiniMap() {
  await nextTick()
  if (!miniMapEl.value || !job.value) return

  miniChart?.dispose()
  miniChart = null
  miniAmap?.destroy?.()
  miniAmap = null

  const lng = Number(job.value.lng || 116.4074)
  const lat = Number(job.value.lat || 39.9042)
  const key = getAmapKey()

  if (key) {
    try {
      const AMap = await loadAmap()
      miniAmap = new AMap.Map(miniMapEl.value, {
        zoom: 12,
        center: [lng, lat],
        mapStyle: 'amap://styles/whitesmoke',
        scrollWheel: false
      })
      const marker = new AMap.Marker({
        position: [lng, lat],
        title: job.value.companyName
      })
      miniAmap.add(marker)
      return
    } catch {
      // fallback to vector locator
    }
  }

  try {
    const resp = await fetch('/geo/china.json')
    if (!resp.ok) return
    const geoJson = await resp.json()
    echarts.registerMap('china_mini_loc', geoJson)
    miniChart = echarts.init(miniMapEl.value)
    miniChart.setOption({
      backgroundColor: '#f2efe9',
      geo: {
        map: 'china_mini_loc',
        roam: 'move',
        zoom: 3.4,
        center: [lng, lat],
        itemStyle: {
          areaColor: '#faf9f5',
          borderColor: '#d4d0c5',
          borderWidth: 1
        },
        label: {
          show: true,
          fontSize: 10.5,
          color: '#7a7870',
          formatter: (p: any) => String(p.name || '').replace(/省|市|自治区|回族|维吾尔|壮族|特别行政区/g, '')
        },
        emphasis: { disabled: true }
      },
      series: [
        {
          type: 'effectScatter',
          coordinateSystem: 'geo',
          rippleEffect: { brushType: 'stroke', scale: 4.5, period: 2.6 },
          symbolSize: 14,
          itemStyle: {
            color: '#c96442',
            borderColor: '#ffffff',
            borderWidth: 2,
            shadowBlur: 12,
            shadowColor: 'rgba(201, 100, 66, 0.5)'
          },
          label: {
            show: true,
            position: 'top',
            distance: 8,
            formatter: () => `${job.value?.city || '定位'} · ${job.value?.companyName?.slice(0, 12) || ''}`,
            backgroundColor: '#1c1917',
            color: '#fcfbf8',
            padding: [4, 8],
            borderRadius: 6,
            fontSize: 11
          },
          data: [{ name: job.value.companyName, value: [lng, lat] }]
        }
      ]
    })
  } catch {
    // ignore
  }
}

async function loadDetail() {
  loading.value = true
  matchResult.value = null
  diagText.value = ''
  try {
    job.value = await getJobDetailApi(String(route.params.id))
    loading.value = false
    await renderCompanyMiniMap()
  } finally {
    loading.value = false
  }
}

function copyJobSummary() {
  if (!job.value) return
  const j = job.value
  const lines = [
    `【${j.companyName}】${j.title}`,
    `地点：${formatLocation(j.province, j.city)} ｜ 薪资：${j.salaryRaw || '面议'} ｜ 学历：${j.educationReq || '本科'}`,
    j.deadlineRaw ? `截止时间：${j.deadlineRaw}` : '',
    j.referralCode ? `内推码：${j.referralCode}` : '',
    j.applyUrl ? `投递链接：${j.applyUrl}` : ''
  ].filter(Boolean)
  navigator.clipboard?.writeText(lines.join('\n'))
  copiedSummary.value = true
  window.clearTimeout(copiedTimer)
  copiedTimer = window.setTimeout(() => {
    copiedSummary.value = false
  }, 1800)
  ElMessage.success('已复制岗位投递摘要，可直接粘贴收藏或分享')
}

function openFeedback() {
  feedbackOpen.value = true
}

async function toggleFavorite() {
  if (!authStore.isAuthenticated) {
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  if (!job.value || favoriteLoading.value) return
  favoriteLoading.value = true
  try {
    if (job.value.favorited) {
      await removeFavoriteApi(job.value.id)
      job.value.favorited = false
      ElMessage.success('已取消收藏')
    } else {
      await addFavoriteApi(job.value.id)
      job.value.favorited = true
      ElMessage.success('已加入收藏')
    }
  } finally {
    favoriteLoading.value = false
  }
}

async function addToBoard() {
  if (!authStore.isAuthenticated) {
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  if (!job.value || boardLoading.value) return
  boardLoading.value = true
  try {
    await createApplicationApi({ jobId: job.value.id, status: 'TO_APPLY' })
    job.value.applicationStatus = 'TO_APPLY'
    ElMessage.success('已加入「待投递」看板')
  } finally {
    boardLoading.value = false
  }
}

async function openExternalApply() {
  if (!job.value?.applyUrl) {
    ElMessage.info('该岗位暂未提供外部投递链接')
    return
  }
  await ElMessageBox.confirm(
    `即将跳转至第三方招聘页面：${job.value.applyUrl}，请注意甄别信息安全。`,
    '第三方外链跳转提示',
    { confirmButtonText: '确认前往', cancelButtonText: '取消', type: 'info' }
  )
  window.open(job.value.applyUrl, '_blank', 'noopener,noreferrer')
}

async function runAiMatch() {
  if (!authStore.isAuthenticated) {
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  if (!job.value) return
  matchResult.value = await calculateMatchApi(job.value.id)
  diagText.value = ''
  diagLoading.value = true
  try {
    await streamSsePost(
      `/ai/match/${job.value.id}/diagnose`,
      {},
      (chunk) => {
        diagText.value += chunk
      }
    )
  } finally {
    diagLoading.value = false
  }
}

function openAnnouncement() {
  if (job.value?.announcementUrl) {
    window.open(job.value.announcementUrl, '_blank', 'noopener,noreferrer')
  }
}

function handleResize() {
  miniChart?.resize()
}

watch(() => route.params.id, loadDetail)
onMounted(() => {
  window.addEventListener('resize', handleResize)
  loadDetail()
})
onUnmounted(() => {
  window.clearTimeout(copiedTimer)
  window.removeEventListener('resize', handleResize)
  miniChart?.dispose()
  miniAmap?.destroy?.()
})
</script>

<template>
  <div class="ji-container detail-wrap">
    <div class="breadcrumb-back">
      <button type="button" class="back-pill" @click="router.push('/jobs')">← 返回岗位聚合列表</button>
    </div>

    <div v-if="loading" class="detail-grid" aria-busy="true" aria-label="正在加载岗位详情">
      <div class="main-col">
        <div class="surface-card detail-skel-card">
          <div class="dsk-row">
            <span class="dsk-chip ji-shimmer" />
            <span class="dsk-chip ji-shimmer" />
            <span class="dsk-sal ji-shimmer" />
          </div>
          <div class="dsk-h1 ji-shimmer" />
          <div class="dsk-meta ji-shimmer" />
          <div class="dsk-grid ji-shimmer" />
          <div class="dsk-btns">
            <span class="ji-shimmer" />
            <span class="ji-shimmer" />
            <span class="ji-shimmer" />
          </div>
        </div>
        <div class="surface-card detail-skel-card">
          <div class="dsk-h2 ji-shimmer" />
          <div class="dsk-line ji-shimmer" />
          <div class="dsk-line short ji-shimmer" />
          <div class="dsk-line ji-shimmer" />
        </div>
      </div>
      <aside class="side-col">
        <div class="surface-card side-card detail-skel-card">
          <div class="dsk-h2 ji-shimmer" />
          <div class="dsk-line ji-shimmer" />
          <div class="dsk-map ji-shimmer" />
        </div>
      </aside>
    </div>
    <template v-else-if="job">
      <div class="detail-grid">
        <!-- 左侧主内容区 -->
        <div class="main-col">
          <div class="surface-card hero-job-card">
            <div class="top-badges">
              <span class="badge-comp">{{ job.companyName }}</span>
              <span class="badge-loc">{{ formatLocation(job.province, job.city) }}</span>
              <span class="salary-pill">{{ job.salaryRaw || '薪资面议' }}</span>
            </div>

            <h1 class="job-title">{{ job.title }}</h1>

            <div class="sub-meta">
              <span>{{ job.educationReq || '本科' }}</span>
              <span>·</span>
              <span>{{ job.recruitBatch || '校招' }}</span>
              <span v-if="job.targetGradYears">· {{ job.targetGradYears }}</span>
              <span v-if="job.recruitType">· {{ job.recruitType }}</span>
              <span v-if="job.category">· {{ job.category }}</span>
            </div>

            <div v-if="job.highlights" class="hl-wrap">
              <span v-for="hl in job.highlights.split(/[,，]/).filter(Boolean)" :key="hl" class="hl-pill">
                {{ hl }}
              </span>
            </div>

            <div class="extra-meta-grid">
              <div v-if="job.publishDate"><span>发布/收录日期</span><strong>{{ job.publishDate }}</strong></div>
              <div v-if="job.deadlineRaw"><span>投递截止时间</span><strong class="deadline-val">{{ job.deadlineRaw }}</strong></div>
              <div v-if="job.majorReq"><span>专业要求</span><strong>{{ job.majorReq }}</strong></div>
              <div v-if="job.headcount"><span>招聘人数</span><strong>{{ job.headcount }}</strong></div>
              <div v-if="job.referralCode">
                <span>内推码</span>
                <strong>
                  <CopyPill
                    :text="job.referralCode"
                    size="sm"
                    :toast-text="`已复制内推码：${job.referralCode}`"
                  />
                </strong>
              </div>
              <div v-if="job.applyMethod"><span>投递方式</span><strong>{{ job.applyMethod }}</strong></div>
            </div>

            <div class="action-bar">
              <button type="button" class="btn-primary-pill" @click="openExternalApply">前往官方/原表投递 ↗</button>
              <button
                v-if="job.announcementUrl && job.announcementUrl !== job.applyUrl"
                type="button"
                class="btn-soft-pill"
                @click="openAnnouncement"
              >
                查看招聘公告原文 ↗
              </button>
              <button
                type="button"
                class="btn-soft-pill"
                :class="{ active: job.favorited }"
                :disabled="favoriteLoading"
                @click="toggleFavorite"
              >
                <el-icon><StarFilled v-if="job.favorited" /><Star v-else /></el-icon>
                <span>{{ job.favorited ? '已收藏' : '收藏岗位' }}</span>
              </button>
              <MorphButton
                :state="boardLoading ? 'loading' : job.applicationStatus ? 'success' : 'idle'"
                label="+ 加入投递看板"
                loading-label="加入中..."
                :success-label="job.applicationStatus ? `看板：${job.applicationStatus}` : '已加入看板'"
                @click="addToBoard"
              />
              <button type="button" class="btn-ai-pill" :disabled="diagLoading" @click="runAiMatch">
                <el-icon><MagicStick /></el-icon>
                <span>{{ diagLoading ? 'AI 诊断中…' : 'AI 智能匹配诊断' }}</span>
              </button>
              <MorphButton
                :state="copiedSummary ? 'success' : 'idle'"
                label="复制岗位摘要"
                success-label="已复制摘要"
                @click="copyJobSummary"
              />
              <button type="button" class="btn-soft-pill" @click="openFeedback">
                失效 / 纠错
              </button>
            </div>
          </div>

          <JobFeedbackModal
            v-model="feedbackOpen"
            :job-id="job.id"
            :job-title="job.title"
            :company-name="job.companyName"
          />

          <div v-if="matchResult" class="surface-card match-card">
            <div class="match-header">
              <span>AI 智能匹配诊断（综合得分：<RollingNumber :value="matchResult.totalScore" /> / 100）</span>
              <span class="match-mode-pill">{{ matchResult.aiAvailable ? 'LLM 增强' : '规则引擎' }}</span>
            </div>
            <div class="score-bars">
              <div class="sb-item"><span>技能契合</span><strong>{{ matchResult.skillScore }} / 50</strong></div>
              <div class="sb-item"><span>学历条件</span><strong>{{ matchResult.educationScore }} / 20</strong></div>
              <div class="sb-item"><span>城市匹配</span><strong>{{ matchResult.cityScore }} / 15</strong></div>
              <div class="sb-item"><span>薪资预期</span><strong>{{ matchResult.salaryScore }} / 15</strong></div>
            </div>
            <div v-if="diagText || diagLoading" class="diag-stream">
              <pre class="diag-pre">{{ diagText }}<span v-if="diagLoading"> ▌</span></pre>
            </div>
            <div class="disclaimer">{{ matchResult.disclaimer }}</div>
          </div>

          <div class="surface-card jd-card">
            <div class="section-block-head">
              <h3>技能要求</h3>
            </div>
            <div class="skills-wrap">
              <span v-for="sk in job.skills || []" :key="sk" class="skill-pill">{{ sk }}</span>
              <span v-if="!job.skills?.length" class="muted">暂未提取到特定技能标签</span>
            </div>

            <div class="jd-divider" />

            <div class="section-block-head">
              <h3>岗位职责与要求（JD）</h3>
            </div>
            <div class="jd-content" v-html="sanitizeHtml((job.jdClean || '暂无详细描述').replace(/\n/g, '<br/>'))" />

            <div class="source-box">
              <div><strong>数据来源：</strong>{{ job.sourceName || job.sourceType || '平台导入' }}</div>
              <div><strong>最近核验时间：</strong>{{ formatDateTime(job.lastVerifiedAt) }}</div>
              <div v-if="job.lng && job.lat"><strong>高德地理坐标：</strong>{{ job.lng }}, {{ job.lat }}</div>
            </div>
          </div>
        </div>

        <!-- 右侧栏：企业背景 + 企查查直达 + 公司位置地图 + 相关推荐 -->
        <aside class="side-col">
          <div class="surface-card side-card">
            <div class="sc-eyebrow">EMPLOYER PROFILE</div>
            <div class="comp-title">{{ job.companyName }}</div>
            <div class="comp-tags">
              <span>{{ job.industry || '综合行业' }}</span>
              <span>{{ job.companyType || '校招单位' }}</span>
              <span v-if="job.companyScale">{{ job.companyScale }}</span>
            </div>

            <div class="ext-links">
              <div class="ext-row-pair">
                <a :href="qichachaUrl" target="_blank" rel="noopener noreferrer" class="qcc-btn">
                  <span style="display: inline-flex; align-items: center; gap: 5px"><el-icon><Search /></el-icon> 企查查</span>
                  <el-icon><TopRight /></el-icon>
                </a>
                <button type="button" class="ai-comp-btn" @click="aiModalOpen = true">
                  <el-icon><MagicStick /></el-icon>
                  <span>AI 查企业</span>
                </button>
              </div>
              <div class="ext-backup-links">
                <span>备选核验：</span>
                <a :href="tianyanchaUrl" target="_blank" rel="noopener noreferrer">天眼查 ↗</a>
                <a :href="aiqichaUrl" target="_blank" rel="noopener noreferrer">爱企查 ↗</a>
              </div>
              <button
                type="button"
                class="comp-jobs-btn"
                @click="router.push({ path: '/jobs', query: { keyword: job.companyName } })"
              >
                查看该公司全部在招岗位 →
              </button>
            </div>
          </div>

          <!-- 公司位置地图卡片 -->
          <div class="surface-card side-card">
            <div class="map-card-head">
              <div>
                <div class="sc-eyebrow">LOCATION MAP</div>
                <strong class="map-city-title">{{ job.rawLocation || job.city || '全国' }}</strong>
              </div>
              <a :href="amapWebUrl" target="_blank" rel="noopener noreferrer" class="amap-ext-link">高德查看 ↗</a>
            </div>
            <div ref="miniMapEl" class="mini-map-box" />
            <div class="map-coords-foot">
              <span>坐标：{{ job.lng && job.lat ? `${job.lng}, ${job.lat}` : '城市中心估算坐标' }}</span>
            </div>
            <div class="commute-box">
              <label>通勤测算（输入学校/住址）</label>
              <el-input v-model="commuteOrigin" size="small" placeholder="例如：五道口 / 浙江大学紫金港" />
              <div class="commute-btns">
                <button type="button" @click="openCommuteRoute('amap')">高德公交路线 ↗</button>
                <button type="button" @click="openCommuteRoute('google')">Google 路线 ↗</button>
              </div>
            </div>
          </div>

          <div class="surface-card side-card">
            <div class="sc-eyebrow">RELATED OPPORTUNITIES</div>
            <div class="rel-heading">相关岗位推荐</div>
            <el-empty v-if="!job.relatedJobs?.length" description="暂无推荐" :image-size="56" />
            <div
              v-for="rj in job.relatedJobs || []"
              :key="rj.id"
              class="rel-item"
              @click="router.push(`/jobs/${rj.id}`)"
            >
              <div class="rel-title">{{ rj.title }}</div>
              <div class="rel-sub">{{ rj.companyName }} · {{ rj.city || '全国' }} · {{ rj.salaryRaw || '面议' }}</div>
            </div>
          </div>
        </aside>
      </div>
    </template>
    <CompanyAiModal v-model="aiModalOpen" :company="aiModalCompany" />
  </div>
</template>

<style scoped>
.detail-wrap {
  padding-top: 28px;
  padding-bottom: 84px;
}
.breadcrumb-back {
  margin-bottom: 18px;
}
.back-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 2px;
  border: 0;
  background: transparent;
  color: var(--ji-text-secondary);
  font-size: 13.5px;
  font-weight: 500;
  cursor: pointer;
  transition: color 0.15s ease, transform 0.15s ease;
}
.back-pill:hover {
  color: var(--ji-ink);
  transform: translateX(-2px);
}
.detail-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 380px;
  gap: 28px;
  align-items: start;
}
.main-col,
.side-col {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 20px;
}
.surface-card {
  background: var(--ji-surface);
  border-radius: 10px;
  border: 1px solid var(--ji-border);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.75);
  padding: 32px 36px;
}
.detail-skel-card {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.dsk-row { display: flex; align-items: center; gap: 10px; }
.dsk-chip { width: 88px; height: 24px; border-radius: 4px; }
.dsk-sal { margin-left: auto; width: 112px; height: 28px; border-radius: 4px; }
.dsk-h1 { width: 68%; height: 34px; border-radius: 6px; }
.dsk-h2 { width: 34%; height: 22px; border-radius: 5px; }
.dsk-meta { width: 48%; height: 16px; border-radius: 4px; }
.dsk-grid { width: 100%; height: 84px; border-radius: 8px; margin-top: 6px; }
.dsk-btns { display: flex; gap: 10px; margin-top: 6px; }
.dsk-btns span { width: 124px; height: 40px; border-radius: 6px; }
.dsk-line { width: 100%; height: 15px; border-radius: 4px; }
.dsk-line.short { width: 72%; }
.dsk-map { width: 100%; height: 180px; border-radius: 8px; }
.side-card {
  padding: 24px 26px;
}
.top-badges {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 14px;
}
.badge-comp {
  font-size: 13px;
  font-weight: 600;
  padding: 4px 10px;
  border-radius: 4px;
  background: var(--ji-surface-soft);
  color: var(--ji-ink);
}
.badge-loc {
  font-size: 13px;
  padding: 4px 10px;
  border-radius: 4px;
  background: var(--ji-bg);
  color: var(--ji-text-secondary);
}
.salary-pill {
  margin-left: auto;
  font-family: var(--ji-font-mono);
  font-size: 24px;
  font-weight: 700;
  letter-spacing: -0.02em;
  color: var(--ji-accent);
  font-variant-numeric: tabular-nums;
}
.job-title {
  margin: 0 0 12px;
  font-family: var(--ji-font-serif);
  font-size: 32px;
  font-weight: 500;
  line-height: 1.25;
  letter-spacing: -0.025em;
  color: var(--ji-ink);
  word-break: break-word;
}
.sub-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  font-size: 14px;
  color: var(--ji-text-secondary);
}
.hl-wrap {
  margin-top: 14px;
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
}
.hl-pill {
  font-size: 12.5px;
  font-weight: 600;
  padding: 3px 9px;
  border-radius: 4px;
  background: var(--ji-accent-soft);
  color: var(--ji-accent-dark);
}
.extra-meta-grid {
  margin-top: 22px;
  padding: 18px 22px;
  border-radius: 8px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(170px, 1fr));
  gap: 14px 18px;
  font-size: 13.5px;
}
.extra-meta-grid span {
  display: block;
  font-size: 12px;
  color: var(--ji-text-tertiary);
  margin-bottom: 4px;
}
.extra-meta-grid strong {
  color: var(--ji-ink);
  font-weight: 600;
}
.deadline-val {
  color: var(--ji-accent-dark) !important;
}
.action-bar {
  margin-top: 24px;
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}
.btn-primary-pill {
  height: 42px;
  padding: 0 22px;
  border-radius: 6px;
  border: 0;
  background: var(--ji-ink);
  color: #faf9f5;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  transition: background-color 0.15s ease, transform 0.12s var(--ji-ease-out);
}
.btn-primary-pill:hover {
  background: var(--ji-accent);
}
.btn-primary-pill:active,
.btn-soft-pill:active:not(:disabled),
.btn-ai-pill:active:not(:disabled) {
  transform: scale(0.97);
}
.btn-soft-pill {
  height: 42px;
  padding: 0 16px;
  border-radius: 6px;
  border: 1px solid var(--ji-border-strong);
  background: var(--ji-surface);
  color: var(--ji-ink);
  font-size: 13.5px;
  font-weight: 500;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  transition: border-color 0.15s ease, background-color 0.15s ease, color 0.15s ease, transform 0.12s var(--ji-ease-out);
}
.btn-soft-pill.active,
.btn-soft-pill:hover:not(:disabled) {
  border-color: var(--ji-ink);
  background: var(--ji-surface-soft);
}
.btn-soft-pill.copied {
  border-color: rgba(43, 107, 86, 0.45);
  background: rgba(43, 107, 86, 0.08);
  color: var(--ji-emerald);
}
.btn-soft-pill:disabled,
.btn-ai-pill:disabled {
  opacity: 0.6;
  cursor: wait;
}
.btn-ai-pill {
  height: 42px;
  padding: 0 18px;
  border-radius: 6px;
  border: 1px solid rgba(201, 100, 66, 0.35);
  background: var(--ji-accent-soft);
  color: var(--ji-accent-dark);
  font-size: 13.5px;
  font-weight: 600;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  transition: background-color 0.15s ease, color 0.15s ease, border-color 0.15s ease, transform 0.12s var(--ji-ease-out);
}
.btn-ai-pill:hover:not(:disabled) {
  background: var(--ji-accent);
  border-color: var(--ji-accent);
  color: #ffffff;
}

.section-block-head h3 {
  margin: 0 0 14px;
  font-size: 18px;
  font-weight: 600;
  color: var(--ji-ink);
}
.skills-wrap {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.skill-pill {
  font-size: 13px;
  font-weight: 500;
  padding: 5px 11px;
  border-radius: 4px;
  background: var(--ji-surface-soft);
  color: var(--ji-ink);
}
.jd-divider {
  height: 1px;
  background: var(--ji-border);
  margin: 26px 0;
}
.jd-content {
  line-height: 1.9;
  font-size: 15.5px;
  color: var(--ji-ink);
  max-width: 72ch;
  word-break: break-word;
}
.source-box {
  margin-top: 26px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  padding: 16px 20px;
  border-radius: 8px;
  font-size: 13px;
  color: var(--ji-text-secondary);
  display: flex;
  flex-direction: column;
  gap: 5px;
}

/* 高对比暗黑 AI 诊断终端面板 */
.match-card {
  background: #141413;
  border-color: #141413;
  color: #faf9f5;
}
.match-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-weight: 600;
  font-size: 18px;
  color: #faf9f5;
  margin-bottom: 18px;
}
.match-mode-pill {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 600;
  padding: 3px 9px;
  border-radius: 4px;
  background: rgba(201, 100, 66, 0.22);
  color: #f4b084;
}
.score-bars {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 18px;
}
.sb-item {
  padding: 14px 16px;
  border-radius: 8px;
  background: #1e1d1b;
  border: 1px solid rgba(250, 249, 245, 0.08);
  font-size: 12.5px;
  color: #a8a69e;
}
.sb-item strong {
  display: block;
  font-family: var(--ji-font-mono);
  font-size: 22px;
  font-weight: 600;
  color: #faf9f5;
  margin-top: 4px;
  font-variant-numeric: tabular-nums;
}
.diag-stream {
  background: #1e1d1b;
  border: 1px solid rgba(250, 249, 245, 0.08);
  border-radius: 8px;
  padding: 16px 18px;
}
.diag-pre {
  margin: 0;
  white-space: pre-wrap;
  font-family: var(--ji-font-sans);
  font-size: 14px;
  line-height: 1.78;
  color: #e2dfd7;
}
.disclaimer {
  margin-top: 12px;
  font-size: 12.5px;
  color: #8f8d85;
}

.sc-eyebrow {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.1em;
  color: var(--ji-accent);
  margin-bottom: 8px;
}
.comp-title {
  font-size: 19px;
  font-weight: 600;
  color: var(--ji-ink);
  margin-bottom: 12px;
}
.comp-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
  margin-bottom: 18px;
}
.comp-tags span {
  font-size: 12.5px;
  padding: 3px 9px;
  border-radius: 4px;
  background: var(--ji-surface-soft);
  color: var(--ji-text-secondary);
}
.ext-links {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.ext-row-pair {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}
.qcc-btn {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 10px 13px;
  border-radius: 6px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border-strong);
  color: var(--ji-ink);
  font-size: 13px;
  font-weight: 600;
  transition: background-color 0.16s ease, color 0.16s ease, border-color 0.16s ease;
}
.qcc-btn:hover {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #faf9f5;
}
.ai-comp-btn {
  display: inline-flex;
  justify-content: center;
  align-items: center;
  gap: 5px;
  padding: 10px 12px;
  border-radius: 6px;
  background: var(--ji-accent-soft);
  border: 1px solid rgba(201, 100, 66, 0.3);
  color: var(--ji-accent-dark);
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.16s ease, color 0.16s ease;
}
.ai-comp-btn:hover {
  background: var(--ji-accent);
  border-color: var(--ji-accent);
  color: #ffffff;
}
.ext-backup-links {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 12px;
  color: var(--ji-text-tertiary);
  padding: 0 2px;
}
.ext-backup-links a {
  color: var(--ji-text-secondary);
}
.ext-backup-links a:hover {
  color: var(--ji-accent);
  text-decoration: underline;
}
.comp-jobs-btn {
  width: 100%;
  height: 38px;
  padding: 0 14px;
  border-radius: 6px;
  border: 1px solid var(--ji-border-strong);
  background: var(--ji-bg);
  color: var(--ji-ink);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: border-color 0.15s ease, background-color 0.15s ease;
}
.comp-jobs-btn:hover {
  border-color: var(--ji-ink);
  background: var(--ji-surface-soft);
}

.map-card-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 8px;
  margin-bottom: 14px;
}
.map-city-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--ji-ink);
}
.amap-ext-link {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ji-accent);
  white-space: nowrap;
}
.mini-map-box {
  position: relative;
  z-index: 1;
  isolation: isolate;
  height: 260px;
  width: 100%;
  border-radius: 8px;
  overflow: hidden;
  border: 1px solid var(--ji-border);
}
.map-coords-foot {
  margin-top: 10px;
  font-family: var(--ji-font-mono);
  font-size: 12px;
  color: var(--ji-text-secondary);
}
.commute-box {
  margin-top: 14px;
  padding-top: 14px;
  border-top: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.commute-box label {
  font-size: 12.5px;
  font-weight: 500;
  color: var(--ji-text-secondary);
}
.commute-btns {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}
.commute-btns button {
  height: 34px;
  border-radius: 6px;
  border: 1px solid var(--ji-border-strong);
  background: var(--ji-bg);
  color: var(--ji-ink);
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
}
.commute-btns button:hover {
  border-color: var(--ji-accent);
  color: var(--ji-accent);
}

.rel-heading {
  font-size: 16px;
  font-weight: 600;
  color: var(--ji-ink);
  margin-bottom: 10px;
}
.rel-item {
  padding: 13px 0;
  border-bottom: 1px solid var(--ji-border);
  cursor: pointer;
}
.rel-item:last-child {
  border-bottom: none;
}
.rel-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--ji-ink);
  margin-bottom: 5px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.rel-item:hover .rel-title {
  color: var(--ji-accent);
}
.rel-sub {
  font-size: 12.5px;
  color: var(--ji-text-secondary);
}
.muted {
  font-size: 13.5px;
  color: var(--ji-text-secondary);
}

@media (max-width: 960px) {
  .detail-grid,
  .score-bars {
    grid-template-columns: 1fr;
  }
}
</style>
