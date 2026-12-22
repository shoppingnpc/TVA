# 接通时间剧场 · Pulsar 与实时终端

后端默认只监听本机。沿用[首页](../README.md)的 PostgreSQL 配置，先准备好应用 jar。首版限定一个服务实例、一个专用 Topic、一套数据库。

## 启动

开发机安装 Docker 后，使用 PowerShell 启动单机 Pulsar。映射 18080 避开 Spring Boot 的 8080。首次启动需等待 Broker 就绪，重启时沿用同一容器。

```powershell
docker run -d --name tva-broker -p 127.0.0.1:6650:6650 -p 127.0.0.1:18080:8080 apachepulsar/pulsar:4.0.5 bin/pulsar standalone -a 127.0.0.1 --no-functions-worker --no-stream-storage
$env:TVA_PULSAR_ENABLED = "true"
java -jar temporal-server/target/temporal-server-0.1.0-SNAPSHOT.jar
```

已有服务可设置 TVA_PULSAR_URL（默认 pulsar://127.0.0.1:6650）和 TVA_PULSAR_TOPIC（默认 persistent://public/default/tva-run-events-v1）。不要在不同数据库间共用 Topic。首次启用会发布该库中所有尚未发送的事件。关闭时保留待发布记录，WebSocket 仍每五秒检查数据库。

## 事件从哪里来

1. 案件和 run_event 在同一事务提交。单发布线程每批最多取 64 条，按运行编号设置消息键，发送得到确认后更新 published_at。网络失败保留原记录，重新建立连接。
2. terminal-live 与 case-archive 是两个独立的 Exclusive 订阅。前者唤醒对应运行的在线连接，后者只把 PRUNED 和 BREACHED 写进结案索引，按 run_id 和 last_seq 去重。索引滞后时，归档接口仍从运行记录返回结果。
3. 消息允许重投。每条连接保留最后发送的序号，同一运行的多次通知可以合并。写线程按序读取已提交事件。没有在线用户也确认消费，重连时直接从数据库补读。

## 连接协议

在本机服务的同源页面打开开发者工具，例如访问 http://127.0.0.1:8080/api/relay 后打开控制台。把首页接手案件所得编号填入下面的 id。

```js
const id = "替换为 runId"
let after = 0
function watch() {
  const socket = new WebSocket("ws://127.0.0.1:8080/ws/runs/" + id + "?after=" + after)
  socket.onmessage = ({data}) => {
    const event = JSON.parse(data)
    if (event.type === "READY") return
    console.log(event.seq, event.text, event.deviationBp / 100 + "%")
    after = event.seq
  }
  return socket
}
let socket = watch()
```

断线后调用 `socket = watch()`。首帧 READY，随后只发 seq 大于 after 的事件，格式与历史查询一致。省略 after 从 0 开始。编号未知或游标超出范围时连接关闭。客户端应在处理完事件后保存游标。重置仍走 HTTP，不能从 WebSocket 修改案件。

## 验收与排障

- GET /api/relay 返回 enabled、connected、pending（数据库待发布数）、liveDeliveries（本进程收到的实时消息次数，含重复）和 archived（本库结案索引行数）。pending 不等于 Broker 的订阅积压。
- 在独立测试库启动应用，安装 Python 3.10+ 和 websockets 16。执行 `python tests/live.py` 检查双订阅、实时重置、断线补读和回放一致性。
- 执行 `docker stop tva-broker`，再运行 `python tests/api.py`。此时案件仍可结案，pending 上升。执行 `docker start tva-broker`，等待连接恢复并检查 pending 清零、archived 增加。
- 重投验证仅限独立测试库。把单轮 run_event 的 published_at 置空，保持终端连接，确认 liveDeliveries 增加、已显示序号不会重发，档案数保持不变。
- 本地版未接入用户鉴权、死信隔离或多实例广播。请勿对公网开放。异常消息会重试，排查时检查日志中的订阅名和消息编号。
