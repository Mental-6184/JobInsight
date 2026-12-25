/**
 * 纯前端 Web Audio API 温柔白噪音混音器 + 番茄钟风铃合成引擎
 * - 零外部音频资源依赖、零版权风险、支持与音乐播放器叠加混音
 * - 通道：rain(雨声) / cafe(咖啡馆) / fire(壁炉) / night(深夜蝉鸣) / pages(翻书声)
 */

export type AmbientChannelId = 'rain' | 'cafe' | 'fire' | 'night' | 'pages'

export interface AmbientChannelMeta {
  id: AmbientChannelId
  label: string
  hint: string
}

export const AMBIENT_CHANNELS: AmbientChannelMeta[] = [
  { id: 'rain', label: '雨声', hint: '细雨轻敲窗檐' },
  { id: 'cafe', label: '咖啡馆', hint: '午后暖光低语' },
  { id: 'fire', label: '壁炉', hint: '木柴微微轻响' },
  { id: 'night', label: '深夜蝉鸣', hint: '晚风与远处虫吟' },
  { id: 'pages', label: '翻书声', hint: '安静自习室纸页' }
]

export const AMBIENT_PRESETS: Array<{ name: string; vols: Partial<Record<AmbientChannelId, number>> }> = [
  { name: '雨夜自习', vols: { rain: 0.45, pages: 0.3, fire: 0.15 } },
  { name: '午后咖啡', vols: { cafe: 0.42, rain: 0.18 } },
  { name: '壁炉晚安', vols: { fire: 0.5, night: 0.22 } }
]

interface ChannelNodes {
  gain: GainNode
  cleanup: () => void
}

function createNoiseBuffer(ctx: AudioContext, seconds: number, color: 'pink' | 'brown' | 'white'): AudioBuffer {
  const sampleRate = ctx.sampleRate
  const length = Math.floor(sampleRate * seconds)
  const buffer = ctx.createBuffer(2, length, sampleRate)

  for (let ch = 0; ch < 2; ch++) {
    const data = buffer.getChannelData(ch)
    if (color === 'white') {
      for (let i = 0; i < length; i++) {
        data[i] = Math.random() * 2 - 1
      }
    } else if (color === 'pink') {
      let b0 = 0, b1 = 0, b2 = 0, b3 = 0, b4 = 0, b5 = 0, b6 = 0
      for (let i = 0; i < length; i++) {
        const w = Math.random() * 2 - 1
        b0 = 0.99886 * b0 + w * 0.0555179
        b1 = 0.99332 * b1 + w * 0.0750759
        b2 = 0.96900 * b2 + w * 0.1538520
        b3 = 0.86650 * b3 + w * 0.3104856
        b4 = 0.55000 * b4 + w * 0.5329522
        b5 = -0.7616 * b5 - w * 0.0168980
        data[i] = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362) * 0.09
        b6 = w * 0.115926
      }
    } else {
      let lastOut = 0
      for (let i = 0; i < length; i++) {
        const w = Math.random() * 2 - 1
        lastOut = (lastOut + 0.02 * w) / 1.02
        data[i] = lastOut * 3.0
      }
    }
  }
  return buffer
}

class AmbientAudioEngine {
  private ctx: AudioContext | null = null
  private masterGain: GainNode | null = null
  private channels = new Map<AmbientChannelId, ChannelNodes>()
  private buffers: Partial<Record<'pink' | 'brown' | 'white', AudioBuffer>> = {}
  private volumes: Record<AmbientChannelId, number> = {
    rain: 0,
    cafe: 0,
    fire: 0,
    night: 0,
    pages: 0
  }
  private muted = false

  private ensureContext(): AudioContext | null {
    if (typeof window === 'undefined') return null
    if (!this.ctx) {
      const AudioCtx = window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext
      if (!AudioCtx) return null
      this.ctx = new AudioCtx()
      this.masterGain = this.ctx.createGain()
      this.masterGain.gain.value = this.muted ? 0 : 0.85
      this.masterGain.connect(this.ctx.destination)
    }
    if (this.ctx.state === 'suspended') {
      this.ctx.resume().catch(() => {})
    }
    return this.ctx
  }

  private getBuffer(ctx: AudioContext, color: 'pink' | 'brown' | 'white'): AudioBuffer {
    if (!this.buffers[color]) {
      this.buffers[color] = createNoiseBuffer(ctx, color === 'white' ? 3 : 4, color)
    }
    return this.buffers[color]!
  }

  private createChannel(id: AmbientChannelId): ChannelNodes | null {
    const ctx = this.ensureContext()
    if (!ctx || !this.masterGain) return null

    const outGain = ctx.createGain()
    outGain.gain.value = 0
    outGain.connect(this.masterGain)

    const timers: number[] = []
    const sources: AudioScheduledSourceNode[] = []

    const loopNoise = (color: 'pink' | 'brown' | 'white', playbackRate = 1) => {
      const src = ctx.createBufferSource()
      src.buffer = this.getBuffer(ctx, color)
      src.loop = true
      src.playbackRate.value = playbackRate
      sources.push(src)
      return src
    }

    if (id === 'rain') {
      // 主雨幕：柔和粉噪经过双段低通 + 高通，避免刺耳嘶声
      const bed = loopNoise('pink', 0.96)
      const hp = ctx.createBiquadFilter()
      hp.type = 'highpass'
      hp.frequency.value = 260
      const lp = ctx.createBiquadFilter()
      lp.type = 'lowpass'
      lp.frequency.value = 2200
      const bedGain = ctx.createGain()
      bedGain.gain.value = 0.72
      bed.connect(hp).connect(lp).connect(bedGain).connect(outGain)
      bed.start()

      // 远处低沉雨帘
      const low = loopNoise('brown', 0.85)
      const lowLp = ctx.createBiquadFilter()
      lowLp.type = 'lowpass'
      lowLp.frequency.value = 460
      const lowGain = ctx.createGain()
      lowGain.gain.value = 0.25
      low.connect(lowLp).connect(lowGain).connect(outGain)
      low.start()

      // 偶尔轻落窗棂的小雨滴
      const dropTimer = window.setInterval(() => {
        if (!this.ctx || this.volumes.rain <= 0.01) return
        const now = this.ctx.currentTime
        const osc = this.ctx.createOscillator()
        const g = this.ctx.createGain()
        const base = 1100 + Math.random() * 1400
        osc.type = 'sine'
        osc.frequency.setValueAtTime(base, now)
        osc.frequency.exponentialRampToValueAtTime(base * 0.52, now + 0.055)
        g.gain.setValueAtTime(0.0001, now)
        g.gain.linearRampToValueAtTime(0.016 * (0.4 + Math.random() * 0.6), now + 0.005)
        g.gain.exponentialRampToValueAtTime(0.0001, now + 0.065)
        osc.connect(g).connect(outGain)
        osc.start(now)
        osc.stop(now + 0.07)
      }, 420)
      timers.push(dropTimer)
    } else if (id === 'cafe') {
      // 咖啡馆人群低语：暖中频带通粉噪 + 缓慢呼吸起伏
      const bed = loopNoise('pink', 0.92)
      const bp = ctx.createBiquadFilter()
      bp.type = 'bandpass'
      bp.frequency.value = 520
      bp.Q.value = 0.75
      const bedGain = ctx.createGain()
      bedGain.gain.value = 0.62

      const lfo = ctx.createOscillator()
      lfo.type = 'sine'
      lfo.frequency.value = 0.14
      const lfoGain = ctx.createGain()
      lfoGain.gain.value = 140
      lfo.connect(lfoGain).connect(bp.frequency)
      lfo.start()
      sources.push(lfo)

      const lfoAmp = ctx.createOscillator()
      lfoAmp.type = 'sine'
      lfoAmp.frequency.value = 0.09
      const lfoAmpGain = ctx.createGain()
      lfoAmpGain.gain.value = 0.14
      lfoAmp.connect(lfoAmpGain).connect(bedGain.gain)
      lfoAmp.start()
      sources.push(lfoAmp)

      bed.connect(bp).connect(bedGain).connect(outGain)
      bed.start()

      // 空气底暖层
      const air = loopNoise('brown', 0.8)
      const airLp = ctx.createBiquadFilter()
      airLp.type = 'lowpass'
      airLp.frequency.value = 260
      const airGain = ctx.createGain()
      airGain.gain.value = 0.28
      air.connect(airLp).connect(airGain).connect(outGain)
      air.start()

      // 轻柔杯碟碰响
      const clinkTimer = window.setInterval(() => {
        if (!this.ctx || this.volumes.cafe <= 0.01 || Math.random() > 0.34) return
        const now = this.ctx.currentTime
        const osc = this.ctx.createOscillator()
        const g = this.ctx.createGain()
        osc.type = 'triangle'
        const f = 1950 + Math.random() * 900
        osc.frequency.setValueAtTime(f, now)
        g.gain.setValueAtTime(0.0001, now)
        g.gain.linearRampToValueAtTime(0.014, now + 0.004)
        g.gain.exponentialRampToValueAtTime(0.0001, now + 0.22)
        osc.connect(g).connect(outGain)
        osc.start(now)
        osc.stop(now + 0.24)
      }, 2400)
      timers.push(clinkTimer)
    } else if (id === 'fire') {
      // 壁炉暖鸣：深沉棕噪低通
      const rumble = loopNoise('brown', 0.72)
      const lp = ctx.createBiquadFilter()
      lp.type = 'lowpass'
      lp.frequency.value = 300
      const rGain = ctx.createGain()
      rGain.gain.value = 0.7
      rumble.connect(lp).connect(rGain).connect(outGain)
      rumble.start()

      // 温柔柴火噼啪
      const crackleTimer = window.setInterval(() => {
        if (!this.ctx || this.volumes.fire <= 0.01 || Math.random() > 0.48) return
        const now = this.ctx.currentTime
        const burstLen = Math.floor(this.ctx.sampleRate * (0.015 + Math.random() * 0.03))
        const buf = this.ctx.createBuffer(1, burstLen, this.ctx.sampleRate)
        const d = buf.getChannelData(0)
        for (let i = 0; i < burstLen; i++) {
          d[i] = (Math.random() * 2 - 1) * Math.exp(-i / (burstLen * 0.22))
        }
        const src = this.ctx.createBufferSource()
        src.buffer = buf
        const bp = this.ctx.createBiquadFilter()
        bp.type = 'bandpass'
        bp.frequency.value = 1400 + Math.random() * 2400
        bp.Q.value = 2.0
        const g = this.ctx.createGain()
        g.gain.value = 0.06 + Math.random() * 0.1
        src.connect(bp).connect(g).connect(outGain)
        src.start(now)
      }, 170)
      timers.push(crackleTimer)
    } else if (id === 'night') {
      // 深夜晚风底
      const breeze = loopNoise('pink', 0.78)
      const bp = ctx.createBiquadFilter()
      bp.type = 'bandpass'
      bp.frequency.value = 360
      bp.Q.value = 0.9
      const bGain = ctx.createGain()
      bGain.gain.value = 0.28
      breeze.connect(bp).connect(bGain).connect(outGain)
      breeze.start()

      // 远处柔和小蝉鸣/虫吟（极轻，不尖锐）
      const chirp = ctx.createOscillator()
      chirp.type = 'sine'
      chirp.frequency.value = 3150
      const chirpFilter = ctx.createBiquadFilter()
      chirpFilter.type = 'lowpass'
      chirpFilter.frequency.value = 3600
      const chirpGain = ctx.createGain()
      chirpGain.gain.value = 0.014

      const mod = ctx.createOscillator()
      mod.type = 'sine'
      mod.frequency.value = 3.2
      const modGain = ctx.createGain()
      modGain.gain.value = 0.011
      mod.connect(modGain).connect(chirpGain.gain)
      mod.start()
      sources.push(mod)

      chirp.connect(chirpFilter).connect(chirpGain).connect(outGain)
      chirp.start()
      sources.push(chirp)

      // 缓慢呼吸起伏
      const slow = ctx.createOscillator()
      slow.type = 'sine'
      slow.frequency.value = 0.18
      const slowGain = ctx.createGain()
      slowGain.gain.value = 180
      slow.connect(slowGain).connect(chirp.frequency)
      slow.start()
      sources.push(slow)
    } else if (id === 'pages') {
      // 安静自习室微弱空气感
      const room = loopNoise('brown', 0.9)
      const lp = ctx.createBiquadFilter()
      lp.type = 'lowpass'
      lp.frequency.value = 190
      const rGain = ctx.createGain()
      rGain.gain.value = 0.26
      room.connect(lp).connect(rGain).connect(outGain)
      room.start()

      // 周期性纸页轻轻翻动声
      const flipTimer = window.setInterval(() => {
        if (!this.ctx || this.volumes.pages <= 0.01 || Math.random() > 0.55) return
        const now = this.ctx.currentTime
        const dur = 0.22 + Math.random() * 0.2
        const bufLen = Math.floor(this.ctx.sampleRate * dur)
        const buf = this.ctx.createBuffer(1, bufLen, this.ctx.sampleRate)
        const d = buf.getChannelData(0)
        for (let i = 0; i < bufLen; i++) {
          const t = i / bufLen
          const env = Math.sin(t * Math.PI) ** 1.6
          d[i] = (Math.random() * 2 - 1) * env
        }
        const src = this.ctx.createBufferSource()
        src.buffer = buf
        const bp = this.ctx.createBiquadFilter()
        bp.type = 'bandpass'
        bp.frequency.setValueAtTime(1600, now)
        bp.frequency.exponentialRampToValueAtTime(3200, now + dur * 0.6)
        bp.frequency.exponentialRampToValueAtTime(1400, now + dur)
        bp.Q.value = 1.6
        const g = this.ctx.createGain()
        g.gain.value = 0.14 + Math.random() * 0.08
        src.connect(bp).connect(g).connect(outGain)
        src.start(now)
      }, 2600)
      timers.push(flipTimer)
    }

    return {
      gain: outGain,
      cleanup: () => {
        timers.forEach((t) => window.clearInterval(t))
        sources.forEach((s) => {
          try { s.stop() } catch { /* ignore */ }
        })
        outGain.disconnect()
      }
    }
  }

  setVolume(id: AmbientChannelId, rawVal: number) {
    const val = Math.max(0, Math.min(1, rawVal))
    this.volumes[id] = val
    if (val > 0.005) {
      let node = this.channels.get(id)
      if (!node) {
        node = this.createChannel(id) ?? undefined
        if (node) this.channels.set(id, node)
      }
      if (node && this.ctx) {
        node.gain.gain.setTargetAtTime(val * 0.65, this.ctx.currentTime, 0.08)
      }
    } else {
      const node = this.channels.get(id)
      if (node && this.ctx) {
        node.gain.gain.setTargetAtTime(0, this.ctx.currentTime, 0.08)
      }
    }
  }

  setMuted(muted: boolean) {
    this.muted = muted
    if (this.masterGain && this.ctx) {
      this.masterGain.gain.setTargetAtTime(muted ? 0 : 0.85, this.ctx.currentTime, 0.06)
    }
  }

  applyPreset(vols: Partial<Record<AmbientChannelId, number>>) {
    for (const ch of AMBIENT_CHANNELS) {
      this.setVolume(ch.id, vols[ch.id] ?? 0)
    }
  }

  stopAll() {
    for (const ch of AMBIENT_CHANNELS) {
      this.setVolume(ch.id, 0)
    }
  }

  getVolumes(): Record<AmbientChannelId, number> {
    return { ...this.volumes }
  }

  hasActive(): boolean {
    return AMBIENT_CHANNELS.some((ch) => this.volumes[ch.id] > 0.01)
  }

  /**
   * 番茄钟结束时的温柔五声音阶风铃提示
   */
  playWindChime() {
    const ctx = this.ensureContext()
    if (!ctx) return
    const notes = [523.25, 659.25, 783.99, 987.77, 1174.66] // C5 E5 G5 B5 D6
    const base = ctx.currentTime + 0.03
    notes.forEach((freq, idx) => {
      const t = base + idx * 0.14
      const osc = ctx.createOscillator()
      const over = ctx.createOscillator()
      const g = ctx.createGain()
      osc.type = 'sine'
      osc.frequency.setValueAtTime(freq, t)
      over.type = 'sine'
      over.frequency.setValueAtTime(freq * 2, t)
      const overG = ctx.createGain()
      overG.gain.value = 0.18
      g.gain.setValueAtTime(0.0001, t)
      g.gain.linearRampToValueAtTime(0.11, t + 0.018)
      g.gain.exponentialRampToValueAtTime(0.0001, t + 1.5)
      osc.connect(g)
      over.connect(overG).connect(g)
      g.connect(ctx.destination)
      osc.start(t)
      over.start(t)
      osc.stop(t + 1.55)
      over.stop(t + 1.55)
    })
  }

  destroy() {
    this.channels.forEach((c) => c.cleanup())
    this.channels.clear()
    if (this.ctx) {
      this.ctx.close().catch(() => {})
      this.ctx = null
    }
  }
}

export const ambientEngine = new AmbientAudioEngine()
