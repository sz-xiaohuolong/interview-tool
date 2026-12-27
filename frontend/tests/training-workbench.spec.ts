import { test, expect, type APIRequestContext } from '@playwright/test'
import { mkdir } from 'node:fs/promises'
import { resolve } from 'node:path'
async function post(api: APIRequestContext, path: string, data: unknown) {
  const r = await api.post(`/api${path}`, { data }); expect(r.ok(), await r.text()).toBeTruthy(); return r.json()
}
async function fixture(api: APIRequestContext, answerFollowUp = false) {
  let s = await post(api, '/interviews', {
    requestId: crypto.randomUUID(), sessionType: 'QUICK', role: 'Java 后端工程师', level: 'JUNIOR', plannedQuestionCount: 3,
  })
  const waitFor = async (status: string) => {
    await expect.poll(async () => {
      s = await (await api.get(`/api/interviews/${s.id}`)).json()
      return s.status
    }).toBe(status)
  }
  await waitFor('IN_PROGRESS')
  const mainQ = s.messages.find((m: any) => m.role === 'ASSISTANT')
  s = await post(api, `/interviews/${s.id}/answers`, {
    requestId: crypto.randomUUID(), expectedRevision: s.revision,
    expectedQuestionId: mainQ.questionId, content: '合成回答：用事务与唯一约束处理幂等，失败回滚。',
  })
  await waitFor('IN_PROGRESS')
  let followQ: any = null
  if (answerFollowUp) {
    followQ = [...s.messages].reverse().find((m: any) => m.role === 'ASSISTANT')
    s = await post(api, `/interviews/${s.id}/answers`, {
      requestId: crypto.randomUUID(), expectedRevision: s.revision,
      expectedQuestionId: followQ.questionId, content: '合成追问回答：记录请求状态，失败补偿并核对最终结果。',
    })
    await waitFor('IN_PROGRESS')
  }
  await post(api, `/interviews/${s.id}/finish`, { requestId: crypto.randomUUID(), expectedRevision: s.revision })
  await waitFor('REPORT_READY')
  const practiceCase = await post(api, '/training/practice-cases', {
    requestId: crypto.randomUUID(), sourceKind: 'SESSION', sourceSessionKind: 'V3',
    sourceId: s.id, messageId: mainQ.id,
  })
  return { s, report: s.report, mainQ, followQ, practiceCase }
}
test('合并工作台：选题保留草稿、取消及确认删除、旧链接与原报告保护', async ({ page, request }) => {
  const errors: string[] = []; page.on('pageerror', e => errors.push(e.message))
  const a = await fixture(request), b = await fixture(request)
  await page.goto(`/practice/${a.practiceCase.id}`)
  await expect(page.locator('nav[aria-label="持续训练"] a')).toHaveText(['错题重练', '项目经历'])
  await expect(page.getByLabel('我的新回答', { exact: true })).toBeEditable()
  const casePath = new URL(page.url()).pathname
  await page.getByLabel('我的新回答', { exact: true }).fill('切题后应保留的合成草稿：先检查幂等键。')
  await page.locator(`[data-workbench-open="case:${b.practiceCase.id}"]`).click()
  await page.locator(`[data-workbench-open="case:${a.practiceCase.id}"]`).click()
  await expect(page.getByLabel('我的新回答', { exact: true })).toHaveValue(/切题后应保留/)
  const out = resolve('../.runtime/training-workbench-20261021'); await mkdir(out, { recursive: true })
  for (const width of [1440, 390, 320]) {
    await page.setViewportSize({ width, height: 1000 })
    await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
    await page.screenshot({ path: resolve(out, `workbench-answer-${width}.png`), fullPage: true })
  }
  await page.getByRole('button', { name: '返回题目列表', exact: true }).click()
  await page.screenshot({ path: resolve(out, 'workbench-list-320.png'), fullPage: true })
  page.once('dialog', d => d.dismiss())
  await page.locator(`[data-workbench-delete="case:${a.practiceCase.id}"]`).click()
  await expect(page.locator(`[data-workbench-row="case:${a.practiceCase.id}"]`)).toHaveCount(1)
  page.once('dialog', d => d.accept())
  await page.locator(`[data-workbench-delete="case:${a.practiceCase.id}"]`).click()
  await expect(page.locator(`[data-workbench-row="case:${a.practiceCase.id}"]`)).toHaveCount(0)
  expect((await request.get(`/api/training/practice-cases/${casePath.split('/').at(-1)}`)).status()).toBe(404)
  await page.goto(casePath); await expect(page.getByRole('alert')).toContainText('记录已删除')
  const latestA = await (await request.get(`/api/interviews/${a.s.id}`)).json()
  expect(latestA.report).toEqual(a.report)
  expect(latestA.messages).toEqual(a.s.messages)
  expect(errors).toEqual([])
})
test('独立原题可在列表删除，不误删其他原题且保留原报告', async ({ page, request }) => {
  const first = await fixture(request)
  const second = await fixture(request)
  await page.goto('/practice')
  await expect(page.locator(`[data-workbench-row="case:${second.practiceCase.id}"]`)).toBeVisible()
  page.once('dialog', d => d.accept())
  await page.locator(`[data-workbench-delete="case:${second.practiceCase.id}"]`).click()
  await expect(page.locator(`[data-workbench-row="case:${second.practiceCase.id}"]`)).toHaveCount(0)
  expect((await request.get(`/api/training/practice-cases/${first.practiceCase.id}`)).ok()).toBeTruthy()
  expect((await (await request.get(`/api/interviews/${first.s.id}`)).json()).report).toEqual(first.report)
})

test('手机从详情返回题目列表时恢复原来的滚动位置和筛选', async ({ page, request }) => {
  for (let i = 0; i < 6; i++) await fixture(request)
  await page.setViewportSize({ width: 390, height: 650 })
  await page.goto('/review')
  await page.getByLabel('搜索题目或来源', { exact: true }).fill('原题重练')
  const target = page.locator('[data-workbench-open]').last()
  await target.scrollIntoViewIfNeeded()
  const position = await page.evaluate(() => window.scrollY)
  expect(position).toBeGreaterThan(300)
  await target.click()
  await expect(page.locator('[data-workbench-content]')).toBeVisible()
  await page.getByRole('button', { name: '返回题目列表', exact: true }).click()
  await expect(page.getByLabel('搜索题目或来源', { exact: true })).toHaveValue('原题重练')
  await expect.poll(() => page.evaluate(() => window.scrollY)).toBeCloseTo(position, -1)
})

test('同场追问可独立创建并继续原有草稿，不重复创建', async ({ page, request }) => {
  const { s, followQ } = await fixture(request, true)
  const c = await post(request, '/training/practice-cases', {
    requestId: crypto.randomUUID(), sourceKind: 'SESSION', sourceSessionKind: 'V3',
    sourceId: s.id, messageId: followQ.id,
  })
  const attempt = await post(request, `/training/practice-cases/${c.id}/attempts`, { requestId: crypto.randomUUID(), exposureDeclaration: 'UNKNOWN', answer: '原追问草稿：核对最终结果。' })
  const writes: string[] = []
  page.on('request', req => { if (['POST', 'PUT', 'DELETE'].includes(req.method())) writes.push(new URL(req.url()).pathname) })
  await page.goto(`/practice/${c.id}?attemptId=${attempt.id}`)
  await expect(page.getByLabel('我的新回答', { exact: true })).toHaveValue('原追问草稿：核对最终结果。')
  expect(writes).toEqual([])
})


test('项目经历保留：STAR和自我介绍确认版均进入同一重练工作台', async ({ page, request }) => {
  for (const kind of ['STAR', 'INTRO']) {
    const keys = kind === 'STAR' ? ['situation', 'task', 'action', 'result', 'reflection'] : ['targetRole', 'background', 'experience', 'contribution', 'aspiration']
    const fields = Object.fromEntries(keys.map(key => [key, { text: `本人合成声明：${key}，个人实现订单幂等，不编造业绩数字。`, originType: 'USER_ASSERTION' }]))
    let story = await post(request, '/training/stories', { requestId: crypto.randomUUID(), templateKind: kind, fields })
    story = await post(request, `/training/stories/${story.id}/confirm`, { requestId: crypto.randomUUID(), expectedVersion: story.revision, storyVersion: story.currentVersion, confirmations: Object.fromEntries(keys.map(key => [key, { confirmed: true }])) })
    await page.goto(`/stories/${story.id}`)
    await expect(page.locator('button.practice-cta')).toBeVisible()
    await page.locator('button.practice-cta').click()
    await expect(page.getByLabel('我的新回答', { exact: true })).toBeEditable()
    await expect(page.locator('[data-workbench-list]')).toBeVisible()
    await page.getByLabel('我的新回答', { exact: true }).fill('合成练习：我负责订单幂等校验，用唯一约束和事务保证一致性；结果缺少量化数据，后续补证。')
    await page.getByRole('button', { name: '提交并对比', exact: true }).click()
    await expect(page.getByLabel('我的新回答', { exact: true })).toHaveAttribute('readonly', '')
    await expect(page.getByText('评估完成', { exact: true })).toBeVisible()
  }
})
