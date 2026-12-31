export interface ApiResult<T = unknown> {
  code: number
  message: string
  data: T
  timestamp: number
}

export interface PageResult<T> {
  records: T[]
  total: number
  page: number
  size: number
}

export interface HealthStatus {
  service: string
  status: string
  mysql: string
  redis: string
  capabilities: {
    aiAvailable: boolean
    amapAvailable: boolean
    feishuAvailable: boolean
  }
}

export interface CaptchaVO {
  captchaId: string
  imageDataUrl: string
  expiresInSeconds: number
}

export interface LoginVO {
  token: string
  userId: number
  username: string
  nickname: string
  avatar?: string
  roles: string[]
  permissions: string[]
}

export interface UserProfileVO {
  userId: number
  username: string
  nickname: string
  avatar?: string
  email?: string
  phone?: string
  roles: string[]
  realName?: string
  school?: string
  major?: string
  graduationYear?: number
  education?: string
  skills: string[]
  resumeFileName?: string
  hasResumeText: boolean
  targetCities?: string
  targetCategories?: string
  expectedSalaryMin?: number
  expectedSalaryMax?: number
  recruitBatch?: string
}

export interface JobVO {
  id: number
  companyId: number
  companyName: string
  industry?: string
  companyType?: string
  title: string
  category?: string
  recruitBatch?: string
  recruitType?: string
  targetGradYears?: string
  province?: string
  city?: string
  rawLocation?: string
  salaryRaw?: string
  salaryMin?: number
  salaryMax?: number
  salaryParseStatus?: string
  educationReq?: string
  majorReq?: string
  headcount?: string
  publishDate?: string
  deadlineRaw?: string
  deadlineDate?: string
  referralCode?: string
  applyMethod?: string
  applyUrl?: string
  announcementUrl?: string
  highlights?: string
  linkParseStatus?: string
  status: string
  auditStatus: string
  lng?: number
  lat?: number
  geoStatus?: string
  isDemo?: number
  lastVerifiedAt?: string
  updatedAt?: string
  skills?: string[]
}

export interface JobDetailVO extends JobVO {
  district?: string
  experienceReq?: string
  jdRaw?: string
  jdClean?: string
  bonusPoints?: string
  companyScale?: string
  companyWebsite?: string
  companyDescription?: string
  sourceType?: string
  sourceName?: string
  sourceUrl?: string
  firstSeenAt?: string
  favorited?: boolean
  applicationStatus?: string
  relatedJobs?: JobVO[]
}

export interface JobSaveDTO {
  companyName: string
  industry?: string
  companyType?: string
  companyScale?: string
  companyWebsite?: string
  title: string
  category?: string
  recruitType?: string
  recruitBatch?: string
  targetGradYears?: string
  province?: string
  city?: string
  district?: string
  rawLocation?: string
  salaryRaw?: string
  educationReq?: string
  experienceReq?: string
  majorReq?: string
  headcount?: string
  publishDate?: string
  deadlineRaw?: string
  referralCode?: string
  applyMethod?: string
  applyUrl?: string
  announcementUrl?: string
  highlights?: string
  bonusPoints?: string
  jdClean?: string
  status?: string
  auditStatus?: string
  linkParseStatus?: string
  skills?: string[]
}

export interface ProvinceStat {
  province: string
  shortName: string
  adcode: string
  lng?: number
  lat?: number
  jobCount: number
  companyCount: number
  avgSalary?: number | null
  topCities: Array<{ city: string; count: number }>
  typeBreakdown: Record<string, number>
}

export interface CityStat {
  province?: string
  city: string
  lng: number
  lat: number
  jobCount: number
  companyCount: number
  avgSalary?: number | null
}

export interface JobFilterOptionsVO {
  cities: string[]
  industries: string[]
  categories: string[]
  educations: string[]
  recruitBatches: string[]
  topSkills: string[]
}

export interface CompanyVO {
  id: number
  name: string
  industry?: string
  scale?: string
  companyType?: string
  website?: string
  city?: string
  description?: string
  activeJobCount: number
  previewJobs?: JobVO[]
}

export interface ApplicationVO {
  id: number
  jobId: number
  jobTitle?: string
  companyName?: string
  city?: string
  salaryRaw?: string
  applyUrl?: string
  status: string
  notes?: string
  appliedAt?: string
  statusUpdatedAt?: string
}

export interface SubscriptionRule {
  id?: number
  ruleName: string
  targetCities?: string
  keywords?: string
  jobCategory?: string
  minSalary?: number
  enabled: number
  notifyChannel?: string
  updatedAt?: string
}

export interface NotificationItem {
  id: number
  title: string
  content: string
  channel: string
  sendStatus: string
  isRead: number
  createdAt: string
}

export interface StatsOverviewVO {
  totalJobs: number
  activeJobs: number
  totalCompanies: number
  totalCities: number
  todayNewJobs: number
  validGeoJobs: number
  parsedSalaryJobs: number
  dataUpdatedAt: string
  sampleNote: string
}

export interface StatsDashboardVO {
  overview: StatsOverviewVO
  cityTop15: Array<{ name: string; value: number }>
  citySalaryTop?: Array<{ name: string; jobCount: number; avgSalary?: number | null; parsedCount?: number }>
  categoryDistribution: Array<{ name: string; value: number }>
  companyTypeDistribution?: Array<{ name: string; value: number; avgSalary?: number | null }>
  batchDistribution?: Array<{ name: string; value: number }>
  educationDistribution: Array<{ name: string; value: number }>
  salaryDistribution: Array<{ name: string; value: number }>
  salaryUnparsedSummary: {
    dailyCount: number
    negotiableCount: number
    unknownCount: number
  }
  skillWordCloud: Array<{ name: string; value: number }>
  dailyTrend: Array<{ date: string; count: number }>
  topIndustries: Array<{ name: string; value: number }>
  topHighlights?: Array<{ name: string; value: number }>
}

export interface CompanyShowcaseItem {
  companyId: number
  companyName: string
  companyType?: string
  industry?: string
  city: string
  province?: string
  lng: number
  lat: number
  activeJobCount: number
}

export interface AiModelConfigItem {
  id?: number
  name: string
  provider: string
  modelId: string
  baseUrl?: string
  apiKey?: string
  temperature?: number
  topP?: number
  maxTokens?: number
  thinkingEnabled?: number
  reasoningEffort?: string
  isDefault?: number
  enabled?: number
  allowedRoles?: string
  description?: string
}

export interface AiUsageStatsVO {
  summary: {
    days: number
    totalRequests: number
    todayRequests: number
    successRequests: number
    errorRequests: number
    fallbackRequests: number
    successRate: number
    totalPromptTokens: number
    totalCompletionTokens: number
    totalTokens: number
    todayTokens: number
    avgLatencyMs: number
  }
  dailyTrend: Array<{
    date: string
    requests: number
    promptTokens: number
    completionTokens: number
    totalTokens: number
  }>
  byModel: Array<{
    modelId: string
    provider: string
    requests: number
    successRequests: number
    promptTokens: number
    completionTokens: number
    totalTokens: number
    avgLatencyMs: number
  }>
  byAgent: Array<{
    agentCode: string
    requests: number
    totalTokens: number
    avgLatencyMs: number
  }>
  recentLogs: Array<{
    id: number
    userId?: number | null
    agentCode: string
    modelId: string
    provider: string
    promptTokens: number
    completionTokens: number
    totalTokens: number
    latencyMs: number
    status: string
    errorMsg?: string | null
    createdAt: string
  }>
}

export interface AiAgentPolicyItem {
  id?: number
  agentCode: string
  agentName: string
  description?: string
  enabled: number
  allowedRoles: string
  allowedDatabases: string
  systemPrompt?: string
  dailyQuota: number
  defaultModelId?: number | null
}

export interface AiWorkspaceInfo {
  models: Array<{
    id: number
    name: string
    provider: string
    modelId: string
    isDefault: boolean
    thinkingEnabled?: boolean
    reasoningEffort?: string
    externalReady: boolean
    description?: string
  }>
  agents: Array<{
    agentCode: string
    agentName: string
    description?: string
    allowedDatabases: string[]
    dailyQuota: number
    todayUsed?: number
    defaultModelId?: number | null
  }>
  userContext: {
    education?: string
    major?: string
    school?: string
    skills: string[]
    targetCities?: string
    expectedSalaryMin?: number
    applicationCount: number
  }
}

export interface AiToolStep {
  tool: string
  label: string
  detail: string
  count: number
  latencyMs: number
}

export interface AiAgentTrace {
  agentCode: string
  agentName: string
  modelName: string
  authorizedDatabases: string[]
  steps: string[]
  toolSteps?: AiToolStep[]
}

export interface AiMatchVO {
  jobId: number
  jobTitle: string
  companyName: string
  totalScore: number
  skillScore: number
  educationScore: number
  cityScore: number
  salaryScore: number
  matchedSkills: string[]
  missingSkills: string[]
  strengths: string[]
  gaps: string[]
  suggestions: string[]
  aiAvailable: boolean
  disclaimer: string
}

export type MusicCategory = 'GEM' | 'JAY' | 'EMO' | 'INSTRUMENTAL'

export interface MusicTrack {
  id: number
  title: string
  artist: string
  category: MusicCategory
  fileName?: string | null
  fileUrl?: string | null
  durationSec: number
  sortOrder: number
  enabled: number
  isBuiltin: number
  playCount?: number
  createdAt?: string
  updatedAt?: string
}

export interface MusicRankingItem {
  id: number
  title: string
  artist: string
  category: MusicCategory
  categoryLabel: string
  fileUrl?: string | null
  durationSec: number
  playCount: number
}

export interface MusicRankingVO {
  totalPlays: number
  todayPlays: number
  hasPlays: boolean
  dailyPick?: {
    id: number
    title: string
    artist: string
    category: MusicCategory
    fileUrl?: string | null
    playCount: number
  } | null
  topTracks: MusicRankingItem[]
}

export interface MusicAdminStatsVO {
  days: number
  totalTracks: number
  playableCount: number
  pendingCount: number
  totalPlays: number
  todayPlays: number
  weekPlays: number
  uniqueListeners7d: number
  topTrack?: {
    id: number
    title: string
    artist: string
    playCount: number
  } | null
  dailyTrend: Array<{
    date: string
    plays: number
    listeners: number
  }>
  topTracks: Array<{
    id: number
    title: string
    artist: string
    category: MusicCategory
    categoryLabel: string
    playCount: number
    todayPlays: number
    hasAudio: boolean
  }>
  byCategory: Array<{
    category: MusicCategory
    label: string
    trackCount: number
    plays: number
  }>
}

export type TreeHoleMood = '暖心' | '迷茫' | '疲惫' | '开心' | '晚安'

export interface DailyQuote {
  date: string
  text: string
  author: string
  tag: string
  index?: number
}

export interface TreeHoleNote {
  id: number
  content: string
  mood: TreeHoleMood
  paperColor: string
  nickname: string
  userId?: number | null
  hugCount: number
  empathyCount: number
  pinned: number
  status: number
  createdAt: string
}

export type CommunityPostType = 'CHAT' | 'OFFER' | 'INTERVIEW' | 'HELP'
export type FriendRelationStatus = 'NONE' | 'SELF' | 'ACCEPTED' | 'PENDING_IN' | 'PENDING_OUT'

export interface CommunityAuthor {
  userId: number
  username: string
  nickname: string
  avatar?: string | null
  role?: string
  friendStatus?: FriendRelationStatus
}

export interface OfferShareCard {
  company: string
  role: string
  city?: string
  package?: string
  bonus?: string
  education?: string
}

export interface InterviewShareCard {
  companyName: string
  role: string
  round: string
  difficulty?: string
  excerpt: string
}

export interface CommunityPostItem {
  id: number
  userId: number
  author: CommunityAuthor
  postType: CommunityPostType
  topic: string
  title?: string | null
  content: string
  images: string[]
  sharePayload?: Record<string, any> | null
  likeCount: number
  commentCount: number
  liked: boolean
  pinned: number
  friendStatus: FriendRelationStatus
  createdAt: string
}

export interface CommunityCommentItem {
  id: number
  postId: number
  userId: number
  author: CommunityAuthor
  replyToUserId?: number | null
  replyTo?: CommunityAuthor | null
  content: string
  createdAt: string
}

export interface FriendRelationItem {
  relationId: number
  user: CommunityAuthor
  note?: string
  status: string
  createdAt: string
}

export interface ChatConversationItem {
  peer: CommunityAuthor
  friendStatus: FriendRelationStatus
  unreadCount: number
  lastMessage: string
  lastTime?: string | null
  lastMsgId: number
}

export interface ChatMessageItem {
  id: number
  senderId: number
  receiverId: number
  sender?: CommunityAuthor
  msgType: 'TEXT' | 'IMAGE' | 'OFFER' | 'INTERVIEW'
  content: string
  payload?: Record<string, any> | null
  isRead: number
  createdAt: string
}

export interface SyncTaskLog {
  id: number
  sourceType: string
  sourceName: string
  triggerType: string
  triggeredBy?: string
  status: string
  totalRead: number
  insertedCount: number
  updatedCount: number
  invalidatedCount: number
  failedCount: number
  durationMs?: number
  errorSummary?: string
  startedAt: string
  finishedAt?: string
}
