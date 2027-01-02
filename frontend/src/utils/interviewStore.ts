export interface InterviewPost {
  id: string
  userId?: number
  companyName: string
  role: string
  round: '笔试' | '一面' | '二面' | 'HR面' | 'OC/经验'
  result: '通过' | '待通知' | '未通过'
  difficulty: '偏易' | '适中' | '偏难'
  questions: string
  advice: string
  createdAt: string
  author: string
  likes: number
  liked?: boolean
  status?: 'PUBLISHED' | 'HIDDEN'
  isSample?: boolean
  isOfficial?: boolean
}

export const INTERVIEW_STORAGE_KEY = 'ji_interview_hub_v1'

export const DEFAULT_INTERVIEW_POSTS: InterviewPost[] = [
  {
    id: 'iv-1',
    companyName: '华为技术有限公司',
    role: '通用软件开发工程师',
    round: '一面',
    result: '通过',
    difficulty: '适中',
    questions: '1. 手撕算法：滑动窗口求最长无重复子串\n2. 项目的并发瓶颈如何定位与优化？\n3. TCP 拥塞控制与粘包处理机制',
    advice: '手撕代码建议边写边讲边界用例，面试官很看重工程规范和项目里真实踩过的坑。',
    createdAt: '2026-12-20',
    author: '往届参考样例',
    likes: 42,
    status: 'PUBLISHED',
    isSample: true,
    isOfficial: true
  },
  {
    id: 'iv-2',
    companyName: '中国工商银行总行',
    role: '信息科技部研发岗',
    round: '笔试',
    result: '通过',
    difficulty: '偏易',
    questions: '行测 + 计算机综合（操作系统/数据库索引/Java 集合）+ 少量英语阅读，时间偏紧建议先做擅长模块。',
    advice: '国企科技岗笔试重基础覆盖面，考前刷一遍高频 408 选择题效率很高。',
    createdAt: '2026-12-18',
    author: '往届参考样例',
    likes: 31,
    status: 'PUBLISHED',
    isSample: true,
    isOfficial: true
  },
  {
    id: 'iv-3',
    companyName: '阿里巴巴集团',
    role: 'AI 应用研发工程师',
    round: '二面',
    result: '待通知',
    difficulty: '偏难',
    questions: '1. RAG 召回准确率低怎么从切分、向量、重排三层排查？\n2. Agent 工具调用失败与防幻觉策略设计\n3. System Design：设计一个多源实时招聘采集系统',
    advice: '提前把自己的项目画成架构图，讲清楚评估指标（如 Recall@K、幻觉率下降百分比）。',
    createdAt: '2026-12-22',
    author: '往届参考样例',
    likes: 58,
    status: 'PUBLISHED',
    isSample: true,
    isOfficial: true
  }
]

export function loadInterviewPosts(): InterviewPost[] {
  try {
    const raw = localStorage.getItem(INTERVIEW_STORAGE_KEY)
    if (raw) {
      const parsed = JSON.parse(raw)
      if (Array.isArray(parsed) && parsed.length) {
        return parsed.map((item) => ({
          ...item,
          status: item.status || 'PUBLISHED'
        }))
      }
    }
  } catch {
    // ignore
  }
  return DEFAULT_INTERVIEW_POSTS.map((p) => ({ ...p }))
}

export function saveInterviewPosts(posts: InterviewPost[]) {
  try {
    localStorage.setItem(INTERVIEW_STORAGE_KEY, JSON.stringify(posts))
  } catch {
    // ignore
  }
}
