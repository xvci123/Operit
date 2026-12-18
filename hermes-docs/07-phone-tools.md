# 手机工具（MCP 桥）

> 这是 Hermes 和普通 DSHA 的唯一区别：**AI 能动手操作这台手机**。
> 现在有 8 个工具，全部已经写完，**但没有一个在真机上验证过**。

---

## 一、怎么工作的

```
DSHA（node 进程，packages/dsh-mcp）
   ↓  MCP over HTTP，127.0.0.1:8788
HermesMcpBridge.kt（一个极简 MCP server，App 进程内）
   ↓
HermesAccessibilityService.kt / HermesNotificationListener.kt（我们自己的）
   ↓  （无障碍服务没开时）回落到 Operit 的 AIToolHandler —— 那条路依赖一个不存在的配套 App，直接失败
```

- 端口：`8788`（`HermesMcpBridge.PORT`）
- 协议：MCP，实现的是 `initialize` / `ping` / `tools/list` / `tools/call` 四个方法
- 报给 AI 的 server 名：`phone`
- 启动位置：`HermesMcpBridge.start()`，随引擎一起起（`HermesEngine.kt`）
- 工具开关：在 DSHA profile 里以 MCP server 形式注册，AI 能看到 `phone` 这一组工具

**加工具只要动一个文件**：`app/src/main/java/com/ai/assistance/operit/core/plugins/node/HermesMcpBridge.kt`

---

## 二、现有的 8 个

| # | 工具名 | 干什么 | 参数 |
|---|---|---|---|
| 1 | `get_page_info` | 读屏幕上所有文字 + 控件坐标。**先看再点**，是其它动作的前提 | `format`（可选） |
| 2 | `tap` | 点一个坐标 | `x`,`y`（必填） |
| 3 | `swipe` | 滑动 | `x1`,`y1`,`x2`,`y2`（必填）、`duration` |
| 4 | `capture_screenshot` | 截图 | `file_path`（可选） |
| 5 | `start_app` | 打开一个 App | `package_name`（必填） |
| 6 | `list_installed_apps` | 列已安装应用 | `include_system` |
| 7 | `get_notifications` | 读通知栏 | `limit` |
| 8 | `send_notification` | 发通知 | `title`,`message`（必填） |

**缺什么（一眼能看出来）**：没有「输入文字」、没有「返回键」、没有「长按」，所以现在只能看和点，**打不了字**。

---

## 三、加工具的固定四步

1. 在 `PHONE_TOOLS`（同一文件 `companion object` 里）加一条 `PhoneTool(name, 中文描述, listOf(Param(...)))`
2. 在 `callPhoneTool()` 的 `when (name)` 里加对应分支
3. 如果底层能力还没有：写在 `HermesAccessibilityService.kt`（服务实例上的静态方法，形式参照 `click()` / `swipe()` / `typeText()`）
4. 编译（`Android Tests` 工作流，几分钟）

描述**必须写中文**：它是给 AI 看的工具说明，写得越清楚 AI 试错越少。

---

## 四、还该补的（按「便宜 → 贵」排序）

### A 档：服务里已有能力，只差暴露（改一个文件，最简单）

| 工具 | 底层已有 |
|---|---|
| `type_text` —— 往输入框打字 | `HermesAccessibilityService.typeText()` 已实现 |
| `long_press` —— 长按（复制、菜单） | `longPress()` 已实现 |
| `press_key` —— 返回/主页/最近任务/下拉通知 | `globalAction()` 已实现 |
| `get_current_app` —— 当前是哪个 App | `currentPackage()` / `currentActivity()` 已实现 |

**这 4 个加起来不到 60 行代码，性价比最高，建议先做。**

### B 档：要新写一点逻辑

| 工具 | 说明 |
|---|---|
| `wait` —— 等 N 毫秒 | 界面动画、加载页必须等，否则点了没反应又说布局变了 |
| `tap_text` —— 按文字点控件 | 现在 AI 得自己从 `get_page_info` 里挑坐标，写错了就点歪；直接在原生侧找文字更稳 |
| `scroll_until` —— 一直滑到某段文字出现 | 列表、长页面常用 |
| `clipboard_get` / `clipboard_set` | 跨 App 传文本最省事的路子；Android 10+ 要求 App 在前台，注意时机 |
| `open_url` | 走 Intent，比 `start_app` 更常用 |
| `device_state` | 电量、网络类型、存储、屏幕尺寸、系统版本 —— 每次调用都想知道，打包成一个 |

### C 档：要新权限、或者要用户在场

| 工具 | 难点 |
|---|---|
| `read_file` / `write_file` / `list_dir` | DSHA 的文件工具在 node 里，受 Android 沙箱限制；要绕得从 App 侧代理。**先确认 DSHA 自己的文件工具在手机上能不能读 `/sdcard`**，能的话就不用做 |
| 位置 | 要前台定位权限 |
| 传感器、手电、震动 | 都简单，但用得少，等用户提出再做 |
| 音量 / 亮度 / 飞行模式 / WiFi 开关 | 多数需要特殊权限（勿扰、WRITE_SETTINGS），普通 App 改了会被拒 |
| 相机拍照 / 相册选图 / 录音 | 要拉起 Activity，界面会被切走，和「AI 在看屏幕」冲突，**最难，放最后** |
| 短信 | 系统敏感权限：策略上只允许读、不允许发、改、删。真要做必须先让用户开「设备能力授权」，**不能绕过** |

### 明确不做

- **不要照搬 Operit 那 187 个工具**。用户反复强调过：只补 DSHA 没的，手机操作这块够用就行。
- 不要做「批量杀进程」「清理内存」这类 —— 用户手机内存一向紧张，这类工具容易把 App 自己干掉。

---

## 五、坑

| 坑 | 说明 |
|---|---|
| 没服务就失败 | 无障碍服务没开时，`callDirect()` 会回落到 `AIToolHandler`，那条路依赖不存在的配套 App，**表现为工具报错而不是降级**。接手先看 `HermesAccessibilityService.isReady()` |
| 截图 API | 用的 `AccessibilityService.takeScreenshot`（Android 11+ / API 30 才有）。用户机器正是 Android 11，可用；再低的机器得另写 |
| 坐标 | `tap` 只收绝对像素坐标，没有换算。`get_page_info` 吐的是屏幕坐标，要保持一致 |
| 工具是否出现在 AI 的工具表里 | 取决于 DSHA 那边有没有把 `phone` 这个 MCP server 挂上；**工具列表为空时先查 profile，不要先怀疑 bridge** |
