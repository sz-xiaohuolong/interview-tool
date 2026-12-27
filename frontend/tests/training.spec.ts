import { test as base, expect, type APIRequestContext, type Page } from '@playwright/test'
import { mkdir } from 'node:fs/promises'
import { resolve } from 'node:path'
const test = base.extend<{ errors: string[] }>({ errors: [async ({ page }, use) => { const errors: string[] = []; page.on('pageerror', e => errors.push(e.message)); await use(errors); expect(errors).toEqual([]) }, { auto: true }] })
async function post(api: APIRequestContext, path: string, data: unknown) { const r = await api.post(`/api${path}`, { data }); expect(r.ok(), `${path}: ${await r.text()}`).toBeTruthy(); return r.json() }
async function completed(api: APIRequestContext, role = 'Java 后端工程师') {
  let s = await post(api, '/interviews', {
    requestId: crypto.randomUUID(), sessionType: 'QUICK', role, level: 'JUNIOR', plannedQuestionCount: 3,
  })
  const waitFor = async (status: string) => {
    await expect.poll(async () => {
      s = await (await api.get(`/api/interviews/${s.id}`)).json()
      return s.status
    }).toBe(status)
  }
  await waitFor('IN_PROGRESS')
  const mainQ = s.messages.find((m: any) => m.role === 'ASSISTANT')
  await post(api, `/interviews/${s.id}/answers`, {
    requestId: crypto.randomUUID(), expectedRevision: s.revision,
    expectedQuestionId: mainQ.questionId, content: '合成回答：使用事务和唯一约束保证订单幂等，失败后回滚。',
  })
  await waitFor('IN_PROGRESS')
  await post(api, `/interviews/${s.id}/finish`, {
    requestId: crypto.randomUUID(), expectedRevision: s.revision,
  })
  await waitFor('REPORT_READY')
  return { id: s.id as string, session: s, mainQ }
}
async function screenshots(page: Page, name: string) { await mkdir(resolve('../.evidence/v2/screens'), { recursive: true }); for (const width of [1440, 390, 320]) { await page.setViewportSize({ width, height: 1000 }); await expect.poll(() => page.evaluate(() => Math.max(document.documentElement.scrollWidth, document.body.scrollWidth))).toBeLessThanOrEqual(width); await page.screenshot({ path: resolve(`../.evidence/v2/screens/${name}-${width}.png`), fullPage: true, animations: 'disabled' }) } await page.setViewportSize({ width: 1440, height: 1000 }) }
test('专项训练 新引擎复盘原题重练复用同一案例，原报告与问答保持不变', async ({ page, request }) => {
  const { id: sid, session: original, mainQ } = await completed(request)
  await page.goto(`/interviews/${sid}`)
  await expect(page.locator('[data-overview]')).toBeVisible()
  await page.locator('[data-question-group] summary').first().click()
  const trigger = page.locator(`[data-practice-original="${mainQ.id}"]`)
  await expect(trigger).toBeVisible()
  await trigger.click()
  await expect(page).toHaveURL(/\/practice\//)
  const firstPracticePath = new URL(page.url()).pathname
  const firstCaseId = firstPracticePath.split('/').at(-1)!
  await expect(page.getByLabel('我的新回答', { exact: true })).toBeEditable()
  await expect(page.getByRole('group', { name: '练习状态', exact: true }).getByRole('button')).toHaveText([/全部/, /待攻坚/, /练习中/, /已攻克/])
  for (const text of ['异议说明', '技能标签', '核对练习结果与原发现', '查看确认、补证与安排历史']) await expect(page.getByText(text, { exact: true })).toHaveCount(0)
  await screenshots(page, 'review-source-version')
  // 再次从复盘入口点击原题重练，复用已有案例而不重复创建。
  await page.goto(`/interviews/${sid}`)
  await page.locator('[data-question-group] summary').first().click()
  await page.locator(`[data-practice-original="${mainQ.id}"]`).click()
  await expect(page).toHaveURL(new RegExp(`${firstPracticePath}$`))
  const savedCase = await (await request.get(`/api/training/practice-cases/${firstCaseId}`)).json()
  expect(savedCase.sourceSessionKind).toBe('V3')
  expect(savedCase.sourceId).toBe(sid)
  expect(savedCase.messageId).toBe(mainQ.id)
  const latest = await (await request.get(`/api/interviews/${sid}`)).json()
  expect(latest.messages).toEqual(original.messages)
  expect(latest.report).toEqual(original.report)
})
test('专项训练 报告入口直接重答，原位反馈与折叠原答保留原会话', async ({ page, request }) => {
  const { id: sid, session: original, mainQ } = await completed(request)
  const originalAnswer = original.messages.find((m: any) => m.role === 'USER').content
  await page.goto(`/interviews/${sid}`)
  await expect(page.locator('[data-overview]')).toBeVisible()
  await page.locator('[data-question-group] summary').first().click()
  await page.locator(`[data-practice-original="${mainQ.id}"]`).click()
  await expect(page).toHaveURL(/\/practice\//)
  await expect(page.getByLabel('我的新回答', { exact: true })).toBeEditable()
  await expect(page.getByText('上轮回答待补强', { exact: true })).toBeVisible()
  const reference = page.getByText('查看上轮原答', { exact: true }).locator('..')
  await expect(reference).not.toHaveAttribute('open', '')
  await reference.locator('summary').click()
  await expect(reference).toContainText(originalAnswer)
  await page.getByLabel('我的新回答', { exact: true }).fill('新回答：先检查幂等键，再在事务中保存订单；异常回滚。')
  await page.getByRole('button', { name: '暂存草稿' }).click()
  await expect(page.getByText('草稿已明确保存到本机服务。', { exact: true })).toBeVisible()
  await page.reload()
  await expect(page.getByLabel('我的新回答', { exact: true })).toHaveValue(/先检查幂等键/)
  await page.getByRole('button', { name: '提交并对比' }).click()
  await expect(page.getByRole('heading', { name: '这次补齐了什么' })).toBeVisible()
  await expect(page.locator('.answer-comparison')).toContainText(originalAnswer)
  await expect(page.locator('.answer-comparison')).toContainText('新回答：先检查幂等键')
  await expect(page.getByRole('link', { name: '再练一题', exact: true })).toBeVisible()
  await screenshots(page, 'practice')
  const latest = await (await request.get(`/api/interviews/${sid}`)).json()
  expect(latest.messages).toEqual(original.messages)
  expect(latest.report).toEqual(original.report)
})
test('专项训练 STAR 故事保留首版表达稿、确认版本及独立练习', async ({ page }) => {
  await page.goto('/stories'); const texts = ['合成项目：订单故障', '修复重复提交', '我实现唯一约束与事务边界', '合成测试中重复请求只保存一笔', '未知峰值容量，后续压测验证']; for (const [i, key] of ['situation', 'task', 'action', 'result', 'reflection'].entries()) await page.locator(`#story-${key}`).fill(texts[i]!); await page.locator('#story-expression').fill('我的个人行动是明确事务与幂等边界。'); await page.getByRole('button', { name: '保存草稿', exact: true }).click(); await expect(page).toHaveURL(/\/stories\//); await expect(page.locator('#story-expression')).toHaveValue('我的个人行动是明确事务与幂等边界。')
  await page.getByText('高级：展开逐字段手动确认', { exact: true }).click()
  for (const key of ['情境（Situation）', '任务（Task）', '个人行动（Action）', '结果（Result）', '复盘（Reflection）']) await page.getByLabel(`${key}：我确认事实`, { exact: true }).check(); await page.getByRole('button', { name: '保存逐字段确认', exact: true }).click(); await expect(page.locator('button.practice-cta')).toBeVisible(); await screenshots(page, 'story'); await page.locator('button.practice-cta').click(); await expect(page).toHaveURL(/\/practice\//); await page.getByLabel('我的新回答', { exact: true }).fill('合成练习：我负责订单幂等校验，使用唯一约束与事务保障一致性。'); await page.getByRole('button', { name: '提交并对比' }).click(); await expect(page.getByText('评估完成', { exact: true })).toBeVisible(); await expect(page.getByLabel('我的新回答', { exact: true })).toHaveAttribute('readonly', '')
})
test('专项训练 自我介绍保留未保存编辑、逐字段确认及独立练习', async ({ page }) => {
  await page.goto('/stories'); await page.getByRole('button', { name: '自我介绍', exact: true }).click()
  for (const key of ['targetRole', 'background', 'experience', 'contribution', 'aspiration']) await page.locator(`#story-${key}`).fill(`合成本人声明：${key}，没有未证实的数字。`)
  await page.getByRole('button', { name: '保存草稿', exact: true }).click(); await expect(page).toHaveURL(/\/stories\//)
  await page.locator('#story-contribution').fill('本页尚未保存的新贡献')
  await page.getByText('高级：展开逐字段手动确认', { exact: true }).click()
  await expect(page.getByRole('button', { name: '保存逐字段确认', exact: true })).toBeDisabled()
  await page.getByRole('button', { name: '保存为新版本', exact: true }).click(); await expect(page.locator('.toolbar-badges')).toContainText('版本 2')
  for (const label of ['目标岗位', '个人背景', '相关真实经历', '个人贡献', '下一步诉求']) await page.getByLabel(`${label}：我确认事实`, { exact: true }).check()
  await page.getByRole('button', { name: '保存逐字段确认', exact: true }).click(); await expect(page.locator('button.practice-cta')).toBeVisible(); await page.reload(); await expect(page.locator('#story-contribution')).toHaveValue('本页尚未保存的新贡献')
  await page.locator('button.practice-cta').click(); await expect(page).toHaveURL(/\/practice\//); await expect(page.getByRole('heading', { name: '请结合真实经历做一段面向目标岗位的自我介绍。', exact: true })).toBeVisible(); await page.getByLabel('我的新回答', { exact: true }).fill('合成自我介绍：目标是后端岗位，我的个人贡献是实现幂等校验；结果缺少数字，后续补证。'); await page.getByRole('button', { name: '提交并对比' }).click(); await expect(page.getByText('评估完成', { exact: true })).toBeVisible(); await expect(page.getByLabel('我的新回答', { exact: true })).toHaveAttribute('readonly', '')
})

test('专项训练精简：原题开练、反复继续零创建、自动对比与再练', async ({ page, request }) => {
  const { id: sid, session: original, mainQ } = await completed(request, '专项原题回归岗位')
  const before = await (await request.get('/api/interviews')).json()
  const createdCase = await post(request, '/training/practice-cases', {
    requestId: crypto.randomUUID(), sourceKind: 'SESSION', sourceSessionKind: 'V3',
    sourceId: sid, messageId: mainQ.id,
  })
  const writes: string[] = []
  page.on('request', req => { if (req.method() === 'POST') writes.push(new URL(req.url()).pathname) })
  await page.goto('/review')
  const card = page.locator(`[data-workbench-row="case:${createdCase.id}"]`)
  await expect(card).toBeVisible()
  await screenshots(page, 'review-practice-list')
  await card.locator('[data-workbench-open]').click()
  await expect(page).toHaveURL(new RegExp(`/practice/${createdCase.id}`))
  const practicePath = new URL(page.url()).pathname, caseId = practicePath.split('/').at(-1)
  const savedCase = await (await request.get(`/api/training/practice-cases/${caseId}`)).json()
  expect(savedCase.sourceId).toBe(sid)
  expect(savedCase.sourceSessionKind).toBe('V3')
  expect(savedCase.messageId).toBe(mainQ.id)
  await expect(page.getByRole('heading', { name: mainQ.content, exact: true })).toBeVisible()
  const answer = page.getByLabel('我的新回答', { exact: true })
  await expect(answer).toBeEditable(); await answer.fill('合成草稿：先明确事务和幂等边界。')
  await page.getByRole('button', { name: '暂存草稿', exact: true }).click()
  await expect(page.getByText('草稿已明确保存到本机服务。', { exact: true })).toBeVisible()
  for (let i = 0; i < 2; i++) {
    await page.goto('/review'); await page.reload()
    const resume = page.locator(`[data-workbench-row="case:${createdCase.id}"]`)
    await expect(resume).toHaveCount(1)
    const writeCount = writes.length
    await resume.locator('[data-workbench-open]').click()
    await expect(page).toHaveURL(new RegExp(practicePath))
    await expect(answer).toHaveValue('合成草稿：先明确事务和幂等边界。')
    expect(writes.length).toBe(writeCount)
  }
  await screenshots(page, 'practice-ready')
  await page.getByRole('button', { name: '提交并对比', exact: true }).click()
  await expect(page.getByRole('heading', { name: '这次回答，有哪些变化？', exact: true })).toBeVisible()
  const resultUrl = page.url()
  await screenshots(page, 'practice-result')
  const afterSubmitWrites = writes.length
  await page.reload(); await expect(page.getByRole('heading', { name: '这次回答，有哪些变化？', exact: true })).toBeVisible()
  expect(writes.length).toBe(afterSubmitWrites)
  await page.getByRole('link', { name: '再练一题', exact: true }).click()
  await page.getByRole('group', { name: '练习状态', exact: true }).getByRole('button', { name: /已攻克/ }).click()
  const done = page.locator(`[data-workbench-row="case:${createdCase.id}"]`)
  await expect(done).toContainText('已完成')
  await page.goto(resultUrl)
  await page.getByRole('button', { name: '本题再答一次', exact: true }).click(); await expect(answer).toBeEditable(); await expect(answer).toHaveValue('')
  const savedAttempts = await (await request.get(`/api/training/practice-cases/${caseId}/attempts?limit=100`)).json()
  expect(savedAttempts.items.filter((a: any) => a.status === 'DRAFT')).toHaveLength(1)
  expect(writes).not.toContain('/api/sessions')
  expect(writes).not.toContain('/api/interviews')
  expect((await (await request.get('/api/interviews')).json()).length).toBe(before.length)
  const latest = await (await request.get(`/api/interviews/${sid}`)).json()
  expect(latest.messages).toEqual(original.messages)
  expect(latest.report).toEqual(original.report)
})
