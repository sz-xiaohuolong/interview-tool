---
name: "棱面 · 面试练习室"
description: "日光磨砂玻璃与暗色棱面面试间：真实数据驱动、WebGL 光学晶体与可回查证据"
theme:
  default: "day"
  variants: ["day", "room"]
colors:
  # 日光工作台（data-theme="day"，默认）
  bg: "#e4e9ec"
  surface-canvas: "#e4e9ec"
  surface: "#f7f9fa"
  surface-soft: "rgba(244, 248, 251, 0.72)"
  ink: "#141a21"
  ink-2: "#46525e"
  ink-3: "#5d6975"
  text-primary: "#141a21"
  text-secondary: "#46525e"
  text-muted: "#5d6975"
  line: "rgba(24, 40, 56, 0.11)"
  border-subtle: "rgba(24, 40, 56, 0.11)"
  border-control: "rgba(24, 40, 56, 0.22)"
  glass-a: "rgba(255, 255, 255, 0.95)"
  glass-b: "rgba(160, 188, 208, 0.5)"
  # 五色棱面光谱（仅用于折射微光、晶体切面、多维图表与分类锚点）
  f0: "#d5382f"
  f1: "#db9e22"
  f2: "#0b8a70"
  f3: "#46a3e4"
  f4: "#6b3cc4"
  # 语义操作与反馈
  accent: "#1d6fa8"
  accent-hover: "#155887"
  accent-soft: "rgba(70, 163, 228, 0.13)"
  accent-ink: "#134a73"
  success: "#0b8a70"
  success-soft: "rgba(11, 138, 112, 0.11)"
  warning: "#a16f0c"
  warning-soft: "rgba(219, 158, 34, 0.14)"
  danger: "#c63028"
  danger-soft: "rgba(213, 56, 47, 0.11)"
  # 暗色玻璃面试间（data-theme="room"）
  room-bg: "#0a0e12"
  room-surface: "rgba(22, 30, 38, 0.88)"
  room-surface-soft: "rgba(210, 228, 244, 0.06)"
  room-ink: "#eef3f7"
  room-ink-2: "#a9b5c0"
  room-ink-3: "#84919d"
  room-line: "rgba(200, 222, 240, 0.12)"
  room-accent: "#4e9fe4"
  room-success: "#2cc7a4"
  room-warning: "#eab642"
  room-danger: "#ff8b80"
typography:
  sans: "\"Mona Sans Variable\", \"PingFang SC\", \"HarmonyOS Sans SC\", \"MiSans\", \"Noto Sans SC\", \"Microsoft YaHei\", -apple-system, BlinkMacSystemFont, sans-serif"
  mono: "\"Monaspace Neon\", ui-monospace, \"SF Mono\", \"PingFang SC\", Menlo, Consolas, monospace"
  hero:
    fontSize: "clamp(34px, 4vw, 54px)"
    fontWeight: 600
    lineHeight: 1.2
    letterSpacing: "-0.015em"
  headline:
    fontSize: "clamp(24px, 3vw, 38px)"
    fontWeight: 600
    lineHeight: 1.28
    letterSpacing: "-0.02em"
  title:
    fontSize: "18px"
    fontWeight: 600
    lineHeight: 1.4
    letterSpacing: "-0.015em"
  subtitle:
    fontSize: "15px"
    fontWeight: 600
    lineHeight: 1.5
  body:
    fontSize: "14.5px"
    fontWeight: 400
    lineHeight: 1.65
  reading:
    fontSize: "14.5px"
    fontWeight: 400
    lineHeight: 1.8
  label:
    fontSize: "13.5px"
    fontWeight: 550
    lineHeight: 1.6
  metadata:
    fontSize: "12.5px"
    fontWeight: 400
    lineHeight: 1.7
  navigation:
    fontSize: "13px"
    fontWeight: 500
    lineHeight: 1.5
  button:
    fontSize: "14px"
    fontWeight: 550
    lineHeight: 1.4
  data:
    fontFamily: "{typography.mono}"
    fontSize: "12.5px"
    fontWeight: 400
    lineHeight: 1.75
  metric:
    fontFamily: "{typography.sans}"
    fontSize: "26px"
    fontWeight: 600
    fontStretch: "112%"
    fontVariantNumeric: "tabular-nums"
rounded:
  kbd: "6px"
  focus: "10px"
  button-sm: "11px"
  control: "12px"
  button: "13px"
  message: "14px"
  button-lg: "16px"
  panel: "20px"
  plate: "22px"
  dialog: "24px"
  pill: "99px"
spacing:
  unit: "4px"
  space-1: "4px"
  space-2: "8px"
  space-3: "12px"
  space-4: "16px"
  space-5: "20px"
  space-6: "24px"
  space-8: "32px"
  space-10: "40px"
motion:
  ease-ui: "cubic-bezier(0.22, 1, 0.36, 1)"
  duration-ui: "180ms"
  duration-theme: "850ms"
  reduced-motion: "disable non-essential transitions/animations and degrade WebGL crystal to static SVG"
components:
  button-primary:
    class: ".btn-ink / .btn-primary"
    background: "linear-gradient(180deg, #323d48, #131920 62%)"
    textColor: "#ffffff"
    rounded: "13px"
    minHeight: "40px"
    padding: "0 18px"
    hoverAccent: "2px prism spectrum bottom glow (--f0..--f4)"
  button-secondary:
    class: ".btn-glass / .btn-secondary"
    background: "linear-gradient(180deg, rgba(255,255,255,.92), rgba(255,255,255,.58))"
    textColor: "{colors.ink}"
    rounded: "13px"
    minHeight: "40px"
    padding: "0 18px"
  button-ghost:
    class: ".btn-ghost"
    background: "transparent"
    textColor: "{colors.ink-2}"
    rounded: "13px"
    padding: "0 12px"
  input:
    background: "rgba(255,255,255,.86)"
    textColor: "{colors.ink}"
    rounded: "{rounded.control}"
    padding: "9px 12px"
  plate:
    class: ".plate"
    background: "linear-gradient(180deg, rgba(255,255,255,.88), rgba(252,254,255,.64))"
    backdropFilter: "blur(22px) saturate(1.3)"
    rounded: "{rounded.plate}"
  segmented:
    class: ".seg / .segmented / .top-nav"
    background: "rgba(38,60,80,.08)"
    activePill: "linear-gradient(180deg, #fff, #f4f7f9)"
    rounded: "{rounded.pill}"
  badge:
    class: ".badge"
    background: "{colors.success-soft}"
    textColor: "{colors.success}"
    rounded: "{rounded.pill}"
    padding: "3px 10px"
---

# 棱面 · 面试练习室设计规范（DESIGN.md）

本文件是 `interview-tool` 前端的唯一视觉与交互设计事实源，所有色值、字体、材质、断点与动效均与 [style.css](frontend/src/style.css)、[AppLayout.vue](frontend/src/components/layout/AppLayout.vue) 及 `frontend/src/components/prism/` 真实源码保持一致。

---

## 1. 色彩规范与语义角色

全站采用**双主题架构**：常规工作流使用冷灰日光桌面（`data-theme="day"`），仅在 `InterviewSession.vue` 进入正式实时作答态（`hasStarted && !session.report`）时自动切换至暗色玻璃面试间（`data-theme="room"`），离开或进入复盘即还原日光主题。

### 色彩职责边界（谁能用在哪）

| 色彩角色 | 日光令牌 / 色值 | 暗色面试间令牌 / 色值 | 允许使用范围 | 禁止使用范围 |
| :--- | :--- | :--- | :--- | :--- |
| **画布底色** | `--bg` `#e4e9ec` + `.daylight` 渐变光束 | `--bg` `#0a0e12` | 全局底层背景 | 不在卡片内再次铺满深灰/黑底 |
| **主操作墨色** | `--ink` `#141a21`（按钮渐变 `#323d48 → #131920`） | `--ink` `#eef3f7` | 页面核心 CTA（`.btn-ink`）、选中态粗描边、核心标题 | 不做大面积装饰横幅 |
| **三级文字** | `--ink` `#141a21` / `--ink-2` `#46525e` / `--ink-3` `#5d6975` | `#eef3f7` / `#a9b5c0` / `#84919d` | 标题与关键值 / 正文与次要说明 / 时间、来源与辅助提示 | 禁止用低对比浅灰写正文或错误提示 |
| **玻璃分割线** | `--line` `rgba(24,40,56,0.11)`；控件 `--border-control` `0.22` | `rgba(200,222,240,0.12)` / `0.22` | 区块分隔、列表底线、表单默认边框 | 不使用高饱和实线框套框 |
| **操作语义蓝** | `--accent` `#1d6fa8` / `--accent-ink` `#134a73` / `--accent-soft` | `--accent` `#4e9fe4` / `--accent-ink` `#b8dcfa` | 文字链接（`.text-link`）、聚焦轮廓（`--f3`）、信息提示（`.notice`）、数据趋势主柱体 | 不替代 `.btn-ink` 成为全站主按钮底色 |
| **五色棱面光谱** | `--f0` `#d5382f` · `--f1` `#db9e22` · `--f2` `#0b8a70` · `--f3` `#46a3e4` · `--f4` `#6b3cc4` | `#d2413a` · `#bf9420` · `#0e9073` · `#4e9fe4` · `#7546d0` | WebGL 晶体折射、`.btn-ink` 悬停 2px 底部微光、推荐卡 3px 顶条、多边形顶点/切面标签（`PrismFacetTag`）、分类占比条 | **严禁**用于页面大面积背景、营销渐变卡片或纯装饰底色 |
| **工程状态色** | `--success` `#0b8a70` / `--warning` `#a16f0c` / `--danger` `#c63028`（配对应 `-soft`） | `#2cc7a4` / `#eab642` / `#ff8b80` | 真实系统状态徽章、连接点、演示标识、错误与删除操作 | 严禁不配文字单靠颜色表达状态；严禁用状态色充当无关装饰 |

---

## 2. 字体排版与字号层级

前端打包引入 `@fontsource-variable/mona-sans` 与 `@fontsource/monaspace-neon`，搭配中文系统无衬线字体回退，形成三层职责清晰的排版体系：

1. **展示与界面字体（`--sans`）**：`"Mona Sans Variable", "PingFang SC", "HarmonyOS Sans SC", "MiSans", "Noto Sans SC", "Microsoft YaHei", -apple-system, sans-serif`。
2. **数据与代码字体（`--mono`）**：`"Monaspace Neon", ui-monospace, "SF Mono", "PingFang SC", Menlo, Consolas, monospace`，用于时间、版本号、Token 统计、源码路径、代码片段、键盘快捷键与序号。
3. **等宽展示数字（`.num`）**：沿用 `--sans` 并启用 `font-variant-numeric: tabular-nums`、`font-stretch: 112%`、`letter-spacing: -0.02em`，用于仪表盘 KPI、计数与百分比。

### 字号与行宽规范

| 层级 | 字号 / 响应式 | 字重 | 行高 | 字距 | 适用位置与约束 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Hero 标题** | `clamp(34px, 4vw, 54px)` | 600 | 1.2 | `-0.015em` | 仅首页首屏核心标语 |
| **页面主标题 (`h1`)** | 桌面 `28px`（或 `clamp(28px, 3.2vw, 38px)`）；`<=600px` 为 `24px` | 600 | 1.24–1.3 | `-0.02em` | 全站各业务页顶标题，`text-wrap: balance` |
| **区块标题 (`h2`)** | `18px`（`<=600px` 为 `16.5px`） | 600 | 1.4 | `-0.015em` | 玻璃面板卡片标题 |
| **条目/卡片标题 (`h3`)** | `15px`（列表行可为 `14–15.5px`） | 600 | 1.4–1.5 | 0 | 列表主项、考点标题、子卡标题 |
| **阅读正文 / 对话** | `14.5px` | 400 | `1.75–1.8` | 0 | 对话气泡、复盘正文、资料/JD 原文；**最大行宽 `72ch`（报告/引文 `75ch`）**，左对齐，自然换行 |
| **表单控件与按钮** | 桌面 `14px`；`<=600px` 输入框强制 **`16px`**（防 iOS 自动缩放） | 400 / 550 | 1.4–1.6 | 0 | 原生 input/select/textarea 与 `.btn` |
| **元信息与辅助说明** | `12px–12.5px` | 400–500 | `1.6–1.75` | 0 | 日期、来源、表单提示、计数；不得低于 `11px` |

**正文完整原则**：回答正文、评估依据与来源原文保持 `white-space: pre-wrap; overflow-wrap: anywhere` 自然换行；仅列表摘要允许截断省略，且完整正文必须可点开回查。

---

## 3. 间距与响应式布局

### 网格、容器与外壳结构

- **基准单位**：`4px` 阶梯（`--space-1` `4px` 到 `--space-10` `40px`）。
- **页面容器宽度**：
  - 常规业务页 `.page`：`max-width: 1360px`，内边距桌面 `26px 36px 72px`、`<=1100px` 收紧至 `22px 24px 80px`、`<=900px` 底部留白增至 `110px`（避让悬浮底栏）、`<=600px` 为 `16px 14px 112px`。
  - 配置页 `.configure-page`：`max-width: 1200px`（双栏 `minmax(0, 3fr) minmax(260px, 1fr)`）。
  - 面试会话与复盘 `.session-page`：`max-width: 1400px`（对话与侧舱 `3fr : 2fr`）。
- **全局外壳（[AppLayout.vue](frontend/src/components/layout/AppLayout.vue)）**：
  - **桌面顶栏（`.top`，`68px` 高，`sticky top: 0`）**：左段（棱面 Logo + 本地/演示工作空间胶囊）、中段（凹槽玻璃主导航胶囊 `.top-nav`）、右段（`⌘K` 命令搜索 + 模型配置状态胶囊 + 「开始模拟」主按钮）。下方为轻量面包屑栏 `.crumb-bar`；页尾为克制的 `DailyQuote`。
  - **窄屏底栏（`<=900px`）**：顶栏缩至 `60px`，`.top-nav` 转为 `position: fixed; bottom: max(12px, env(safe-area-inset-bottom))` 的居中毛玻璃悬浮胶囊并支持横向吸附滚动；**暗色面试间（`data-theme="room"`）下自动隐藏悬浮底栏**，避免遮挡作答输入舱。

### 全站响应式断点表

| 视口上限 | 触发变化 |
| :--- | :--- |
| **`1380px`** | 顶栏内边距收紧至 `20px`，隐藏工作空间状态胶囊 `.topbar-meta`。 |
| **`1240px`** | 命令搜索折叠为 `36px` 图标按钮；顶栏导航与模型胶囊适度收紧。 |
| **`1100px`** | 通用 `.two-columns` 切换为单列；`.page` 内边距收紧。 |
| **`1060px`** | 隐藏顶栏最右侧「开始模拟」快捷 CTA（主导航仍保留入口）。 |
| **`960px`** | 历史双栏仪表盘、考点覆盖双栏与历史行操作区转为纵向堆叠；岗位搜索双栏门槛为工作区可用宽度 `>= 960px` 且剩余高度 `>= 360px`。 |
| **`900px`** | 主导航切换为底部悬浮毛玻璃胶囊；配置页与面试会话页切换为单列纵排。 |
| **`768px`** | 资料库与岗位搜索详情抽屉切换为全屏视图；历史/训练触控按钮增至 `44px`。 |
| **`600px`** | 所有主要按钮、图标按钮、分段选项最小高度 `44px`；表单输入框字号升至 `16px`；弹窗收窄为 `calc(100vw - 24px)`、`20px` 圆角。 |
| **`390px` / `375px` 验收红线** | **全站所有页面必须保证 `documentElement.scrollWidth <= clientWidth`（零页面级横向溢出）**；长路径、代码块与宽表格仅在局部容器内换行或横向滚动。 |

---

## 4. 层级、景深与图像语言

### 四层玻璃景深体系

| 层级 | 实现类 / 材质 | 使用场景 |
| :--- | :--- | :--- |
| **L0 环境层** | `#e4e9ec` + `.daylight` 3 道 24° 柔光束（暗色态透明隐去，底色切 `#0a0e12`） | 全局页面底景，不承载交互 |
| **L1 磨砂主面板** | `.plate` / `.panel`：半透明纯白纵向渐变 + `backdrop-filter: blur(22px) saturate(1.3)` + 顶部 `1px` 纯白内高光 + 极柔冷灰底投影 | 卡片容器、表单工作台、仪表盘模块、列表主容器 |
| **L2 浮起交互面 / 阅读纸面** | 选中项浮起白玻璃（`#fff` + `1.5px` 墨色或冷灰描边）、凹槽胶囊内的白色滑动药丸（`.nav-pill` / `.seg-pill`）、正文阅读 `.paper` 白纸面 | 激活导航项、选中主题/列表项、资料与故事长文阅读区 |
| **L3 浮层与抽屉** | `z-index: 50/51`；`.dialog-overlay` 毛玻璃冷灰遮罩 + `.dialog-content` 高不透明度磨砂弹层（`0 40px 80px -30px rgba(20,40,60,0.48)`） | 命令面板（`⌘K`）、模型配置弹窗、资料/岗位详情宽抽屉 |

### 图像、晶体与图标边界

- **WebGL 棱面晶体（`PrismCrystal.vue` + `geometry.ts` + `shader.ts`）**：WebGL2 半空间求交切割玻璃晶体，含 7 波长色散、Fresnel 反射与桌面投影；支持日光/暗色环境、微视差与 `energy` 动态脉冲（由实时作答中面试官思考/语音听写状态驱动）。仅用于首页 Hero 氛围锚点、面试间状态舱与无维度矩阵的复盘头部。
- **玻璃多边形可视化（`PrismPolygon.vue`）**：支持任意 N 边形（5/6/7 维）SVG 磨砂覆盖图，**严格只映射后端真实数据**（如综合报告 7 维核验覆盖、专项报告真实维度分、历史 Agent 6 主题覆盖率），严禁渲染伪造的百分制总分或周环比。
- **图标与首字标徽**：全站统一使用 `lucide-vue-next` 线性图标（常规 `14–18px`）；岗位/公司/历史记录采用 `.mark`（`40×40px`、`12px` 圆角渐变首字标徽）。**不使用摄影照片、人物头像插画、3D 拟物贴纸或无意义的装饰配图**。

---

## 5. 形状与圆角

全站实行阶梯式柔和圆角策略，让外层容器、内嵌子块与交互控件形成自然同心曲率：

| 元素类型 | 圆角规范 | 补充规则 |
| :--- | :--- | :--- |
| **键帽（`.kbd`）** | `6px` | 配合 `1.5px` 底部微立体边 |
| **焦点环（`:focus-visible`）** | `10px` | 统一 `outline: 2px solid var(--f3); outline-offset: 3px` |
| **小按钮 / 图标按钮** | `11px` | `.btn-sm`、`.icon-button` |
| **表单控件 / 首字标徽 / 列表行** | `12px` | `input / textarea / select`、`.mark`、`.list-row` |
| **常规按钮** | `13px` | `.btn`、`.btn-ink`、`.btn-glass`、`.btn-ghost` |
| **对话气泡 / 子指标卡片** | `14px`–`15px` | `.message-content`、`.notice`、仪表盘内嵌子卡 |
| **大号 CTA 按钮** | `16px` | `.btn-lg` |
| **通用面板 / 磨砂玻璃主板** | `20px` / `22px` | `.panel` (`20px`)、`.plate` (`22px`) |
| **弹窗与抽屉** | `24px` | `.dialog-content`（`<=600px` 降至 `20px`，移动端全屏抽屉直边 `0`） |
| **导航胶囊 / 分段器 / 状态徽章** | `99px` | `.top-nav`、`.seg`、`.segmented`、`.badge`、状态点 `50%` |

**内嵌减法规则**：面板内部如果已用 `1px solid var(--line)` 分隔行或分栏，禁止再为每一行重复套厚重 `.plate` 卡片；列表行默认透明，仅在 hover 或选中时显现柔和玻璃底。

---

## 6. 动效语言与无障碍降级

### 动效参数与触发边界

- **标准缓动与时长**：`--ease-ui: cubic-bezier(0.22, 1, 0.36, 1)`、`--duration-ui: 180ms`（用于颜色、边框、背景、投影与微位移过渡）。
- **按钮微交互**：按压 `.btn:active:not(:disabled)` 缩放 `scale(0.975)`（`160ms`）；`.btn-ink` 悬停时底部五色微光从 `left/right: 14%` 展开至 `6%`（`250–350ms`）；`.btn-lg` 悬停末尾箭头右移 `3px`。
- **行与卡片悬停**：列表项 hover 仅允许轻微底色浮起或 `translateY(-1px)`，不做夸张弹跳或逐行入场动画，避免长列表视觉疲劳。
- **主题切换与弹层**：`day ↔ room` 画布背景与 `.daylight` 透明度以 `0.85s ease` 平滑过渡；弹层入场使用 `overlay-in` 与 `dialog-in`（`180ms`，`10px` 纵移 + `scale(0.985 → 1)`）。
- **原生滚动优先**：禁止引入第三方平滑滚动劫持库；仅对话消息区与局部抽屉内部提供有界滚动（`overscroll-behavior: contain`）。

### 无障碍与降级规范

- **`prefers-reduced-motion: reduce`**：全局 CSS 强制将 `animation-duration` 与 `transition-duration` 降至 `0.01ms`、`scroll-behavior: auto`；`PrismCrystal.vue` 自动跳过 WebGL 渲染循环，无缝降级为静态 SVG 棱面图形。
- **WebGL 不可用降级**：在无 WebGL2 上下文、低端环境或 jsdom 测试中，`PrismCrystal.vue` 自动渲染 `PrismPolygon.vue` 静态几何兜底，不抛未捕获异常。
- **高对比度模式（`forced-colors: active`）**：为 `.btn`、`.segment`、`.badge` 补充 `1px solid ButtonText` 边框，活动页签底边使用 `Highlight`。
- **键盘与焦点**：全站支持 `⌘K / Ctrl+K` 唤起命令面板、`Esc` 关闭弹窗/抽屉并恢复触发焦点；所有仅图标按钮提供 `aria-label`；异步错误提示使用 `role="alert"`，状态更新使用 `aria-live="polite"`。

---

## 7. 品牌语气与禁忌清单（Do / Don't）

**一句话定调**：像一块放在自然窗光下的光学棱镜工具台——**克制、通透、真实数据说话，只在专注作答时切入沉浸暗室**。

### 全站页面实施速查

| 页面模块 | 关键棱面呈现与真实数据约束 |
| :--- | :--- |
| **全局外壳**（`AppLayout.vue` / `CommandPalette.vue` / `ModelSettingsDialog.vue`） | 桌面三段磨砂顶栏 + `⌘K` 命令搜索 + 模型配置状态胶囊；`<=900px` 底部悬浮胶囊导航（面试间自动隐藏）；页尾保留克制每日一句。 |
| **首页概览**（`Dashboard.vue`） | Hero 右侧挂载 WebGL 晶体氛围锚点（不标虚构分数/周环比）；左侧按真实优先级显示「近期面试安排 → 未完成面试继续 → 默认欢迎」；4 大入口悬停联动晶体切面；3 项真实统计 + 近 7 天凹槽柱图。 |
| **模拟面试配置与工作台**（`QuickPracticeConfigure.vue` / `InterviewConfigure.vue` / `FocusedInterviewConfigure.vue` / `InterviewSession.vue`） | 配置页采用日光 `.plate` 表单与折叠高级偏好；正式作答切换 `data-theme="room"` 暗色玻璃面试间，右侧 `desk` 内嵌暗色晶体、源码与知识依据折叠区；保留语音告知、听写预览、到点保草稿与失败重试。 |
| **复盘报告**（`InterviewReport.vue` / `FocusedInterviewReport.vue` / `InterviewTimelineTape.vue`） | 有 `report.matrix` 时渲染 7 维核验多边形（仅标 `已讲清/待补强/未覆盖`），专项报告渲染真实 `dimensions[]`；`InterviewTimelineTape` 基于真实消息与诊断渲染逐轮节拍条（无假音频播放器）。 |
| **历史与考点覆盖**（`History.vue` / `HistoryOverviewDashboard.vue` / `AgentCoverageDashboard.vue` / `Replay.vue`） | 顶部视角切换：「练习历史」零额外请求展示态势 KPI、模式分布光谱条、近 14 天节奏柱图与记录列表；「Agent 考点覆盖」按需展示 6 边形覆盖棱面、职级筛选、多来源题库统计（JavaBetter + 面试鸭）、6 主题进度与 60 考点明细并支持一键带参开练。 |
| **专项训练与故事库**（`TrainingWorkbench.vue` / `Practice.vue` / `Stories.vue`） | 磨砂胶囊分段导航；错题工作台透明无框队列 + 浮起白玻璃选中项 + 推荐攻坚卡（顶部 3px 五色光谱条，无虚构遗忘曲线）；故事库采用纸张/玻璃双栏结构化编辑面。 |
| **个人资料库 / 岗位搜索 / 求职管理**（`Materials.vue` / `JobSearch.vue` / `JobApplications.vue`） | 统一采用棱面 `.plate` 卡片/双栏/平面数据表、凹槽胶囊筛选、首字 `.mark` 与 `.paper` 72ch 阅读抽屉，完整继承下方附录中的全部业务交互契约。 |

### 应遵循（Do）

- **墨色主操作 + 玻璃分层**：核心动作使用 `.btn-ink`，辅助动作使用 `.btn-glass` / `.btn-ghost`，信息分组优先靠 `.plate` 材质、留白与 `1px` 细线。
- **真实数据零编造**：所有统计、柱状图、多边形图与时间轴严格绑定后端真实字段；数据加载中、为空、部分失败或接口异常分别给出明确可恢复反馈。
- **完整可读与可回查**：长中文回答、源码路径、JD 原文保持自然换行与合理阅读行宽，不依赖 Tooltip 藏匿关键内容。
- **双主题自洽**：新增组件若会出现在面试间（`InterviewSession.vue`），必须同时核对 `data-theme="day"` 与 `data-theme="room"` 下的对比度与可读性。

### 应避免（Don't）

- **禁止虚构指标**：严禁填入假“综合分”、假“周环比”、假“遗忘曲线”、假“岗位契合度”或无真实录音支持的假音频播放器。
- **禁止滥用五色光谱与装饰渐变**：不得将 `--f0`~`--f4` 铺成大面积卡片底色或营销渐变背景，不得使用默认紫色渐变风。
- **禁止卡片套卡片与旧版蓝按钮回潮**：不得在 `.plate` 内部无限嵌套重阴影大卡片，不得把页面主 CTA 改回旧版纯蓝按钮或重新引入已废弃的 200px 左侧栏。
- **禁止静默降级或破坏焦点**：接口失败时不得伪装为空列表或静默退回旧接口；弹窗/抽屉开启期间锁定背景并支持键盘关闭与焦点恢复；WebGL 不可用时不得空白报错。

---

## 附录：已确认页面业务交互契约

> 以下章节保留经用户确认且仍在生效的**业务边界与交互契约**；所有页面的视觉配色、字体、材质、圆角与外壳均统一遵循上文第 1–7 节「棱面」规范，不再沿用早期旧版视觉参数。

### 演示空间标识

健康接口标记演示环境后，顶栏工作空间胶囊显示「演示工作空间 / 演示版」，主内容前显示提示条：「演示工作空间 · 预置内容为虚构样例；新建练习使用单独配置的真实模型。」不引入独立主题或改动业务操作。

## 资料库页面设计（2026-10-22，已实现／已验证）

范围为 [Materials.vue](frontend/src/pages/material/Materials.vue) 及配套上传/预览组件；业务依据为 [V1 资料管理需求](docs/vibe/releases/v1/SPEC.md#req05资料管理与本地保存) 与 [GitHub 源码面试契约](docs/vibe/TECH_DESIGN.md#10-github-公开仓库源码面试)。

- **页面目标与范围**：以整理、核对和更新资料为主，「使用资料开始练习」放在详情底部作为次要入口（JD 不显示练习入口）。不新增 AI 标签提取、匹配评分、默认主简历或本地加密文案。
- **首屏浏览与排序**：默认展示「全部」分类（带有效 `kind` 查询参数时优先该分类）；分类胶囊显示全部资料计数（不随搜索改变），有搜索时另显匹配数。搜索仅对 `name` 和手工正文 `content` 做不区分大小写包含匹配（不搜附件全文或隐藏标签）；按 `updatedAt` 倒序、同时间按 ID 稳定排序。
- **卡片字段与诚实边界**：网格最多 3 列（每列最小 `280px`），等规格同排等高，不拉伸为 Hero。名称最多 2 行，摘要优先取 `content`、为空时取首个文本附件并标注「正文摘录 / 附件摘录」（最多 3 行，无文本提示可打开补充）。项目卡显示真实仓库状态或「未关联仓库」；截断附件必须显示真实截断提示，页尾保留隐私告知：「资料与附件保存在本机。开始练习时，相关资料会发送给已配置的模型服务。」
- **详情抽屉与上传队列**：点击卡片或「查看」打开右侧宽抽屉（`min(760px, 100vw - 48px)`，`<=768px` 全屏），编辑与删除为独立按钮（禁止嵌套可点击控件）；关闭抽屉后恢复原分类、搜索、滚动位置与焦点。拖拽与点击选择共用待上传队列，**确认后才提交，绝不自动写入**；新增简历单文件（PDF/DOCX/MD），项目附件多选上限 20 个（另支持 TXT），单文件上限 `5MiB`；部分上传成功时移出已保存项，重试仅提交剩余文件。
- **测试契约保留**：保留 `data-kind` 既有值、`data-material-preview`、既有表单 ID（`material-name` / `resume-file` / `material-content` / `material-github` / `document-files`）及三项新增类型文案。

### 求职管理页面

范围为 [JobApplications.vue](frontend/src/pages/jobs/JobApplications.vue)，处理独立的手工投递记录（不与岗位搜索自动联动，不自动投递或发提醒）。

- **结构与操作**：筛选「未归档 / 已归档 / 全部」、公司搜索、状态筛选与日期排序；桌面采用平面数据表（公司与岗位同列，状态使用可操作下拉），手机转为带字段名的纵向记录卡（触控至少 `44px`）。CSV 导入、导出、模板为次级操作。
- **抽屉与安全校验**：新增/编辑复用公共抽屉（首屏公司、岗位、状态，其余按需展开，编辑默认展开）；详情外链仅放行 HTTP(S) 并隔离 `noopener noreferrer`。提交中防重并保护关闭，失败保留输入；删除独立二次确认并显示公司与岗位；CSV 预览展示总数、新增/重复/错误与逐行原因，有错误禁止确认。

## 岗位搜索页面设计方案（2026-10-22，已确认实施基线）

范围为 [JobSearch.vue](frontend/src/pages/jobs/JobSearch.vue)（`/job-search`），独立于求职管理；需求依据见 [V6 SPEC](docs/vibe/releases/v6/SPEC.md#1-产品概述与背景)，技术接线见 [TECH_DESIGN 第 13 节](docs/vibe/TECH_DESIGN.md#13-岗位搜索收藏与来源-jd2026-10-24)（当前范围已冻结）。

- **双页签与模块内状态（Q1）**：提供「搜索职位」与「我的收藏」两个页签。页签间切换保留本次搜索结果、筛选、选中项与各栏滚动位置，进行中的搜索继续返回；离开模块或刷新后清理临时结果并停止本次任务，重进仅恢复最近关键词、城市和搜索来源。
- **整组收藏（Q2）**：一键收藏当前同岗分组全部已获取来源，不覆盖已收藏来源；新出现来源显示「已收藏 X/Y 来源」与「补充收藏」；取消收藏按整项移除快照，已保存至资料库的目标 JD 保留。
- **双栏门槛与默认详情（Q3）**：工作区可用宽度 `>= 960px` 且剩余高度 `>= 360px` 时采用左列表 / 右详情双栏，否则切单列（点击进详情，返回恢复原位置与焦点）。桌面首次出现可见结果自动选中首条；筛选排除当前岗位时清空详情不跳选；禁止把不同来源正文拼接成一份概要，存在字段差异时提供「查看来源差异」核对。
- **搜索、筛选与状态诚实**：修改关键词/城市仅改待搜索条件，与当前结果分开标示；来源状态逐站显示真实状态与条数，不出现 Cookie/登录/验证码/凭据。结果筛选（来源、岗位类型、月薪区间、经验原文、学历原文及各自「保留未知」开关）仅过滤已获取结果，不触发新请求；每站首批最多 20 条、单次上限 100 条，超页按需获取下一批。
- **保存目标 JD**：入口位于详情区，绑定当前选定来源并打开宽抽屉预览编辑（名称必填 `<=120` 字、正文必填 `<=24000` 字，超限不静默截断，缺正文需用户补充）；同一来源已关联有效 JD 时替换为「查看已保存 JD」跳资料库。
