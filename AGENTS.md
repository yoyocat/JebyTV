# AGENTS.md

给在本仓库工作的 AI 代理的规则。人类贡献者也照此执行。

---

## 1. 代码里不写注释

**这是硬规则。所有 `.kt`、`.xml`、`.gradle.kts` 文件里不留任何注释。**

包括但不限于：

- `//` 行注释
- `/* */` 块注释
- `/** */` KDoc
- XML 的 `<!-- -->`
- 被注释掉的旧代码

### 为什么

注释会和代码一起腐烂。这个仓库的前身积累了 2470 行注释，其中包含过时结论（"release 等满 5 秒"，实际是 500ms）、重复叙述、以及大段解释本可以自明的代码。注释密度高不等于可读性高。

代码该说清"做什么"，说清"为什么"是文档的事。

### 那"为什么"写在哪

| 内容 | 去处 |
|---|---|
| 设计决策、踩过的坑、实测数据 | `docs/design-notes.md`（按主题分章） |
| 本次改动的原因 | 提交信息正文 |
| 短期排查记录、临时结论 | 不落盘。要么进 design-notes，要么丢掉 |

**改代码时如果发现某个决定需要解释，去 `docs/design-notes.md` 对应章节补一句，不要在代码里加注释。**

### 唯一例外

无。工具链要求的标记（如 `@Suppress`、`//noinspection`）属于代码而非注释，可以用 —— 但仅限编译器/lint 真的需要时。

---

## 2. 代码风格

- Kotlin，4 空格缩进，不用 tab
- 命名说人话：`rebufferSeen` 而不是 `flag2`
- 私有函数按职责分段，段之间空一行，不用分隔线注释
- 长函数拆小，不要靠注释分段
- 表达式优先：`when`、`?.let`、`takeIf`，少写中间变量
- 中文只出现在**面向用户的字符串**里（UI 文案、日志消息），标识符一律英文

---

## 3. 构建与验证

工具链不在 PATH 里，先加载环境：

```powershell
. D:\rembyTV\toolchain\env.ps1
gradle :app:assembleDebug :app:testDebugUnitTest --offline --console=plain
```

打包：

```powershell
pwsh scripts/build-apks.ps1
```

产物：`app/build/outputs/apk/debug/app-armeabi-v7a-debug.apk`（电视是 32 位，装这个）。

**改完必须验证**：编译通过 + `testDebugUnitTest` 全绿。涉及 UI 焦点的改动还要在真机上走一遍关键路径（见第 6 节）。

---

## 4. 提交

Conventional Commits，英文，祈使句，标题小写开头、不超过 72 字符：

```
fix: bring you back to where you left off, not to the top
perf: give the list adapters stable ids and drop the focus retry timer
refactor: make focus a single piece of state with one exit point
```

正文说明**为什么改**，不要复述 diff。一次提交只做一件事。

不要提交调试代码：临时日志、`FDBG` 前缀、`TODO`、被注释掉的代码。

---

## 5. 硬约束

改动前先确认这些还成立：

| 项 | 值 |
|---|---|
| 目标设备 | 小米电视 4A，Amlogic S905，Android 6.0.1 |
| ABI | `armeabi-v7a`（32 位）为主 |
| 堆 | 默认档 128MB，`largeHeap` 上限 512MB |
| 面板 | 1080p |
| 服务端 RTT | 205ms（海外 Cloudflare） |
| 用户 | 家里老人 |

因此：

- **不做"让用户选"的交互。** 任何"请选择片源/解码/音轨"的对话框都算设计失败。
- **不要在热路径上分配大对象。** 列表滚动时每帧都在 bind。
- **不要依赖网络速度。** 这条链路上量不到真实容量，`App.linkMbps` 恒为 null 是故意的（原因见 design-notes 1.3）。
- **32 位包是默认交付物。** 不要引入只有 64 位可用的依赖。

---

## 6. 焦点相关的改动要格外小心

这个项目最容易坏的地方是焦点。改之前先读 `docs/design-notes.md` 第 2 章。

必须遵守：

- `applyFocus()` 是**唯一**出口，别在别处调 `requestFocus()`
- `navFocus` 是**唯一**的焦点目标状态，别加新字段表达同一件事
- 布局没跑完时 `requestFocus()` 会静默返回 false，用 `afterLayoutOnce()`
- 判断"看得见"要用 `fullyVisible()`，有 ViewHolder 不等于用户看得见
- 取条目位置用 `itemPosition()`，不要直接 `getChildAdapterPosition()`

真机验证路径（缺一不可）：

1. 冷启动 → 焦点落在第一张卡
2. 卡片 → 详情 → 返回 → 回到原卡，列表没被推动
3. 剧集 → 网格 → 某集 → 详情 → 返回 → 回到该集 → 再返回 → 回到该剧集卡
4. 搜索 → 点开一部 → 返回 → 结果、位置、焦点都在，键盘不弹
5. 切标签 → 焦点留在标签条；↓ 进内容区

---

## 7. 文档

- `README.md` / `README.en.md`：给用户看的安装和使用说明
- `docs/design-notes.md`：设计决策与踩坑记录（**新决定加这里**）
- `docs/实现计划.md`、`docs/通用化方案.md`：阶段性方案，历史存档，不再更新
