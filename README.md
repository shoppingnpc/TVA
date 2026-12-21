# TVA · 世界树

**执行一次，从任意快照探索另一种可能。**  
_Run once. Branch anywhere._

这是一个时间线监控终端实验。你接手一条刚出现的分支，在证据还不完整时决定什么时候重置它。

**第一案 · 迟到七分钟**　工程师错过一班车。60 秒后分支越线，重置本身需要 10 秒。你愿意等到什么时候？

[值班手册（含结局）](docs/case-0001.md) · [架构与工作流程](docs/architecture.md) · [案件数据](scenarios/case-0001.json)

> 当前可运行的是下方 Java 21 日志分析演示。首案已完成规则与剧本设计，案件引擎、Pulsar 和网页终端尚待实现。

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
- [x] 定义第一案的剧本、重置规则与验收用例
- [ ] 实现案件引擎和可控时钟测试
- [ ] 接入 Spring Boot 与 PostgreSQL，支持案件恢复和回放
- [ ] 用 Pulsar 分发实时事件与结案消息
- [ ] 实现中文监控终端与证据对照

[早期日志实验设计](docs/design.md)
