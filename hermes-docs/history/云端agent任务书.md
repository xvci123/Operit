# Hermes 项目：只读调研任务书

> 给云电脑（WorkBuddy）上的 agent。
> **你不在手机上，也读不到手机上的任何东西。你有自己的云环境，联网正常。**
> **这是纯调研任务：禁止修改仓库、禁止跑构建、禁止提交推送。产出只有 Markdown 文档。**

---

## 一、开工前先准备环境（必须先做）

你需要自己把代码拉到本地才能读。

```bash
# 1. 建工作区
mkdir -p ~/hermes && cd ~/hermes

# 2. 克隆 Operit 仓库（Hermes 的外壳）
git clone --depth 1 https://github.com/xvci123/Operit.git operit
cd operit && git log --oneline -3

# 3. 装 DSHA（Hermes 的大脑），读它的源码用
mkdir -p ~/hermes/dsh && cd ~/hermes/dsh
npm init -y >/dev/null 2>&1
npm install @deepseek-ai/dsh@0.2.0-rc.2 --omit=dev --no-audit --no-fund

# 4. 确认 DSHA 装好了
ls node_modules/@deepseek-ai/ | head -40
```

**如果 clone 或 npm 失败**：
- clone 失败 → 试试 `https://ghproxy.com/https://github.com/xvci123/Operit.git` 之类的镜像，或直接用 GitHub 网页版逐个文件读
- npm 失败 → 换源 `npm config set registry https://registry.npmmirror.com`
- 还不行 → 直接在 GitHub 网页上读代码（`https://github.com/xvci123/Operit`），DSHA 读 `https://github.com/deepseek-ai/deepseek-harness`

**产出目录**：所有文档写到 `~/hermes/报告/`，先建好这个目录。

---

## 二、项目是什么

Hermes = **Operit（Android 应用）当外壳，DSHA（DeepSeek Harness）当大脑**。

- **Operit**：功能齐全的 Android AI 助手，Kotlin + Jetpack Compose，47 万行，1229 个 `.kt` 文件，176 个工具实现文件、187 个工具
- **DSHA**：DeepSeek 的 agent 运行时，npm 包 `@deepseek-ai/dsh@0.2.0-rc.2`，能力全靠插件包拼起来
- **目标**：手机上跑的 DSHA 跟电脑上**一模一样**（能加载插件、工具调用、AI 看到的一样），同时把 Operit 的手机能力（看屏幕、点按、开应用）融进去
- **界面**：用 Operit 那套聊天界面，但品牌全换成 Hermes —— 黑底、灰过渡、蓝点缀，抽象鲸鱼图标

仓库 `xvci123/Operit` 分支 `main`，最新提交 `45e40491`

---

## 三、已经做好的（不用管，只是背景）

- DSHA 引擎在手机上启动：node 运行时 + DSHA 核心包从 APK assets 解压到 `filesDir`
- 聊天主链路：`HermesChatPlugin` 在 `MessageProcessingPluginRegistry` 接管，Operit 自己的模型循环被绕开
- MCP 桥：`HermesMcpBridge` 在 `127.0.0.1:8788` 起 MCP server，把 8 个手机工具暴露给 DSHA
- 真流式：`stream-relay.mjs` 插件订阅 `agent/assistant-stream`，通过本地端口把分片推给 App
- 插件系统：`HermesPluginStore` + 插件页，侧边栏入口，启用/停用，重启引擎生效
- 模式页：四档（创造/只读/工作区可写/完全访问），通过 `DSH_PERMISSION_MODE` 传给引擎
- ripgrep 修复：官方不发安卓版，打包时把 `linux-arm64` 复制成 `android-arm64`
- 图标换成抽象鲸鱼，应用名换成 Hermes
- 侧边栏只留核心：对话、模式、插件、设置、使用手册、关于

**Hermes 自己新写的代码**（21 个 Kotlin + 1 个 JS 插件）：

```
app/src/main/java/com/ai/assistance/operit/core/plugins/node/
  HermesEngine.kt          引擎宿主（启动 node、握手、等密钥）
  HermesSessionClient.kt   常驻 JSON-RPC 连接
  HermesChatPlugin.kt      聊天接管点，事件 → 界面流
  HermesEventRenderer.kt   DSHA 事件 → Operit 界面 XML
  HermesStreamClient.kt    流式分片长连接
  HermesMcpBridge.kt       手机工具 MCP server
  HermesPluginStore.kt     用户插件扫描与启用状态
  HermesModeStore.kt       模式存储
  HermesNodeRuntime.kt     启动入口
  HermesService.kt         前台服务（防被杀）

app/src/main/java/com/ai/assistance/operit/ui/hermes/
  HermesTokens.kt          设计令牌（颜色/圆角/间距/动效）
  HermesWelcomeScreen.kt   开屏欢迎页
  HermesPluginScreen.kt    插件页
  HermesModeScreen.kt      模式页
  HermesSplash.kt          开屏动画
  HermesEmptyChat.kt       空对话页
  HermesGlass.kt           假玻璃卡片
  HermesParticleWhale.kt   粒子鲸鱼

app/src/main/assets/hermes/
  stream-relay.mjs         流式转发插件
  plugins/hello/           示例插件

app/src/main/scripts/
  pack-dsh.sh              从 npm 拉 DSHA 打包进 assets
  prune-dsh.py             DSHA 包瘦身
  patch-android.py         安卓适配补丁
  fetch-termux-node.sh     抓 Termux 的 node 运行时
```

---

## 四、六个任务（按优先级，全部都要做）

### 任务 1：Operit 工具 vs DSHA 工具对照表 ⭐⭐⭐ 最高优先

**背景**：用户明确要求「Operit 独有的、DSHA 没有的、而且没用的删掉；DSHA 该有的都要有」。这个表是删的依据。

**做什么**：

1. 读 `operit/app/src/main/java/com/ai/assistance/operit/core/tools/` 下**全部**文件，把每个工具登记：
   - 工具名、所在类、参数列表、干什么用
   - 类别（文件 / 终端 / 网络 / UI 自动化 / 媒体 / 系统 / 其他）
2. 读 DSHA 的工具集：`~/hermes/dsh/node_modules/@deepseek-ai/dsh-tool-*/` 下每个包
3. 输出对照表，**每个 Operit 工具标一个结论**：
   - `保留` —— DSHA 没有但确实有用（写清为什么）
   - `删除` —— DSHA 已有等价，或纯粹没用
   - `冲突` —— 语义重叠但行为不同（写清差异，这类最需要人工判断）
4. 单独一节：**DSHA 有、Operit 没有、但手机上跑不了或跑不好的工具**，写清卡在哪（缺二进制 / 缺系统权限 / 体积太大）

**产出**：`~/hermes/报告/1-工具对照表.md`

**要求**：187 个工具一个都不能漏。用 Markdown table。

---

### 任务 2：DSHA 插件清单与手机可用性 ⭐⭐⭐

**背景**：手机端硬限制 —— 没有 pnpm/npm、Android 11（API 30）、不能 root、不能刷机、不能改 SELinux、APK 体积敏感。

**做什么**：

1. 列出 DSHA 官方全部插件包（`@deepseek-ai/*`），逐个登记：
   - 包名、干什么、依赖哪些原生二进制
   - **手机上能不能跑**：能 / 不能 / 要改（写清卡在哪）
   - 体积影响（包里有 `.so` / `.wasm` / 大资源的，标大小）
2. 重点分析这几个对 Hermes 最关键的：
   - `dsh-tool-fs-search`（glob/grep，刚修过 ripgrep）
   - `dsh-plan-mode`（计划模式）
   - `dsh-permission-presets`（权限三档）
   - `dsh-mcp-client`（挂手机工具用的）
   - `dsh-sdk-jsonrpc-server`（现在用的 SDK server）
   - 所有 `dsh-client-ui-*`（界面相关，手机上大概率用不上，要说清）
3. 读 `pack-dsh.sh` 和 `prune-dsh.py`，列出**哪些包被排除了、为什么、排除得对不对**

**产出**：`~/hermes/报告/2-DSHA插件清单.md`

---

### 任务 3：Operit 界面全量盘点 ⭐⭐

**背景**：界面要全部换成 Hermes 的，删掉 Operit 独有页面。

**做什么**：

1. 列出 `operit/app/src/main/java/com/ai/assistance/operit/ui/` 下**所有屏幕**，逐个登记：
   - 屏幕名、路由、入口在哪、干什么
   - 标注 `保留` / `删除` / `重做`
   - 保留的写清要改什么（配色走 `HermesTokens`、标题去 Operit 化）
2. 找出**所有硬编码颜色**（不在 `HermesTokens.kt` 里的 `Color(0x...)`）—— 给文件路径 + 行号清单，这是重做界面的最大工作量来源
3. 找出**所有硬编码圆角/间距**（`RoundedCornerShape(8.dp)` 这类），同样给清单
4. 统计 `operit/app/src/main/res/values/strings.xml` 里还有多少处「Operit」字样，逐条标注：改 / 保留（用户协议这类法律文本必须保留）/ 待定

**产出**：`~/hermes/报告/3-界面盘点.md`

---

### 任务 4：Hermes 现有代码逐文件解析 ⭐⭐

**背景**：Hermes 自己的代码是新写的，没有文档。

**做什么**：把「三、已经做好的」里列的**每个文件**写清楚：
- 一句话说清干什么
- 对外暴露的函数/接口（带签名）
- 关键数据流（谁调它、它调谁）
- **已知的坑和限制**（代码注释写过的、或从代码能看出来的）
- 和 DSHA 侧哪个概念对应（比如 `session/prompt` 是什么）

**产出**：`~/hermes/报告/4-Hermes代码解析.md`

---

### 任务 5：DSHA SDK 协议与事件全表 ⭐

**背景**：现在只用到 3 个方法 + 2 个通知，远没用满。

**做什么**：

1. 读 `~/hermes/dsh/node_modules/@deepseek-ai/dsh-sdk-jsonrpc-server/lib/index.js`（296 行，全读）
2. 读 `dsh-sdk-protocol` 包，把**完整 JSON-RPC 协议**写出来：每个方法的参数和返回值（JSON schema）、每个通知的 payload 结构
3. 从 `SessionEventMap` 里把**会话事件类型抄全**，逐个写清 payload 字段和含义：
   - `turn/start` `turn/end` `step/start` `step/end`
   - `user/message` `assistant/message` `assistant/attempt`
   - `tool/call` `tool/result`
   - `agent/assistant-stream` `agent/status` `agent/pre-step` `agent/turn-stopping`
   - `llm/retry` `llm/retry-started`
   - `session/created` `session/end-seed` `agent/inbox/spliced`
   - `approval/asked` `approval/decided` `approval/policy`
   - `sandbox/mode` `agent-preset/selected`
   - `request/header` `request/context` `compaction/*`
4. 标注**哪些我们用到了、哪些没用过但可能有用**（比如 `approval/asked` 可以做权限弹窗，`compaction/*` 可以做上下文压缩提示）

**产出**：`~/hermes/报告/5-DSHA协议全表.md`

---

### 任务 6：开源合规与残留清理 ⭐

**背景**：要开源。要求：不能有个人路径、不能有写死的密钥、不能有中文注释残留（Hermes 自有文件）。

**做什么**：

1. 全仓库扫，找：
   - 写死的绝对路径（`/root/`、`/storage/emulated/0/` 后跟具体用户目录、`/home/xxx`）
   - 疑似密钥（`sk-` 开头的串、token、cookie、私钥）
   - 个人身份信息（手机号、邮箱、真实姓名、身份证）
2. 检查 Hermes 自有文件（任务 4 列的那些）里**还有没有中文注释**，逐条给位置
3. 检查 `nodeprobe` 模块（`settings.gradle.kts` 里 include 了，但 app 里 0 引用）—— 确认是什么、能不能删
4. 列出**所有 Operit 的版权/品牌标识**（代码里、资源里、清单里），逐条标注怎么处理
5. 读 LICENSE，说明 Operit 是 LGPLv3，Hermes 继承它要注意什么

**产出**：`~/hermes/报告/6-开源清理.md`

---

## 五、硬性约束

**禁止**：
- ❌ 修改 `operit/` 仓库里的任何文件（只读）
- ❌ 跑 `./gradlew`、任何 Android 构建
- ❌ `git commit` / `push` / 开 PR
- ❌ 装系统软件、改系统配置
- ❌ 下载大文件（> 100MB）
- ❌ 尝试连接手机、尝试 SSH 到任何设备

**允许**：
- ✅ `git clone`、读文件、grep、搜索
- ✅ `npm install`（只装 DSHA，为了读源码）
- ✅ 联网查 DSHA 官方文档和 GitHub
- ✅ 写文档到 `~/hermes/报告/`

---

## 六、交付要求

1. **六个任务全部做**，不要只做前几个
2. 每个文档开头写「一句话结论」，再展开
3. **所有结论必须有证据**：文件路径 + 行号，或引用的文档链接
4. 不确定的地方**明确写「不确定，需人工确认」**，不要瞎猜
5. 表格用 Markdown table，代码引用用 ``` 标语言
6. 每个文档结尾加「给下一步的建议」，写清哪件事最值得先做

**时间充裕的话**，做完后补一个任务 7：
把六份文档汇总成 `~/hermes/报告/0-总纲.md`，用 Mermaid 画完整架构图，说明数据怎么从用户点击流到 DSHA 再流回来。

---

## 七、最后

做完把六份文档的**一句话结论**汇总贴出来，我好快速看。

**从任务 1 开始** —— 它最重要，用户接下来要据此删工具。
