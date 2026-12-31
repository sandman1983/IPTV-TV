#!/usr/bin/env python3
"""Dutch guide -> XMLTV, only for the channels in netherlands.txt. Source: Ziggo (scene of the episode in 16:9, category, season and episode).

netherlands.py OUT.xml.gz [PREVIOUS.xml.gz]
Ziggo answers one question per programme, so a programme already in the previous guide is not asked again (sport is: its texts change late).
What does not answer keeps what the previous guide had. If most channels fail, the script fails and writes nothing.
"""
import collections, concurrent.futures as cf, datetime as dt, gzip, json, os, re, sys, urllib.error, urllib.parse, urllib.request, time
from zoneinfo import ZoneInfo
import xml.etree.ElementTree as ET
from france import clean, number, programme, stamp

DAYS, SPORT_DAYS = 3, 7
NAME = "Elite TV Netherlands 1"         # another number = everything is read again
HERE = os.path.dirname(os.path.abspath(__file__))
AMSTERDAM = ZoneInfo("Europe/Amsterdam")
AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
HOST = "https://staticqbr-prod-nl.gnp.cloud.ziggogo.tv"
LIST = HOST + "/eng/web/epg-service-lite/nl/en/events/segments/{:%Y%m%d%H}0000"
ONE = "https://spark-prod-nl.gnp.cloud.ziggogo.tv/eng/web/linear-service/v2/replayEvent/{}?returnLinearContent=true&forceLinearResponse=true&language=nl"
PIC = HOST + "/image-service/intent/{}/episodeStill?w=640"      # without a size: up to 3840x2160, 5 MB
SPORT = re.compile(r"^(?:ESPN|Ziggo\.Sport|Eurosport|Viaplay)")
# Ziggo gives several categories in any order, and apps show one: the most telling first.
FIRST = ["Voetbal", "Film", "Kinderen", "Nieuws", "Weer", "Soap", "Documentaire"]
VAGUE = {"Sport", "Entertainment", "Reality", "Drama"}


def ask(url, tries=3):
    """Parsed JSON, {} when Ziggo has nothing, None = no answer."""
    for n in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": AGENT, "Accept": "*/*"}), timeout=60) as r:
                return json.loads(r.read())
        except Exception as e:
            if getattr(e, "code", 0) == 404:
                return {}
            if n == tries - 1:
                print(f"failed: {url[:170]}: {e}", flush=True)
                return None
            time.sleep(2 * (n + 1))


def category(names):
    names = [x for x in dict.fromkeys(names or []) if x]
    return next((x for x in FIRST if x in names), None) or next((x for x in names if x not in VAGUE), None) or next(iter(names), "")


def element(cid, x, d):
    s, n, sub = number(d.get("seasonNumber"), 99), number(d.get("episodeNumber"), 9999), clean(d.get("episodeName"))
    title = clean(d.get("title") or x["title"])
    if n:                                                   # "Aflevering 65" already says the number
        sub = re.sub(rf"^(?:Aflevering|Afl\.?)\s*0*{n}(?!\d)[\s:.·-]*", "", sub, flags=re.I)
        if not s:
            sub = f"E{n}" + (f" · {sub}" if sub and sub.lower() != title.lower() else "")
    return programme(cid, {"start": x["startTime"], "stop": x["endTime"], "title": title, "sub": sub, "desc": d.get("longDescription") or d.get("shortDescription"), "genre": category(d.get("genres")),
                           "year": str(d.get("productionDate") or "")[:4], "season": s, "episode": n, "pic": PIC.format(x["id"])}, "nl")


def main(out, previous=None):
    chans = []
    for line in open(os.path.join(HERE, "netherlands.txt"), encoding="utf-8"):
        if line.strip() and not line.startswith("#"):
            src, cid = (x.strip() for x in line.split("|", 1))
            chans.append((src.split("+"), cid))
    today = dt.datetime.now(AMSTERDAM).date()
    lo = dt.datetime.combine(today, dt.time(), AMSTERDAM).timestamp()
    end = {cid: dt.datetime.combine(today + dt.timedelta(SPORT_DAYS if SPORT.match(cid) else DAYS), dt.time(), AMSTERDAM).timestamp() for _, cid in chans}
    old, same = {}, False
    if previous and os.path.exists(previous):
        try:
            root = ET.parse(gzip.open(previous)).getroot()
            same = root.get("generator-info-name") == NAME
            for e in root.iter("programme"):
                old.setdefault(e.get("channel"), {})[e.get("start")] = e
        except Exception as x:
            print("previous guide ignored:", x)

    # The lists: every channel at once, in pieces of six hours (UTC). A programme can be in two pieces.
    first = dt.datetime.fromtimestamp(lo, dt.timezone.utc).replace(hour=0)
    far = max(end.values())
    pieces = [t for t in (first + dt.timedelta(hours=6 * n) for n in range(4 * (SPORT_DAYS + 2))) if t.timestamp() + 21600 > lo and t.timestamp() < far]
    events, holes = collections.defaultdict(dict), 0
    with cf.ThreadPoolExecutor(8) as pool:
        for r in pool.map(ask, [LIST.format(t) for t in pieces]):
            holes += r is None
            for e in (r or {}).get("entries") or []:
                for x in e.get("events") or []:
                    if clean(x.get("title")) and x["endTime"] > max(x["startTime"], lo):
                        events[e["channelId"]][x["startTime"]] = x

        keep, jobs, kept = {}, [], 0
        for src, cid in chans:
            use = next((s for s in src if events.get(s)), None)
            for t, x in (events[use] if use else {}).items():
                if t >= end[cid]:
                    continue
                was = old.get(cid, {}).get(stamp(t))
                if same and not SPORT.match(cid) and was is not None and was.findtext("desc") and was.get("stop") == stamp(x["endTime"]) and any(x["id"] in (i.get("src") or "") for i in was.findall("icon")):
                    keep[(cid, was.get("start"))] = was
                    kept += 1
                else:
                    jobs.append((cid, x, pool.submit(ask, ONE.format(urllib.parse.quote(x["id"], safe=":~,")))))
        lost = 0
        for cid, x, j in jobs:
            d = j.result()
            lost += d is None
            was = old.get(cid, {}).get(stamp(x["startTime"])) if d is None else None
            e = was if was is not None else element(cid, x, d or {})
            keep[(cid, e.get("start"))] = e

    if holes:                   # the previous guide fills the holes, never over a programme read today
        cut, span = stamp(lo), collections.defaultdict(list)
        for (cid, st), e in keep.items():
            span[cid].append((st, e.get("stop")))
        for _, cid in chans:
            for st, e in old.get(cid, {}).items():
                if e.get("stop") > cut and not any(st < b and e.get("stop") > a for a, b in span[cid]):
                    keep[(cid, st)] = e
    count = collections.Counter(k[0] for k in keep)
    es = list(keep.values())
    print(f"channels {len(count)}/{len(chans)}, programmes {len(es)} (asked {len(jobs)}, no answer {lost}, kept from the previous guide {kept}, lists missing {holes}/{len(pieces)}), descriptions {sum(bool(e.findtext('desc')) for e in es)}, "
          f"categories {sum(bool(e.findtext('category')) for e in es)}, season and episode {sum(e.find('episode-num') is not None for e in es)}")
    print("no programmes:", ", ".join(c for _, c in chans if not count[c]) or "none")
    if holes > len(pieces) / 2 or lost > max(len(jobs), 1) / 2 or len(count) < len(chans) / 2:
        sys.exit("Guide too small: the previous one stays in place.")

    tv = ET.Element("tv", {"generator-info-name": NAME})
    for _, cid in chans:
        if count[cid]:          # nothing for it today: the app must not offer it
            c = ET.SubElement(tv, "channel", id=cid)
            ET.SubElement(c, "display-name", lang="nl").text = cid.rsplit(".", 1)[0].replace(".", " ")
    order = {cid: n for n, (_, cid) in enumerate(chans)}
    for k in sorted(keep, key=lambda k: (order[k[0]], k[1])):
        tv.append(keep[k])
    with gzip.open(out, "wb", 9) as f:
        f.write(ET.tostring(tv, encoding="utf-8", xml_declaration=True))
    print(f"{out}: {os.path.getsize(out) // 1024} KB")


if __name__ == "__main__":
    main(*sys.argv[1:3])
