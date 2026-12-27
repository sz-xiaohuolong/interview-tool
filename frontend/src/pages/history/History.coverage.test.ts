import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import History from './History.vue'
import { registerInterviewRoutes } from '../../routing/interviews'
import type { AgentCoverageSummary } from '../../models/interview'

const respond = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status })

const sampleCoverage: AgentCoverageSummary = {
  level: 'ALL',
  totalPoints: 60,
  practicedPoints: 2,
  answeredPoints: 1,
  sessionCount: 1,
  seedCatalog: {
    total: 96,
    mappedPoints: 37,
    sources: [
      { name: 'JavaBetter', count: 60 },
      { name: '面试鸭', count: 36 },
    ],
  },
  themes: [
    {
      id: 'AGENT_ARCHITECTURE',
      label: 'Agent 架构与任务编排',
      totalPoints: 10,
      practicedPoints: 1,
      answeredPoints: 1,
      seedCount: 24,
      lastAskedAt: '2026-12-27T10:00:00Z',
      points: [
        {
          id: 'workflow-autonomy-boundary',
          title: '固定工作流与自主决策的边界',
          status: 'ANSWERED',
          askedCount: 1,
          answeredCount: 1,
          seedCount: 7,
          usedSeedCount: 1,
          lastAskedAt: '2026-12-27T10:00:00Z',
          lastSessionId: 'agent-session-1',
        },
        {
          id: 'dependency-aware-parallelism',
          title: '任务依赖与受限并行',
          status: 'UNPRACTICED',
          askedCount: 0,
          answeredCount: 0,
          seedCount: 1,
          usedSeedCount: 0,
        },
      ],
    },
    {
      id: 'AGENT_HARNESS_TOOL',
      label: '执行框架、工具与技能',
      totalPoints: 10,
      practicedPoints: 1,
      answeredPoints: 0,
      seedCount: 18,
      lastAskedAt: '2026-12-27T10:05:00Z',
      points: [
        {
          id: 'tool-result-information-budget',
          title: '工具结果的信息密度',
          status: 'ASKED',
          askedCount: 1,
          answeredCount: 0,
          seedCount: 1,
          usedSeedCount: 1,
          lastAskedAt: '2026-12-27T10:05:00Z',
          lastSessionId: 'agent-session-1',
        },
      ],
    },
  ],
}

let wrapper: VueWrapper | undefined
let dispose: (() => void) | undefined

async function mountHistory(initialPath = '/history') {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/history', component: History },
      { path: '/configure/quick', component: { template: '<div />' } },
      { path: '/sessions/:id', component: { template: '<div />' } },
      { path: '/reports/:id', component: { template: '<div />' } },
      { path: '/history/:id/replay', component: { template: '<div />' } },
    ],
  })
  dispose = registerInterviewRoutes(router)
  await router.push(initialPath)
  await router.isReady()
  wrapper = mount(History, { global: { plugins: [router] } })
  await flushPromises()
  return router
}

afterEach(() => {
  wrapper?.unmount()
  dispose?.()
  vi.unstubAllGlobals()
})

describe('历史态势与 Agent 考点覆盖仪表盘', () => {
  it('默认视图展示历史态势仪表盘且不额外请求考点覆盖接口', async () => {
    const fetcher = vi.fn(async (url: string) => {
      if (url === '/api/sessions') return respond([])
      if (url === '/api/interviews') {
        return respond([{
          id: 'agent-session-1',
          role: '大模型应用 / Agent 开发工程师',
          sessionType: 'QUICK',
          level: 'JUNIOR',
          status: 'REPORT_READY',
          phase: 'REPORT',
          answerCount: 3,
          mock: false,
          createdAt: '2026-12-27T10:00:00Z',
          updatedAt: '2026-12-27T10:15:00Z',
        }])
      }
      throw new Error(`意外请求：${url}`)
    })
    vi.stubGlobal('fetch', fetcher)
    await mountHistory()
    expect(wrapper!.find('.history-overview').exists()).toBe(true)
    expect(wrapper!.text()).toContain('练习态势')
    expect(wrapper!.text()).toContain('近 14 天练习节奏')
    expect(fetcher.mock.calls.map(([u]) => u).sort()).toEqual(['/api/interviews', '/api/sessions'])
  })

  it('切换到 Agent 考点覆盖后按需加载覆盖数据、支持职级筛选与一键开练链接', async () => {
    const fetcher = vi.fn(async (url: string) => {
      if (url === '/api/sessions') return respond([])
      if (url === '/api/interviews') return respond([])
      if (url === '/api/interviews/agent-coverage') return respond(sampleCoverage)
      if (url === '/api/interviews/agent-coverage?level=JUNIOR') return respond({ ...sampleCoverage, level: 'JUNIOR', practicedPoints: 1 })
      throw new Error(`意外请求：${url}`)
    })
    vi.stubGlobal('fetch', fetcher)
    await mountHistory()

    await wrapper!.get('[data-history-view="coverage"]').trigger('click')
    await flushPromises()

    expect(wrapper!.text()).toContain('6 主题覆盖棱面')
    expect(wrapper!.text()).toContain('JavaBetter 60')
    expect(wrapper!.text()).toContain('面试鸭 36')
    expect(wrapper!.text()).toContain('固定工作流与自主决策的边界')
    expect(wrapper!.text()).toContain('工具结果的信息密度')

    const quickLink = wrapper!.find('a[href*="/configure/quick"][href*="topics=AGENT_ARCHITECTURE"][href*="preference=NEW_FIRST"]')
    expect(quickLink.exists()).toBe(true)
    const reviewLink = wrapper!.find('a[href*="/configure/quick"][href*="topics=AGENT_ARCHITECTURE"][href*="preference=REVIEW"]')
    expect(reviewLink.exists()).toBe(true)

    await wrapper!.findAll('.cov-seg .tab').find(btn => btn.text() === '初级')!.trigger('click')
    await flushPromises()
    expect(fetcher).toHaveBeenCalledWith('/api/interviews/agent-coverage?level=JUNIOR', expect.any(Object))
  })
})
