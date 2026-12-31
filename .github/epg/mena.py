#!/usr/bin/env python3
"""Reading test for the Arabic guide."""
import collections, datetime as dt, json, re, urllib.parse, urllib.request, zoneinfo
import france
from grab import HEAD
UA = {"User-Agent": HEAD["User-Agent"], "Accept-Language": "ar"}
day = dt.datetime.now(dt.timezone.utc).date()


def req(url, data=None, **h):
    try:
        with urllib.request.urlopen(urllib.request.Request(url, data=data, headers={**UA, **h}), timeout=60) as r:
            return r.read().decode("utf-8", "replace")
    except Exception as e:
        print("FAILED", url[:110], e, flush=True)
        return ""


print("Casablanca offset", dt.datetime.now(zoneinfo.ZoneInfo("Africa/Casablanca")).utcoffset())
want = ["MBC 1", "MBC 2", "MBC 5", "MBC Max", "MBC Masr HD", "Al Aoula", "Al Aoula HD", "2M Maroc", "2M Monde", "Arryadia", "Athaqafia", "Al Maghribia", "Medi 1 TV", "Tele Maroc", "Chada TV", "M24 TV",
        "Dubai HD", "CBC", "Rotana Cinema KSA", "LBC", "Al Jazeera HD", "Nile Drama", "Star 1", "Al Sumaria TV", "Jordan TV HD", "Tunisia Nat 1 HD"]
kept = ""
for lu in "33 35 37 38 39 40 41 42 43 44 45 46 47 48 49 50 68 71 72".split():
    s = req("https://www.sat.tv/wp-content/themes/twentytwenty-child/ajax_chaines.php",
            urllib.parse.urlencode({"dateFiltre": day, "hoursFiltre": 0, "satLineup": lu, "satSatellite": 1, "userDateTime": 0, "userTimezone": "Europe/London"}).encode(),
            **{"Content-Type": "application/x-www-form-urlencoded; charset=UTF-8", "Cookie": "pll_language=ar"})
    st = {}
    for c in s.split("container-channel-events")[2:]:
        m = re.search(r"channel-title'?[^>]*>([^<]+)", c)
        ev = re.split(r"class='container-event ", c)[1:]
        if m:
            st[m[1].strip()] = (len(ev), sum("no-img" not in e.split("event-data")[0] and "<img" in e for e in ev))
    names = list(st)
    print(lu, len(s) // 1000, "KB", len(st), "channels,", sum(v[0] > 0 for v in st.values()), "with programmes", names[:3], {w: st[w] for w in want if w in st}, flush=True)
    kept = s or kept
i = kept.find("event-data-title")
for x in re.split(r"class='container-event ", kept)[40:46]:
    print("SAT", re.sub(r"\s+", " ", x)[:900])
pic = re.findall(r"src='([^']*epg-\d+[^']*)'", kept)[:3]
for p in pic:
    print("PIC", p, france.size(france.raw("https://www.sat.tv" + p if p.startswith("/") else p)))
for node in (1208, 4069, 4070, 4071, 4072, 4073, 4075):
    s = req(f"https://www.snrt.ma/ar/node/{node}")
    d = collections.Counter(re.findall(r"grille-line (\d{8})", s))
    print("SNRT", node, len(s), dict(d), flush=True)
    if node == 1208:
        for x in re.split(r'<div class="[^"]*grille-line', s)[150:153]:
            print(re.sub(r"\s+", " ", x)[:1500])
s = req("https://www.snrt.ma/ar/amalay")
i = s.find("</h1>")
print("SNRT PAGE", re.sub(r"\s+", " ", s[i - 100:i + 900]))
print("BLUE 2M", [(france.stamp(p["start"])[8:12], p["title"], (p["desc"] or "")[:40], bool(p["pic"])) for p in (france.blue("3", day) or [])[:12]])
g = (france.get(france.SFR.format(f"{day:%Y%m%d}")) or {}).get("epg") or {}
for sid in ("340", "665", "3380", "3774", "769", "956"):
    r = france.sfr(g.get(sid) or [])
    print("SFR", sid, len(r), sum(bool(p["pic"]) for p in r), [(france.stamp(p["start"])[8:12], p["title"], (p["desc"] or "")[:40]) for p in r[:9]], flush=True)
t = json.loads(req("https://hodor.canalplus.pro/api/v2/mycanal/authenticate.json/webapp/6.0?experiments=beta-test-one-tv-guide:control&offerZone=cpafr&offerLocation=ci") or "{}").get("token")
for sid in ("180320", "180574"):
    d = json.loads(req(f"https://hodor.canalplus.pro/api/v2/mycanal/channels/{t}/{sid}/broadcasts/day/0") or "{}") if t else {}
    r = [x for y in d.get("timeSlices") or [] for x in y.get("contents") or []]
    print("CANAL", sid, len(r), json.dumps(r[:4], ensure_ascii=False)[:2500], flush=True)
    for x in r[5:7]:
        print("DETAIL", req(x["onClick"]["URLPage"])[:100] and json.dumps((json.loads(req(x["onClick"]["URLPage"])).get("detail") or {}).get("informations"), ensure_ascii=False)[:1500])
s = req("https://chada.ma/fr/chada-tv/grille-tv/")
i = s.find("stopfix")
print("CHADA", len(s), re.sub(r"\s+", " ", s[i:i + 1500]))
for sid in ("387238", "400917"):
    d = json.loads(req(f"https://api2.shahid.net/proxy/v2.1/shahid-epg-api/?csvChannelIds={sid}&from={day + dt.timedelta(2)}T00:00:00.000Z&to={day + dt.timedelta(2)}T23:59:59.999Z&country=SA&language=ar&Accept-Language=ar") or "{}")
    for c in d.get("items") or []:
        print("SHAHID", sid, len(c["items"]), [(x["title"], x["emptySlot"], bool(x["productPoster"])) for x in c["items"][:12]])
