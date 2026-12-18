# Hermes 交接包

> 给云电脑（WorkBuddy）上的 agent。
> **这个包里是 Hermes 项目的全部背景资料 + 一个可安装的 APK。**

---

## 你先读这个

| 顺序 | 文件 | 内容 |
|---|---|---|
| 1 | `01-requirements.md` | **产品要做成什么样**（含用户原话） |
| 2 | `02-status-and-gaps.md` | 做到哪了、**已知漏洞**、建议顺序 |
| 3 | `03-quickstart.md` | 怎么装、怎么填密钥、几个坑 |
| 4 | `06-slim-task.md` | **一件具体可执行的活**（收益最大、边界最清楚） |
| 5 | `07-phone-tools.md` | **手机工具（MCP 桥）：现有 8 个 + 该补的 + 怎么加一个** |

---

## 目录

```
hermes-docs/
├── README.md
├── 01-requirements.md        需求全记录（产品目标）
├── 02-status-and-gaps.md        现状、漏洞、待办
├── 03-quickstart.md          上手指南
├── 04-ui-inventory.md      界面要显示什么（57 种事件 + 50 个界面模块）
├── 05-core-and-settings.md    核心骨架 + 10 个必须留口子的设置点
├── 06-slim-task.md        APK 瘦身：325 MB → 150 MB
├── 07-phone-tools.md      手机工具：现有 8 个、待补清单、加工具的四步
├── apk/
│   └── Hermes-Operit.apk   最新可安装的包（324 MB）
└── history/               早期方案，仅供参考（可能已过时）
```

### `history/` 里有什么（想查细节再翻）

| 文件 | 内容 |
|---|---|
| `Hermes-项目总文档.md` | **578 KB 的全过程记录**，几乎所有讨论都在里面；找不到答案就搜这里 |
| `Hermes-DSHA机制提炼.md` | DSHA 的机制逐条拆解（工具调用、上下文压缩、审批、目标、计划、子智能体、工作流、后台任务、钩子、MCP…） |
| `Hermes-DSHA核心能力清单.md` | DSHA 能力清单 + 落到手机上的对应实现 |
| `Hermes-DSHA交互架构移植方案.md` | 交互层怎么对接 DSHA（会话/事件/流式） |
| `Hermes-功能清单.md` | 功能清单（保留/删除/新增） |
| `Hermes-启动动画-定案.md` | 开机动画定案（鲸鱼、粒子、2 秒） |
| `Hermes-换皮方案-V1.md` | 黑蓝配色与界面方案 |
| `Hermes-终态方案.md` / `Hermes-进度与顺序.md` / `Hermes-施工日志.md` | 目标形态、施工顺序、日志 |
| `云端agent任务书.md` | 早前给云电脑写的任务书（格式可参考，内容可能已过时） |

---

## 最重要的一句话

**这个项目最大的问题不是功能不够，是「AI 一次话都没回过」。**

所有功能（事件显示、待办、审批、无障碍服务、通知）都写好了，
但链路从没在真机上完整跑通过一次。**先让它回第一句话，再谈别的。**

---

## 几个不要踩的坑

1. **不要推送到 GitHub**（除非任务书明确要求）——产出补丁交回来审核
2. **不要改 `core/plugins/node/`、`core/hermes/`、`ui/hermes/`**——这些是 Hermes 自己的
3. **旧密钥 `sk-4a46611575d54ed1aec68b3f57479fbe` 已泄露**，测试时用新的
4. **删代码要一层层来**：每删一批就构建一次，编译报错说明还有引用

---

## 仓库

```
https://github.com/xvci123/Operit   分支 main
```


---

## 怎么拿到这个仓库

```bash
git clone https://github.com/xvci123/Operit.git
cd Operit
ls hermes-docs/          # 就是这些文档
```

APK：仓库的 **Releases** 页面（`https://github.com/xvci123/Operit/releases`）。
