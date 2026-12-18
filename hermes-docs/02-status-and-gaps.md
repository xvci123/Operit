# Hermes 现状与待办

> 截止 2026-12-18。**接手前先读这份**，能省掉大量摸索。

---

## 一、代码在哪

```
仓库：https://github.com/xvci123/Operit   分支：main
本地：/root/hermes_full
```

**推送方式**（不是 `git push`，是用脚本走 GitHub API）：

```bash
cd /root/hermes_full
GIT_ROOT=/root/hermes_full python3 /root/apkwork/push_files.py xvci123/Operit main \
  <提交说明文件> <文件1> <文件2> ...
```

构建走 GitHub Actions（`.github/workflows/`），两个工作流：
- `Android Tests` —— 几分钟出编译结果（**改完先看这个**）
- `Android Build` —— 25~35 分钟出 APK

---

## 二、架构

```
我们的原生界面（Compose，ui/hermes/）
        ↕  stdio JSON-RPC
DSHA 引擎（node，sdk 模式，profile = hermes）
        ↕
手机工具 MCP 桥（127.0.0.1:8788）
        ↕
自己的无障碍服务 / 通知监听
```

**关键点**：
- 启动入口是 `HermesShellActivity`（不是 Operit 的 `MainActivity`）
- 引擎在 `OperitApplication.onCreate` 里就启动，**跟界面无关**
- DSHA 装在 `filesDir/hermes/dsh/`，由 `dsh-core.zip` 解压而来
- 插件系统是 DSHA 原生的（cordis），我们只加了 profile 里的 patch 行

---

## 三、已经写完的（**注意：大多没在真机上验证过**）

| 模块 | 文件 | 状态 |
|---|---|---|
| 引擎启动/重启/解压 | `core/plugins/node/HermesEngine.kt` | 跑得起来 |
| 配置系统 | `HermesConfig.kt` / `HermesSettingsStore.kt` | 跑得起来 |
| 会话通道 | `HermesSessionClient.kt` | 握手成功过 |
| 流式吐字 | `HermesStreamClient.kt` + `assets/hermes/stream-relay.mjs` | 没验证 |
| 手机工具桥（8 个，清单见 `07-phone-tools.md`） | `HermesMcpBridge.kt` | 没验证 |
| 自己的无障碍服务 | `core/hermes/HermesAccessibilityService.kt` | 没验证 |
| 自己的通知监听 | `core/hermes/HermesNotificationListener.kt` | 没验证 |
| 任务通知 | `core/hermes/HermesNotifier.kt` | 没验证 |
| 聊天界面 | `ui/hermes/HermesMainScreen.kt` + `HermesChat.kt` | 骨架 |
| 设置页 | `ui/hermes/HermesSettingsScreen.kt` | 没验证 |
| 首次引导 | `ui/hermes/HermesOnboardingScreen.kt` | 没验证 |
| 事件显示（14 种） | `HermesChat.kt` | 没验证 |
| 安卓人设 + AGENTS.md | `HermesEngine.kt` 里生成 | 没验证 |

---

## 四、🔴 已知漏洞（按严重程度）

### 1. AI 一次话都没回过
密钥读不到、权限掉了、启动崩溃……每次都卡在别处。
**所有功能都建立在没验证过的地基上。** 这是唯一的第一优先级。

### 2. 审批是单向的
`approval/asked` 事件能收到、卡片也画了，但 stdio 通道**只有** `initialize` / `session/prompt` / `shutdown` 三个方法，**没有"同意/拒绝"的回话口子**。
→ 要自己写 cordis 插件补上决策通道。

### 3. 只有一个会话
`HermesChat("hermes-main")` 写死了会话 id。DSHA 有完整的会话持久化（jsonl + sqlite 查询），
但我们的界面**没有会话列表、没有历史**。

### 4. 后台任务跑完没通知
只做了「一轮对话结束弹通知」。DSHA 的 jobs 完成事件**不在 57 种会话事件里**，
所以「任务跑完叫我」只覆盖了一半。

### 5. 权限三档只做了一档
无障碍档有实现，**Root 和 Shizuku 档没有**。而且无障碍服务没开时会回落到
Operit 那套依赖外部配套 App 的老路（那个 App 不存在）→ 直接失败。

### 6. 事件只接了 14 种，漏了 43 种
子智能体、智能体团队、工作流、计划模式、目标、日程、消息反馈、钩子、模型切换……都没画。

### 7. 传图/传文件没做
用户明确要保留的功能。

### 8. 插件装得粗糙
- 插件自己依赖别的包 → 装不上（手机上跑不了 npm）
- 改了插件要重启引擎
- **UI 类插件（`dsh-client-ui-*`）完全不显示**，因为不用网页前端了

### 9. 划掉 App 引擎就死
前台服务被系统回收。

### 10. 手机工具能点不能打字
8 个手机工具里**没有输入文字、没有返回键、没有长按**。
无障碍服务里这三样其实都写好了，只是没暴露成工具（不到 60 行）。
→ 详见 `07-phone-tools.md`（含待补清单和加工具的四步）。

### 11. 正式包没日志
`Download/Hermes/hermes-<时间>.txt` 只在 DEBUG 版写，崩溃了只能靠截图。

---

## 五、⚪ 工程隐患

| 问题 | 说明 |
|---|---|
| 密钥明文 | `/sdcard/Download/Hermes/config.json` 谁都能读 |
| **旧密钥已泄露** | `sk-4a46611575d54ed1aec68b3f57479fbe` 在对话里出现过，**必须作废** |
| Operit 旧代码没删 | dex 199MB + 本地 AI 库 90MB + 配套 APK 9MB，全是死代码 → 构建 25 分钟 + 下载 20 分钟 |
| 改一次要一小时 | 同上 |

---

## 六、建议顺序

| # | 做什么 | 为什么 |
|---|---|---|
| 1 | **让 AI 回第一句话** | 不通后面全白干 |
| 2 | 补审批回话口子 | 要命漏洞，AI 干活必须能拍板 |
| 3 | 会话列表 + 历史 | 完整 harness 的基本盘 |
| 4 | 清 Operit 旧代码 | 之后每次迭代快一倍（见 `06-slim-task.md`） |
| 5 | 界面换皮 | 用户最想要的，但要等前面稳了 |
| 6 | 传图、模型高级设置、jobs 通知 | 补功能 |
| 7 | 权限另外两档、插件依赖解析 | 补边角 |

---

## 七、调试入口

| 手段 | 说明 |
|---|---|
| `Download/Hermes/hermes-<时间>.txt` | 引擎日志（**仅 DEBUG 版**） |
| `Download/Hermes/config.json` | 配置文件，改完重开 App 生效 |
| `Download/Hermes/overlay/` | 覆盖层：放文件会被盖到 DSHA 目录上（热更新，**不用重打包**） |
| `Download/Hermes/plugins/<名>/` | 插件目录 |
| `Download/Hermes/hermes-key.txt` | 密钥文件（现在改成走 `config.json` 的 `apiKey` 了） |
| `filesDir/hermes/dsh-home/.credentials.yaml` | DSHA 自己的凭证文件（设置页保存的密钥写这里） |

**设备命令通道目前是断的**（`adb-shell` 报 `DEVICE_CHANNEL_UNAVAILABLE`），
读写手机文件得靠 `/app/*` 接口或直接访问 `/storage/emulated/0`。
