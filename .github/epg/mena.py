#!/usr/bin/env python3
"""Reading test for the Arabic guide."""
import datetime as dt, json, re, sys, time, urllib.parse, urllib.request
import france
from grab import HEAD
UA = {"User-Agent": HEAD["User-Agent"]}
day = dt.datetime.now(dt.timezone.utc).date()
T = {}
for lang in ("en", "ar"):
    b = urllib.parse.urlencode({"dateFiltre": day, "hoursFiltre": 0, "satLineup": 33, "satSatellite": 1, "userDateTime": 0, "userTimezone": "Europe/London"}).encode()
    try:
        s = urllib.request.urlopen(urllib.request.Request("https://www.sat.tv/wp-content/themes/twentytwenty-child/ajax_chaines.php", b, {**UA, "Content-Type": "application/x-www-form-urlencoded; charset=UTF-8", "Cookie": "pll_language=" + lang}), timeout=90).read().decode()
    except Exception as e:
        print("STOP", lang, e); break
    for c in s.split("<div class='container-channel-events ")[1:]:
        m, k = re.search(r"channel-title'?[^>]*>([^<]+)", c), re.search(r"/([a-z]+-\d+)\.\w+' />", c)
        ev = re.split(r"class='container-event ", c)[1:]
        if m and k:
            T.setdefault(k[1], {})[lang] = (m[1].strip(), len(ev), sum("no-img" not in e.split("event-data")[0] and "<img" in e for e in ev))
    if lang == "en":
        x = s.split("container-event ")[30]
        print("RAW", repr(x[:1500]))
        time.sleep(45)
print("TABLE", json.dumps(T, ensure_ascii=False))
s = urllib.request.urlopen(urllib.request.Request("https://www.snrt.ma/ar/amalay", headers=UA), timeout=60).read().decode()
i = s.find("سلسلة وثائقية", s.find("</h1>"))
print("DESC", s[i - 700:i + 200])
for p in re.findall(r'https://www\.snrt\.ma/sites/default/files/styles/[^"\s]+', s)[:3]:
    print("SIZE", p, france.size(france.raw(p)))
p = "https://www.snrt.ma/sites/default/files/2024-03/vignette-640x360_29.jpg"
print("SIZE", p, france.size(france.raw(p)))
