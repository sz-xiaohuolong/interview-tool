import { afterEach, expect, it, vi } from 'vitest'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import App from './App.vue'
import InterviewSession from './pages/interview/InterviewSession.vue'
import { request } from './api'

vi.mock('./api', async importOriginal => ({
  ...await importOriginal<typeof import('./api')>(),
  request: vi.fn(async () => ({ status: 'ok', provider: 'mock', configured: true, model: '导航测试' })),
}))

const wrappers: VueWrapper[] = []
afterEach(() => { wrappers.splice(0).forEach(wrapper => wrapper.unmount()); document.body.innerHTML = '' })

async function open(path: string, trainingEnabled = true) {
  const placeholder = defineComponent({ setup: () => () => h('div', '合成页面') })
  const paths = ['/', '/configure/:mode', '/sessions/:id', '/interviews', '/interviews/:id', '/interview-v3', '/interview-v3/:id', '/materials', '/job-search', '/job-applications', '/history', '/reports/:id', '/history/:id/replay', '/history/interviews/:id/replay',
    ...(trainingEnabled ? ['/review', '/review/:id', '/practice', '/practice/:id', '/stories', '/stories/:id'] : [])]
  const router = createRouter({ history: createMemoryHistory(), routes: paths.map(path => ({ path, component: placeholder })) })
  await router.push(path)
  await router.isReady()
  const wrapper = mount(App, { attachTo: document.body, props: { trainingEnabled }, global: { plugins: [router] } })
  wrappers.push(wrapper)
  await flushPromises()
  return { wrapper, router }
}

it('演示入口明确标记虚构内容，日常入口保持原标记', async () => {
  vi.mocked(request).mockResolvedValueOnce({ status: 'ok', provider: 'openai', configured: false, model: '演示模型', demo: true } as any)
  const demo = await open('/materials')
  expect(demo.wrapper.get('[data-demo-notice]').text()).toContain('预置内容为虚构样例')
  expect(demo.wrapper.get('.topbar-meta').text()).toContain('演示工作空间')
  const daily = await open('/materials')
  expect(daily.wrapper.find('[data-demo-notice]').exists()).toBe(false)
  expect(daily.wrapper.get('.topbar-meta').text()).toContain('本地工作空间')
})

it.each([
  ['/', '练习概览'], ['/configure/quick', '快速练习'], ['/configure/project', '综合面试'],
  ['/sessions/session-1', '综合面试'], ['/materials', '个人资料库'], ['/history', '面试历史'],
  ['/reports/session-1', '面试历史'], ['/job-applications', '求职管理'],
  ['/history/session-1/replay', '面试历史'], ['/history/interviews/session-1/replay', '面试历史'],
  ['/interviews', '综合面试'], ['/interviews/session-1', '综合面试'],
  ['/interview-v3', '综合面试'], ['/interview-v3/session-1', '综合面试'],
])('普通页面 %s 保持一级归属且不显示训练二级导航', async (path, primary) => {
  const { wrapper } = await open(path)
  expect(wrapper.find('nav[aria-label="持续训练"]').exists()).toBe(false)
  expect(wrapper.findAll('nav[aria-label="主导航"] a[aria-current="page"]').map(link => link.text())).toEqual([primary])
})

it.each([
  ['/review', '错题重练'], ['/review/item-1', '错题重练'],
  ['/practice', '错题重练'], ['/practice/case-1', '错题重练'],
  ['/stories', '项目经历'], ['/stories/story-1', '项目经历'],
])('直接打开 %s 同时标明专项模块和当前工具', async (path, tool) => {
  const { wrapper } = await open(path)
  expect(wrapper.findAll('nav[aria-label="主导航"] a[aria-current="page"]').map(link => link.text())).toEqual(['专项训练'])
  expect(wrapper.findAll('nav[aria-label="持续训练"] a[aria-current="page"]').map(link => link.text())).toEqual([tool])
  expect(wrapper.find('nav[aria-label="当前位置"]').text()).toContain(tool)
})

it('切换到历史再返回时，训练导航随路由恢复，不依赖点击记忆', async () => {
  const { wrapper, router } = await open('/review/item-1?from=report')
  await wrapper.get('nav[aria-label="主导航"] a[href="/history"]').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.path).toBe('/history')
  expect(wrapper.find('nav[aria-label="持续训练"]').exists()).toBe(false)
  await router.replace('/review/item-1?from=report')
  await flushPromises()
  expect(wrapper.get('nav[aria-label="主导航"] a[aria-current="page"]').text()).toBe('专项训练')
  expect(wrapper.get('nav[aria-label="持续训练"] a[aria-current="page"]').text()).toBe('错题重练')
})

it('复习详情的面包屑可以返回已有列表路径', async () => {
  const { wrapper, router } = await open('/review/item-1')
  const parents = wrapper.findAll('nav[aria-label="当前位置"] a')
  expect(parents.map(link => link.attributes('href'))).toContain('/review')
  await parents.at(-1)!.trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.path).toBe('/review')
})

it.each(['/REVIEW', '/review/'])('路由兼容路径 %s 保持列表归属与原 URL', async path => {
  const { wrapper, router } = await open(path)
  expect(router.currentRoute.value.path).toBe(path)
  expect(wrapper.get('nav[aria-label="主导航"] a[aria-current="page"]').text()).toBe('专项训练')
  expect(wrapper.get('nav[aria-label="持续训练"] a[aria-current="page"]').text()).toBe('错题重练')
  expect(wrapper.get('nav[aria-label="当前位置"]').text()).not.toContain('练习详情')
})

it('专项训练 关闭时保留快速与综合两项面试入口，不暴露专项入口', async () => {
  const { wrapper } = await open('/history', false)
  expect(wrapper.findAll('nav[aria-label="主导航"] a').map(link => link.text())).toEqual(['练习概览', '快速练习', '综合面试', '个人资料库', '岗位搜索', '求职管理', '面试历史'])
  expect(wrapper.find('nav[aria-label="持续训练"]').exists()).toBe(false)
})

it.each([
  ['PROJECT', '项目深挖', '面试工作台'],
  ['SINGLE', '押题单题', '单题模拟'],
])('直接恢复 %s 会话后，归属综合面试并在面包屑显示对应标签', async (sessionType, label, step) => {
  const original = vi.mocked(request).getMockImplementation()!
  vi.mocked(request).mockImplementation(async (url: string) => {
    if (url === '/interviews/typed-session') return { id: 'typed-session', sessionType, status: 'IN_PROGRESS', phase: '', revision: 1, role: 'Java 后端工程师', level: 'JUNIOR', plannedQuestionCount: sessionType === 'SINGLE' ? 1 : 5, mock: true, createdAt: '2026-10-19T00:00:00Z', messages: [{ id: 'q', questionId: 'q1', role: 'ASSISTANT', content: '请介绍你的实现方案。' }], warnings: [], sources: [], allowedActions: ['answers', 'finish'] } as any
    if (url === '/health') return { provider: 'mock', configured: true } as any
    throw new Error(`出现未约定请求：${url}`)
  })
  try {
    const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/interviews/:id', component: InterviewSession }, ...['/', '/configure/quick', '/configure/project', '/configure/resume', '/interviews', '/history', '/materials'].map(path => ({ path, component: { template: '<div />' } }))] })
    await router.push('/interviews/typed-session'); await router.isReady()
    const wrapper = mount(App, { props: { trainingEnabled: false }, global: { plugins: [router] } }); wrappers.push(wrapper)
    await flushPromises()
    expect(wrapper.get('nav[aria-label="主导航"] a[aria-current="page"]').text()).toBe('综合面试')
    expect(wrapper.get('nav[aria-label="当前位置"]').text()).toContain(label)
    expect(wrapper.get('nav[aria-label="当前位置"]').text()).toContain(step)
  } finally { vi.mocked(request).mockImplementation(original) }
})

it('直接恢复快速会话后，主导航和面包屑按实际会话类型归属', async () => {
  const original = vi.mocked(request).getMockImplementation()!
  vi.mocked(request).mockImplementation(async (url: string) => {
    if (url === '/interviews/quick-session') return { id: 'quick-session', sessionType: 'QUICK', status: 'IN_PROGRESS', phase: '', revision: 1, role: 'Java 后端工程师', level: 'JUNIOR', plannedQuestionCount: 5, mock: true, createdAt: '2026-10-19T00:00:00Z', messages: [{ id: 'q', questionId: 'q1', role: 'ASSISTANT', content: '如何验证并发写入？' }], warnings: [], sources: [], allowedActions: ['answers', 'finish'] } as any
    if (url === '/health') return { provider: 'mock', configured: true } as any
    throw new Error(`出现未约定请求：${url}`)
  })
  try {
    const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/interviews/:id', component: InterviewSession }, ...['/', '/configure/quick', '/interviews', '/history', '/materials'].map(path => ({ path, component: { template: '<div />' } }))] })
    await router.push('/interviews/quick-session'); await router.isReady()
    const wrapper = mount(App, { props: { trainingEnabled: false }, global: { plugins: [router] } }); wrappers.push(wrapper)
    await flushPromises()
    expect(wrapper.get('nav[aria-label="主导航"] a[aria-current="page"]').text()).toBe('快速练习')
    expect(wrapper.get('nav[aria-label="当前位置"]').text()).toContain('快速练习')
  } finally { vi.mocked(request).mockImplementation(original) }
})

it('专项只展示错题重练与项目经历，原题地址归属同一入口', async () => {
  const { wrapper, router } = await open('/practice/case-1')
  expect(wrapper.findAll('nav[aria-label="持续训练"] a').map(a => a.text())).toEqual(['错题重练', '项目经历'])
  expect(wrapper.get('nav[aria-label="持续训练"] a[aria-current="page"]').text()).toBe('错题重练')
  await router.push('/stories'); await flushPromises()
  expect(wrapper.findAll('nav[aria-label="持续训练"] a').map(a => a.text())).toEqual(['错题重练', '项目经历'])
  expect(wrapper.get('nav[aria-label="当前位置"]').text()).toContain('项目经历')
})

it('棱面顶栏主导航、可访问名称、模型配置入口与命令面板可用', async () => {
  const { wrapper, router } = await open('/interviews')
  expect(wrapper.find('header.top').exists()).toBe(true)
  expect(wrapper.get('nav[aria-label="主导航"] a[aria-current="page"]').text()).toBe('综合面试')
  expect(wrapper.get('a[href="/materials"]').attributes('aria-label')).toBe('个人资料库')
  expect(wrapper.get('[data-model-settings]').element.closest('header.top')).not.toBeNull()

  await wrapper.get('[data-command-palette]').trigger('click')
  await flushPromises()
  const dialog = document.querySelector('[role="dialog"][aria-label="命令面板"]')
  expect(dialog).not.toBeNull()
  expect(dialog?.textContent).toContain('打开模型配置')
  expect(dialog?.textContent).toContain('面试历史')

  const input = dialog!.querySelector('input')!
  input.value = '面试历史'
  input.dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
  input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }))
  await flushPromises()
  expect(router.currentRoute.value.path).toBe('/history')
  expect(document.querySelector('[role="dialog"][aria-label="命令面板"]')).toBeNull()
})
