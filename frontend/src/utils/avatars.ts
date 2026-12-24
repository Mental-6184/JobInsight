export interface AvatarPreset {
  id: string
  label: string
  group: '极简几何' | '流光渐变' | '先锋徽标' | '学院印记'
  bg: string
  accent: string
  fg: string
  kind:
    | 'orbit'
    | 'arch'
    | 'prism'
    | 'rings'
    | 'wave'
    | 'horizon'
    | 'grid'
    | 'leaf'
    | 'diamond'
    | 'signal'
    | 'compass'
    | 'seal'
    | 'peak'
    | 'moon'
    | 'dots'
    | 'initial'
}

export const AVATAR_PRESETS: AvatarPreset[] = [
  // 极简几何
  { id: 'preset:obsidian-orbit', label: '曜石星轨', group: '极简几何', bg: '#141413', accent: '#C96442', fg: '#FAF9F5', kind: 'orbit' },
  { id: 'preset:terracotta-arch', label: '陶土拱门', group: '极简几何', bg: '#C96442', accent: '#FAF9F5', fg: '#FFF7ED', kind: 'arch' },
  { id: 'preset:sage-prism', label: '鼠尾棱镜', group: '极简几何', bg: '#2F4842', accent: '#A7C4B5', fg: '#F4F7F5', kind: 'prism' },
  { id: 'preset:cobalt-rings', label: '深蓝同心', group: '极简几何', bg: '#1E293B', accent: '#60A5FA', fg: '#F8FAFC', kind: 'rings' },

  // 流光渐变
  { id: 'preset:dawn-wave', label: '晨曦柔波', group: '流光渐变', bg: 'linear-gradient(135deg,#FDE68A,#F59E0B,#C96442)', accent: '#FFFFFF', fg: '#FFFFFF', kind: 'wave' },
  { id: 'preset:nordic-horizon', label: '北海天际', group: '流光渐变', bg: 'linear-gradient(135deg,#0F172A,#1D4ED8,#38BDF8)', accent: '#E0F2FE', fg: '#FFFFFF', kind: 'horizon' },
  { id: 'preset:bamboo-leaf', label: '青岚竹影', group: '流光渐变', bg: 'linear-gradient(135deg,#064E3B,#0F766E,#6EE7B7)', accent: '#ECFDF5', fg: '#FFFFFF', kind: 'leaf' },
  { id: 'preset:dusk-moon', label: '暮色新月', group: '流光渐变', bg: 'linear-gradient(135deg,#312E81,#6D28D9,#EC4899)', accent: '#F5D0FE', fg: '#FFFFFF', kind: 'moon' },

  // 先锋徽标
  { id: 'preset:editorial-diamond', label: '编辑菱环', group: '先锋徽标', bg: '#F2F0EA', accent: '#141413', fg: '#C96442', kind: 'diamond' },
  { id: 'preset:mono-grid', label: '极客矩阵', group: '先锋徽标', bg: '#18181B', accent: '#A1A1AA', fg: '#34D399', kind: 'grid' },
  { id: 'preset:compass-rose', label: '职业罗盘', group: '先锋徽标', bg: '#292524', accent: '#E7E5E4', fg: '#F59E0B', kind: 'compass' },
  { id: 'preset:signal-pulse', label: '脉冲信号', group: '先锋徽标', bg: '#0F172A', accent: '#94A3B8', fg: '#C96442', kind: 'signal' },

  // 学院印记
  { id: 'preset:studio-peak', label: '远山登峰', group: '学院印记', bg: '#EFECE6', accent: '#141413', fg: '#C96442', kind: 'peak' },
  { id: 'preset:crimson-seal', label: '绛红印章', group: '学院印记', bg: '#7F1D1D', accent: '#FCA5A5', fg: '#FEF2F2', kind: 'seal' },
  { id: 'preset:slate-dots', label: '星辰阵列', group: '学院印记', bg: '#334155', accent: '#CBD5E1', fg: '#FBBF24', kind: 'dots' },
  { id: 'preset:ivory-initial', label: '素纸首字', group: '学院印记', bg: '#141413', accent: '#C96442', fg: '#FAF9F5', kind: 'initial' }
]

export const AVATAR_GROUPS: Array<AvatarPreset['group']> = ['极简几何', '流光渐变', '先锋徽标', '学院印记']

export function findAvatarPreset(avatarId?: string | null): AvatarPreset | undefined {
  if (!avatarId) return undefined
  return AVATAR_PRESETS.find((p) => p.id === avatarId)
}

export function getSavedAvatar(userId?: number | null): string {
  if (!userId) return 'preset:obsidian-orbit'
  return localStorage.getItem(`ji_avatar:${userId}`) || 'preset:obsidian-orbit'
}

export function saveLocalAvatar(userId: number | undefined | null, avatarId: string) {
  if (!userId) return
  localStorage.setItem(`ji_avatar:${userId}`, avatarId)
}
