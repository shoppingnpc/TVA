# TVA · 世界树

**执行一次，从任意快照探索另一种可能。**  
_Run once. Branch anywhere._

这是一个时间线监控终端实验。你接手一条刚出现的分支，在证据还不完整时决定什么时候重置它。

**第一案 · 迟到七分钟**　工程师错过一班车。60 秒后分支越线，重置本身需要 10 秒。你愿意等到什么时候？

[值班手册（含结局）](docs/case-0001.md) · [架构与工作流程](docs/architecture.md) · [案件数据](scenarios/case-0001.json)

> 首案已支持 Java 21 引擎、Spring Boot API 与 PostgreSQL。已支持 Pulsar 双订阅和 WebSocket 断线补读。网页终端待开发。

[实时事件流 · 启动与联调](docs/live.md)

## 接手案件（Windows PowerShell）

在本机 PostgreSQL 创建由 tva 用户拥有的空库 tva。服务默认仅监听本机，启动时自动建表。可用 SPRING_DATASOURCE_URL 和 SPRING_DATASOURCE_USERNAME 覆盖地址与用户名。使用 JDK 21 和 Maven 3.9，在根目录运行：

```powershell
$env:TVA_DB_PASSWORD = Read-Host "本地数据库密码"
mvn clean package
java -jar temporal-server/target/temporal-server-0.1.0-SNAPSHOT.jar
```

另开 PowerShell，接手后立刻开始计时。每次新操作换一个 commandId，同一请求重试保留原值。

```powershell
$api = "http://localhost:8080/api"
$body = @{caseId="CASE-0001"; commandId=[guid]::NewGuid().ToString()} | ConvertTo-Json
$r = Invoke-RestMethod "$api/runs" -Method Post -ContentType application/json -Body $body
$url = "$api/runs/$($r.runId)"
Invoke-RestMethod $url
$cmd = @{commandId=[guid]::NewGuid().ToString()} | ConvertTo-Json
Invoke-RestMethod "$url/reset" -Method Post -ContentType application/json -Body $cmd
Start-Sleep 11
Invoke-RestMethod "$url/events?after=0"
Invoke-RestMethod "$api/archive"
```

时间字段用 Unix 毫秒，atMs 为相对时间。归档直接读最近 100 轮结案快照。事件回放只读取已提交记录。短剧本按开始时间与重置时刻重新推演，后台每 250 毫秒扫描，停机期间经过的时间也计入。

### 验证

- 服务启动后运行 `python tests/api.py`，验证幂等、并发、结案与归档。出现等待提示后可重启应用，需在 15 秒内恢复。
- 引擎边界测试独立运行。打包后在 PowerShell 执行：

```powershell
mvn -pl temporal-server -am install
mvn -pl temporal-server dependency:copy-dependencies
java -cp "temporal-server/target/dependency/*" tests/EngineCheck.java
```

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
$src = (Get-ChildItem temporal-common,kang-control,loki-engine,tva-governance,temporal-demo -Recurse -Filter *.java).FullName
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
- [x] 实现案件引擎和可控时钟测试
- [x] 接入 Spring Boot 与 PostgreSQL，支持案件恢复和回放
- [x] 用 Pulsar 分发实时事件与结案消息
- [x] WebSocket 实时推送和按序号续接
- [ ] 实现中文监控终端与证据对照

[早期日志实验设计](docs/design.md)
