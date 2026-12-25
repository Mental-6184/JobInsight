export interface CampusTalkEvent {
  id: string
  title: string
  organizer: string
  date: string
  startTime: string
  endTime: string
  mode: '线上宣讲' | '线下宣讲' | '双选会'
  location: string
  link?: string
  status?: 'PUBLISHED' | 'HIDDEN'
  isSample?: boolean
  isOfficial?: boolean
}

export const TALK_STORAGE_KEY = 'ji_campus_talks_v1'

export const DEFAULT_CAMPUS_TALKS: CampusTalkEvent[] = [
  {
    id: 'tk-1',
    title: '2027 届秋招核心研发专场空中宣讲会',
    organizer: '华为技术有限公司',
    date: '2026-12-28',
    startTime: '19:00',
    endTime: '20:30',
    mode: '线上宣讲',
    location: '线上直播（腾讯会议 / 官方校招频道）',
    status: 'PUBLISHED',
    isSample: true,
    isOfficial: true
  },
  {
    id: 'tk-2',
    title: '高校毕业生央国企 / 银行科技岗冬季双选会',
    organizer: '校就业指导中心',
    date: '2026-12-30',
    startTime: '13:30',
    endTime: '17:00',
    mode: '双选会',
    location: '大学生活动中心一楼招聘大厅',
    status: 'PUBLISHED',
    isSample: true,
    isOfficial: true
  },
  {
    id: 'tk-3',
    title: 'AI 与云计算工程专场技术分享 & 答疑',
    organizer: '阿里云智能',
    date: '2027-01-04',
    startTime: '19:30',
    endTime: '21:00',
    mode: '线上宣讲',
    location: '线上直播间',
    status: 'PUBLISHED',
    isSample: true,
    isOfficial: true
  }
]

export function loadCampusTalks(): CampusTalkEvent[] {
  try {
    const raw = localStorage.getItem(TALK_STORAGE_KEY)
    if (raw) {
      const parsed = JSON.parse(raw)
      if (Array.isArray(parsed) && parsed.length) {
        return parsed.map((t) => ({
          ...t,
          status: t.status || 'PUBLISHED'
        }))
      }
    }
  } catch {
    // ignore
  }
  return DEFAULT_CAMPUS_TALKS.map((t) => ({ ...t }))
}

export function saveCampusTalks(talks: CampusTalkEvent[]) {
  try {
    localStorage.setItem(TALK_STORAGE_KEY, JSON.stringify(talks))
  } catch {
    // ignore
  }
}
