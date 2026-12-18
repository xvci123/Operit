# DSHA 核心能力总清单（从 233 个机制包扫出来的）

> 来源：本机安装树 `@deepseek-ai/` 下全部非界面包，逐个读 `package.json` 的描述后归类。
> 目的：一眼看清“它都有什么”，再决定哪些搬、哪些改、哪些不搬。
> 判断列：`搬` = 语义可等价移植；`改` = 能做但要换实现；`不搬` = 不该或没必要。
> 我们现状：`有` = 已落地；`半` = 部分/近似；`无` = 没做。

---

## 1. Agent 主体（骨架）

| 能力 | 它管什么 | 我们 | 判断 |
|---|---|---|---|
| agent | Agent 接口、注册表、状态、事件词表 | 半 | 改 |
| agent-loop | **一轮/一步的主循环**：turn/step 相位、中止、错误闭合 | 半（递归实现，无回合边界） | **改（最重要）** |
| agent-preset / registry | 用配置声明"一个 Agent 由哪些能力组成" | 无 | 改 |
| agent-default-model | 默认模型选择 | 有（原包） | 搬 |
| agent-instructions | 读 AGENTS.md / CLAUDE.md 之类工作区说明 | 半 | 搬 |
| ralph（tool-ralph） | "Ralph 循环"：反复开新 Agent 推进同一任务 | 无 | 搬 |

## 2. 会话与事件（可溯源的地基）

| 能力 | 它管什么 | 我们 | 判断 |
|---|---|---|---|
| session | **append-only 事件日志 + surface 投影（模型只看得到五类消息）** | 半（账本是旁挂的，不参与派生） | **改** |
| session-persistence(-jsonl) | 会话落盘、独占写、flush 屏障、崩溃修复 | 半（Room 是真相源） | 改 |
| session-projection(-cache) | 投影注册表 + 持久缓存 | 无 | 搬 |
| session-query(-sqlite) | 会话检索（SQLite FTS5） | 半（原包有聊天搜索） | 改 |
| session-format-v0→v4 | 事件格式迁移链 | 无 | 搬（思路） |
| session-title / -llm | 会话标题（首条消息生成） | 有 | 搬 |
| session-stats / turn-outline | 统计与回合大纲投影 | 无 | 搬 |
| session-reference | 跨会话引用（把别的会话快照喂给模型） | 无 | 改 |
| session-checkpoint-policy | 在"请求模型前/工具副作用前"落检查点 | 无 | 搬 |
| chunked-list / atomic-write / deque | 追加列表、原子写文件、环形双端队列 | 无 | 搬（工具函数） |

## 3. 模型接入

| 能力 | 它管什么 | 我们 | 判断 |
|---|---|---|---|
| llm | 中立的模型服务接口 | 有 | 搬 |
| llm-deepseek / -account / -api-key / -pi-ai | DeepSeek 适配器与两种鉴权 | 有（原包多家） | 搬 |
| llm-retry | 请求失败重试策略（退避、可重试码） | 半 | 搬 |
| token-meter | **Token 计量（路由价 + 启发式价）** | 半（估算） | **搬** |
| compaction-image-offload | 超预算的图片换成占位符并重试 | 无 | 搬 |

## 4. 工具系统

| 能力 | 它管什么 | 我们 | 判断 |
|---|---|---|---|
| tools | **工具注册表 + 执行管线（四段：prepare/dispatch/finalize/finish）** | 半 | **改** |
| tool-bash / -pwsh | 命令工具（含后台、沙箱升级） | 有 | 搬 |
| tool-bash-persistent / -pwsh-persistent | 常驻会话式命令 | 有 | 搬 |
| tool-fs | 读/写/改文件 | 有 | 搬 |
| tool-fs-search | glob / grep（自带 ripgrep） | 有 | 搬 |
| tool-str-replace-editor | 查看/创建/整行替换/插入 | 有 | 搬 |
| tool-web | web_search / web_fetch | 有 | 搬 |
| tool-ask-user | 向用户提问 | 有 | 搬 |
| tool-todo | 待办清单（写进事件日志） | 无 | 搬 |
| tool-present | 交付文件（让产物出现在界面上） | 无 | 搬 |
| tool-skill | 加载技能 | 无 | 搬 |
| tool-subagent / -control | 派子代理 / 对子代理说话与中断 | 半 | 改 |
| tool-goal | 目标工具 | 无 | 搬 |
| tool-jobs | 作业输出/列表/终止 | 有 | 搬 |
| tool-workflow | 跑 JS 编排脚本 | 无 | 改 |
| tool-cordis | 运行时自省（给插件开发用） | 无 | 不搬 |
| tool-call-timeout-policy | 按工具的声明式超时 | 半 | 搬 |
| tool-workspace-dependencies | 提供内置 Python/Node/pnpm 的绝对路径 | 无 | 改 |
| tools 的 restrict / guard | 工具白名单与单调守卫 | 无 | **搬** |

## 5. 执行层

| 能力 | 它管什么 | 我们 | 判断 |
|---|---|---|---|
| shell / bash-local / bash-sandbox | 命令执行的抽象与两种实现（受限/沙箱） | 有 | 搬 |
| subprocess(-local) | 进程组管理、有界输出、spill 落盘 | 有 | 搬 |
| terminal / terminal-bash | 常驻 PTY 会话 | 有 | 搬 |
| timeout | 超时/截止时间原语（可分类原因） | 半 | 搬 |
| native-command | 不经过 shell 直接起进程/开路径 | 半 | 搬 |
| output-retention / spill / spill-local / spill-policy | **超长输出的回收与预算** | 半 | **改** |

## 6. 后台作业

| 能力 | 它管什么 | 我们 | 判断 |
|---|---|---|---|
| jobs / jobs-local | 作业注册表（归属隔离、轮询、取消、结算、awaited） | 有 | 搬（补三处缺口） |

## 7. 子代理与多智能体

| 能力 | 它管什么 | 我们 | 判断 |
|---|---|---|---|
| subagent | 子代理抽象（具名 provider、深度、描述符、目录、可续期） | 有 | 搬 |
| subagent-spawn / -fork / driver | 两种派法（空对话 / 继承父日志前缀） | 有 | 改（fork 切点） |
| experimental-agent-team(+profile, +tool) | **常驻团队**：成员表、邮箱、共享任务图 | 无 | 不搬（手机不做常驻团队） |

## 8. 目标 / 计划 / 命令 / 技能

| 能力 | 它管什么 | 我们 | 判断 |
|---|---|---|---|
| goal / goal-round-driver | **同一会话内的事件化目标 + 竞态防护的续跑驱动** | 无 | **搬** |
| plan-mode | 计划模式（进/出、用户审阅） | 无 | 搬 |
| commands / command-compact / -goal / -feedback | 斜杠命令注册表与几个内置命令 | 无 | 搬 |
| skill / skill-filesystem / skill-office / skill-badge / tool-skill | 技能提供者与技能工具 | 无 | 搬 |

## 9. 上下文与压缩

| 能力 | 它管什么 | 我们 | 判断 |
|---|---|---|---|
| compaction / compaction-basic | 压缩策略 + LLM 摘要后端 | 有 | 改（三处口径） |
| compaction-tool-result-pruner | **老工具结果头/中/尾裁剪** | 半（做了简化版） | 搬 |
| system-prompt | 系统提示词的 section/context/variable/tools 注册与拼装 | 有（原包） | 改 |
| persona | 部署人格段落 | 有 | 搬 |
| time-context / tmux-context | 每一步注入"现在几点/过了多久" | 无 | 搬（时间）/不搬（tmux） |

## 10. 审批 / 沙箱 / 权限

| 能力 | 它管什么 | 我们 | 判断 |
|---|---|---|---|
| user-approval | 一次性授权决策（四态、fail-closed） | 无 | 改 |
| permission-presets | 权限档位（一套产品级权限） | 有 | 搬 |
| sandbox / sandbox-local / -policy / -windows-acl / -ssh | 进程沙箱（bwrap/landlock/ACL） | 无 | **改（Android 无 bwrap，换策略表+名单）** |
| fs-sandbox / fs-observation-policy | 写围栏 + 读后写（版本 CAS） | 无 | 改 |
| hooks-claude-code / -codex / hook-protocol | 兼容 Claude Code / Codex 的 hook 拦截 | 无 | 不搬 |
| experimental-auto-review | 逐工具 LLM 复核 | 无 | 不搬 |

## 11. 文件与工作区

| 能力 | 它管什么 | 我们 | 判断 |
|---|---|---|---|
| fs / fs-local / fs-ssh | 文件系统抽象与本地/远程实现 | 有 | 搬 |
| workspace / workspace-changes | 工作区实体 + **每轮改了哪些文件（git 快照）** | 半 | **搬** |
| file-reference(-local) | `@文件` 引用与模糊索引 | 无 | 搬 |
| util-workspace-path | 路径显示与规范化 | 有 | 搬 |

## 12. 触发与定时

| 能力 | 它管什么 | 我们 | 判断 |
|---|---|---|---|
| schedule | 宿主持久化提醒（管理页 + 原会话投递） | 半（原包有工作流定时） | 搬 |

## 13. 工作流与代码执行

| 能力 | 它管什么 | 我们 | 判断 |
|---|---|---|---|
| workflow / workflow-ptc | 工作流引擎（跑 JS 编排，扇出子代理） | 无 | 改 |
| ptc-runtime / -node / experimental-ptc-runtime-python | 沙箱化的 Node/Python 代码执行 | 无 | 不搬 |

## 14. 插件体系

| 能力 | 它管什么 | 我们 | 判断 |
|---|---|---|---|
| plugin-manager | 插件与 bundle 的装/启/停（CLI、Web、工具三面共用） | 半（原包有插件市场） | **搬** |
| cordis-host-runner / -client-runner | 动态插件的宿主侧/浏览器侧运行器 | 无 | 改 |
| agent-preset-registry / config-editor | 预设注册与配置改写 | 无 | 搬 |
| hmr / package-manifest / lazy-require | 热重载、清单类型、惰性加载 | 无 | 不搬 |
| plugin-package-inventory-deepseek | 把插件清单上报给官方 API | 无 | 不搬 |

## 15. 对外接口（我们多半不需要）

| 能力 | 它管什么 | 我们 | 判断 |
|---|---|---|---|
| acp / acp-app | 用 JSON-RPC 走 stdio 驱动 Agent | 无 | 不搬 |
| sdk-* / sdk-protocol / sdk-jsonrpc-server | SDK 与 JSON-RPC 协议 | 无 | 不搬 |
| api-gateway / api-remotes / api-session-controller / api-job-controller / api-settings-controller / api-terminal-controller / api-workspace-controller / api-account-controller | 给 Web 前端用的 Remote 接口层 | 无 | 不搬（那是网页壳的零件） |
| typert-* | 编译期类型反射与 Zod schema 生成 | 无 | 不搬 |
| host-webserver / host-frontend-static / host-* | 静态站点与 web 服务 | 无 | 不搬 |

## 16. 存储与凭据

| 能力 | 它管什么 | 我们 | 判断 |
|---|---|---|---|
| storage / storage-domain / storage-json | 存储中枢（命名后端 + 域 KV） | 半 | 改 |
| credentials / credentials-local | 凭据抽象（settings 只存引用） | 有（原包） | 搬 |
| attachment / attachment-local | 附件不可变存储（内容寻址） | 半 | 搬 |
| home-paths / launch-environment | 路径与启动环境记录 | 无 | 搬 |

## 17. 遥测与反馈

| 能力 | 它管什么 | 我们 | 判断 |
|---|---|---|---|
| otel / session-telemetry(-otel) / host-product-telemetry | 事件遥测上报 | 无 | 不搬 |
| message-feedback / command-feedback | 对回答点赞点踩（写进事件日志） | 无 | 搬 |
| anonymous-user-id | 匿名用户标识 | 无 | 不搬 |

## 18. 语音 / 浏览器 / 电脑操作（多为实验）

| 能力 | 它管什么 | 我们 | 判断 |
|---|---|---|---|
| experimental-speech-to-text(+sensevoice, +api) | 语音转文字（本地 ONNX / 云） | 半（原包有语音，我拆掉了离线模型） | 改 |
| browser-use / experimental-browser-use-* | 用浏览器（chrome-devtools / playwright / stagehand） | 半（原包有 WebView 浏览器） | 改 |
| computer-use / experimental-computer-use-* | 桌面式"看屏幕点鼠标" | 半（原包有无障碍自动化） | 改 |

## 19. 办公 / 其它

| 能力 | 它管什么 | 我们 | 判断 |
|---|---|---|---|
| office-to-pdf / libreoffice-kit(-wasm) | Office 转 PDF | 无 | 不搬 |
| util-code-language / util-crypto / util-time / util-values | 语言映射、UUID/编码、时区、值原语 | 有 | 搬 |
| invariants | 运行期不变量注册表（坏了就直接炸） | 无 | **搬（做成断言）** |

---

## 一句话总览

- **它的强项**：事件溯源（会话即日志）、工具管线（四段 + 并发保序）、作业与唤醒、子代理、压缩、目标、计划、技能、审批沙箱、插件体系。
- **它的“网页壳”零件**（api-*、host-*、typert-*、acp/sdk）：**我们不搬**，因为界面必须是原生的。
- **它的实验区**（团队、浏览器、电脑操作、语音、PTE/PTC、office）：按需挑，不整体搬。
- **对我们最关键的六件**：① agent-loop 的 turn/step 边界 ② session 事件溯源 ③ tools 四段管线与并发保序 ④ goal 续跑 ⑤ compaction 三处口径 ⑥ 作业的归属隔离与预算降级。

---

## 我们现在的差距（按这份清单）

| 现状 | 数量 | 代表 |
|---|---|---|
| 已有且够用 | 约 25 项 | 命令、文件、搜索、网页、提问、模型接入、权限档位 |
| 有但要改口径 | 约 12 项 | 压缩、作业、子代理、工具管线、会话、输出回收 |
| 完全没有 | 约 30 项 | 目标、计划、命令系统、技能、待办、交付卡、变更卡、事件溯源、审批、沙箱策略、工作区变更 |
| 明确不搬 | 约 20 项 | api/host/typert/acp/sdk、遥测、PTC、常驻团队、office、hook 兼容 |
