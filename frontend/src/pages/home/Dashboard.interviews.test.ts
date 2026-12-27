import { afterEach, expect, it, vi } from 'vitest'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import Dashboard from './Dashboard.vue'

let wrapper: VueWrapper | undefined
const respond = (value: unknown, status = 200) => new Response(JSON.stringify(value), { status })
const current = { id: 'same-id', sessionType: 'QUICK', status: 'REPORT_READY', role: '新快速记录', level: 'JUNIOR', phase: '', mock: false, answerCount: 5, createdAt: '2026-10-19T02:00:00Z', updatedAt: '2026-10-19T02:00:00Z' }
const legacy = { id: 'same-id', mode: 'PROJECT', role: '旧项目记录', status: 'COMPLETED', mock: false, createdAt: '2026-10-19T01:00:00Z', messages: [{ role: 'USER', content: '回答一' }, { role: 'USER', content: '回答二' }] }
const jobAppsPath = '/api/job-applications?company=&status=INTERVIEW&archived=false&sort=interviewAt&direction=asc'

async function show(old: unknown[] = [], modern: unknown[] = [current], failModern = false, apps: unknown[] = []) {
  const fetcher = vi.fn(async (url: string) => {
    if (url === '/api/sessions') return respond(old)
    if (url === '/api/interviews') return failModern ? respond({ message: '新面试列表不可用' }, 503) : respond(modern)
    if (url === '/api/materials') return respond([])
    if (url === '/api/health') return respond({ provider: 'openai', configured: true })
    if (url === jobAppsPath) return respond(apps)
    throw new Error(`出现未约定接口：${url}`)
  })
  vi.stubGlobal('fetch', fetcher)
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', component: Dashboard },
      ...['/configure/quick', '/configure/project', '/configure/resume', '/interviews', '/interviews/:id', '/sessions/:id', '/reports/:id', '/history', '/materials', '/job-applications']
        .map(path => ({ path, component: { template: '<div />' } })),
    ],
  })
  await router.push('/')
  await router.isReady()
  wrapper = mount(Dashboard, { global: { plugins: [router] } })
  await flushPromises()
  return { router, fetcher }
}

afterEach(() => { wrapper?.unmount(); vi.unstubAllGlobals() })

it('只有新快速记录也显示最近练习、完成数与真实回答次数', async () => {
  const { router, fetcher } = await show()
  expect(wrapper!.get('a[href="/interviews/same-id"]').text()).toContain('快速练习')
  expect(wrapper!.findAll('.stat-value').map(item => item.text().replace(/\s/g, ''))).toEqual(['1场', '5次', '0份'])
  expect(wrapper!.find('a[href="/interviews"]').exists()).toBe(true)
  await wrapper!.get('a[href="/interviews/same-id"]').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.path).toBe('/interviews/same-id')
  expect(fetcher.mock.calls.map(([url]) => url).sort()).toEqual(['/api/health', '/api/interviews', jobAppsPath, '/api/materials', '/api/sessions'].sort())
})

it('新旧同 ID 分别继续，统计合并回答且按真实时间排序', async () => {
  await show([legacy])
  const rows = wrapper!.findAll('.list-row')
  expect(rows.slice(0, 2).map(row => row.get('h3').text())).toEqual(['新快速记录', '旧项目记录'])
  expect(wrapper!.get('a[href="/reports/same-id"]').text()).toContain('旧项目记录')
  expect(wrapper!.findAll('.stat-value').map(item => item.text().replace(/\s/g, ''))).toEqual(['2场', '7次', '0份'])
})

it('新列表失败仍保留旧记录且明确展示统计不完整', async () => {
  await show([legacy], [], true)
  expect(wrapper!.get('a[href="/reports/same-id"]').text()).toContain('旧项目记录')
  expect(wrapper!.get('[role=alert]').text()).toContain('新面试列表不可用')
  expect(wrapper!.text()).toContain('统计不完整')
  expect(wrapper!.find('a[href="/interviews/same-id"]').exists()).toBe(false)
})

it('旧摘要没有回答次数时标注缺口，不能当作零次', async () => {
  const { answerCount: _count, ...withoutCount } = current
  await show([], [withoutCount])
  expect(wrapper!.text()).toContain('1 场记录未提供回答次数')
  expect(wrapper!.findAll('.stat-value')[1]!.text()).toContain('未提供')
})

it('存在真实待面试安排时展示公司、岗位与真实面试时间', async () => {
  const interviewAt = new Date(Date.now() + 36 * 60 * 60 * 1000).toISOString()
  await show([], [current], false, [{
    id: 'job-1',
    company: '拾光科技',
    position: '后端研发工程师',
    location: '北京',
    platform: '官网',
    url: '',
    jd: '',
    jobType: 'FULL_TIME',
    status: 'INTERVIEW',
    appliedDate: null,
    nextActionDate: null,
    interviewAt,
    interviewNote: '',
    notes: '',
    archived: false,
    createdAt: '2026-10-19T00:00:00Z',
    updatedAt: '2026-10-19T00:00:00Z',
  }])
  expect(wrapper!.get('h1').text()).toContain('拾光科技')
  expect(wrapper!.get('h1').text()).toContain('后端研发工程师')
  expect(wrapper!.get('.going').text()).toContain('拾光科技')
  expect(wrapper!.get('.going').text()).toContain('后端研发工程师')
  expect(wrapper!.get('.going').text()).toContain('距离面试还有')
  expect(wrapper!.find('a[href="/job-applications"]').exists()).toBe(true)
})

it('首页最近记录正确显示项目深挖与押题单题标签', async () => {
  await show([], [
    { ...current, id: 'proj-1', sessionType: 'PROJECT', role: '订单项目深挖', createdAt: '2026-10-19T03:00:00Z' },
    { ...current, id: 'single-1', sessionType: 'SINGLE', role: '幂等单题模拟', createdAt: '2026-10-19T02:00:00Z' },
  ])
  expect(wrapper!.get('a[href="/interviews/proj-1"]').text()).toContain('项目深挖')
  expect(wrapper!.get('a[href="/interviews/single-1"]').text()).toContain('押题单题')
})
