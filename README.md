# TVA · 世界树

**执行一次，从任意快照探索另一种可能。**  
_Run once. Branch anywhere._

假如 AI 已经读完一份长报告，你想看看另一种分析思路。能不能保留它整理好的事实，只重做后面的推理，再把两份结论放在一起比较？

这是 TVA 想解决的问题。我们把一次工作流称为一条「时间线」，把能再次使用的中间结果保存为「快照」。

> 当前进度：Java 21 本地演示可运行。使用内存快照和模拟日志，按规则统计，不调用 AI。

## 第一场实验 · 同一份数据，两种判断

```mermaid
flowchart TD
  A[导入模拟服务日志] --> B[提取事实并保存快照]
  B --> C[神圣时间线 · 排查数据库慢查询]
  B --> D[光荣使命 · 排查线程池阻塞]
  C --> E[时间剧场 · 对照证据与消耗]
  D --> E
```

## 三个阵营

| 阵营 | 职责 | 入口 |
| --- | --- | --- |
| KANG · 康 | 决定任务何时运行、可用多少额度 | [调度中心](kang-control) |
| LOKI · 洛基 | 运行任务，从快照分出新的执行路线 | [分支引擎](loki-engine) |
| TVA · 时间管理局 | 记录事件、回看历史，后续支持异常恢复 | [治理中心](tva-governance) |

三个模块共用[时间线模型](temporal-common)，先在一个进程内协作。界面规划见[控制台](temporal-console)。

## 运行时间剧场

安装 JDK 21，在项目根目录运行。无需数据库、模型密钥或 Maven。

Linux、macOS 或 Git Bash：

```bash
sh run.sh
```

Windows PowerShell：

```powershell
$src = (Get-ChildItem -Recurse -Filter *.java).FullName
New-Item -ItemType Directory -Force target/classes | Out-Null
javac -encoding UTF-8 -d target/classes $src
java -cp target/classes io.github.shoppingnpc.tva.demo.Demo
```

[演示入口](temporal-demo/src/main/java/io/github/shoppingnpc/tva/demo/Demo.java) 读取三条内置记录，保存快照后清空原列表。四条分支依次运行，每次调度预扣 10 点模拟额度，初始额度为 30 点。

| 分支 | 预期结果 | 剩余额度 |
| --- | --- | --- |
| 慢查询 | 命中 2 条 | 20 |
| 异常演练 | 模拟超时，保留失败事件 | 10 |
| 线程等待 | 命中 1 条 | 0 |
| 超额演练 | 调度前拒绝 | 0 |

程序自动检查快照复用、凭证防重、主线不变、失败隔离和回放消耗。最后应显示「自检通过」。事件仅保留到进程退出。使用 Maven 3.9 时可另执行 `mvn clean verify` 编译各模块。

## 开发路线

- [x] 划分模块，约定调度、分支与历史查询接口
- [x] 用本地模拟执行器跑通一条主线和两条分支
- [ ] 持久化快照，支持失败重试与历史回放
- [ ] 接入模型，按分支统计耗时与额度消耗

[阅读第一版设计与验收规则](docs/design.md)
