# Hermes 换皮方案 V1（换皮不换骨）

> 目标：把 Operit2 的视觉与交互质感移植到第一代（Kotlin/Compose），业务逻辑、点击事件、权限链路一行不动。
> 本文只做方案与差异清单，**不含代码改动**。确认后可按下表分阶段施工。
> 依据：全部来自当前工作副本的实测统计（`app/src/main/java`，60 个 `*/screens/*.kt`）。

---

## 0. 结论摘要

| 问题 | 结论 |
|---|---|
| 能不能做出二代的"玻璃质感" | **能做出 80%，但"背景模糊"这一层做不到**。原因：`RenderEffect` 要 API 31，这台机器是 Android 11（API 30）；项目自带的 `isLiquidGlassSupported()` / `isWaterGlassSupported()` 自己就 gate 在 API 33（`LiquidGlass.kt:27`、`WaterGlass.kt:22`）。替代方案见 §6.1 |
| 圆角能不能全局一键变大 | **不能**。硬编码 `RoundedCornerShape(...)` 共 500+ 处（8dp 出现 180 次、12dp 108 次…），主题层改不动它们。能做的是两层：① 主题 `Shapes` 覆盖所有走 Material 默认形状的组件 ② 硬编码处逐屏替换。见 §6.2 |
| 60 个屏要多久 | 按阶段推进，**不追求一次全换**。P1（聊天+启动+引导）4 个批次，P2（设置 22 屏）3 批，P3（插件 16 屏）2 批，P4（其余）2 批。每批一个提交、一次 CI、一次装机验证 |
| 会不会碰权限链路 | **不会**。皮肤只改 `ui/**` 与 `ui/theme/**`；`core/tools/system/**`、Shizuku/root/无障碍/子代理的调用方都不在改动范围内 |
| 风险最大的是什么 | 不是配色，是**布局尺寸变化引起的点击区域错位**（大圆角+大间距会让列表行高变化）。对策见 §6.4 |

---

## 1. 现状盘点（实测数字）

| 项 | 数字 | 出处 |
|---|---|---|
| 屏（`*/screens/*.kt`） | **60** | settings 22、packages 16、memory 3、toolbox 3、update 3、chat 2、workflow 2、about 2、startup 2、agreement 1、assistant 1、help 1、permission 1、demo 1 |
| 用到 `Surface(` 的文件 | 132 | `grep -rl` |
| 用到 `Card(` 的文件 | 134 | 同上 |
| 硬编码圆角 | 8dp 180 次 / 12dp 108 / 16dp 74 / 6dp 49 / 4dp 46 / 10dp 38 / 14dp 25 / 20dp 17 / 999dp 21 | `RoundedCornerShape(x.dp)` 统计 |
| 主题形状 `Shapes(...)` | **0 处**（从未定制） | `grep "Shapes("` 无结果 |
| 配色生成 | `generateDarkColorScheme` / `generateLightColorScheme`（`Theme.kt:563` / `:524`）由我们写入的 customPrimary/Secondary 派生 | 已生效 |
| 玻璃能力 | `LiquidGlass` / `WaterGlass` 均 gate 在 **API 33** | 本机 API 30 → 全部不可用 |
| 状态栏颜色 | 由 `Theme.kt:206` 的 `SideEffect` 每帧写 `colorScheme.primary` | **已修**（改 `background`，`c3c49db0`） |
| 引导页 | `ui/features/permission/screens/PermissionGuideScreen.kt`，3 页（`permission_guide_intro_1..3`），本机截图为 1/3 | 保留流程与文案，只换视觉 |

**一句话现状**：一代的视觉是"Material 默认 + 各屏各写各的圆角/颜色"，没有统一 token 层。这正是二代看起来更整的原因——二代有 token，一代没有。

---

## 2. 页面 / 组件差异清单

按"用户每天看几眼"排序，不是按文件顺序。

### 2.1 页面级差异（P = 优先级）

| P | 页面 | 文件 | 现在 | 二代目标 | 改法 |
|---|---|---|---|---|---|
| **P1** | 冷启动动画 | `ui/hermes/HermesSplash.kt` | 已做：黑底+白光+鲸鱼 PNG+逐字翻转，**值只在 graphicsLayer 读** | 保持，微调曲线 | 已达标 |
| **P1** | 空对话页 | `ui/hermes/HermesEmptyChat.kt` + `ChatArea.kt:426` | 半透明鲸鱼 + 探索未至之境 | 加一层极淡径向光晕 | 组件层 |
| **P1** | 聊天页框架 | `ChatArea.kt` / `ChatHeader.kt` / `ChatScreenHeader.kt` | 顶部栏黑底白字（已改）、两套气泡样式 | 玻璃顶栏（半透明+描边）+ 大圆角气泡 | 组件层 |
| **P1** | 输入区 | `ChatScreenContent.kt` 内输入框 | 深灰圆角框 | 玻璃胶囊 + 发送键主色高光 | 组件层 |
| **P1** | 功能介绍（引导） | `PermissionGuideScreen.kt`（3 页） | 深底 + 蓝色圆环 #1 + 大标题 | 玻璃卡片 + 编号徽章 + 横向转场 | 单屏 |
| **P2** | 侧边抽屉 | `AppContent.kt` 抽屉 | 不透明 | 半透明 + 描边 | 组件层 |
| **P2** | 设置主页 + 22 屏 | `ui/features/settings/screens/*` | 标准 ListItem + 分割线 | 分组玻璃卡 + 无分割线 + 大圆角 | 分批（3 批） |
| **P2** | 主题设置 | `settings/screens/theme/*` | 一堆开关 | 保留全部能力，只换壳 | 单屏 |
| **P3** | 插件市场 16 屏 | `ui/features/packages/screens/*` | 卡片列表 | 玻璃卡 + 首字/图标底色 | 分批（2 批） |
| **P3** | 工具/记忆/工作流 | toolbox 3、memory 3、workflow 2 | 同上 | 同上 | 单批 |
| **P4** | 关于/帮助/更新/协议/演示 | about 2、help 1、update 3、agreement 1、demo 1 | 同上 | 同上 | 单批 |
| **P4** | 年度报告 | `annual-report` | 独立主题 | 不动（全屏手账，独立视觉） | 排除 |

### 2.2 组件级差异（到处复用的那批）

| 组件 | 一代现状 | 二代目标 | 落点 |
|---|---|---|---|
| 顶部栏 `TopAppBar` | 容器色已改黑（`AppContent.kt:355`） | 半透明 + 底部 1dp 描边 | 主题 `Shapes` + 单点改色 |
| 底部导航 | 默认 NavigationBar | 玻璃条 + 选中胶囊高亮 | 组件层 |
| 用户气泡 | 圆角 + 纯色 | 大圆角 + 微弱内高光 | `style/cursor/UserMessageComposable.kt`、`style/bubble/BubbleUserMessageComposable.kt` |
| AI 气泡 | 同上 | 同上，对比度更低 | 对应 `AiMessageComposable.kt`、`BubbleAiMessageComposable.kt` |
| 思考块 / 工具块 | `CustomXmlRenderer.kt` 自绘折叠头 | 统一折叠壳（⛓/⚙/⑂/⏱）+ 玻璃底 | 组件层，**单独一批**（渲染主路径，风险最高） |
| 唤醒卡片 | `WakeCardRow.kt`（已做） | 加玻璃底与描边 | 单文件 |
| 子代理 chip | `ChatHeader.kt`（已做） | 加描边与图标 | 单文件 |
| 对话框 `AlertDialog` | Material 默认 | 大圆角 + 玻璃底 | 主题 `Shapes` 覆盖 + 个别改造 |
| 底部弹层 `ModalBottomSheet` | Material 默认 | 大圆角 + 拖拽条 | 主题 `Shapes` |
| 输入框 `TextField` | 默认 Outlined | 填充式 + 玻璃描边 | 主题 `Shapes` + `TextFieldDefaults` 集中封装 |
| 开关 `Switch` | 默认 | 主色轨道 | 主题色（已有） |
| 列表行 | 分割线分隔 | 无分割线 + 卡内留白 | 逐屏 |
| Snackbar / Toast | 默认 | 胶囊 + 玻璃 | 组件层 |

---

## 3. 设计 Token 表（**唯一真源，所有阶段只能引用不能另造**）

### 3.1 颜色

| Token | 值 | 用途 | 对应 Material 角色 |
|---|---|---|---|
| `bg` | `#070A12` | 全局背景 | `background` |
| `bgGlow` | `#0C1424` | 顶部/启动页径向光晕 | 自定义 |
| `surface` | `#111826` | 卡片、输入框 | `surface` |
| `surfaceHigh` | `#17202F` | 浮层、抽屉、弹层 | `surfaceVariant` |
| `glassFill` | `#FFFFFF` @ 6% | 假玻璃填充 | 自定义 |
| `outline` | `#1F2A3C` | 分隔线、描边基色 | `outline` |
| `outlineStrong` | `#FFFFFF` @ 12% | 玻璃描边（亮边） | 自定义 |
| `text` | `#E8EEF7` | 主文字 | `onBackground` |
| `textSecondary` | `#93A1B8` | 次要文字 | `onSurfaceVariant` |
| `textMuted` | `#5D6B82` | 占位、禁用 | 自定义 |
| `primary` | `#4C8DFF` | 主按钮、发送、选中 | `primary` |
| `primaryDeep` | `#1E3A6E` | 按钮压暗底 | `primaryContainer` |
| `accent` | `#7BD3FF` | 高光、扫描光 | 自定义 |
| `danger` | `#E5534B` | 硬限制拒绝、失败 | `error` |
| `success` | `#4CB782` | 成功 | 自定义 |

**规则**（沿用总文档 B.2）：一屏最多一个彩色元素；底色不用大面积渐变；蓝只给控件。

### 3.2 圆角（新增，一代没有）

| Token | 值 | 用途 |
|---|---|---|
| `r-xs` | 8dp | 标签、小徽章 |
| `r-sm` | 12dp | 输入框内部、小块 |
| `r-md` | **16dp** | 卡片、按钮（**主圆角**） |
| `r-lg` | 24dp | 弹层、底部抽屉顶角 |
| `r-full` | 999dp | 胶囊、头像 |

> 一代现状是 4/6/8dp 为主（占 375 次）。换代即"整体放大一档"，这也是二代看起来更软的原因。

### 3.3 描边 / 阴影

| Token | 值 | 说明 |
|---|---|---|
| `stroke-thin` | 1dp `#FFFFFF` @ 10% | 玻璃卡外描边 |
| `stroke-hairline` | 0.5dp `#1F2A3C` | 列表内分隔 |
| `shadow-soft` | 0 8dp 24dp `#000` @ 45% | 卡片外阴影（`Modifier.shadow`，不模糊背景） |
| `gloss-top` | 高光：线性渐变 `#FFFFFF@8% → 透明`，高度 45% | 玻璃顶部高光 |

### 3.4 间距

`4 / 8 / 12 / 16 / 20 / 24 / 32`（一代各屏混用 2/6/10/14，统一到这套）。

### 3.5 动效

| Token | 值 | 用途 |
|---|---|---|
| `ease-standard` | `CubicBezier(0.2f, 0f, 0f, 1f)` | 绝大多数切换 |
| `ease-decel` | `CubicBezier(0f, 0f, 0.2f, 1f)` | 出现、浮起 |
| `dur-fast` | 120ms | 按压反馈 |
| `dur-base` | 220ms | 展开/收起 |
| `dur-slow` | 320ms | 页面转场 |
| `press-scale` | 0.97 | 卡片按压 |

### 3.6 字

沿用一代现有 `Typography`，只调两处：标题字重 `SemiBold → Bold`；默认字距 0，品牌字（探索未至之境）4sp。

---

## 4. 组件映射表（改哪个文件、动什么、风险几级）

| # | 组件 | 现文件 | 动作 | 影响面 | 风险 |
|---|---|---|---|---|---|
| 1 | 主题形状 | `ui/theme/Theme.kt`（新增 `Shapes(...)`） | 加 `Shapes(extraSmall=8, small=12, medium=16, large=24, extraLarge=28)` | 全部走 Material 默认形状的组件，**一处生效** | 低 |
| 2 | 主题色 | `ui/theme/Theme.kt:563` + `HermesSkin.kt` | 已有种子；补 `surface/outline/onXxx` 映射 | 全局 | 低 |
| 3 | 玻璃卡容器 | 新增 `ui/hermes/HermesGlass.kt` | `HermesGlassCard` 组合（fill 6% + 1dp 描边 + 顶部高光 + 外阴影） | 新组件，不替换旧的 | 低 |
| 4 | 顶部栏 | `AppContent.kt:352-366` | 容器 `bg @ 92%` + 底部 hairline | 所有屏 | 低 |
| 5 | 底部导航 | 导航宿主文件（阶段内定位） | 玻璃条 + 选中胶囊 | 所有屏 | 中 |
| 6 | 用户/AI 气泡（cursor） | `style/cursor/UserMessageComposable.kt`、`AiMessageComposable.kt` | 换 `r-md`、加内高光 | 聊天页 | 中 |
| 7 | 用户/AI 气泡（bubble） | `style/bubble/*` | 同上 | 聊天页（另一套样式） | 中 |
| 8 | 折叠块（思考/工具） | `CustomXmlRenderer.kt` | 统一折叠壳 | 聊天页 | **高**（解析主路径） |
| 9 | 唤醒卡片 | `WakeCardRow.kt` | 玻璃底 | 聊天页 | 低 |
| 10 | 输入区 | `ChatScreenContent.kt` 内 | 胶囊 + 玻璃 | 聊天页 | 中 |
| 11 | 引导页 | `PermissionGuideScreen.kt` | 玻璃卡 + 编号徽章 + 转场 | 首次启动 | 低 |
| 12 | 设置行 | `settings/**`（22 屏） | 分组玻璃卡、去分割线 | 设置 | 中 |
| 13 | 弹层 | 全项目 `AlertDialog/ModalBottomSheet` | `Shapes` 生效 + 底色 | 全局 | 低 |
| 14 | 空状态 | `HermesEmptyChat.kt` | 加光晕 | 聊天页 | 低 |

**原则**：新增 `HermesGlass.kt` / `HermesTokens.kt` 两个文件当唯一真源；旧组件**就地改**，不复制第二套（避免"两套 UI 长期并存"）。

---

## 5. 分阶段计划（每阶段 = 一个提交 + 一次 CI + 一次装机）

### P1-1 地基（token + 主题 + 玻璃容器）
- 新增 `ui/hermes/HermesTokens.kt`（§3 全部常量）、`ui/hermes/HermesGlass.kt`（玻璃卡/描边/高光/阴影）
- `Theme.kt` 增加 `Shapes(...)`；颜色角色补映射
- 改动 3 个文件，**不动任何布局**
- 验收：整个 App 圆角变大、卡片底色统一；点击行为零变化
- 风险：低。唯一可见变化是圆角，容易回滚

### P1-2 聊天页 + 空状态
- 气泡两套、输入区、唤醒卡片、顶部栏
- 验收：发消息、长按菜单、多选、附件、语音按钮全部照旧
- 风险：中（气泡内边距变化影响点击热区）

### P1-3 启动链路（启动动画微调 + 引导页 3 页）
- 引导页换玻璃卡与转场；文案与流程不动
- 验收：3 页翻页顺序、按钮文案、权限引导跳转不变

### P1-4 折叠壳（思考/工具）
- `CustomXmlRenderer.kt` 统一折叠头
- **单独一批，因为它是最容易坏历史重建的地方**
- 验收：流式中途、刷新历史、长文折叠、工具块展开输出

### P2 设置（3 批，每批 6~8 屏）
主题 → 模型/API → 其余。每批只改视觉壳，回调不动。

### P3 插件（2 批）+ 工具/记忆/工作流（1 批）

### P4 关于/帮助/更新/协议/演示（1 批）

**每阶段固定动作**：
1. 只改一个页面或一组组件
2. `git diff` 自查：不出现 `onClick` / `onValueChange` / 导航回调签名变更
3. 推送 → CI 绿
4. 拉包 → 覆盖安装 → 就该页做点击回归
5. 文档记一行（附录 G）

---

## 6. 做不到的项（明确说清 + 替代）

### 6.1 真·磨砂玻璃（背景模糊）——**做不到**
- 原因：Compose 的 `Modifier.blur` / `RenderEffect` 需要 **API 31**；本项目自带的 `LiquidGlass`、`WaterGlass` 更是 gate 在 **API 33**（`LiquidGlass.kt:27`、`WaterGlass.kt:22`）。本机是 **Android 11（API 30）**。
- 替代（能做出 80% 观感）：`glassFill 6%` + `stroke 1dp 10%` + `gloss-top` 高光 + `shadow-soft` 外阴影。视觉上是"半透明软胶"，不是"透过它看见背后的内容"。
- 如果换到 API 33+ 设备，只要把 `HermesGlassCard` 内部换成 `liquidGlass()` 即可，**调用方不用改**——这是刻意做的隔离。

### 6.2 全局一键改圆角——**做不到**
- 原因：500+ 处硬编码 `RoundedCornerShape(x.dp)`，不读 `MaterialTheme.shapes`。
- 能做：主题 `Shapes`（覆盖所有 Material 默认组件）+ 逐屏替换硬编码（按 8dp/12dp 密度排）。
- 替代：用 `HermesTokens.Radius.md` 逐屏替换，**不做全局 sed**（sed 会误伤头像、图标底、进度条）。

### 6.3 二代那套"页面转场"——**部分做不到**
- 二代是 Flutter 的页面栈，转场是自绘；一代是 Navigation Compose，转场由 `NavHost` 的 `enterTransition` 控制。
- 能做：统一 `dur-slow` + `ease-standard` 的淡入+轻微上移。
- 做不到：二代那种"共享元素连续变形"（需要 Shared Element Transition，Compose 侧不稳定）。

### 6.4 大圆角+大间距带来的点击区域变化——**风险，有对策**
- 现象：列表行高变高、卡片内边距变大 → 某些 `Modifier.clickable` 覆盖范围变化。
- 对策：每阶段装机后专门点这几处：聊天长按菜单、多选、设置行点击、插件下载按钮、对话框按钮。
- 一旦发现热区异常，回退该组件内边距，不全局重排。

### 6.5 年度报告页——**排除**
- 它是独立主题的全屏手账（`Theme.Operit.AnnualReport`），强行套皮肤会破坏其排版。建议保持原样。

---

## 7. 新增功能候选（**待你勾选，本轮一律不做**）

| # | 候选 | 说明 | 成本 |
|---|---|---|---|
| A | 聊天页顶部"作业条" | `⟳ 2 个后台任务`，点开抽屉看列表、读输出、终止 | 中（后端 JobManager 已有） |
| B | 子代理谱系抽屉 | 父会话里看"派出去的子代理"，点进子会话 | 小（`SubagentRegistry` 已有） |
| C | 唤醒卡片"点此暂停" | 连续自动唤醒 3 次时插卡 | 小（`WakeRouter.setPaused` 已有） |
| D | 设置合并成一页 | 你之前提过"设置合并成一个页面" | 中（22 屏归并） |
| E | 长按跳过启动动画 | 冷启动不想等 2 秒时 | 小 |
| F | 输入框上滑全屏编辑 | 长文输入体验 | 小（已有 `FullscreenInputDialog`） |
| G | 主题一键切换（黑蓝 / 明亮） | 目前只有黑蓝 | 小 |

---

## 8. 验收清单（对齐你给的标准）

| # | 验收项 | 判定方式 |
|---|---|---|
| 1 | 状态栏无淡蓝条 | 冷启动 + 聊天页 + 设置页各截一张，取色应接近 `#070A12` |
| 2 | 顶部栏黑底白字 | 同上 |
| 3 | 冷启动鲸鱼从下往上浮、不卡不抽帧 | 连续 5 次冷启，录屏看帧；`dumpsys gfxinfo` 看掉帧 |
| 4 | 空对话页有半透明鲸鱼 + 探索未至之境 | 新会话截图 |
| 5 | 引导页 3 页视觉一致、流程不变 | 首次启动走完 1/2/3 |
| 6 | 各页点击行为与改造前一致 | 每阶段人工点击清单（§6.4 列举） |
| 7 | 无权限回归 | 已装的 Shizuku/root 通道照常出命令；硬限制仍拦 |
| 8 | CI 绿 + APK 可覆盖安装 | GitHub Actions + 手机覆盖安装 |

---

## 9. 需要你确认的三件事

1. **阶段顺序**：按 §5 的 P1-1 → P1-2 → P1-3 → P1-4 → P2…？还是先做设置页（你更常用）？
2. **新功能候选**（§7）勾哪几个？不勾就不做。
3. **年度报告页**排除，可以吗？（§6.5）
