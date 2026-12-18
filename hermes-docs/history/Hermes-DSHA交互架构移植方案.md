# Hermes × DSHA 核心交互架构移植方案

> 基于 DSHA npm 包源码审计（302 个 `@deepseek-ai/dsh-*` 包）与 Operit 1.12.2 fork 现状。
> 目标不是“看到缺什么补什么”，而是把 Agent 交互内核按协议、状态机、事件流整体对齐；
> Android 侧只替换执行器，不把 Node 运行时塞进 APK。

## 0. 结论先说

**能移植，而且应该移植；但不能“直接把 DSHA 后端搬过来”。**

- 可搬：工具/提问/审批/事件/上下文/目标的**协议、数据结构、状态机、投影算法**。
- 不能搬：Cordis 容器、Node 进程、文件系统/Shell 沙箱、Web 服务端。
- 原因：DSHA 是“服务端 Agent + 工作区”，Operit 是“单机 Android App + 系统权限执行器”。
  把 Node 塞进 APK 会带来进程生命周期、耗电、权限、包体、离线五类问题，而且与现有
  `AIToolHandler`/Room/Compose 全部脱节。
- 正确形态：**Kotlin AgentKernel + Operit 执行器 + DSHA 协议**。

## 1. DSHA 的核心不是“工具列表”，而是六层

| 层 | DSHA 做法 | 价值 |
|---|---|---|
| 主循环 | `turn()` / `step()` 双层；每步重建 runtime context；中断/错误有明确收尾 | 可恢复、不会“一轮卡死” |
| 工具运行时 | `defineTool` + 参数/输出 schema + 每工具 timeout + 并发分类 + 结果顺序提交 | 安全、可并行、错误可恢复 |
| 人机交互 | `ask_user_question` 批量问题 + `pending/answers` + 审批闭集 | 长任务不等死、可审计 |
| 上下文 | 分层 system prompt + 每步 runtime 快照 + 80%/16% 压缩 + checkpoint | 长会话不爆、环境变化可见 |
| 事件溯源 | 持久事件 + seq + `surfaceOp: append/replace` + projection | resume、回放、UI 一致 |
| 自主性 | goal 状态机 + followup；jobs/subagent settled 后 wake/inject | 真正异步，不靠轮询 |

## 2. Operit 现状与差距

### 已经有的

- 聊天/工具/插件/MCP 基础，Room 消息持久化。
- 已有 `ask_user`，但只是**单问题 + `|` 分隔选项 + 最多 3 项**。
- 已有后台作业：`core/agent/jobs/JobManager.kt`，输出有界、可等待/终止。
- 已有唤醒：`core/agent/wake/WakeRouter.kt`，作业完成可唤醒会话。
- 已有子代理：`core/agent/subagents/SubagentRegistry.kt`，可 fork/后台/回传。
- 已有 `ToolRegistration.kt` 和统一 `ToolResult`。

### 缺口（按影响排序）

| 缺口 | 现在的问题 | 影响 |
|---|---|---|
| 工具并发/超时 | `ToolExecutionLimits.kt` 基本是空壳；工具串行或各自为战 | 长任务慢；shell/设备互斥工具可能互踩 |
| 工具结果契约 | `ToolResult` 有 success/error，但没有 DSHA 的 `isError/error.info/additionalContexts/concludesTurn` | 模型难以正确恢复；扩展能力弱 |
| 输出 spill | 大输出直接进上下文，只靠预览裁剪 | 一次大日志就撑爆请求 |
| 提问 pending | 超时即结束，问题消失；没有迟答 | 长任务必须当场答，体验差 |
| 审批审计 | 允许/拒绝弹窗，无 `allowed-once` 闭集、无 asked/decided 事件、无 never | 不可审计、不可复现 |
| 上下文快照 | 提示词静态拼装，环境变化模型看不见 | 反复申请权限、误判沙箱 |
| 压缩/checkpoint | 有稳定窗口/记忆摘要，但没有 DSHA 的阈值+三事件+溢出重试 | 长会话不稳定 |
| turn/step 事件 | Room 存消息，没有可重放的 turn/step/surface 日志 | 无法精确 resume/fork/回放 |
| goal | 无对应 | 不能跨轮自主续跑 |
| 技能目录 | 无 `SKILL.md` catalog | 能力扩展靠改代码 |

## 3. 目标架构（Kotlin）

```
Compose UI
  ↑ AgentEvent / 流式片段
AgentKernel
  ├─ TurnController         turn/step 状态、取消、错误收尾
  ├─ PromptAssembler        sections + runtime snapshot
  ├─ ToolScheduler          parallel/exclusive + deadline + 顺序提交
  ├─ QuestionHub            多问题/多选/pending/迟答
  ├─ ApprovalHub            allowed-once 闭集 + 审计
  ├─ ContextCompactor       阈值/checkpoint/溢出重试
  └─ GoalDriver             armed/revision/rounds
  ↓
ToolRuntime → Operit AIToolHandler → Android / Shizuku / root / 设备 shell
EventStore  → Room 或 JSONL（事件溯源，projection 纯函数）
```

**边界原则**

1. UI 只消费事件，不直接读 Agent 内部状态。
2. 工具执行器不接触 Agent；只返回 `ToolResult`。
3. 所有跨轮状态（goal、pending 问题、审批）必须可持久化/重建。
4. 任何“超时”都不能自动当成同意；任何“关闭”都不能自动选默认项。
5. 不引入 Node；协议用 Kotlin data class 表达。

## 4. 分阶段施工顺序

### P-A 交互协议（现在）

- [x] `ask_user` 多问题批次：`questions[]`、每题 `id/header/options(label/description)/multi_select`。
- [x] 用户卡片：一次多题、单选/多选、补充文本、提交/关闭/跳过。
- [x] 返回值：`{"answers":[{"id","selected":[],"custom"?}]}`，按 id 回填。
- [ ] `pending` + 迟答：超时后问题仍可答，答复作为 `user/message` 注入；恢复后可补答。
- [ ] 审批：`allowed-once | rejected | cancelled | unavailable` + `approval/asked`/`decided` 事件 + `ask|never`。
- [ ] 禁止子代理直接向用户提问（`DELEGATED_CALLER` 语义）。

**验收**：一次问 3 个问题、其中 1 个多选；关闭不等同同意；超时后仍可补答；重启 App 后 pending 可恢复。

### P-B 工具运行时（第一刀 `381ebdd2`，补 spill `6303d97d`）

已落地：

- [x] 新增 `HermesToolRuntime`：并发安全分类、每工具 deadline、模型边界输出截断。
- [x] 调度器不再维护一份散落的 `parallelizableToolNames`，统一查策略层。
- [x] 只读工具并行；shell/设备命令**不设超时**；下载串行不限时。
- [x] 超时物化为 `TIMEOUT` 结果，不抛回会话层。
- [x] 超过 48k 字符的结果保留头尾，并把全文写到 `cache/hermes/tool-spill`，路径回传模型。
- [x] 子代理分支也走统一结果截断。

未完成：

- [ ] 统一错误码（`UNKNOWN_TOOL/INVALID_ARGS/TIMEOUT/ABORTED_BEFORE_DISPATCH`）。
- [ ] `concludesTurn` / `additionalContexts` 语义。
- [ ] 取消真正中断阻塞中的 native 调用（Android 上无法强杀所有工具，只能保证结果边界）。


### P-C 上下文与压缩

- Prompt sections/contexts 注册表，每步重算 runtime snapshot。
- 压缩阈值：`min(contextWindow*0.8, ...)`，保留 16%，headroom 65536。
- `compaction/start|summary|end` + `<compacted-summary>` + checkpoint 前言。
- 捕获 `CONTEXT_WINDOW_EXCEEDED` 后压缩并重试，限制重试次数。

**验收**：长会话跨过阈值自动压缩；压缩后继续回答不丢关键决策；溢出不再直接失败。

### P-D 持久事件与恢复

- 新建 `AgentEvent`（turn/step/message/tool/question/approval/goal/compaction）。
- 事件追加 seq；`surfaceOp` 只允许 append/replace。
- projection 纯函数：`turnBoundary`、`inbox`、`goal`、`pendingQuestions`、`todo`。
- Room 仍可作为消息投影缓存；不要动现有实体/migration，先旁路 JSONL。

**验收**：杀进程后恢复；未完成 turn 有明确状态；子代理 fork 取到最后一个 turn/end 前缀。

### P-E 自主性与唤醒

- goal：`armed/disarmed`、`revision`、`roundsStarted`、最大轮数 256。
- `followup`（空闲唤醒）vs `inject`（只进下一步）区分。
- jobs/subagent settled → wake；连续唤醒预算与警告。
- 现有 `WakeRouter` 保留，补 goal round driver。

**验收**：后台作业完成后真正唤醒；用户正在输入时排队；连续自唤醒有预算。

### P-F 生态

- 技能目录：`.dsh/skills`、`.agents/skills`、`$DSH_HOME/skills`，`SKILL.md` frontmatter。
- MCP 命名 `mcp__server__tool`，server instructions 注入。
- 工具 schema 与 DSHA 对齐，Android 执行器只换实现。

## 4.1 UI 参考物对齐（独立轨道 V，不阻塞 P-B）

参考图不是“原 UI 刷黑”，是一套卡片设计语言。按下面顺序，不改业务回调：

- **V1 聊天页**：顶栏（三横线 + 小鲸鱼 + 28sp 大标题）、会话头圆角浮卡、输入区 28dp 圆角 + 14dp 外边距 + 胶囊模型 chip、空态星光每次进入重播。**已落地第一版 `6d2489ea` + `6303d97d`**；第二行功能迁移（历史/PIP/角色/并发数并入顶栏面板）尚未做。
- **V2 抽屉**：大标题 + 分段胶囊（角色卡/工作区）+ 新建对话胶囊 + 选中项淡蓝条 +
  底部工具胶囊。
- **V3 设置**：首页 7 个分区玻璃卡 + 搜索；22 个子页全部保留为下钻页。
- **V4 启动/引导**：轻量首帧、一束光、鲸鱼落点小图标；权限引导 3 页只换视觉、流程和文案不动。

约束：每个阶段只动 `onClick` 的外层视觉，禁止改 ViewModel/Repository 调用；每阶段 1 提交、1 CI、1 覆盖安装。

## 5. 这一轮已落地

提交 `b57adc36`：

- `ask_user` 协议/执行器/UI 多问题改造。
- 状态栏图标反色修复（深色背景用浅色图标）。
- 左上角恢复三横线，标题按参考图放大。
- 启动动画恢复低强度斜向光；DEEPSEEK/HARNESS 改为先后替换。

## 6. 明确不做

- 不把 Node/Cordis 运行时打进 APK。
- 不为了“像 DSHA”改掉 Operit 的 Room 实体和既有迁移；事件层先旁路。
- 不让 UI 直接调用工具执行器；必须经 ToolScheduler。
- 不把“超时/关闭/无回答”当成用户同意。

## 7. 参考源码位置

- `/usr/local/lib/node_modules/@deepseek-ai/dsh-agent-loop/lib/index.js`
- `/usr/local/lib/node_modules/@deepseek-ai/dsh-tools/lib/index.js`
- `/usr/local/lib/node_modules/@deepseek-ai/dsh-tool-ask-user/lib/index.js`
- `/usr/local/lib/node_modules/@deepseek-ai/dsh-user-questions/lib/index.js`
- `/usr/local/lib/node_modules/@deepseek-ai/dsh-tool-ask-user/README.md`
- `/usr/local/lib/node_modules/@deepseek-ai/dsh-compaction-basic/lib/index.js`
- `/usr/local/lib/node_modules/@deepseek-ai/dsh-goal/lib/index.js`
