import { defineStore } from 'pinia'

// Keep business wall time in a UTC-shaped value, independent of the browser's time zone.
function civilNow() {
  const parts = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23' }).formatToParts(new Date())
  const p = Object.fromEntries(parts.map(part => [part.type, part.value]))
  return `${p.year}-${p.month}-${p.day}T${p.hour}:${p.minute}:${p.second}`
}
export function businessMillis(value) {
  if (!value) return NaN
  const text = String(value).replace(' ', 'T')
  if (/(Z|[+-]\d{2}:\d{2})$/.test(text)) {
    const parts = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23' }).formatToParts(new Date(text))
    const p = Object.fromEntries(parts.map(part => [part.type, part.value]))
    return Date.parse(`${p.year}-${p.month}-${p.day}T${p.hour}:${p.minute}:${p.second}Z`)
  }
  return Date.parse(text.slice(0, 19) + 'Z')
}
let pending, ticker, poller
export const useDemoClockStore = defineStore('demo-clock', {
  state: () => ({ enabled: true, mode: 'REAL', business_time: civilNow(), real_time: '', revision: -1, instance_id: '', received: performance.now(), tick: 0, ready: false, syncError: false, expiry_pending: 0, expiry_warning: '' }),
  getters: {
    nowMillis: state => { void state.tick; return businessMillis(state.business_time) + (state.mode === 'FROZEN' ? 0 : performance.now() - state.received) },
    nowText() { return new Date(this.nowMillis).toISOString().slice(0, 19) },
    realNowText: state => { void state.tick; return state.real_time ? new Date(businessMillis(state.real_time) + performance.now() - state.received).toISOString().slice(0, 19) : '' },
    today() { return this.nowText.slice(0, 10) },
    isDemo: state => state.mode !== 'REAL',
  },
  actions: {
    apply(data) {
      if (this.ready && data.instance_id === this.instance_id && data.revision < this.revision) return
      Object.assign(this, data, { received: performance.now(), ready: true, syncError: false })
    },
    async sync() {
      if (pending) return pending
      pending = (async () => {
        try {
          const response = await fetch('/api/demo-clock', { cache: 'no-store' })
          const body = await response.json()
          if (!response.ok || body.code !== 200) throw new Error('Clock unavailable')
          this.apply(body.data)
        } catch { this.syncError = true }
        finally { pending = null }
      })()
      return pending
    },
    start() {
      if (ticker) return
      this.sync()
      ticker = setInterval(() => { this.tick++ }, 500)
      poller = setInterval(() => this.sync(), 2000)
    },
    stop() { clearInterval(ticker); clearInterval(poller); ticker = poller = null },
  },
})
