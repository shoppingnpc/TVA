# TVA 监控终端 · 第一版架构与工作流程

[项目首页](../README.md) · [值班手册与结案规则](case-0001.md) · [剧本数据](../scenarios/case-0001.json)

本文是开发计划。当前实现范围见首页。首版限定为本地、单操作员、一条主线、一条分支、一个固定案件。无需模型、Redis 或多服务部署。

## 1. 谁决定案件结果

采用 Java 21 + Spring Boot 模块化单体。一个进程负责裁决和消息消费，PostgreSQL 保存事实，Apache Pulsar 分发已发生的事件，Vue 3 + Canvas 显示。浏览器通过 HTTP 提交操作，通过 WebSocket 收增量。

**只有 RunService 能改变一轮案件的状态。** 指令以数据库取得运行行锁后的时间为准。消息拥堵可以让屏幕晚到，但不能让按时完成的重置变成失败。剧情偏离度取剧本，消息积压取真实订阅指标。无指标显示「未知」。

```mermaid
flowchart TD
  UI[值班终端] -->|接手或重置| R[RunService]
  K[KANG 到期扫描] --> R
  R --> L[LOKI 计算下一状态]
  L -->|变更及事件| R
  R -->|同一事务| DB[(PostgreSQL)]
  DB --> O[待发布事件扫描]
  O --> P[Apache Pulsar]
  P --> W[实时订阅]
  P --> A[档案订阅]
  W -->|WebSocket| UI
  A --> S[(结案索引)]
```

| 模块 | 首版责任 | 边界 |
| --- | --- | --- |
| temporal-common | 案件、运行、结果和事件的值对象 | 不依赖 Spring、数据库、Pulsar |
| kang-control | 选出到期运行，提供时间策略 | 不直接改状态；原额度调度器仅用于旧演示 |
| loki-engine | 纯函数推进剧情、计算重置与红线先后，输出新状态和事件 | 接收显式时间，不读系统时钟，不调用外部服务 |
| tva-governance | 归档摘要、历史回放和缺序检测 | 不反向修改运行；回放不复用调度入口 |
| temporal-server（拟新增） | Spring Boot 启动、RunService、事务、HTTP、Pulsar、WebSocket 适配 | 组合上述模块，各业务模块不互相依赖 |
| temporal-console | Vue 3、Canvas、证据与回放 | 只绘制已确认的事实，倒计时仅供参考 |
| temporal-demo | 保留原有命令行自检 | 维持 JDK 独立运行，不把旧日志分析改成剧情规则 |

## 2. 一轮案件怎么跑

1. **接手**。载入指定版本的服务端 JSON，检查时间递增、偏离度范围及唯一末尾红线。生成 runId，冻结剧本副本，写入 0 秒事件，计算下一到期时刻。客户端只拿到公开规则和已发生的内容。
2. **推进**。KANG 每 250 毫秒查一次到期运行。与人工指令共用同一个事务入口。锁定 run 行后取数据库当前时间（PostgreSQL 用 clock_timestamp()），按计划时间依次处理所有已到期节点，不能按轮询次数加进度。
3. **重置**。先检查同一 commandId 的历史响应，再检查请求所指运行。先补齐到当前时刻的事实，再判断能否重置。接受后写 reset_due_at 和 RESET_STARTED。重复点击不会延长倒计时。拒绝操作时仍提交刚补齐的事实和拒绝结果，避免回滚已发生的越线。
4. **裁决**。下一到期时间取下一剧情节点和重置完成时间的较小值。同刻按手册优先级裁决。终态清空 next_due_at，不允许后续剧情或再次重置。扫描停顿后按原定发生时间补算，分别记录发生时间和落库时间。
5. **分发**。运行状态、事件日志和指令响应在同一事务内写入。提交后独立发布到 Pulsar。HTTP 响应直接返回当前快照和最后序号，无须等待广播。
6. **恢复**。断线先重新订阅并缓冲消息，再读运行快照，忽略不大于快照序号的消息。发现缺口从事件接口补齐。运行中每 5 秒及预计截止时校准快照，避免最后一条消息丢失后界面永久停留。
7. **结案**。按运行事件回放。档案索引可能短暂滞后，单轮结果以运行表为准。重新接手使用新的 commandId 和 runId。

```mermaid
stateDiagram-v2
  [*] --> ACTIVE
  ACTIVE --> RESETTING: 已接受重置
  ACTIVE --> BREACHED: 到达红线
  RESETTING --> PRUNED: 重置先完成
  RESETTING --> BREACHED: 红线先到或同刻
  PRUNED --> [*]
  BREACHED --> [*]
```

完整调查是 PRUNED 的取证结果。告警等级、连接状态和消息积压独立于生命周期。

## 3. 数据与接口

| 表 | 关键字段和约束 |
| --- | --- |
| case_run | run_id 主键，case_id、script_version、script_json、started_at、next_step、next_due_at、reset_due_at、status、deviation_bp、evidence、last_seq。索引 next_due_at。 |
| run_event | event_id 主键，唯一 (run_id, seq)，type、occurred_at、recorded_at、payload、published_at、retry_at。业务字段只追加，发布标记可更新。 |
| command_receipt | command_id 主键，request_hash、run_id、http_status、response。先在事务内争取唯一键，重试返回原响应，同键不同请求返回 409。 |
| case_archive | run_id 主键，last_seq、outcome、closed_at。档案订阅只处理两个终态，按更高序号幂等写入。 |

偏离度以整数基点保存，70 表示 0.7%，10000 表示 100%。时间戳用 timestamptz，剧情的历史日期独立保存。

| 契约 | 语义 |
| --- | --- |
| POST /api/runs | 传 caseId、commandId；201 返回运行快照。未知案件 404。 |
| POST /api/runs/{id}/reset | 传 commandId；202 表示已启动，返回 resetDueAt。新指令遇到进行中或终态返回 409 与当前状态。 |
| GET /api/runs/{id} | 返回状态、serverTime、startedAt、redlineAt、resetDueAt、lastSeq、已公开线索。 |
| GET /api/runs/{id}/events?after=0 | 返回 seq 大于 after 的已发生事件，按序升序。单案固定短列表。 |
| GET /api/archive | 查已结案摘要。 |
| WS /ws/runs/{id} | 连接就绪后发送 READY，后续只推事件。客户端不能在此发重置命令。 |

## 4. Pulsar 怎么用

第一版用一个非分区持久化 Topic：`persistent://public/default/tva-run-events-v1`。以 runId 为消息键。创建两个持久订阅后再开放发布，均用 Exclusive 和单消费者。后续扩容再评估分区和按键消费。

- **terminal-live**：把消息放入本机广播队列后确认。无在线终端也确认，慢连接断开后自行补读。
- **case-archive**：非结案消息直接确认，结案消息在摘要事务成功后确认。写入失败保留重投机会。重投不能生成第二份档案。

事件示例（序号从 1 起，首条为迟到，示例中第 4 条为 26 秒剧情）：

```json
{
  "schemaVersion": 1,
  "eventId": "adc4da6c-c58b-448d-9fa1-ae35b1960134",
  "runId": "8facb385-c071-461f-9597-a652b0b04780",
  "seq": 5,
  "type": "RESET_STARTED",
  "occurredAt": "2026-12-21T12:00:30Z",
  "payload": {"resetDueAt": "2026-12-21T12:00:40Z"}
}
```

业务类型为 NEXUS_DETECTED、STEP_REACHED、RESET_STARTED、PRUNED、BREACHED。证据放在 STEP_REACHED 中。Pulsar Message ID 只用于中间件定位，业务去重靠 eventId 和 (runId, seq)。

单发布器按运行序号发送，前序未成功时暂停该运行的后续事件。收到发送确认后再标 published_at。若确认后进程退出，允许重复发送，接收方按序号去重。Broker 不可用时保留待发布记录并退避重试，HTTP 和时钟继续工作。终端分开显示数据库待发布数、订阅积压和最近同步时间。

参考 [Pulsar 消息与订阅](https://pulsar.apache.org/docs/4.0.x/concepts-messaging/)。正常剪枝属于业务结果，不能当作消费失败送入死信队列。

## 5. 开发顺序和验收

每一步单独提交，先写失败用例再实现。固定时间测试禁止真实等待一分钟。

| 顺序 | 交付 | 验收 |
| --- | --- | --- |
| 1 | CaseScript、RunState、CaseEngine 与可控时钟测试 | 使用下表验证边界。一次跳至 70 秒与逐步推进结果相同；已结案再推进无事件。 |
| 2 | temporal-server、数据库迁移、运行与回放 API | 两个并发重置仅一个生效；同键重发结果一致；服务重启能补算。 |
| 3 | Pulsar 发布器、两个订阅、WebSocket 与 Compose | 停 Broker 后重置仍有效；恢复后可补发；重投不重复结案；暂停档案订阅不影响实时订阅。 |
| 4 | 中文值班终端与时间剧场 | 两个浏览器看到同一结局；断网重连补齐，回放不产生新消息；新开一轮不覆盖旧档案。 |

| 发起时刻 | 应有结果 | 已收证据 |
| --- | --- | --- |
| 0 秒 | 10 秒重置 | 无 |
| 36 秒 | 46 秒重置，完成优先于同刻线索 | E1、E2 |
| 36.001 秒 | 46.001 秒重置 | 全部 |
| 49.999 秒 | 59.999 秒重置 | 全部 |
| 50 秒 | 60 秒越线，红线优先 | 全部 |
| 不操作 | 60 秒越线 | 全部 |
