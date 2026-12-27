# 当前进度

> 说明：本文件仅维护当前状态与关键里程碑；早期逐轮运行日志与证据明细已归档至各 `docs/vibe/releases/v*/VERIFICATION.md` 与 Git 历史。

## 2026-12-27 架构瘦身与单引擎收敛

已完成一二阶段瘦身改动，保持单一后端（`backend/`）、单一前端（`frontend/`）与零数据库迁移：

1. **第一阶段清理**：
   - 删除 6 个零引用前端组件（`EvidenceReturn.vue`、`AiInterviewerVideoTile.vue`、`CandidateVideoTile.vue`、`CandidateAvatar.vue`、`InterviewerAvatar.vue`、`PrismSegmented.vue`）；
   - 下线 3 个已隐藏训练模块（能力看板 `/skills`、岗位诊断 `/jd-diagnostics` & `/sprints/:id`、系统设计 `/design-practice`）的前后端代码，保留数据库表与 `001-training.sql`（零迁移，校验和不变）；项目经历共用的 `/api/training/available-materials` 迁至 `TrainingStatusController`；
   - 清理无界面复习动作状态机（`/review-items/{id}/actions`、`/history`）和未使用练习接口（`reveal`、`recent-attempts`、`evaluation-groups`、`COMPARE` 模式）；
   - 修复旧报告跳转综合配置页丢失 `focus` 参数。
2. **第二阶段核心链路收敛**：
   - 新引擎 `InterviewService`（`/api/interviews`）统一接管 `QUICK`、`COMPREHENSIVE`、`PROJECT`（项目深挖专项，题量 3/5/8，支持源码探索与 7 维矩阵）、`SINGLE`（简历押题单题模拟，同步开考）；
   - `PracticeService`（`POST /api/training/practice-cases`）支持 `sourceSessionKind: 'V3'`，新引擎复盘页每个已答问题提供「原题重练」按钮（`[data-practice-original]`），不再依赖旧面试引擎；
   - 旧引擎 `FocusedInterviewController` / `FocusedInterviewService` 收口为只读/删除兼容（`GET /api/sessions`、`GET /api/sessions/{id}`、`GET /api/sessions/{id}/report`、`DELETE /api/sessions/{id}`）与简历押题（`POST/GET /api/predictions`）；移除 `POST /api/sessions` 及旧作答/重试/结束/生成报告写接口，前端删除 `FocusedInterviewSession.vue`（`/sessions/:id` 重定向至 `/reports/:id`）；
   - 抽取 `GapPracticeSupport` 合并 `ReviewGapService` 与 `ProjectGapService` 公共辅助逻辑。
3. **岗位搜索范围冻结**：保留现有实现，不再新增来源；已在 [TECH_DESIGN.md](TECH_DESIGN.md#13-岗位搜索收藏与来源-jd2026-10-24) 补齐 `CompositeJobSourceGateway`、`CodefatherJobSourceGateway` 与 `CodefatherRecruitmentClient` 的编程导航来源说明。
4. **E2E 与文档同步**：`frontend/tests/` 下依赖 `POST /api/sessions` 的 E2E 测试（`history-delete.spec.ts`、`interview-navigation-delete.spec.ts`、`interview.spec.ts`、`replay.spec.ts`、`training-keyboard.spec.ts`、`training-workbench.spec.ts`、`training.spec.ts`）已迁移至 `/api/interviews` 与 `sourceSessionKind: 'V3'` / `[data-practice-original]`；`source-code.spec.ts` 保留只读 `GET /api/sessions/source-review` 路由 Mock，`unified-entry.spec.ts` 保留不含 `/api/sessions` 断言。完整回归由主控在各并行子任务汇合后统一执行（本轮文档与测试迁移阶段未运行 `e2e.sh`）。

## 七项审查问题修复（2026-11-04，已完成）

基线 `39d35e6`，提交 `909304f` 已同步 `origin/main`：移除摄像头采集并显示语音告知；修复岗位搜索响应分类、连接与来源游标恢复；收藏业务规则回到 Service 且保持读写事务；创建状态显式传递，训练 JSON 与规范化哈希不再依赖数据库。标准检查通过（Python 7、后端 471 通过／8 跳过、前端 393 及构建、面试/训练浏览器 33、岗位搜索 19 及重启），详见 [V2 验证](releases/v2/VERIFICATION.md#创建响应与-json-依赖简化2026-11-04)、[V3 语音验证](releases/v3/VERIFICATION.md#摄像头移除与语音告知修复2026-11-04)、[V6 搜索验证](releases/v6/VERIFICATION.md#岗位搜索审查问题修复2026-11-04)。

## 演示专用入口（2026-10-22，已完成）

`./scripts/demo.sh` 固定使用 `5174/8081`，与日常 `5173/8080` 并行，复用单一工程；构建、数据库、附件、历史、模型配置与浏览器草稿完全隔离，不读取日常 `.env.local`。预置虚构样例（5 份资料、2 个附件、3 场面试及复盘、2 份经历草稿、2 道重练题），明确标注为人工编写的虚构样例；未配置真实模型时不退回 Mock。用法见 [README](../../README.md#截图与演示专用入口)，隔离设计见 [TECH_DESIGN](TECH_DESIGN.md#本机演示空间2026-10-22)。

## 近期关键里程碑归档

| 日期 | 事项 | 当前结论与证据入口 |
|---|---|---|
| 2026-10-25 | 岗位搜索城市/类型/分页优化与多关键词聚合 | 支持“所有”城市（`cityId=all`）、岗位类型识别、分页列表与多关键词聚合（含编程导航）；现范围已冻结，外站稳定性仍为 `PARTIAL`；见 [V6 验证](releases/v6/VERIFICATION.md) |
| 2026-10-25 | `$vibe-workflow init` 接管核对 | 正式 Release 仍为 `V1`，日常维护 `ACTIVE`；基线 `79be13b80a3a71185e7d9198889cd41b6ae30244` |
| 2026-10-24 | V6 岗位搜索聚合 MVP | `/job-search` 接入本机 Chrome CDP 三站，收藏快照与来源 JD 幂等保存完成；详见 [V6 验证](releases/v6/VERIFICATION.md#岗位搜索软件实施与验证2026-10-24) |
| 2026-10-22 | V6 投递管理 MVP | `/api/job-applications`、表格、七状态、归档/删除与 CSV 预览备份完成；详见 [V6 验证](releases/v6/VERIFICATION.md) |
| 2026-10-22 | 资料库界面、错题工作台与项目经历编辑 | 等规格卡片、宽抽屉、工作台视觉与草稿保护完成；详见 [V5 验证](releases/v5/VERIFICATION.md) |
| 2026-10-21 | GitHub 公开仓库源码面试与独立题单 | 固定 Commit 源码探索、大提交修复及 60 道素材映射完成（完整真实连续问答未测）；详见 [V5 验证](releases/v5/VERIFICATION.md) |
| 2026-10-19 | V4 快速练习、专业诊断与 Agent 60 考点 | 架构已落地；独立 28 次评测停批于 17/28，整体 `PARTIAL`；详见 [V4 验证](releases/v4/VERIFICATION.md) |
| 2026-10-18 | V3 综合面试、阶段跳过、Token、回放与模型配置 | 统一并入单一工程并完成四部分评估优化，整体 `PARTIAL`；详见 [V3 验证](releases/v3/VERIFICATION.md) |
| 2026-10-16 | V2 专项训练与本机资料库启用 | 核心实现与受限真实校准完成，整体 `PARTIAL`；详见 [V2 验证](releases/v2/VERIFICATION.md) |
| 2026-10-15 | V1 功能交付与竞品调研 | 正式交付 `V1`（AC01～AC11）；详见 [V1 验证](releases/v1/VERIFICATION.md) 与 [竞品调研](../research/2026-10-15-interview-platforms.md) |

### 全站界面重构

2026-10-15 完成六页及公共样式视觉适配，后续于 2026-10-21（开发者工作台）与棱面（Prism）视觉重构持续演进；当前生效视觉规范统一由根目录 [DESIGN.md](../../DESIGN.md) 维护，历史记录与限制见 [V1 界面设计记录](releases/v1/UI_DESIGN.md) 与 [V1 验证记录](releases/v1/VERIFICATION.md)。

## 1. 先看哪些文件

- **导航与架构**：[文档地图](../../DOCUMENT_MAP.md)、[当前技术设计](TECH_DESIGN.md)、[决策与授权](DECISIONS.md)、[运行说明](../../README.md)。
- **视觉与规范**：根目录 [DESIGN.md](../../DESIGN.md) 与 [AGENTS.md](../../AGENTS.md)。
- **版本归档与验证**：[V1 验证](releases/v1/VERIFICATION.md)、[V2 验证](releases/v2/VERIFICATION.md)、[V3 验证](releases/v3/VERIFICATION.md)、[V4 验证](releases/v4/VERIFICATION.md)、[V5 验证](releases/v5/VERIFICATION.md)、[V6 验证](releases/v6/VERIFICATION.md)。
- **评测资产**：[Agent 60 考点验收](../../evals/agent-topic-coverage/README.md)、[跨轮发现与追问优先级](../../evals/interview-agent/multiturn/README.md)。

## 2. 版本、代码与授权

- **正式 Release**：`V1`（日常维护 `ACTIVE`）；后续迭代目录仅作需求与证据归档。
- **公开仓库**：[sz-xiaohuolong/interview-tool](https://github.com/sz-xiaohuolong/interview-tool)（`main` → `origin/main`）。
- **持续授权**：按根目录 [AGENTS.md](../../AGENTS.md) 第 5 节执行；本地个人数据、密钥、`.runtime/`、`.evidence/` 不提交。
