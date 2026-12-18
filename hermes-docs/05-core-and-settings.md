# Hermes 核心 · 骨架与设置点清单

> 目的：把 Operit 的界面全部拿掉之后，剩下能自己跑的那部分是什么、它靠哪些设置活着。
> 结论先说：**核心不需要任何界面就能跑完**，但有 10 个设置点必须留口子。

---

## 一、核心骨架（1654 行，全部在 core/plugins/node/）

| 文件 | 行数 | 干什么 | 靠什么活 |
|---|---|---|---|
| HermesEngine.kt | 493 | 解压 DSHA、起 node 进程、握手、重启 | 密钥、模型、权限模式 |
| HermesMcpBridge.kt | 302 | 本地 MCP 服务器，给 DSHA 8 个手机工具 | 安卓权限级别 |
| HermesChatPlugin.kt | 293 | 把 DSHA 事件转成 Operit 消息（旧路，新壳不用） | — |
| HermesSessionClient.kt | 159 | JSON-RPC 收发通道 | 引擎进程 |
| HermesPluginStore.kt | 123 | 扫插件目录、启用/停用 | 文件夹 |
| HermesService.kt | 70 | 前台服务，保引擎不死 | 通知权限 |
| HermesEventRenderer.kt | 65 | 工具卡片的富文本标记 | — |
| HermesStreamClient.kt | 61 | 流式吐字（长连接） | 引擎端口 |
| HermesModeStore.kt | 56 | DSHA 权限模式（4 档） | SharedPreferences |
| HermesNodeRuntime.kt | 32 | 启动闸门 | — |

启动链：`OperitApplication.onCreate` → `HermesNodeRuntime.startAsync` → `HermesEngine.boot`
→ 解压 node + dsh → 起 MCP 桥 → 读密钥 → 起 node 进程 → 握手 → 会话通道就绪。

**这条链跟界面完全无关**，进程一起来引擎就在跑。

---

## 二、必须留口子的 10 个设置点

### A 类：引擎活不活（4 个）

| # | 设置 | 现在的来源 | 默认 | 不改会怎样 |
|---|---|---|---|---|
| 1 | **API 密钥** | 3 个文件位置，兜底读 Operit 配置 | 无 | 等 60 秒后放弃，引擎不起 |
| 2 | **模型名** | 从 Operit 配置的模型名推（含 pro → v4-pro） | deepseek-v4-flash | 能用，但不一定对 |
| 3 | **DSHA 权限模式** | HermesModeStore（SharedPreferences） | 完全访问 | 能用 |
| 4 | **重启引擎** | 只有 Operit 的模式页有按钮 | — | 改完配置不生效 |

密钥的 3 个文件位置（按顺序找，取第一个可用的）：
```
/sdcard/Download/Hermes/hermes-key.txt
/sdcard/Android/data/<包名>/files/hermes-key.txt
/data/data/<包名>/files/hermes-key.txt
```
可用标准：长度 ≥ 20、不等于 `sk-placeholder`。

### B 类：手机工具能不能真干活（1 个，但它是大头）

| # | 设置 | 现在的来源 | 默认 | 不改会怎样 |
|---|---|---|---|---|
| 5 | **安卓权限级别** | `androidPermissionPreferences`（DataStore），只有 Operit 设置页能改 | null → STANDARD | **8 个手机工具全是空壳**，`get_page_info` 直接回「not supported in the standard version」 |

5 档含义：

| 档位 | 手机工具实现 | 要什么 | 实测 |
|---|---|---|---|
| STANDARD | StandardUITools | 无 | 空壳，点了没反应 |
| ACCESSIBILITY | AccessibilityUITools | 无障碍服务 | 能用（没开服务时也是空壳） |
| DEBUGGER | DebuggerUITools | 调试授权 | 没测 |
| ADMIN | AdminUITools | 设备管理员 | 没测 |
| ROOT | RootUITools | root | 没测 |

> 这一项是全套工具的总闸，改它等于换掉 `getUITools / getFileSystemTools / getSystemOperationTools` 一整套实现。

### C 类：用户自己加的东西（1 个）

| # | 设置 | 现在的来源 | 默认 | 不改会怎样 |
|---|---|---|---|---|
| 6 | **插件开关** | 放文件夹即启用；停用名单在 `filesDir/hermes/plugins-disabled.txt` | 无插件 | 只是没有额外能力 |

插件目录：`/sdcard/Download/Hermes/plugins/<插件名>/`，名字必须匹配 `^[a-z0-9][a-z0-9._-]*$`，
入口文件按 `package.json` 的 `main` → `index.mjs` → `index.js` 顺序找。

### D 类：只能跳系统页面点（4 个，我们的界面管不了）

| # | 授权 | 不授会怎样 |
|---|---|---|
| 7 | 无障碍服务 | 读屏、点击、滑动、截图全废 |
| 8 | 所有文件访问权限 | 读写 `/sdcard` 受限，插件目录扫不到 |
| 9 | 通知使用权 | 读不到通知栏 |
| 10 | 电池优化白名单 | 息屏/划掉后引擎被系统杀掉 |

---

## 三、已经做了：A/B/C 收敛成一个文件

原来这 6 项散在 DataStore、SharedPreferences、文件系统三处，其中安卓权限级别只有 Operit 界面能改。
现在已经收进 `Download/Hermes/config.json`，核心第一次启动会自己生成模板：

```json
{
  "apiKey": "",
  "model": "deepseek-v4-flash",
  "androidPermission": "ACCESSIBILITY",
  "dshMode": "danger-full-access",
  "engineAutostart": true
}
```

规则：
- 文件不存在 → 自动生成模板，用默认值；
- **没写的字段不覆盖旧值**（比如不写 androidPermission，就不动你原来选的权限级别）；
- 文件里的值优先于一切；
- 改完要重启引擎才生效。

对应实现：`core/plugins/node/HermesConfig.kt`（约 100 行），
引擎启动时读一次，把 `androidPermission` 写进系统偏好、把 `dshMode` 传给 DSHA 进程、
把 `apiKey` 作为第一优先级的密钥来源。

这样核心 100% 无界面可配，以后界面想做成什么样，读同一个文件就行，不会打架。

---

## 四、现在还不能用的地方（核心的坑）

| 问题 | 现状 | 影响 |
|---|---|---|
| 无障碍没开 | 用户手机上服务是关的 | 手机工具全部空壳，DSHA 只会聊天 |
| 安卓权限级别是 STANDARD | 用户在 Operit 里没选过 | 同上 |
| 划掉 App 引擎就死 | 前台服务起了但被系统回收 | 后台任务断掉 |
| 内存 1.1G 可用 | DSHA + node 要几百兆 | 有 OOM 风险 |
| 密钥在明文文件里 | `/sdcard/Download/Hermes/hermes-key.txt` | 谁都能读 |

---

## 五、现在到哪一步了

已完成：
1. ✅ 安卓权限级别（第 5 项）从 Operit 界面里摘出来，改由 `config.json` 控制；
2. ✅ 密钥 / 模型 / 权限模式 / 插件（1、2、3、6）收进同一个文件；
3. ✅ 引擎启动时自动读配置、自动补模板，全程不需要界面。

还差（要你拍板才能动）：
4. 第 4 项「重启引擎」还没有独立入口 —— 现在只能杀掉 App 重开；
5. 第 7-10 项是系统页面，得有个能跳转的地方；
6. 手机工具真正能干活，前提是安卓权限级别 ≠ STANDARD 且无障碍服务开着。
