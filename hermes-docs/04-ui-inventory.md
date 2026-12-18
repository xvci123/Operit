# Hermes 界面全量清单 · 数据 / 模块 / 插件化 / 能力对照

> 这份东西回答三件事：
> 1. 核心能往外吐什么数据（界面要显示的全部）
> 2. 电脑上的界面长什么样（我们要还原的全部模块）
> 3. 界面怎么做到"被插件改"

---

# 一、核心能吐出的全部数据：57 种事件

DSHA 的会话事件表（`KNOWN_SESSION_EVENT_TYPES`）是完整清单。
SDK 通道用 `session.event` 这一个信封把 57 种全推出来——**我们现在只接了 6 种**，其余 51 种全丢。

## 1. 对话主体
| 事件 | 内容 | 界面用途 |
|---|---|---|
| `user/message` | 用户消息 | 气泡 |
| `assistant/message` | 助手完整消息 | 气泡 |
| `assistant/attempt` | 一次尝试（可能重来） | 分段/重置流式状态 |
| `turn/start` / `turn/end` | 回合起止 | 转圈/停止按钮 |
| `step/start` / `step/end` | 步骤 | 时间轴上的节点 |

## 2. 思考与流式
| 来源 | 内容 |
|---|---|
| `agent/assistant-stream`（进程内事件，要靠自写插件转发） | `text-delta` / `reasoning-delta` / `tool-call-delta` |
| 我们的 `stream-relay.mjs` | 已经把它转成 `{kind:'text'|'reasoning', text}` 推到 8789 端口 |

## 3. 工具调用
| 事件 | 内容 | 界面用途 |
|---|---|---|
| `tool/call` | 工具名 + 参数 + callId | 工具卡片（执行中） |
| `tool/result` | 结果 / 错误 / isError | 工具卡片（完成/失败） |
| `tool/ptc-dispatch` / `-start` | 并行工具分发 | 并行卡片分组 |
| `todo/write` | **待办列表全文** | 待办面板 |
| `tool-workflow/run-start` `run-end` `agent-start` `agent-end` | 工作流 | 工作流运行卡片 |

## 4. 计划与目标
| 事件 | 用途 |
|---|---|
| `plan/mode` | 计划模式开关状态 |
| `goal/change` | 目标变更（目标是有轮次的长期任务） |

## 5. 审批（必须双向）
| 事件 | 用途 |
|---|---|
| `approval/asked` | 弹窗问"要不要执行这条命令" |
| `approval/decided` | 用户的选择结果 |
| `approval/policy` | 当前审批策略 |

## 6. 上下文 / 压缩 / 推送
| 事件 | 内容 | 界面用途 |
|---|---|---|
| `compaction/start` | 开始压缩 | 顶部提示"正在整理上下文" |
| `compaction/prune` | 剪掉了哪些工具结果 | 折叠提示 |
| `compaction/summary` | 压缩后的摘要 | 可展开查看 |
| `compaction/end` | 结束 | — |
| `request/context` | 本次请求的上下文统计 | 底部的 token 条 |
| `request/header` | 请求头 | 调试面板 |
| `image/offload` | 图片被移出上下文 | 提示 |
| `llm/retry` / `llm/retry-started` | 模型重试 | 小字提示 |

## 7. 会话与设置态
| 事件 | 用途 |
|---|---|
| `session/title` | 会话标题（自动生成的） |
| `session/title-llm-request` | 标题生成请求 |
| `session/created` | 新会话 |
| `session/end-seed` | 会话收尾种子 |
| `model/selection` | 切模型 |
| `agent-preset/selected` | 选智能体预设 |
| `permission/preset` | 权限预设变更 |
| `sandbox/mode` | 沙箱模式变更 |

## 8. 子智能体 / 团队
| 事件 | 用途 |
|---|---|
| `subagent/catalog` | 可用的子智能体目录 |
| `subagent/descriptor` | 某个子智能体的描述 |
| `subagent/end` | 子智能体结束 |
| `team/member` | 团队成员 |
| `team/message/queued` / `delivered` | 成员间消息 |
| `team/task` | 团队任务 |

## 9. 产出物与工作区
| 事件 | 用途 |
|---|---|
| `deliverables/presented` | 需要展示给用户的文件（图片/文档/表格） |
| `workspace/changes` | 文件改动的 diff |
| `feedback/record` `message-put` `message-delete` | 消息反馈（点赞/踩/编辑） |

## 10. 命令与钩子
| 事件 | 用途 |
|---|---|
| `command/run` / `command/done` | 斜杠命令 |
| `hook/invoked` / `hook/result` | 钩子触发 |
| `schedule/change` | 日程变更 |
| `web/deepseek-search-llm-request` | 联网搜索请求 |

---

# 二、电脑上的界面模块（DSHA 官方前端，共 50 个包）

每一个包 = 一块界面。这就是"要还原的全部"。

## 骨架
| 包 | 作用 |
|---|---|
| `dsh-client-ui-layout` | 整体布局（左右栏、主区） |
| `dsh-client-ui-slots` | **插槽注册表（插件改界面的根）** |
| `dsh-client-ui-renderer` | 渲染器 |
| `dsh-client-ui-primitives` | 基础组件库 |
| `dsh-client-ui-theme` | 主题 |

## 聊天主体
| 包 | 作用 |
|---|---|
| `dsh-client-ui-chat` | 聊天页（1.1MB，最大的一个） |
| `dsh-client-ui-conversation` | 会话列表 |
| `dsh-client-ui-session` | 当前会话 |
| `dsh-client-ui-message-feedback` | 消息点赞/踩 |
| `dsh-client-ui-attachment` | 附件 |
| `dsh-client-ui-reference` | @ 引用 |
| `dsh-client-ui-input-trigger` | 输入框的 `/` 和 `@` 触发 |
| `dsh-client-ui-commands` | 斜杠命令 |
| `dsh-client-ui-trajectory` | 执行轨迹（步骤时间轴） |
| `dsh-client-ui-tool` | 工具调用卡片 |

## 智能体
| 包 | 作用 |
|---|---|
| `dsh-client-ui-agent-preset` | 智能体预设选择 |
| `dsh-client-ui-subagent` | 子智能体面板 |
| `dsh-client-ui-plan` | 计划模式 |
| `dsh-client-ui-goal` | 目标（长期任务） |
| `dsh-client-ui-workflow-run` | 工作流运行 |
| `dsh-client-ui-jobs` | 后台任务 |

## 交互
| 包 | 作用 |
|---|---|
| `dsh-client-ui-approval` | 审批弹窗 |
| `dsh-client-ui-user-questions` | 向用户提问 |
| `dsh-client-ui-permission-presets` | 权限预设 |
| `dsh-client-ui-model-selection` | 模型选择 |
| `dsh-client-ui-skill` | 技能 |
| `dsh-client-ui-schedule` | 日程 |

## 栏 / 面板
| 包 | 作用 |
|---|---|
| `dsh-client-ui-sidebar` | 侧边栏 |
| `dsh-client-ui-sidebar-right` | 右侧栏 |
| `dsh-client-ui-sidebar-files` | 文件树 |
| `dsh-client-ui-sidebar-browser` | 内置浏览器 |
| `dsh-client-ui-sidebar-terminal` | 终端 |
| `dsh-client-ui-sidebar-documentpreview` | 文档预览 |
| `dsh-client-ui-workspace` | 工作区 |
| `dsh-client-ui-deliverables` | 交付物展示 |
| `dsh-client-ui-directory-picker-browse` / `-native` | 目录选择 |
| `dsh-client-ui-open-in-app` | 用其它应用打开 |

## 设置（7 个）
`settings` 总页 · `settings-general` 通用 · `settings-models` 模型 · `settings-account` 账户 ·
`settings-agent-loop` 智能体循环 · `settings-shell` 终端 · `settings-subagent` 子智能体 ·
`settings-plugins` 插件 · `settings-plugin-inventory` 插件清单 · `settings-session-log` 会话日志

## 其它
`dsh-client-ui-cordis` 插件运行时面板 · `dsh-client-ui-plugin-manager` 插件管理 ·
`dsh-client-ui-brand-official` 官方品牌 · `dsh-client-ui-shortcuts` 快捷键 ·
`dsh-client-ui-cordis` 等

---

# 三、界面怎么做到"被插件改"

## 电脑上 DSHA 怎么做
前端是 React，有一套 **SlotMap 插槽注册表**：
插件用 `declare module` 把组件注册进某个槽位，主界面渲染时按槽位取组件。
所以插件的界面不是"改"主界面，是**往预留的位置里塞**。

## 手机上现成的两套基础设施

### A. Operit 的 Compose DSL（已存在，可直接用）
`ui/common/composedsl/` 共 11212 行，能干这些：
- 插件返回 JSON `{tree, state, memo}`，App 把它渲染成真 Compose
- 支持 **70+ 个组件**：Column/Row/Box/LazyColumn/Text/TextField/Switch/Checkbox/Button/Card/
  Icon/Slider 类/进度条/Snackbar/各种 Chip/Drawer/NavigationBar/Tab/RadioButton/Scaffold/
  PullToRefresh/Image/SelectionContainer/BasicText…
- 支持动作回调：节点里塞 `__actionId`，点击回调到插件
- 支持状态回传：`state` / `memo`
- 有调试快照（改了能 dump 出来看）

入口在 `ToolPkgComposeDslScreen.kt`，插件包里声明 `compose_dsl` 脚本即可。

### B. DSHA 的 stream-relay 通道（已经通了）
插件跑在 node 里，可以往 8789 端口推任何 JSON。现在只推 `text`/`reasoning` 两种，
**改成推 UI 描述就是完整的"插件改界面"**。

## 建议的落地方式
```
DSHA 插件（node）
   └─ 往 stream-relay 推 {kind:'ui', slot:'tool-card', tree:{...}}
        └─ App 收到 → 交给 Operit 的 ComposeDsl 渲染器 → 塞进对应槽位
```
槽位先定这几个就够起步：
`chat-top` 顶栏 · `chat-message` 消息气泡 · `chat-tool` 工具卡片 ·
`chat-composer` 输入区上方 · `chat-bottom` 底部 · `sidebar` 侧栏 · `settings` 设置项

**这套做出来，就等于把 DSHA 的 SlotMap 搬到了手机上**，而且插件只写 JSON，不用写 Kotlin。

---

# 四、核心能力对照：齐不齐

## 装进 APK 的（`dsh-base` 93 个包 + `dsh-sdk-app` 6 个）

| 能力 | 包 | 齐不齐 |
|---|---|---|
| 智能体主循环 | `dsh-agent` `dsh-agent-loop` `dsh-agent-instructions` | ✅ |
| 智能体预设 | `dsh-agent-preset` `dsh-agent-preset-registry` | ✅ |
| 子智能体 | `dsh-subagent` `dsh-subagent-fork-in-process` `dsh-subagent-spawn-in-process` `dsh-tool-subagent` | ✅ |
| 上下文压缩 | `dsh-compaction` `-basic` `-image-offload` `-tool-result-pruner` | ✅ |
| token 计量 | `dsh-token-meter` `dsh-output-retention` `dsh-spill` `-policy` | ✅ |
| 会话持久化 | `dsh-session-persistence-jsonl` `dsh-session-query-sqlite` `dsh-session-projection` | ✅ |
| 会话标题 | `dsh-session-title` `-first-prompt-llm` | ✅ |
| 工具 | `tool-bash` `tool-fs` `tool-fs-search` `tool-web` `tool-todo` `tool-present` `tool-skill` `tool-goal` `tool-jobs` `tool-workflow` `tool-ralph` `tool-cordis` `tool-ask-user` `tool-str-replace-editor` | ✅ |
| 审批 | `dsh-user-approval` `dsh-permission-presets` | ✅ |
| 计划模式 | `dsh-plan-mode` | ✅ |
| 目标 | `dsh-goal` `dsh-goal-round-driver` | ✅ |
| 技能 | `dsh-skill` `dsh-skill-filesystem` `dsh-skill-office` | ✅ |
| MCP | `dsh-mcp-client` `dsh-mcp-resources` | ✅ |
| 钩子 | `dsh-hook-protocol` `dsh-hooks-claude-code` `dsh-hooks-codex` | ✅ |
| 沙箱 | `dsh-sandbox` `-local` `-policy` `dsh-fs-sandbox` | ✅ |
| 模型 | `dsh-llm` `dsh-llm-deepseek*` `dsh-llm-retry` | ✅ |

## 被砍掉没进 APK 的（打包脚本 `pack-dsh.sh` 里排除的）

```
dsh-client*                    ← 全部 50 个界面包，34.3 MB
dsh-web-frontend               ← Web 前端静态资源，5.9 MB
dsh-office-to-pdf / libreoffice* ← Office 转换
dsh-experimental-browser-use*   ← 浏览器控制
dsh-experimental-computer-use*  ← 电脑控制
dsh-experimental-speech*        ← 语音转文字
```

**结论：后端能力是齐的，一个不缺；缺的是整个界面层。**
所以"手机上跟电脑一模一样"做不到——不是能力不够，是**前端根本没打进去**。

补回去的代价：+40 MB（318 → 358 MB），可以让 APK 变成"完整的 DSHA"。

---

# 五、结论：三条路，选一条

| 方案 | 做法 | 优点 | 代价 |
|---|---|---|---|
| **A 原生重写** | 把 50 个界面模块用 Compose 重做，事件全接 | 手感最好、最省内存、和 Operit 风格统一 | 工作量最大，要一直追官方更新 |
| **B WebView 跑官方前端** | 把 `dsh-client*` + `dsh-web-frontend` 打回去，手机起 web server，WebView 加载 | **和电脑 100% 一模一样**，插件天然能改界面，官方更新自动跟 | +40MB、内存吃紧（现在只剩 1.1G）、触屏体验要调 |
| **C 混合** | 原生壳 + WebView 区 | 折中 | 两套东西要维护 |

## 我的判断
- 你要的"跟电脑一模一样"+"插件能改界面"，**只有 B 是天然满足的**，因为电脑上本来就是那么做的。
- 但手机内存只剩 1.1 GB，WebView + node + React 前端能不能扛住，得先做一次实测。
- 如果实测扛不住，走 A，但插件改界面用 Operit 现成的 Compose DSL（11212 行白拿）。

先测 B 能不能跑起来，再决定，比现在纠结强。
