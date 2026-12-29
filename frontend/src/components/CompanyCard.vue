<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { MagicStick } from '@element-plus/icons-vue'
import {
  getCompanyBatches,
  getCompanyCitiesLabel,
  getCompanySalaryHint,
  getMonogramStyle,
  getQichachaUrl
} from '@/utils/company'
import type { CompanyVO, JobVO } from '@/types/api'

const props = withDefaults(
  defineProps<{
    company: CompanyVO
    jobs?: JobVO[]
    jobsLoading?: boolean
  }>(),
  {
    jobs: () => [],
    jobsLoading: false
  }
)

const emit = defineEmits<{
  (e: 'open-card', company: CompanyVO): void
  (e: 'ai-query', company: CompanyVO): void
}>()

const router = useRouter()

const sampleJobs = computed(() => props.jobs.slice(0, 2))
const batches = computed(() => getCompanyBatches(props.jobs))
const salaryHint = computed(() => getCompanySalaryHint(props.jobs))
const citiesLabel = computed(() => getCompanyCitiesLabel(props.company, props.jobs))
const qccHref = computed(() => getQichachaUrl(props.company.name))
</script>

<template>
  <article
    class="ji-company-card"
    tabindex="0"
    @click="emit('open-card', company)"
    @keydown.enter.self="emit('open-card', company)"
  >
    <div class="cc-head">
      <span class="cc-initial" :style="getMonogramStyle(company.name)">
        {{ company.name.slice(0, 1) }}
      </span>
      <div class="cc-title-wrap">
        <div class="cc-name-row">
          <span class="cc-name" :title="company.name">{{ company.name }}</span>
          <span v-if="company.companyType" class="cc-type-tag">{{ company.companyType }}</span>
        </div>
        <div class="cc-meta">
          {{ company.industry || '综合行业' }} · {{ citiesLabel }}
        </div>
      </div>
      <span class="cc-count">
        <i class="cc-live-dot" />
        {{ company.activeJobCount }} 在招
      </span>
    </div>

    <div class="cc-facts">
      <span class="cc-fact accent">{{ salaryHint }}</span>
      <span v-for="b in batches" :key="b" class="cc-fact">{{ b }}</span>
      <span v-if="company.scale" class="cc-fact">{{ company.scale }}</span>
    </div>

    <div class="cc-roles">
      <template v-if="sampleJobs.length">
        <div
          v-for="job in sampleJobs"
          :key="job.id"
          class="cc-role-row"
          @click.stop="router.push(`/jobs/${job.id}`)"
        >
          <span class="cc-role-title" :title="job.title">{{ job.title }}</span>
          <span class="cc-role-meta">{{ job.city || '全国' }}</span>
        </div>
      </template>
      <div v-else-if="jobsLoading" class="cc-role-skeleton">
        <i /><i />
      </div>
      <p v-else class="cc-desc">
        {{ company.description || `该单位在职析核验库共有 ${company.activeJobCount} 个开放岗位，点击查看具体方向与投递要求。` }}
      </p>
    </div>

    <div class="cc-foot">
      <div class="cc-foot-left">
        <a :href="qccHref" target="_blank" rel="noopener noreferrer" class="cc-qcc" @click.stop>
          企查查 ↗
        </a>
        <button type="button" class="cc-ai-btn" @click.stop="emit('ai-query', company)">
          <el-icon><MagicStick /></el-icon>
          <span>AI 查企业</span>
        </button>
      </div>
      <button
        type="button"
        class="cc-foot-cta"
        @click.stop="router.push({ path: '/jobs', query: { keyword: company.name } })"
      >
        全部岗位 →
      </button>
    </div>
  </article>
</template>

<style scoped>
.ji-company-card {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 22px 24px 18px;
  border-radius: 10px;
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  cursor: pointer;
  min-width: 0;
  transition:
    border-color var(--ji-dur-base) ease,
    background-color var(--ji-dur-base) ease,
    transform var(--ji-dur-base) var(--ji-ease-out),
    box-shadow var(--ji-dur-base) ease;
}
.ji-company-card:hover {
  border-color: rgba(20, 20, 19, 0.28);
  background: #fcfbf8;
  transform: translateY(-2px);
  box-shadow: var(--ji-shadow-hover);
}
.ji-company-card:active {
  transform: translateY(0);
}
.cc-head { display: flex; align-items: flex-start; gap: 12px; min-width: 0; }
.cc-initial {
  width: 44px; height: 44px; border-radius: 8px; border: 1px solid transparent;
  font-size: 17px; font-weight: 700; display: inline-flex; align-items: center; justify-content: center; flex-shrink: 0;
}
.cc-title-wrap { flex: 1; min-width: 0; }
.cc-name-row { display: flex; align-items: center; gap: 7px; min-width: 0; margin-bottom: 4px; }
.cc-name {
  font-size: 17px; font-weight: 600; color: var(--ji-ink);
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.cc-type-tag {
  flex-shrink: 0; font-size: 12px; font-weight: 600; padding: 2px 7px; border-radius: 4px;
  background: var(--ji-surface-soft); color: var(--ji-text-secondary);
}
.cc-meta {
  font-size: 13px; color: var(--ji-text-secondary);
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.cc-count {
  flex-shrink: 0; display: inline-flex; align-items: center; gap: 6px;
  font-family: var(--ji-font-mono);
  font-size: 12.5px; font-weight: 600; padding: 3px 9px; border-radius: 4px;
  background: var(--ji-bg); border: 1px solid var(--ji-border); color: var(--ji-ink);
  white-space: nowrap; font-variant-numeric: tabular-nums;
}
.cc-live-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--ji-emerald);
  box-shadow: 0 0 0 2px rgba(43, 107, 86, 0.16);
}

.cc-facts { display: flex; flex-wrap: wrap; gap: 6px; }
.cc-fact {
  font-size: 12px; font-weight: 500; padding: 3px 9px; border-radius: 4px;
  background: var(--ji-bg); border: 1px solid var(--ji-border); color: var(--ji-text-secondary);
}
.cc-fact.accent {
  background: var(--ji-accent-soft); border-color: rgba(201, 100, 66, 0.22); color: var(--ji-accent-dark); font-weight: 600;
}

.cc-roles { display: flex; flex-direction: column; gap: 7px; min-height: 74px; }
.cc-role-row {
  display: flex; align-items: center; justify-content: space-between; gap: 10px;
  padding: 8px 11px; border-radius: 6px; background: var(--ji-bg); border: 1px solid transparent;
  transition: border-color 0.14s ease, background-color 0.14s ease;
}
.cc-role-row:hover { background: #ffffff; border-color: rgba(201, 100, 66, 0.35); }
.cc-role-title {
  font-size: 13.5px; font-weight: 500; color: var(--ji-ink);
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap; min-width: 0;
}
.cc-role-row:hover .cc-role-title { color: var(--ji-accent); }
.cc-role-meta { flex-shrink: 0; font-size: 12px; color: var(--ji-text-tertiary); }
.cc-role-skeleton { display: flex; flex-direction: column; gap: 7px; }
.cc-role-skeleton i {
  display: block; height: 34px; border-radius: 6px;
  background: linear-gradient(90deg, #f4f2ec 25%, #ece9e1 50%, #f4f2ec 75%);
  background-size: 200% 100%; animation: ccShimmer 1.4s ease infinite;
}
@keyframes ccShimmer { 0% { background-position: 200% 0; } 100% { background-position: -200% 0; } }
.cc-desc {
  margin: 0; font-size: 13.5px; line-height: 1.6; color: var(--ji-text-secondary);
  display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden;
}

.cc-foot {
  margin-top: auto; padding-top: 12px; border-top: 1px solid var(--ji-border);
  display: flex; align-items: center; justify-content: space-between; gap: 8px; flex-wrap: wrap;
}
.cc-foot-left { display: flex; align-items: center; gap: 8px; }
.cc-qcc {
  font-size: 12px; font-weight: 600; color: var(--ji-text-secondary);
  padding: 4px 9px; border-radius: 5px; background: var(--ji-bg); border: 1px solid var(--ji-border-strong);
  transition: color 0.14s ease, border-color 0.14s ease, background-color 0.14s ease, transform 0.12s var(--ji-ease-out);
}
.cc-qcc:hover { color: var(--ji-ink); border-color: var(--ji-ink); background: #ffffff; }
.cc-qcc:active { transform: scale(0.96); }
.cc-ai-btn {
  display: inline-flex; align-items: center; gap: 4px; font-size: 12px; font-weight: 600;
  color: var(--ji-accent-dark); padding: 4px 9px; border-radius: 5px;
  background: var(--ji-accent-soft); border: 1px solid rgba(201, 100, 66, 0.25); cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease, border-color 0.15s ease, transform 0.12s var(--ji-ease-out);
}
.cc-ai-btn:hover { background: var(--ji-accent); color: #ffffff; border-color: var(--ji-accent); }
.cc-ai-btn:active { transform: scale(0.96); }
.cc-foot-cta {
  border: 0; background: transparent; padding: 0; font-size: 13px; font-weight: 600;
  color: var(--ji-ink); cursor: pointer;
  transition: color 0.14s ease, transform 0.18s var(--ji-ease-out);
}
.ji-company-card:hover .cc-foot-cta {
  color: var(--ji-accent);
  transform: translateX(3px);
}
</style>
