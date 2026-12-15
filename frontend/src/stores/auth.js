import { defineStore } from 'pinia'
const key = 'vaccine_simple_v1_auth'
localStorage.removeItem('vaccine_single_v13_auth')
let saved = {}
try { saved = JSON.parse(localStorage.getItem(key) || '{}') } catch { localStorage.removeItem(key) }
export const useAuthStore = defineStore('auth', {
state: () => ({ user_id: saved.user_id || null, token: saved.token || '', role: saved.role || '', username: saved.username || '', realName: saved.realName || '' }),
getters: { isLoggedIn: state => !!state.token },
actions: {
setLogin(data) { Object.assign(this, data); localStorage.setItem(key, JSON.stringify(data)) },
logout() { this.token = ''; this.role = ''; this.username = ''; this.realName = ''; localStorage.removeItem(key) },
},
})
