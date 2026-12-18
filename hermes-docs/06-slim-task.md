# Hermes 瘦身任务书（给云电脑 agent）

> 目标：把 APK 从 **325 MB** 砍到 **150 MB 以内**，**不许弄坏现有功能**。
> 你有自己的云环境、能跑 Gradle、能联网。**你可以构建、可以改代码**，但**不要推送到 GitHub**——
> 最后产出一个补丁（`git diff`）交回来，由我们这边审核后推送。

---

## 一、开工前准备

```bash
# 1. 拉代码
git clone https://github.com/xvci123/Operit.git hermes
cd hermes && git log --oneline -3      # 应该看到 hermes: prune dead assets…

# 2. 配 Android SDK（构建需要）
#    需要 compileSdk 36、build-tools、NDK、cmake
#    装好后写 local.properties： sdk.dir=/你的/sdk

# 3. 先跑一次基线构建，确认环境是通的（这一步很关键，别跳过）
./gradlew :app:assembleDebug -x lint
#    产物：app/build/outputs/apk/debug/app-debug.apk
#    记下它的大小和构建耗时，这是你的对照基准
```

**如果构建跑不起来**，先解决环境，别往下做。

---

## 二、背景（你需要知道的）

这个 App 是拿 Operit（一个 AI 助手 App）当外壳改的，叫 **Hermes**。
现在启动入口已经换成了自己的界面（`HermesShellActivity`），Operit 原来的界面**没有任何入口**。

**但 Operit 的代码还在工程里被编译进去**，导致包巨大、构建巨慢。
你的活就是**把用不到的东西删掉**，只留 Hermes 真正需要的。

### Hermes 真正需要的东西（**这些绝对不能删**）

| 路径 | 是什么 |
|---|---|
| `app/src/main/java/com/ai/assistance/operit/core/plugins/node/` | 引擎、桥接、会话、配置（**核心**） |
| `app/src/main/java/com/ai/assistance/operit/core/hermes/` | 无障碍、通知、引导存储 |
| `app/src/main/java/com/ai/assistance/operit/ui/hermes/` | 自己的界面 |
| `app/src/main/java/com/ai/assistance/operit/core/application/` | Application 初始化（**有依赖，谨慎**） |
| `app/src/main/java/com/ai/assistance/operit/core/tools/` | 工具系统（MCP 桥的**兜底路径**还在用） |
| `app/src/main/java/com/ai/assistance/operit/data/preferences/` | 偏好（配置、权限级别） |
| `app/src/main/java/com/ai/assistance/operit/data/repository/` | UIHierarchyManager 等（工具系统依赖） |
| `app/src/main/assets/dsh/`、`assets/termux/`、`assets/hermes/` | DSHA 核心包、node 运行时、桥接插件 |
| `app/src/main/aidl/` | 无障碍接口定义 |

---

## 三、要删的东西（按收益排序）

### 第 1 类：native 库（**约 90 MB**）

这些是 Operit 的"本地跑 AI 模型"功能，跟 Hermes 完全无关：

```
libMNN.so                      20.9 MB
libavcodec.so / libavfilter.so / libavformat.so   约 26 MB   （ffmpeg 视频解码）
libonnxruntime.so              15.3 MB
libllama.so / libllama-common.so   20.5 MB
libmlkit_google_ocr_pipeline.so    9.5 MB
libmediapipe_tasks_text_jni.so     7.4 MB
libMNNWrapper.so                5.3 MB
libMmdWrapper.so                5.1 MB
libsherpa-ncnn-jni.so           5.0 MB
```

**注意**：`libnodebin.so` / `libnode.so`（各 48 MB）是 **node 运行时，DSHA 要用，绝对不能删**。

**做法**：
1. 在 `settings.gradle.kts` 里去掉对应的模块（`mnn`、`llama`、`mmd`、`fbx` 等）
2. 在 `app/build.gradle.kts` 里去掉相关依赖
3. 删掉 `app/src/main/jniLibs/arm64-v8a/` 下对应的 `.so`
4. 删掉相关的 JNI 桥接代码和调用方（**这一步最容易连累别处，见下面"验证"**）

### 第 2 类：Operit 的界面代码（**dex 约 199 MB 的大头**）

```
app/src/main/java/com/ai/assistance/operit/ui/features/      8.9 MB 源码
app/src/main/java/com/ai/assistance/operit/ui/main/         358 KB
app/src/main/java/com/ai/assistance/operit/ui/floating/
```

**这些界面的入口 `MainActivity` 已经不再被启动**（Manifest 里 launcher 换成了 `HermesShellActivity`）。

**但要小心**：它们被别处引用着，比如
- `AIForegroundService`、`CrashReportActivity`、桌面小部件、悬浮窗都引用了 `MainActivity`
- `ui/common/composedsl/`（插件画界面的渲染器）被工具系统引用
- `ui/common/markdown/` 可能被消息渲染引用

**做法**：一层层来。每删一批就构建一次，**编译报错说明还有引用**，把引用方也处理掉。

### 第 3 类：配套 APK 和大资源（**约 15 MB**）

```
assets/accessibility.apk    2.6 MB   Hermes 已有自己的无障碍服务，不需要
assets/shizuku.apk          2.5 MB
assets/desktop.apk          6.5 MB
assets/mlkit-google-ocr-models  5.1 MB
assets/ubuntu-noble-*.tar.xz    61 MB  （这个已经由构建任务自动删了，确认一下）
```

### 第 4 类：彻底用不上的模块

```
nodeprobe/            探针模块
avator/dragonbones/   虚拟形象
avator/mmd/
avator/fbx/
showerclient/
```

---

## 四、验证方法（**每一步都要做**）

**删一批 → 构建 → 确认能出包 → 再删下一批。**

```bash
./gradlew :app:assembleDebug -x lint
```

出包后检查：

1. **APK 大小**变小了（记录每一步的数字）
2. **APK 能正常安装**（`aapt dump badging app-debug.apk | head` 看包名和入口）
3. **入口正确**：`com.ai.assistance.operit.ui.hermes.HermesShellActivity`
4. **关键类还在**（用 `unzip -p app-debug.apk classes*.dex | strings` 或 `dexdump` 确认）：
   - `HermesEngine`、`HermesConfig`、`HermesSettingsStore`、`HermesSessionClient`
   - `HermesMcpBridge`、`HermesAccessibilityService`、`HermesNotificationListener`
   - `HermesShellActivity`、`HermesMainScreen`、`HermesSettingsScreen`
   - `AIToolHandler`（MCP 桥的兜底路径）
5. **Manifest 里这些声明还在**：两个 service（无障碍、通知监听）、`HermesService`

---

## 五、交付物

1. **一份补丁**：`git diff > /tmp/hermes-slim.patch`（或者推到你自己的分支，给分支名）
2. **一份报告** `瘦身报告.md`，包含：
   - 每一类删了什么、对应哪些文件
   - 删之前 / 之后 APK 大小
   - 构建耗时对比
   - 遇到的最大困难（比如哪些代码引用连在一起、怎么拆开的）
   - **你没能删掉的部分，以及为什么**（这很重要，别硬删）
3. **不要动**：`core/plugins/node/`、`core/hermes/`、`ui/hermes/` 里的任何文件

---

## 六、验收标准

| 项 | 标准 |
|---|---|
| APK 大小 | ≤ 150 MB（现在 325 MB） |
| 构建 | 能出包，不报错 |
| 入口 | 是 `HermesShellActivity` |
| 关键类 | 一个不少 |
| 补丁 | 能干净地应用到 `main` 分支 |

**宁可少删一点，也不要删出问题。** 删到 150 MB 做不到的话，删到 200 MB 也行，把删不掉的写清楚原因。

---

## 七、参考数据（当前包的构成）

```
APK 内文件总大小 665 MB（压缩后 325 MB）
  native 库              249 MB
  dex（Operit 代码）      199 MB
  其它 assets            101 MB   （其中 ubuntu 61MB 已由构建任务删除）
  node 运行时             47 MB
  DSHA 核心包             42 MB
```

**你的目标是把前两项砍掉一大半。**
