#!/usr/bin/env python3
"""Reading test for the Arabic guide."""
import re, time, urllib.request
import france
from grab import HEAD
def g(u):
    try:
        return urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": HEAD["User-Agent"]}), timeout=60).read().decode("utf-8", "replace")
    except Exception as e:
        print("STOP", u, e); return ""
for v in ("maghreb", "arabic", "afrique"):
    s = g("https://www.medi1tv.com/ar/grille/" + v)
    ts = [m.start() for m in re.finditer(r"\b\d\d:\d\d\b", s)]
    print("GRID", v, len(s), len(ts), re.findall(r"\b\d\d:\d\d\b", s)[:60])
    print("LINKS", sorted(set(re.findall(r'href="([^"]*grille[^"]*)"', s)))[:30])
    if ts and v == "maghreb":
        print("HTML", s[max(0, ts[0] - 2500):ts[0] + 3500].replace("\n", "\\n").replace("\t", ""))
    time.sleep(2)
s = g("https://www.snrt.ma/ar/node/4070")
print("ARRYADIA", sorted(set(re.findall(r"grille-line (\d{8})", s))))
