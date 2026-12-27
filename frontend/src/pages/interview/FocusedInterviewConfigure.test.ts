import { afterEach, it, expect, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import Configure from './FocusedInterviewConfigure.vue'

afterEach(() => vi.unstubAllGlobals())

it('项目深挖调用新引擎 PROJECT 接口并保留岗位、职级、题量与薄弱点', async () => {
  const fetcher = vi.fn().mockImplementation(async (path: string, options?: RequestInit) => {
    if (path === '/api/materials') return new Response(JSON.stringify([{ id: 'p1', name: '订单系统', kind: 'PROJECT', documents: [] }]))
    if (path === '/api/interviews' && options?.method === 'POST') return new Response(JSON.stringify({ id: 'project-created' }))
    throw new Error(`出现未约定请求：${options?.method || 'GET'} ${path}`)
  })
  vi.stubGlobal('fetch', fetcher)
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/configure/:mode', component: Configure }, { path: '/interviews/:id', component: { template: '<div />' } }, { path: '/interviews', component: { template: '<div />' } }] })
  await router.push({ path: '/configure/project', query: { role: 'Java 后端工程师', level: 'SENIOR', focus: '事务隔离' } }); await router.isReady()
  const wrapper = mount(Configure, { global: { plugins: [router] } }); await flushPromises()
  expect((wrapper.get('#role-select').element as HTMLSelectElement).value).toBe('Java 后端工程师')
  expect((wrapper.get('#level').element as HTMLSelectElement).value).toBe('SENIOR')
  expect((wrapper.get('#material-select').element as HTMLSelectElement).value).toBe('p1')
  const countBtn = wrapper.findAll('.segment').find(btn => btn.text().trim() === '8 题')!
  await countBtn.trigger('click')
  await wrapper.get('form').trigger('submit'); await flushPromises()
  const submitted = fetcher.mock.calls.find(([path, options]) => path === '/api/interviews' && options?.method === 'POST')
  expect(JSON.parse(submitted![1].body)).toMatchObject({
    sessionType: 'PROJECT',
    role: 'Java 后端工程师',
    level: 'SENIOR',
    projectId: 'p1',
    plannedQuestionCount: 8,
    jd: '重点补强方向：事务隔离',
  })
  expect(JSON.parse(submitted![1].body).requestId).toBeTruthy()
  expect(router.currentRoute.value.path).toBe('/interviews/project-created')
  wrapper.unmount()
})

it('简历押题保留预测结果，单题模拟走 SINGLE 新引擎并支持带简历跳转综合面试', async () => {
  const prediction = {
    id: 'pred-1',
    role: 'Java 后端工程师',
    mock: true,
    risks: ['幂等边界：需要说明并发冲突处理'],
    questions: [
      { id: 'q-1', question: '订单支付回调如何做幂等？', priority: '高', knowledgePoint: '分布式事务', evidence: '负责支付回调链路', answerOutline: '唯一键 + 状态机', followUps: ['回调乱序怎么办？'] },
    ],
  }
  const fetcher = vi.fn().mockImplementation(async (path: string, options?: RequestInit) => {
    if (path === '/api/materials') return new Response(JSON.stringify([{ id: 'r1', name: '后端简历', kind: 'RESUME', documents: [] }]))
    if (path === '/api/predictions?resumeId=r1') return new Response(JSON.stringify([prediction]))
    if (path === '/api/interviews' && options?.method === 'POST') return new Response(JSON.stringify({ id: 'single-created' }))
    throw new Error(`出现未约定请求：${options?.method || 'GET'} ${path}`)
  })
  vi.stubGlobal('fetch', fetcher)
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/configure/:mode', component: Configure }, { path: '/interviews/:id', component: { template: '<div />' } }, { path: '/interviews', component: { template: '<div />' } }] })
  await router.push({ path: '/configure/resume', query: { role: 'Java 后端工程师', level: 'JUNIOR' } }); await router.isReady()
  const wrapper = mount(Configure, { global: { plugins: [router] } }); await flushPromises()
  expect(wrapper.text()).toContain('订单支付回调如何做幂等？')
  const comprehensiveHref = wrapper.get('[data-action="start-comprehensive"]').attributes('href')
  expect(comprehensiveHref).toContain('/interviews?')
  expect(comprehensiveHref).toContain('resumeId=r1')
  expect(comprehensiveHref).toContain('level=JUNIOR')
  await wrapper.get('[data-start-single="q-1"]').trigger('click'); await flushPromises()
  const submitted = fetcher.mock.calls.find(([path, options]) => path === '/api/interviews' && options?.method === 'POST')
  expect(JSON.parse(submitted![1].body)).toMatchObject({
    sessionType: 'SINGLE',
    role: 'Java 后端工程师',
    level: 'JUNIOR',
    predictionId: 'pred-1',
    questionId: 'q-1',
  })
  expect(JSON.parse(submitted![1].body).requestId).toBeTruthy()
  expect(router.currentRoute.value.path).toBe('/interviews/single-created')
  wrapper.unmount()
})
