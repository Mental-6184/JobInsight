<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'

interface TutorialChapter {
  id: string
  title: string
  subtitle: string
  points: string[]
  startTime: number
  duration: number
}

const fallbackChapters: TutorialChapter[] = [
  {
    id: '01',
    title: '极光开场与城市雷达',
    subtitle: '全视口极光开场 · 顶栏纯文字遥控暗夜地图',
    points: ['首次访问触发极光开场，可随时重播或按 Esc 跳过', '顶栏纯文字一键切换北上深杭蓉，联动暗夜地图平移', '右侧 GEO-ORBIT RADAR 实时轮播核验企业坐标'],
    startTime: 0,
    duration: 22.9
  },
  {
    id: '02',
    title: '安全注册与协议登录',
    subtitle: '三宠互动鉴权页 · SVG 图形验证码 · 协议弹窗',
    points: ['内置应届生、推广员、管理员演示账号一键填充', '服务端生成一次性 SVG 图形验证码，防重放与爆破', '勾选同意《服务条款》与《隐私权政策》方可登录注册'],
    startTime: 23.35,
    duration: 23.71
  },
  {
    id: '03',
    title: '求职工作台与 IP 推荐',
    subtitle: '自动识别所在城市 · 同城岗位优先推送',
    points: ['深炭黑 IP 遥测横幅自动识别出口城市与运营商', '支持手动切换目标城市并优先推送同城核验岗位', '实时校招脉冲终端滚动展示最新上新与即将截止机会'],
    startTime: 47.51,
    duration: 21.98
  },
  {
    id: '04',
    title: '岗位聚合与横向对比',
    subtitle: '多维极速筛选 · 勾选 2–4 岗横向对比矩阵',
    points: ['支持城市、行业、学历、批次、薪资与关键词组合筛选', '每条岗位支持加入对比坞，最多同时对比 4 个岗位', '详情页内置位置小地图、企查查直达与通勤路线规划'],
    startTime: 69.94,
    duration: 22.9
  },
  {
    id: '05',
    title: '企业名录与面经情报',
    subtitle: '12 大标准行业 · Redis 缓存加速 · 真实面经',
    points: ['批量窗口 SQL 加 Redis 缓存，快速切换分类零卡顿', '卡片一键跳转企查查、天眼查、爱企查或 AI 查企业', '页内切换「面经情报」浏览并分享真实笔面试真题'],
    startTime: 93.29,
    duration: 21.6
  },
  {
    id: '06',
    title: '全国热力地图与下钻',
    subtitle: '高德真实路网 · 暗夜 / 卫星三底图 · 省市下钻',
    points: ['标准路网、暗夜模式、高清卫星三种零水印底图切换', '六档暖陶土省级热力着色，精确对账在招与远程岗', '点击任意省份平滑飞入城市集群，支持滚轮防误触锁'],
    startTime: 115.34,
    duration: 21.36
  },
  {
    id: '07',
    title: '截止日历与 Offer 对比',
    subtitle: 'DDL 提醒导出 .ics · 税后年包净结余算账',
    points: ['月视图高亮「今天」与截止角标，支持导出 .ics 手机日历', 'Offer 对比器自动估算五险一金、个税与双边公积金', '结合目标城市生活成本基准，输出年度预计净结余'],
    startTime: 137.15,
    duration: 22.7
  },
  {
    id: '08',
    title: 'AI 助手与简历工坊',
    subtitle: '双模式切换 · 深度思考 · 真实库防幻觉引用',
    points: ['数据库智能体与自由对话双模式自由切换，支持多轮记忆', '内置四大专职 Agent，展开可查看深度思考与工具轨迹', '简历工坊输出四维匹配分与缺失技能，一键带上下文润色'],
    startTime: 160.3,
    duration: 23.14
  },
  {
    id: '09',
    title: '拖拽看板与后台治理',
    subtitle: '5 列投递追踪 · 32 款头像 · 四级权限后台',
    points: ['待投递至已 Offer 五列拖拽流转，随时记录面试复盘', '提供 32 款萌宠、二次元与原创矢量头像实时同步顶栏', '四级角色权限覆盖数据同步、公告敏感词与 AI 治理'],
    startTime: 183.89,
    duration: 25.9
  }
]

const videoEl = ref<HTMLVideoElement | null>(null)
const chapters = ref<TutorialChapter[]>(fallbackChapters)
const currentTime = ref(0)
const playbackRate = ref<number>(1)
const speeds = [1, 1.25, 1.5]

const activeIdx = computed(() => {
  const t = currentTime.value
  let matched = 0
  for (let i = 0; i < chapters.value.length; i++) {
    if (t >= chapters.value[i].startTime - 0.15) {
      matched = i
    } else {
      break
    }
  }
  return matched
})

const activeChapter = computed(() => chapters.value[activeIdx.value] || chapters.value[0])

function formatClock(sec: number): string {
  const s = Math.max(0, Math.floor(sec))
  const m = Math.floor(s / 60)
  const r = s % 60
  return `${String(m).padStart(2, '0')}:${String(r).padStart(2, '0')}`
}

function jumpToChapter(idx: number) {
  const ch = chapters.value[idx]
  const v = videoEl.value
  if (!ch || !v) return
  v.currentTime = ch.startTime + 0.02
  v.playbackRate = playbackRate.value
  v.play().catch(() => {})
}

function setSpeed(sp: number) {
  playbackRate.value = sp
  if (videoEl.value) {
    videoEl.value.playbackRate = sp
  }
}

function onTimeUpdate() {
  if (videoEl.value) {
    currentTime.value = videoEl.value.currentTime
  }
}

onMounted(async () => {
  try {
    const res = await fetch('/videos/tutorial-chapters.json', { cache: 'no-cache' })
    if (res.ok) {
      const data = await res.json()
      if (Array.isArray(data) && data.length) {
        chapters.value = data
      }
    }
  } catch {
    // 保留内置章节兜底
  }
})
</script>

<template>
  <section id="tutorial" class="ji-container tut-section ji-reveal">
    <div class="tut-split">
      <!-- 左侧：与上方图文卡片完全一致的 16:9 尺寸 -->
      <div class="tut-media-frame">
        <video
          ref="videoEl"
          class="tut-video"
          src="/videos/jobinsight-tutorial.mp4"
          poster="/videos/jobinsight-tutorial-poster.jpg"
          controls
          playsinline
          preload="metadata"
          @timeupdate="onTimeUpdate"
        >
          您的浏览器暂不支持 HTML5 视频播放。
        </video>
      </div>

      <!-- 右侧：与上方图文拆解完全一致的开放式排版（无厚重白框） -->
      <div class="tut-copy">
        <span class="tut-tag">05 · AI NARRATED WALKTHROUGH</span>
        <h3>全流程语音操作教学，9 大核心环节一次看懂</h3>
        <p>
          按真实使用顺序编排，含中文 AI 配音与同步字幕。当前章节：
          <strong>{{ activeChapter.id }} · {{ activeChapter.title }}</strong>（{{ formatClock(activeChapter.startTime) }}）
        </p>

        <ul class="tut-list">
          <li v-for="(pt, pi) in activeChapter.points" :key="pi">{{ pt }}</li>
        </ul>

        <!-- 紧凑单行章节直跳 + 倍速切换 -->
        <div class="tut-nav-row">
          <div class="tut-chapter-nums" role="tablist" aria-label="教学章节快速跳转">
            <button
              v-for="(ch, idx) in chapters"
              :key="ch.id"
              type="button"
              class="tut-num-btn"
              :class="{ active: activeIdx === idx }"
              :title="`${ch.id} ${ch.title} (${formatClock(ch.startTime)})`"
              @click="jumpToChapter(idx)"
            >
              {{ ch.id }}
            </button>
          </div>

          <div class="tut-speeds" aria-label="播放倍速">
            <button
              v-for="sp in speeds"
              :key="sp"
              type="button"
              class="tut-speed-btn"
              :class="{ active: playbackRate === sp }"
              @click="setSpeed(sp)"
            >
              {{ sp }}x
            </button>
          </div>
        </div>
      </div>
    </div>
  </section>
</template>

<style scoped>
.tut-section {
  margin-top: 0;
  margin-bottom: 62px;
  scroll-margin-top: 76px;
}

/* 与 LandingIntroView.vue 中 .split-showcase 完全一致的比例与间距 */
.tut-split {
  display: grid;
  grid-template-columns: 1.05fr 0.95fr;
  gap: 44px;
  align-items: center;
}

.tut-media-frame {
  position: relative;
  border-radius: 20px;
  overflow: hidden;
  background: #0d1526;
  border: 1px solid rgba(20, 20, 19, 0.1);
  aspect-ratio: 16 / 9;
  box-shadow: 0 18px 42px -22px rgba(20, 20, 19, 0.25);
  min-width: 0;
}

.tut-video {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
  background: #070d19;
}

/* 右侧开放式文案：与 .ss-copy 保持像素级一致 */
.tut-copy {
  min-width: 0;
}

.tut-tag {
  display: inline-block;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.12em;
  color: #c96442;
  margin-bottom: 10px;
}

.tut-copy h3 {
  margin: 0 0 12px;
  font-size: 26px;
  line-height: 1.3;
  letter-spacing: -0.02em;
  color: var(--ji-ink);
}

.tut-copy p {
  margin: 0 0 16px;
  font-size: 14.5px;
  line-height: 1.75;
  color: var(--ji-text-secondary);
}

.tut-copy p strong {
  color: var(--ji-ink);
  font-weight: 600;
}

.tut-list {
  margin: 0;
  padding: 0 0 0 18px;
  display: flex;
  flex-direction: column;
  gap: 7px;
  font-size: 13.5px;
  color: var(--ji-ink);
}

.tut-nav-row {
  margin-top: 18px;
  padding-top: 14px;
  border-top: 1px solid rgba(20, 20, 19, 0.08);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.tut-chapter-nums {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
}

.tut-num-btn {
  width: 28px;
  height: 26px;
  padding: 0;
  border: 1px solid rgba(20, 20, 19, 0.1);
  border-radius: 6px;
  background: #faf9f5;
  color: #5e5d59;
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 11px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.14s ease;
}
.tut-num-btn:hover {
  border-color: rgba(20, 20, 19, 0.35);
  color: var(--ji-ink);
}
.tut-num-btn.active {
  background: #141413;
  border-color: #141413;
  color: #faf9f5;
}

.tut-speeds {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.tut-speed-btn {
  height: 24px;
  padding: 0 7px;
  border: 0;
  border-radius: 5px;
  background: transparent;
  color: #87867f;
  font-size: 11.5px;
  font-weight: 500;
  cursor: pointer;
  transition: all 0.14s ease;
}
.tut-speed-btn:hover {
  color: var(--ji-ink);
}
.tut-speed-btn.active {
  background: #fdf3ed;
  color: #c96442;
  font-weight: 600;
}

@media (max-width: 900px) {
  .tut-split {
    grid-template-columns: 1fr;
    gap: 24px;
  }
}
</style>
