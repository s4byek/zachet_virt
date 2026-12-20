import datetime
import http.cookiejar
import json
import sys
import time
import urllib.request

port = int(sys.argv[1]) if len(sys.argv) > 1 else 37481
if port not in (37481, 38671):
    raise SystemExit("Use 37481 or 38671")
base = f"http://localhost:{port}"
browser = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
with browser.open(base + "/bff/csrf", timeout=10) as response:
    csrf = json.load(response)
day = datetime.date.today() + datetime.timedelta(days=1)
data = dict(guestsCount=2, startTime=f"{day}T18:00:00", endTime=f"{day}T19:00:00",
            hallType="MAIN", nearWindow=False)
headers = {"Content-Type": "application/json", csrf["headerName"]: csrf["token"]}
for i in range(30):
    request = urllib.request.Request(base + "/api/deposits/calculate", json.dumps(data).encode(), headers)
    with browser.open(request, timeout=10) as response:
        print(i + 1, response.status)
    time.sleep(0.3)
