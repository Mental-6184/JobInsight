export type AvatarGroup =
  | '萌宠动物'
  | '二次元动漫'
  | '森系萌物'
  | '次元幻想'
  | '极简几何'
  | '流光渐变'
  | '先锋徽标'
  | '学院印记'

export interface AvatarPreset {
  id: string
  label: string
  group: AvatarGroup
  bg: string
  accent: string
  fg: string
  /** Optional static illustrated image path under /avatars/ */
  src?: string
  /** Padding ratio for transparent 3D icons; 0/omitted = full bleed */
  imgScale?: number
  kind:
    | 'image'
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
  // 萌宠动物（3D 萌宠，MIT Fluent UI Emoji 派生）
  { id: 'preset:animal-fox', label: '赤狐萌主', group: '萌宠动物', bg: 'linear-gradient(135deg,#FFF4E6,#FFD8A8)', accent: '#EA580C', fg: '#141413', src: '/avatars/animal-fox.webp', imgScale: 0.86, kind: 'image' },
  { id: 'preset:animal-cat', label: '奶糖橘猫', group: '萌宠动物', bg: 'linear-gradient(135deg,#FFF9DB,#FFE066)', accent: '#D97706', fg: '#141413', src: '/avatars/animal-cat.webp', imgScale: 0.86, kind: 'image' },
  { id: 'preset:animal-shiba', label: '元气柴犬', group: '萌宠动物', bg: 'linear-gradient(135deg,#FBF5EC,#E6D5BE)', accent: '#9A6B42', fg: '#141413', src: '/avatars/animal-shiba.webp', imgScale: 0.86, kind: 'image' },
  { id: 'preset:animal-panda', label: '团子熊猫', group: '萌宠动物', bg: 'linear-gradient(135deg,#F1F5F9,#CBD5E1)', accent: '#334155', fg: '#141413', src: '/avatars/animal-panda.webp', imgScale: 0.86, kind: 'image' },

  // 二次元动漫（原创矢量插画）
  { id: 'preset:anime-neko-girl', label: '猫耳少女', group: '二次元动漫', bg: '#FCE7F3', accent: '#9333EA', fg: '#FFFFFF', src: '/avatars/anime-neko-girl.svg', imgScale: 1, kind: 'image' },
  { id: 'preset:anime-star-boy', label: '星夜少年', group: '二次元动漫', bg: '#1E1B4B', accent: '#F59E0B', fg: '#FFFFFF', src: '/avatars/anime-star-boy.svg', imgScale: 1, kind: 'image' },
  { id: 'preset:anime-sakura', label: '樱落晴空', group: '二次元动漫', bg: '#DBEAFE', accent: '#EC4899', fg: '#FFFFFF', src: '/avatars/anime-sakura.svg', imgScale: 1, kind: 'image' },
  { id: 'preset:anime-glasses', label: '元气学长', group: '二次元动漫', bg: '#D1FAE5', accent: '#C96442', fg: '#FFFFFF', src: '/avatars/anime-glasses.svg', imgScale: 1, kind: 'image' },

  // 森系萌物
  { id: 'preset:pet-rabbit', label: '软萌兔兔', group: '森系萌物', bg: 'linear-gradient(135deg,#FFF0F3,#FFCCD5)', accent: '#E11D48', fg: '#141413', src: '/avatars/pet-rabbit.webp', imgScale: 0.86, kind: 'image' },
  { id: 'preset:pet-hamster', label: '胖嘟仓鼠', group: '森系萌物', bg: 'linear-gradient(135deg,#FFFBEB,#FDE68A)', accent: '#D97706', fg: '#141413', src: '/avatars/pet-hamster.webp', imgScale: 0.86, kind: 'image' },
  { id: 'preset:pet-polar', label: '雪球白熊', group: '森系萌物', bg: 'linear-gradient(135deg,#E0F2FE,#BAE6FD)', accent: '#0284C7', fg: '#141413', src: '/avatars/pet-polar.webp', imgScale: 0.86, kind: 'image' },
  { id: 'preset:pet-penguin', label: '暖冬企鹅', group: '森系萌物', bg: 'linear-gradient(135deg,#EEF2FF,#C7D2FE)', accent: '#4F46E5', fg: '#141413', src: '/avatars/pet-penguin.webp', imgScale: 0.86, kind: 'image' },

  // 次元幻想
  { id: 'preset:acg-unicorn', label: '星光独角', group: '次元幻想', bg: 'linear-gradient(135deg,#F3E8FF,#FBCFE8)', accent: '#A855F7', fg: '#141413', src: '/avatars/acg-unicorn.webp', imgScale: 0.86, kind: 'image' },
  { id: 'preset:acg-robot', label: '机甲小宝', group: '次元幻想', bg: 'linear-gradient(135deg,#1E293B,#334155)', accent: '#38BDF8', fg: '#FFFFFF', src: '/avatars/acg-robot.webp', imgScale: 0.86, kind: 'image' },
  { id: 'preset:acg-ghost', label: '俏皮幽灵', group: '次元幻想', bg: 'linear-gradient(135deg,#312E81,#6D28D9)', accent: '#E9D5FF', fg: '#FFFFFF', src: '/avatars/acg-ghost.webp', imgScale: 0.86, kind: 'image' },
  { id: 'preset:acg-dragon', label: '苍岚神龙', group: '次元幻想', bg: 'linear-gradient(135deg,#ECFDF5,#A7F3D0)', accent: '#059669', fg: '#141413', src: '/avatars/acg-dragon.webp', imgScale: 0.86, kind: 'image' },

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

export const AVATAR_GROUPS: AvatarGroup[] = [
  '萌宠动物',
  '二次元动漫',
  '森系萌物',
  '次元幻想',
  '极简几何',
  '流光渐变',
  '先锋徽标',
  '学院印记'
]

export function findAvatarPreset(avatarId?: string | null): AvatarPreset | undefined {
  if (!avatarId) return undefined
  return AVATAR_PRESETS.find((p) => p.id === avatarId)
}

export function getSavedAvatar(userId?: number | null): string {
  if (!userId) return 'preset:animal-fox'
  return localStorage.getItem(`ji_avatar:${userId}`) || 'preset:animal-fox'
}

export function saveLocalAvatar(userId: number | undefined | null, avatarId: string) {
  if (!userId) return
  localStorage.setItem(`ji_avatar:${userId}`, avatarId)
}
