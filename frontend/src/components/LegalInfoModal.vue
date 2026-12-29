<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import BrandLogo from '@/components/BrandLogo.vue'

export type LegalTab = 'about' | 'privacy' | 'terms'

const props = defineProps<{
  modelValue: boolean
  initialTab: LegalTab
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
}>()

const activeTab = ref<LegalTab>(props.initialTab)

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      activeTab.value = props.initialTab
    }
  }
)

watch(
  () => props.initialTab,
  (tab) => {
    activeTab.value = tab
  }
)

const tabs: { key: LegalTab; label: string }[] = [
  { key: 'about', label: '关于平台' },
  { key: 'privacy', label: '隐私权政策' },
  { key: 'terms', label: '服务条款' }
]

const visible = computed({
  get: () => props.modelValue,
  set: (v: boolean) => emit('update:modelValue', v)
})

const meta = computed(() => {
  if (activeTab.value === 'about') {
    return {
      eyebrow: 'ABOUT JOBINSIGHT',
      title: '关于 JobInsight（职析）',
      updated: '更新日期：2026 年 12 月'
    }
  }
  if (activeTab.value === 'privacy') {
    return {
      eyebrow: 'PRIVACY POLICY',
      title: '隐私权政策',
      updated: '生效日期：2026 年 12 月'
    }
  }
  return {
    eyebrow: 'TERMS OF SERVICE',
    title: '服务条款',
    updated: '生效日期：2026 年 12 月'
  }
})
</script>

<template>
  <el-dialog
    v-model="visible"
    width="760px"
    align-center
    class="ji-legal-dialog"
    :show-close="true"
  >
    <template #header>
      <div class="legal-head">
        <div class="legal-brand-row">
          <BrandLogo :size="24" :show-badge="false" />
          <span class="legal-eyebrow">{{ meta.eyebrow }}</span>
        </div>
        <h2 class="legal-title">{{ meta.title }}</h2>
        <div class="legal-tabs" role="tablist" aria-label="平台信息切换">
          <button
            v-for="tab in tabs"
            :key="tab.key"
            type="button"
            role="tab"
            :aria-selected="activeTab === tab.key"
            class="legal-tab"
            :class="{ active: activeTab === tab.key }"
            @click="activeTab = tab.key"
          >
            {{ tab.label }}
          </button>
        </div>
      </div>
    </template>

    <div class="legal-body">
      <div class="legal-updated">{{ meta.updated }}</div>

      <!-- 关于平台 -->
      <template v-if="activeTab === 'about'">
        <section class="legal-sec">
          <h3>平台定位</h3>
          <p>
            <strong>JobInsight（职析）</strong> 是一款面向高校应届生、在校实习生及校招运营团队的开源校招岗位信息聚合与就业分析平台。我们致力于用工程化的数据采集与可视化方案，消除信息差，让每一次投递决策都有真实数据指引。
          </p>
        </section>

        <section class="legal-sec">
          <h3>核心能力</h3>
          <div class="about-grid">
            <div class="about-card">
              <strong>多源岗位聚合</strong>
              <p>整合飞书多维表格、公众号推文与企业官网 JD，自动去重清洗并标注核验时间。</p>
            </div>
            <div class="about-card">
              <strong>地理热力雷达</strong>
              <p>基于高德真实路网与省级热力着色，支持平滑缩放、省市下钻与同城岗位推荐。</p>
            </div>
            <div class="about-card">
              <strong>决策对比与日历</strong>
              <p>提供岗位横向对比、Offer 税后薪酬与生活成本算账、网申截止日历及 .ics 导出。</p>
            </div>
            <div class="about-card">
              <strong>多专职 AI Agent</strong>
              <p>支持岗位 RAG 检索、简历匹配诊断、企业对比与冲刺规划，引用真实入库记录。</p>
            </div>
          </div>
        </section>

        <section class="legal-sec">
          <h3>开源与联系</h3>
          <p>
            本项目前后端代码均在 GitHub 公开（
            <a href="https://github.com/Mental-6184/JobInsight" target="_blank" rel="noopener noreferrer" class="legal-link">
              Mental-6184 / JobInsight
            </a>
            ），采用 Spring Boot 3 + Vue 3 + TypeScript + MySQL + Redis 架构。欢迎高校同学与开发者通过 Issue 提交数据纠错、功能建议或参与共建。
          </p>
        </section>
      </template>

      <!-- 隐私权政策 -->
      <template v-else-if="activeTab === 'privacy'">
        <section class="legal-sec">
          <h3>1. 我们收集的信息</h3>
          <ul>
            <li><strong>账号基本信息</strong>：注册与登录时提供的用户名、昵称、加密存储的密码摘要及所选头像编号。</li>
            <li><strong>求职偏好与使用记录</strong>：您主动填写的意向城市、期望薪资、简历工坊内容、收藏岗位、投递看板状态与订阅规则。</li>
            <li><strong>网络与定位参考信息</strong>：为提供附近城市岗位推荐，浏览器侧可能探测当前公网出口 IP 对应的粗略省市区域，仅用于页面展示与本地筛选，不进行精密追踪。</li>
          </ul>
        </section>

        <section class="legal-sec">
          <h3>2. 信息如何使用与保护</h3>
          <ul>
            <li>仅用于提供岗位检索、投递追踪、个性化推荐、AI 简历匹配与系统安全审计等核心功能。</li>
            <li>平台采用 JWT 令牌鉴权、口令哈希加密与基于角色的数据访问隔离（学生 / 推广员 / 运营 / 管理员），严禁未授权读取他人数据。</li>
            <li>我们<strong>不会</strong>向任何第三方机构出售、出租或非法共享您的个人账号及求职隐私信息。</li>
          </ul>
        </section>

        <section class="legal-sec">
          <h3>3. AI 服务与数据安全提示</h3>
          <p>
            当您使用 AI 问答或简历诊断功能时，仅会把当前会话所需的必要文本发送至管理员已配置的模型接口。请勿在简历或对话中填写真实身份证号、银行卡号或其他高度敏感的个人证件信息。
          </p>
        </section>

        <section class="legal-sec">
          <h3>4. 您的权利</h3>
          <p>
            您可以在「个人中心」随时修改昵称、头像、求职偏好与密码，或清理个人收藏与投递记录；如需注销账号或彻底删除个人数据，请联系平台管理员处理。
          </p>
        </section>
      </template>

      <!-- 服务条款 -->
      <template v-else>
        <section class="legal-sec">
          <h3>1. 服务说明与数据免责</h3>
          <p>
            JobInsight 提供的校招岗位、企业信息、薪资参考、截止日期与面经内容多来自公开招聘渠道及社区投稿，仅供高校学生求职交流参考。具体岗位状态、录用条件与薪酬待遇请务必以<strong>用人单位官方网申页面</strong>为准。
          </p>
        </section>

        <section class="legal-sec">
          <h3>2. 账号安全与使用规范</h3>
          <ul>
            <li>请妥善保管您的登录密码，切勿使用弱口令或将账号转借他人使用。</li>
            <li>禁止利用本平台发布虚假招聘信息、诈骗链接、广告推广或违反法律法规的内容。</li>
            <li>禁止对平台接口实施恶意爆破、高并发抓取、注入攻击或绕过权限控制的行为。</li>
          </ul>
        </section>

        <section class="legal-sec">
          <h3>3. AI 生成内容声明</h3>
          <p>
            平台内置的 AI 匹配评分、面试建议及职业规划由语言模型结合库内记录生成，虽已采取防幻觉约束，仍可能存在偏差或时效滞后，不构成最终就业、薪酬或法律建议，请结合自身情况独立判断。
          </p>
        </section>

        <section class="legal-sec">
          <h3>4. 知识产权与条款更新</h3>
          <p>
            招聘企业的商标、公司简介及原始职位描述版权归各自权利人所有。平台源码按开源仓库声明开放交流学习。若服务条款发生调整，将在弹窗与公告中更新并标明生效日期。
          </p>
        </section>
      </template>
    </div>

    <template #footer>
      <div class="legal-foot">
        <span class="legal-foot-note">JobInsight · 职析校招数据智能平台</span>
        <el-button type="primary" class="legal-ok-btn" @click="visible = false">
          我已了解
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.legal-head {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.legal-brand-row {
  display: flex;
  align-items: center;
  gap: 8px;
}
.legal-eyebrow {
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.14em;
  color: var(--ji-text-tertiary);
}
.legal-title {
  margin: 2px 0 8px;
  font-family: var(--ji-font-serif);
  font-size: 28px;
  line-height: 1.18;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--ji-ink);
}
.legal-tabs {
  display: flex;
  gap: 24px;
  margin-top: 4px;
}
.legal-tab {
  position: relative;
  padding: 8px 2px 12px;
  border: 0;
  background: transparent;
  color: var(--ji-text-secondary);
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
  transition: color 0.16s ease;
}
.legal-tab:hover {
  color: var(--ji-ink);
}
.legal-tab.active {
  color: var(--ji-ink);
  font-weight: 600;
}
.legal-tab.active::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  bottom: -15px;
  height: 2px;
  background: var(--ji-ink);
}

.legal-body {
  max-height: min(62vh, 500px);
  overflow-y: auto;
  padding-right: 6px;
  color: var(--ji-text-secondary);
  font-size: 14.5px;
  line-height: 1.8;
}
.legal-updated {
  display: inline-block;
  margin-bottom: 16px;
  padding: 4px 11px;
  border-radius: 4px;
  background: var(--ji-surface-soft);
  border: 1px solid var(--ji-border);
  font-size: 12.5px;
  color: var(--ji-text-tertiary);
}
.legal-sec {
  margin-bottom: 22px;
}
.legal-sec:last-child {
  margin-bottom: 0;
}
.legal-sec h3 {
  margin: 0 0 10px;
  font-size: 16px;
  font-weight: 600;
  color: var(--ji-ink);
}
.legal-sec p {
  margin: 0;
}
.legal-sec ul {
  margin: 0;
  padding-left: 20px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.about-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
  margin-top: 10px;
}
.about-card {
  padding: 16px 18px;
  border-radius: 8px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
}
.about-card strong {
  display: block;
  margin-bottom: 5px;
  font-size: 14px;
  color: var(--ji-ink);
}
.about-card p {
  font-size: 13px;
  line-height: 1.65;
  color: var(--ji-text-secondary);
}
.legal-link {
  color: var(--ji-accent);
  font-weight: 600;
  text-decoration: underline;
  text-underline-offset: 3px;
}
.legal-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.legal-foot-note {
  font-size: 12.5px;
  color: var(--ji-text-tertiary);
}
.legal-ok-btn {
  border-radius: 6px;
  padding: 0 24px;
  height: 40px;
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  font-size: 13.5px;
  font-weight: 600;
}
.legal-ok-btn:hover {
  background: var(--ji-accent);
  border-color: var(--ji-accent);
}

@media (max-width: 640px) {
  .about-grid {
    grid-template-columns: 1fr;
  }
}
</style>

<style>
.ji-legal-dialog {
  max-width: calc(100vw - 32px) !important;
  border-radius: 12px !important;
  padding: 28px 30px 22px !important;
  background: #FCFBF8 !important;
}
.ji-legal-dialog .el-dialog__header {
  padding-bottom: 14px;
  margin-right: 0;
  border-bottom: 1px solid rgba(20, 20, 19, 0.09);
}
.ji-legal-dialog .el-dialog__body {
  padding: 20px 0 16px;
}
.ji-legal-dialog .el-dialog__footer {
  padding-top: 14px;
  border-top: 1px solid rgba(20, 20, 19, 0.09);
}
</style>
