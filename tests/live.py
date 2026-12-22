"""需要 Python 3.10+ 和 websockets 16，在独立测试库上运行。"""
import json
import time
import uuid
import http.client
from websockets.sync.client import connect


def api(path, body=None):
    c = http.client.HTTPConnection("127.0.0.1", 8080, timeout=5)
    try:
        c.request("POST" if body else "GET", "/api/" + path,
                  json.dumps(body) if body else None, {"Content-Type": "application/json"})
        r = c.getresponse()
        assert 200 <= r.status < 300, (path, r.status)
        return json.loads(r.read())
    finally:
        c.close()


def wait_for(check):
    for _ in range(240):
        stats = api("relay")
        if check(stats):
            return stats
        time.sleep(0.25)
    raise AssertionError(stats)


def receive(ws, kind):
    frame = json.loads(ws.recv(timeout=12))
    assert frame["type"] == kind, frame
    return frame


if __name__ == "__main__":
    before = wait_for(lambda s: s["connected"] and not s["pending"])
    run = api("runs", dict(commandId=str(uuid.uuid4()), caseId="CASE-0001"))["runId"]
    path = "runs/" + run
    url = "ws://127.0.0.1:8080/ws/" + path
    with connect(url, proxy=None) as ws:
        receive(ws, "READY")
        first = receive(ws, "NEXUS_DETECTED")
        api(path + "/reset", dict(commandId=str(uuid.uuid4())))
        second = receive(ws, "RESET_STARTED")
        assert second["seq"] == 2
    with connect(url + "?after=1", proxy=None) as ws:
        receive(ws, "READY")
        assert receive(ws, "RESET_STARTED") == second
        third = receive(ws, "STEP_REACHED")
        last = receive(ws, "PRUNED")
        assert api(path + "/events") == [first, second, third, last]
    after = wait_for(lambda s: s["archived"] > before["archived"]
                     and s["liveDeliveries"] >= before["liveDeliveries"] + 4 and not s["pending"])
    print("实时订阅、断线补读、档案落库通过", after, flush=True)
