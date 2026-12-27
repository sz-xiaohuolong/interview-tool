import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import History from './History.vue'
import { registerInterviewRoutes } from '../../routing/interviews'

const summary = {
  id: 'same-id', role: '合成综合面试', level: 'INTERN', status: 'IN_PROGRESS', phase: 'INTERVIEW', mock: true,
  createdAt: '2026-10-18T06:00:00Z', updatedAt: '2026-10-18T06:00:00Z',
}
const legacy = { ...summary, role: '合成旧面试', mode: 'PROJECT', messages: [] }
let wrapper: VueWrapper | undefined
let dispose: (() => void) | undefined
const respond = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status })

async function render() {
  const router = createRouter({ history: createMemoryHistory(), routes: [
    { path: '/history', component: History },
    { path: '/sessions/:id', component: { template: '<div />' } },
  ] })
  // 使用真实注册函数，防止测试自行拼出“已启用 综合面试”路由而漏测运行入口的变化。
  dispose = registerInterviewRoutes(router)
  await router.push('/history')
  await router.isReady()
  wrapper = mount(History, { global: { plugins: [router] } })
  await flushPromises()
  await wrapper.findAll('.tab').find(tab => tab.text() === '待继续')!.trigger('click')
}
afterEach(() => { wrapper?.unmount(); dispose?.(); vi.unstubAllGlobals() })

describe('真实 综合面试 路由下的共用历史入口', () => {
  it('只有 综合面试 记录时也能继续，不能依赖旧列表非空', async () => {
    const fetcher = vi.fn(async (url: string) => {
      if (url === '/api/sessions') return respond([])
      if (url === '/api/interviews') return respond([summary])
      throw new Error(`出现未约定的接口：${url}`)
    })
    vi.stubGlobal('fetch', fetcher)
    await render()
    expect(wrapper!.get('a[href="/interviews/same-id"]').text()).toContain('合成综合面试')
    expect(fetcher.mock.calls.map(([url]) => url).sort()).toEqual(['/api/interviews', '/api/sessions'])
  })

  it('旧接口成功不能掩盖 综合面试 加载失败，也不能把旧记录路由到 综合面试', async () => {
    const fetcher = vi.fn(async (url: string) => {
      if (url === '/api/sessions') return respond([legacy])
      if (url === '/api/interviews') return respond({ message: '综合面试接口暂不可用' }, 503)
      throw new Error(`出现未约定的接口：${url}`)
    })
    vi.stubGlobal('fetch', fetcher)
    await render()
    expect(wrapper!.get('[role="alert"]').text()).toContain('综合面试接口暂不可用')
    expect(wrapper!.get('a[href="/reports/same-id"]').text()).toContain('合成旧面试')
    expect(wrapper!.find('a[href="/sessions/same-id"]').exists()).toBe(false)
    expect(wrapper!.find('a[href="/interviews/same-id"]').exists()).toBe(false)
    expect(fetcher).toHaveBeenCalledTimes(2)
  })
})

 it('新快速记录显示业务类型和已知回答次数，继续仍走现代工作台', async () => {
  vi.stubGlobal('fetch', async (url: string) => {
    if (url === '/api/sessions') return respond([])
    if (url === '/api/interviews') return respond([{ ...summary, sessionType: 'QUICK', answerCount: 4 }])
    throw new Error(`出现未约定的接口：${url}`)
  })
  await render()
  const entry = wrapper!.get('a[href="/interviews/same-id"]')
  expect(entry.text()).toContain('快速练习')
  expect(entry.text()).toContain('已回答 4 次')
})

it.each([
  ['PROJECT', '项目深挖'],
  ['SINGLE', '押题单题'],
])('新 %s 记录显示对应业务标签并走现代工作台', async (sessionType, label) => {
  vi.stubGlobal('fetch', async (url: string) => {
    if (url === '/api/sessions') return respond([])
    if (url === '/api/interviews') return respond([{ ...summary, sessionType, answerCount: 2 }])
    throw new Error(`出现未约定的接口：${url}`)
  })
  await render()
  const entry = wrapper!.get('a[href="/interviews/same-id"]')
  expect(entry.text()).toContain(label)
})
