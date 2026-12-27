import { test, expect, type APIRequestContext, type Locator, type Page } from '@playwright/test'
import { mkdir } from 'node:fs/promises'
import { resolve } from 'node:path'

async function post(api: APIRequestContext, path: string, data: unknown) {
  const response = await api.post(`/api${path}`, { data })
  expect(response.ok(), `${path}: ${await response.text()}`).toBeTruthy()
  return response.json()
}
async function tabTo(page: Page, target: Locator) {
  await expect(target).toBeVisible()
  for (let i = 0; i < 100; i++) {
    if (await target.evaluate(element => element === document.activeElement)) break
    await page.keyboard.press('Tab')
  }
  await expect(target).toBeFocused()
  const outline = await target.evaluate(element => Number.parseFloat(getComputedStyle(element).outlineWidth))
  expect(outline).toBeGreaterThanOrEqual(2)
}
async function reflowEvidence(page: Page, name: string) {
  // 720×500 CSS 视口模拟 1440×1000 在 200% 缩放时的可用布局；不冒称浏览器真实缩放。
  await expect.poll(() => page.evaluate(() => Math.max(document.documentElement.scrollWidth, document.body.scrollWidth))).toBeLessThanOrEqual(720)
  await mkdir(resolve('../.evidence/v2/screens'), { recursive: true })
  await page.screenshot({ path: resolve(`../.evidence/v2/screens/keyboard-${name}-720.png`), fullPage: true, animations: 'disabled' })
}
test.use({ viewport: { width: 720, height: 500 } })

test('专项训练 自动准备作答后键盘 Enter 换行和 Space 保存可刷新', async ({ page, request }) => {
  let source = await post(request, '/interviews', {
    requestId: crypto.randomUUID(), sessionType: 'QUICK', role: 'Java 后端工程师', level: 'JUNIOR', plannedQuestionCount: 3,
  })
  const waitFor = async (status: string) => {
    await expect.poll(async () => {
      source = await (await request.get(`/api/interviews/${source.id}`)).json()
      return source.status
    }).toBe(status)
  }
  await waitFor('IN_PROGRESS')
  const firstQuestion = source.messages.find((m: any) => m.role === 'ASSISTANT')
  await post(request, `/interviews/${source.id}/answers`, {
    requestId: crypto.randomUUID(), expectedRevision: source.revision,
    expectedQuestionId: firstQuestion.questionId, content: '合成原回答：本地事务负责原子提交。',
  })
  await waitFor('IN_PROGRESS')
  await post(request, `/interviews/${source.id}/finish`, {
    requestId: crypto.randomUUID(), expectedRevision: source.revision,
  })
  await waitFor('REPORT_READY')
  const c = await post(request, '/training/practice-cases', {
    requestId: crypto.randomUUID(), sourceKind: 'SESSION', sourceSessionKind: 'V3',
    sourceId: source.id, messageId: firstQuestion.id,
  })
  const writes: { path: string; body: any }[] = []
  page.on('request', req => { if (['POST', 'PUT'].includes(req.method()) && req.url().includes('/api/training/')) writes.push({ path: new URL(req.url()).pathname, body: req.postDataJSON() }) })
  await page.goto(`/practice/${c.id}`)
  const answer = page.getByLabel('我的新回答', { exact: true })
  await tabTo(page, answer); await page.keyboard.insertText('合成第一段：事务保证本地原子性。'); await page.keyboard.press('Enter'); await page.keyboard.insertText('合成第二段：外部支付仍需幂等。')
  expect(writes.filter(w => /\/(draft|submit)$/.test(w.path))).toHaveLength(0)
  const save = page.getByRole('button', { name: '暂存草稿', exact: true })
  await tabTo(page, save); await page.keyboard.press('Space')
  await expect(page.getByText('草稿已明确保存到本机服务。', { exact: true })).toBeVisible()
  expect(writes.filter(w => w.path.endsWith('/attempts'))).toHaveLength(1)
  const draft = writes.find(w => w.path.endsWith('/draft'))!
  expect(draft.body.answer).toBe('合成第一段：事务保证本地原子性。\n合成第二段：外部支付仍需幂等。')
  await expect(save).toBeFocused(); await reflowEvidence(page, 'practice')
  await page.reload()
  await expect(answer).toHaveValue(draft.body.answer)
  expect(writes.filter(w => w.path.endsWith('/attempts'))).toHaveLength(1)
})
