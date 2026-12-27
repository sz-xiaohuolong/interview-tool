import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, expect, it, vi } from 'vitest'
import StoryPage from './Stories.vue'
import PracticePage from './Practice.vue'
async function show(component: any, path: string) {
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/practice/:id', component }, { path: '/:pathMatch(.*)*', component }] })
  await router.push(path); await router.isReady()
  const wrapper = mount(component, { global: { plugins: [router] } }); await flushPromises(); return wrapper
}
afterEach(() => { vi.unstubAllGlobals(); sessionStorage.clear() })
it('故事保存前清楚说明个人贡献与待补事实，不自动补造成果', async () => {
  vi.stubGlobal('fetch', async () => new Response(JSON.stringify({ items: [], nextCursor: null })))
  const wrapper = await show(StoryPage, '/stories')
  expect(wrapper.text()).toContain('个人行动')
  expect(wrapper.text()).toContain('待补充')
  expect(wrapper.findAll('textarea').every(t => !(t.element as HTMLTextAreaElement).value)).toBe(true)
})
it('同题页查询成功操作后刷新当前回答的评估详情', async () => {
  let ready = false
  const attempt = () => ({ id: 'a', ordinal: 1, revision: ready ? 3 : 2, status: ready ? 'READY' : 'FAILED', answerText: '已封存原文', effectiveExposure: 'UNKNOWN', evaluation: { id: 'g', status: ready ? 'READY' : 'FAILED', operationId: 'op', result: { checks: [], suggestions: ready ? ['恢复后可见建议'] : [] } } })
  vi.stubGlobal('fetch', async (url: string) => {
    let response: unknown = { items: [], nextCursor: null }
    if (url === '/api/training/practice-cases/c') response = { id: 'c', sourceKind: 'STORY', question: '合成问题', priorDialogue: [], context: '', caseVersion: 1, analysisExposure: 'UNKNOWN' }
    if (url.includes('/attempts?')) response = { items: [attempt()], nextCursor: null }
    if (url === '/api/training/practice-attempts/a') response = attempt()
    if (url === '/api/training/operations/op') { ready = true; response = { id: 'op', state: 'SUCCEEDED', generation: 1 } }
    return new Response(JSON.stringify(response))
  })
  const wrapper = await show(PracticePage, '/practice/c')
  await wrapper.findAll('button').find(b => b.text() === '查看本次操作')!.trigger('click'); await flushPromises()
  expect(wrapper.text()).toContain('恢复后可见建议')
})
