"""在本地服务运行时执行。创建一轮真实演练，可在等待期间重启服务。"""
import json, uuid, time, http.client
from concurrent.futures import ThreadPoolExecutor

def request(path, data=None):
    c = http.client.HTTPConnection("127.0.0.1", 8080, timeout=5)
    try:
        c.request("GET" if data is None else "POST", "/api/" + path,
                  json.dumps(data) if data else None, {"Content-Type": "application/json"})
        r = c.getresponse()
        return r.status, json.loads(r.read())
    finally:
        c.close()

def command():
    return {"commandId": str(uuid.uuid4())}

start = dict(command(), caseId="CASE-0001")
code, view = request("runs", start)
assert code == 201 and request("runs", start) == (code, view)
path = "runs/" + view["runId"]
keys = [command(), command()]
with ThreadPoolExecutor(2) as pool:
    results = list(pool.map(lambda k: request(path + "/reset", k), keys))
assert sorted(x[0] for x in results) == [202, 409], results
for key, result in zip(keys, results):
    assert request(path + "/reset", key) == result
print("并发与幂等通过，等待结案", flush=True)
time.sleep(15)
assert request(path)[1]["status"] == "PRUNED"
events = request(path + "/events")[1]
assert events == request(path + "/events")[1]
assert request(path + "/events?after=1")[1] == events[1:]
assert [e["type"] for e in events].count("RESET_STARTED") == 1
assert events[-1]["type"] == "PRUNED"
assert view["runId"] in [row["runId"] for row in request("archive")[1]]
print("重置、回放与归档通过")
