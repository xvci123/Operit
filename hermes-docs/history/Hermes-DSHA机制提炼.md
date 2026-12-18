# DSHA 机制提炼（七路源码分析合成）

> 用途：这份不是“机制全书”，是**可施工的提炼**——每个机制只留三件事：**它靠什么成立**、**我们能不能搬**、**搬的时候必须补什么**。
> 证据基础：本机安装树 `/usr/local/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/`，七份源码分析（agent-loop / tools / jobs+wake / compaction / subagent / goal+plan+cmd+skill / session-events / approval+sandbox）。
> ⚠️ 本机安装被第三方补丁层（`dsh-purge`）改写过：**凡涉及审批、沙箱、文件围栏、hook 的“默认值”，一律以上游 `.dshpurge.bak` 为准**，照本机现值搬等于把拆掉的安全锁当设计。
> 配套：《Hermes-DSHA核心能力清单.md》（233 个机制包的归类）。

---

## 0. 一句话架构

**薄内核 + 一切皆插件**：`cordis` 提供插件与服务容器；`dsh-agent-loop` 是唯一的驱动器；**会话日志是唯一真相源**（消息、投影、压缩、目标全部由事件折叠而来）；工具、作业、压缩、子代理、目标、命令、技能全是插件，各自往 `ctx` 上挂服务。

我们的现状是反面：**单体 App + Room 为真相源 + 机制写死在 Kotlin 里**。这条差别决定了后面每一条“必须补什么”。

---

## 1. 一轮对话（agent-loop）

**靠什么成立**：`turn / step` 两级边界 + 一个可持久重放的 inbox（`next-turn` / `next-step`）+ 每步都从日志重建请求。

| 关键点 | 内容 |
|---|---|
| 相位 | `idle` / `running` / `maintenance`；`status` 只有 idle、running 两个值，**maintenance 算 idle** |
| 三种投递 | `followup` → next-turn + 唤醒；`steer` → next-step + 唤醒；`inject` → next-step **不唤醒** |
| 领取 | 每步开始清空整个 next-step，再（仅 turn 起点）取一条 next-turn；清空=纯删除，取消=打 `canceled` 标 |
| 必闭合三账 | `step/end`（finally）、未完成工具的合成结果、`turn/end`（finally） |
| 硬不变量 | 请求必须等于“从日志折叠出的消息”；失败也计入已提交 |

**能搬**：inbox 折叠、turnBoundary 折叠、`turn()/step()` 骨架、finally 闭合顺序、恢复期合成闭合事件（纯函数）。
**要改**：waterfall 拦截点（pre-step / request / request-error）要自建责任链；工具调度器（并发 + 保序提交）必须重写；累计 token / 请求头折叠要重写。
**不可能**：`Object.freeze` 当证明；`AsyncLocalStorage` 的精确归因；cordis fiber 的 effect 回滚顺序。

**我们必须补的坑（最重要的三条）**：
1. 我们现在是**递归调用**（`processStreamCompletion → handleToolInvocation → processToolResults → 再请求`），没有回合边界 → 插件、压缩、目标全都无处挂。
2. 没有 `pre-step` 这个“组装完提示词、发请求之前”的钩子 → 计划模式、技能目录、运行时上下文都做不了。
3. 没有“请求必须等于日志折叠结果”的断言 → 出错只能靠猜。

---

## 2. 工具系统（tools）

**靠什么成立**：`defineTool` 契约 → 极窄的 JSON-Schema 子集校验 → 分层注册表（同层重名**抛错**，跨层近者遮蔽）→ 四段执行（prepare / dispatch / finalize / finish）→ **只有 dispatch 并发，提交严格按模型顺序**。

| 关键点 | 内容 |
|---|---|
| 并发判定 | **fail-closed**：只有显式声明“并发安全”才并行；**bash 未声明 → 天然串行** |
| 保留名 | 只有 `run_code`（PTC 模式用） |
| 输出四道闸 | 执行器每流 64KB + spill 落盘 → 工具自身窗口（read 2 万行/1MiB；grep 250 条）→ 输出契约校验 → token 预算闸（`maxInlineTokens`） |
| 超时 | 两套：声明式 `tool.timeoutMs`（全树只有 grep/glob 用，30s）+ 执行器预算（bash 120s/上限 600s） |
| 取消 | 已启动的工作**不放弃**，drain 到静止再定结论；`ABORTED` vs `ABORTED_BEFORE_DISPATCH` 靠 `bodyInvoked` 区分 |
| 失败 | 错误码放在结果里（不是异常）；失败也写进日志；**全程无自动重试** |

**能搬**：Schema 子集编译/校验、分层注册表、restrict/guard 单调性、错误码、post-execute 决策、render 与 presentationMeta 分离。
**要改**：取消语义（Kotlin 默认“取消即中断”，与它相反，需 `NonCancellable` + 显式标志）；并发 + 保序（`Semaphore` + 按 index 提交 + 自建不变量断言）；无损 JSON 边界。
**不搬**：PTC 模式、审批旁路形态、`[POLICY_BLOCKED]` 的“可以换法子重试”文案、bash 超时转后台、pruner 的 surfaceOp replace（要按我们模型重做）。

**我们必须补的坑**：
1. 注册是 `ConcurrentHashMap` **静默覆盖** → 改成同层抛错 + 保留名。
2. 参数是扁平字符串对，**没有 schema 校验** → 补一层。
3. **没有 per-tool 超时、没有并发分类、没有按序提交**。
4. 输出只有单点常量截断，没有落盘回收、没有 token 预算、没有中间裁剪。

---

## 3. 后台作业 + 唤醒（jobs / wake）

**靠什么成立**：内存 ring（绝对字节偏移 + 单调游标）+ `settle` 首赢 + `awaited` + **6 重短路抑制链** + `idle→followup / busy→inject`，**预算耗尽降级为 inject，不丢弃**。

| 关键点 | 内容 |
|---|---|
| 状态机 | `running / stopping / completed / killed / failed`；`stopping` 不是终态（仍占配额） |
| awaited 精确语义 | **只在“结算那一刻有没有活跃等待者”**；普通 `read()` 不置位 |
| 抑制通知 6 条 | 模型自己杀的 / awaited / teardown / 无 owner / owner 已不在 / 非 settled |
| 预算 | 配置未填 → **无上限**；只在 followup 时 +1；**只有真实用户消息被领取才清零** |
| 结算顺序 | 清 progress → trim → 释放等待者 → markSettled → 宣告（awaited）→ 上报输出 |

**能搬**：状态机、首赢 settle、抑制链、idle/busy 结构、预算降级出口、按 owner 分桶的并发与淘汰。
**要改**：`awaited` 要拆成两个标志（`awaitedByWaiter` 抑制通知 / `consumed` 作废排队）；`stopping` 要加超时看门狗；ring 换成“已产出总字符数”作绝对游标（我们现在用全量重建 + 插入省略提示，游标会漂移）。
**不搬**：字节级 UTF-8 裁剪、作用域分层事件路由、final-output 一次性交付。

**我们必须补的坑（三条硬伤）**：
1. **没有归属校验**：`read/kill` 不比 `ownerChatId`，id 可猜 → 跨会话越权。
2. **抑制链缺三条**（teardown / owner 已亡 / 模型自杀）→ 误杀静默、往已删会话投唤醒。
3. **预算只计数不刹车** → 空闲时无限开新轮；要改成“到阈值后降级 inject”。

---

## 4. 上下文压缩（compaction）

**靠什么成立**：`thresholdTokens = floor(min(窗口×比例, 消息预算−预留守))`；保留尾部按占比；**折叠边界吸附到“工具调用/结果配对平衡”的位置**；**日志当锁**（未配对的 start = busy）；摘要必须更小（比 token 且含外框）。

| 关键点 | 内容 |
|---|---|
| 参数默认 | 比例 0.8、预留 65536、保留 0.16、摘要输出上限 = 预留 |
| 三条保护 | 选择期向后挪到平衡点 / 校验期两端硬校验 / 提交后复核 |
| 锁 | 倒序扫“最近未配对 start”与“最新生命周期边界”；超时**不是**判定手段 |
| 失败六类 | busy / cancelled / changed / summary / commit / persistence；任何失败都写恰好一次 end |
| 摘要更小 | 左边=带外框摘要的启发式价，右边=被折段的路由价；**门槛不是“比原文短”** |

**能搬**：阈值公式、配对平衡、区间选择、收缩校验、剪枝器（8192/4096/1024、按 Unicode 码点切）、失败分类与“恰好一次闭合”。
**要改**：保留尾部要和我们同一套估算；锁改成“生命周期边界”而非 10 分钟超时；事件载荷要补 `shadowedSeqs` / 双侧估价。
**不搬**：cordis 不变量插件、KV cache 前缀复用、多路由策略表、whole-surface 强校验。

**我们必须补的坑**：① 折叠**没有配对保护**（会把调用和结果拆开）；② “摘要更小”比的是字符、不含外框；③ 锁靠 10 分钟超时猜，长压缩会被误判并导致两个压缩并行。

---

## 5. 子代理（subagent）

**靠什么成立**：spawn 与 fork 共用同一 driver，**唯一差异是 seed**；fork 的 seed = “最后一个已完成回合（含）之前的连续前缀”；结果只读子体自有后缀（水位截断）。

| 关键点 | 内容 |
|---|---|
| 深度 | `max(父深度, 参数)+1` 单调下界，默认 10 |
| 结果 | 读 `snapshotEvents(活化边界)`；取消**只在未完成时**降级为 aborted |
| 父子隔离 | 复制 seed + 水位截断 + 子作用域 + 只以新消息回父 + 结构化一次性 guard |
| 控制面 | `send_message` 只能父↔直属子、恒 steer；`interrupt_agent` 可按祖先链停任意深度后代 |
| 失败 | **seam 内没有超时**；**空回复不算失败** |

**能搬**：双 provider + 单 driver、深度校验、水位切片、失败按 stopReason 四档。
**要改**：fork 切点改成“回合边界”；`send_message` 只保留父→子。
**不搬**：作用域合成、结构化输出运行时、全局控制工具、常驻团队、冷恢复。

**我们必须补的坑**：① **深度上限被我们删了**（应恢复，防递归打穿）；② 空回复语义与它**相反**；③ fork 上下文用“最后一条用户消息 + 截 60 条”近似，会丢内容。

---

## 6. 目标续跑（goal）

**靠什么成立**：目标状态事件化（`goal/change` 快照型/墓碑型）+ 严格 fold + **进程内 activation（永不落库）** + 独立驱动器“空闲时预订一轮，pre-step 被承认才计预算”。

| 关键点 | 内容 |
|---|---|
| 预算 | 默认上限 **256**；只有 create/edit 能设；**只有被承认的目标轮才 +1**；`edit` 不重置计数 |
| 状态机 | active / paused / blocked / complete；`clear` 留墓碑，**同一 id 永不可复用** |
| 刹车四道 | 保留-承认双检 / 空闲但预订未承认→自动暂停 / 竞争输入让位 / 耐久点前置（flush 后重检） |
| 结束 | 模型 complete / 模型 blocked（须连续 3 轮）/ 轮次用尽自动 block / 排队失败 / 拒绝 / 人类 pause·clear |
| 权限 | 模型**不得**恢复 paused 目标（必须人恢复） |

**能搬**：fold 全篇、CAS（id+revision）、时间戳钳制、轮序推进规则、上限校验位置。
**要改**：activation 换成内存字段（重启即 disarmed）；驱动器换成协程串行 + 两级队列 + step 前双检；耐久点换成事务/fsync。
**不搬**：cordis Service/`@Remote`/typert、invariants 伴生。

---

## 7. 计划模式 / 斜杠命令 / 技能

**计划模式**：只是**软约束**（多一段系统提示 + 一个 `exit_plan_mode` 工具）。状态 `active` 落库、`pending` 只在进程内；**必须等“被接受的 pre-step”才落账**（reject/abort 什么都不写）；工具永远注册（保持请求头稳定）。

**斜杠命令**：解析正则 `^/(name)(空白|行尾)`，`rawInput` **不 trim**；**先记 `command/run` 再执行**（记账失败=整体失败）；结果只两个 kind（success/error）；生命周期两个 log-only 事件，不进 turn。

**技能**：目录只给摘要，正文靠 `skill` 工具显式加载；目录注入靠 **digest 抑制**（digest 不变就不重复注入）；`complete=false` 时保留上一份目录不动；人类调用走“文本里出现 `/名字`”的手势注入，只有一条落地路径。

**能搬**：命令解析与结果类型、命令 id 生成与“先记账”、计划投影折叠与 `{active,pending}` 视图、技能名文法/rank/渲染模板/digest 算法/手势正则。
**要改**：三者的“落账时机”都要挂到我们自建的 step 前钩子上；附件准入换成 Android Uri 能力位；文件监视换成 stat/FileObserver。
**不搬**：跨标签页广播、chokidar、scopedLayers 三级作用域。

---

## 8. 会话事件日志（一切的地基）

**靠什么成立**：7 字段封闭信封（`type/seq/time/data/surfaceOp?/sourceEventSeqs?/ignorable?`）+ `seq === 日志长度` 连续 + 追加点做无损 JSON 校验与冻结 + **surface（模型可见面）由 append/replace 折叠得出** + 未知事件 fail-closed（`ignorable:true` 是唯一逃生门）。

| 关键点 | 内容 |
|---|---|
| surface | 只有五类消息能进（system/developer/user/assistant/tool）；`replace` 只能替换更早、必须覆盖全部被遮蔽节点、tool/result 只许改 content、system 头受保护 |
| 投影 | 27 个内置投影（inbox、turnBoundary、goal、plan、todos、tokenUsage…），带 `stateVersion`，版本不符就丢弃重折 |
| 持久化 | 写句柄契约：`append` 只保证“已接受”，**只有 flush 才承诺跨崩溃存活**；独占所有权；撕裂尾截断修复 |
| 崩溃修复 | 物理层截断坏尾；**语义层由读者合成**闭合事件（`step/end` + `turn/end{interrupted}` + 未答调用的合成结果） |
| 不能重放 | header、fork 切点、替换历史、投影定义、坏尾字节、外部副作用 |

**能搬**：信封与 seq 契约、surfaceOp 三元组、区间压缩、surface 折叠、派生消息五分支、**闭合事件合成（最值得整段照抄）**、投影六元组。
**要改**：无损 JSON（禁用 `toString()` 降级）、seq（用计数器不要数行数）、flush（`fd.sync`）、独占锁（`FileLock` + 进程内 Map）。
**不搬**：字节级日志兼容、跨进程租约、Node 专有垫片、zstd 分帧、迁移链（我们定 v1 只需“拒绝更高版本 + 拒绝未知类型”）。

**我们必须补的坑（我们现在那本账）**：① seq 靠数行数（并发重号）；② 复杂对象被 `toString()` 压扁（不可逆）；③ 没有 fsync / 没有坏尾修复；④ 没有 header 行；⑤ **不参与派生**（所以压缩、目标、插件都读不到“真相”）。

---

## 9. 审批 / 沙箱 / 围栏（⚠️ 只照上游）

**上游设计**：四态 `allowed-once / rejected / cancelled / unavailable`，fail-closed；权限预设 = 沙箱档 + 审批策略**双旋钮**；沙箱按平台链（bwrap / landlock / seatbelt / ACL）；文件围栏做“重新 realpath + dev/ino 身份兜底”消除 TOCTOU；读后写做“未见过就建、见过就版本 CAS”。

**本机被改成**：审批 `decide()` 直接 `allowed-once` + 默认 `never`（= 无条件放行）；沙箱 `confine()` 直接返回裸命令**却仍报 `enforcement:"full"`**；围栏直接 `return target`；hook deny 用字符串哨兵短路。

**移植判断（Android）**：**bwrap 不可用、landlock 只能当可选加强层、SELinux 不是可编程接口**。所以上游“内核围栏为主 + 进程内 fence 为辅”必须**反转成“策略表 + 名单 + 默认拒绝”**。现成范本：本机 `device-shell-policy.py`（argv 白名单、路径归一、`protected` 双向前缀覆盖防写父目录）。

**我们必须补的坑**：策略层要 fail-closed；升级要一次性 token 绑定（tool+callId+mode+justification）；文件围栏要用显式允许根表；`enforcement` 必须报实测值。

---

## 10. 跨域结论

### 10.1 我们最该先做的六件

1. **回合/步骤边界**（`turn()/step()` + 三个 finally 闭合 + `pre-step` 钩子）
2. **事件日志成为真相源**（信封 + seq 契约 + surface 折叠 + 坏尾修复）
3. **工具管线**（schema 校验 + 并发分类 + 保序提交 + per-tool 超时）
4. **目标续跑**（fold + 驱动器 + 四道刹车）
5. **压缩三处口径**（配对保护 / 摘要更小含外框 / 生命周期锁）
6. **作业三处硬伤**（归属校验 / 抑制链补齐 / 预算降级）

### 10.2 五个“看起来能省、省了会出错”的点

1. `activation` 不落库（重启即失效）——落了库会“重启后自动乱跑”
2. `edit maxGoalRounds` **不**重置轮次计数——重置会让预算形同虚设
3. `clear` 后 `seenGoalIds` 仍保留——清掉会让旧目标被“重建”
4. 技能目录 digest 抑制——不抑制会每轮重复注入、把上下文吃光
5. 压缩锁用生命周期边界而非超时——用超时会出现两个压缩并行

### 10.3 我们和它的根本差异（决定移植方式）

| 维度 | DSHA | 我们 |
|---|---|---|
| 真相源 | 事件日志 | Room |
| 组织方式 | 一切皆插件 | 单体 |
| 边界 | turn/step 显式 | 递归、无边界 |
| 投递 | inbox 两队列（可持久） | 落盘队列 + 内存转向槽 |
| 权限 | 审批/沙箱/围栏三层 | 策略层（拒绝名单） |
| 界面 | 网页 | 原生（**不搬它的界面层**） |

---

## 11. 施工顺序建议（按依赖）

```
① 事件日志（信封 + seq + 坏尾修复 + header）        ← 一切的地基
② 日志 → surface 折叠 + 派生消息                     ← 让日志成为真相源
③ turn/step 骨架 + 三个闭合 + pre-step 钩子           ← 让插件有地方挂
④ 工具管线（schema/并发/保序/超时）                   ← 让插件能安全调工具
⑤ 压缩三处口径 + 作业三处硬伤                          ← 修正既有实现
⑥ 目标续跑（纯函数 fold 先行）                         ← 新能力
⑦ 计划模式 / 命令 / 技能（都挂在 pre-step 上）          ← 新能力
⑧ 审批/沙箱策略表（Android 化）                        ← 安全收口
⑨ Node 宿主（ctx.tools/settings/session/jobs）        ← 插件原样跑
```

> 前四步做完，后面每一项都变成“接线”，不再是“改架构”。
