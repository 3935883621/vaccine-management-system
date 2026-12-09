import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { readFileSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

// 服务器配置统一在根目录 server.config.json 中维护（前端端口 / 后端代理目标）
const serverConfig = JSON.parse(
  readFileSync(resolve(dirname(fileURLToPath(import.meta.url)), '../server.config.json'), 'utf-8'),
)

// Local development only. Passwords stay in the ignored server-side runtime file.
function demoLogin() {
  const accountsPath = resolve(dirname(fileURLToPath(import.meta.url)), '../.runtime/demo-accounts.json')
  const readAccounts = () => {
    try { return JSON.parse(readFileSync(accountsPath, 'utf-8').replace(/^\uFEFF/, '')) } catch { return [] }
  }
  const labels = { SUPER_ADMIN: '超级管理员', SCHEDULER: '排班人员', PURCHASER: '采购人员', STAFF_MANAGER: '护士信息管理员', NURSE: '接种护士', RESIDENT: '居民' }
  const selectedAccounts = () => Object.keys(labels).flatMap(role => {
    const account = readAccounts().find(item => item.role === role)
    return account ? [{ ...account, label: labels[role] }] : []
  })
  return {
    name: 'local-demo-login',
    apply: 'serve',
    configureServer(server) {
      server.middlewares.use('/__demo', async (request, response) => {
        const reply = (status, body) => {
          response.statusCode = status
          response.setHeader('Content-Type', 'application/json; charset=utf-8')
          response.setHeader('Cache-Control', 'no-store')
          response.end(JSON.stringify(body))
        }
        if (request.headers.origin && request.headers.origin !== `http://${request.headers.host}`) {
          return reply(403, { code: 403, message: '仅允许本站测试登录' })
        }
        if (request.method === 'GET' && request.url === '/accounts') {
          return reply(200, { code: 200, data: selectedAccounts().map(({ username, role, label }) => ({ username, role, label })) })
        }
        if (request.method !== 'POST' || request.url !== '/login') return reply(404, { code: 404, message: '接口不存在' })
        try {
          let body = ''
          for await (const chunk of request) {
            body += chunk
            if (body.length > 2048) return reply(400, { code: 400, message: '请求过长' })
          }
          const { username } = JSON.parse(body)
          const account = selectedAccounts().find(item => item.username === username)
          if (!account) return reply(404, { code: 404, message: '测试账号不可用' })
          const result = await fetch(`http://localhost:${serverConfig.backend.port}/api/auth/login`, {
            method: 'POST', headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ username: account.username, password: account.password }),
            signal: AbortSignal.timeout(10000),
          })
          const payload = await result.json()
          if (result.ok && (payload.data?.role !== account.role || payload.data?.username !== account.username)) {
            return reply(403, { code: 403, message: '测试账号角色已变更' })
          }
          reply(result.status, payload)
        } catch { reply(503, { code: 503, message: '测试登录暂不可用，请稍后重试' }) }
      })
    },
  }
}

// https://vite.dev/config/
export default defineConfig({
  plugins: [vue(), demoLogin()],
  server: {
    port: serverConfig.frontend.port,
    proxy: {
      // 开发环境代理：前端 /api 请求转发到后端（端口取自 server.config.json）
      '/api': {
        target: `http://localhost:${serverConfig.backend.port}`,
        changeOrigin: true,
      },
    },
  },
})
