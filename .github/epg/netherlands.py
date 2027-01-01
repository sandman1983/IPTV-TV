#!/usr/bin/env python3
"""Dutch and Belgian guide -> XMLTV, only for the channels in netherlands.txt (source: Ziggo) and belgium.txt (source: Telenet, same system).
Both give a scene of the episode in 16:9, category, season and episode.

netherlands.py OUT.xml.gz [PREVIOUS.xml.gz]
They answer one question per programme, so a programme already in the previous guide is not asked again (sport is: its texts change late).
What does not answer keeps what the previous guide had. If most channels fail, the script fails and writes nothing.
"""
import collections, concurrent.futures as cf, datetime as dt, gzip, json, os, re, sys, urllib.error, urllib.parse, urllib.request, time
from zoneinfo import ZoneInfo
import xml.etree.ElementTree as ET
from finish import finish
from france import clean, number, programme, raw, size, stamp

DAYS, SPORT_DAYS = 3, 7
NAME = "Elite TV Netherlands 1"         # another number = everything is read again
HERE = os.path.dirname(os.path.abspath(__file__))
AMSTERDAM = ZoneInfo("Europe/Amsterdam")
AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
HOST = {"nl": "https://staticqbr-prod-nl.gnp.cloud.ziggogo.tv", "be": "https://staticqbr-prod-be.gnp.cloud.telenet.tv"}
LIST = {"nl": HOST["nl"] + "/eng/web/epg-service-lite/nl/en/events/segments/{:%Y%m%d%H}0000", "be": HOST["be"] + "/eng/web/epg-service-lite/be/nl/events/segments/{:%Y%m%d%H}0000"}
ONE = {"nl": "https://spark-prod-nl.gnp.cloud.ziggogo.tv", "be": "https://spark-prod-be.gnp.cloud.telenet.tv"}
ONE = {k: v + "/eng/web/linear-service/v2/replayEvent/{}?returnLinearContent=true&forceLinearResponse=true&language={}" for k, v in ONE.items()}
PIC = "{}/image-service/intent/{}/episodeStill?w={}"            # without a size: up to 3840x2160, 5 MB
SPORT = re.compile(r"^(?:ESPN|Ziggo\.Sport|Eurosport|Viaplay|Play\.Sports|DAZN|Sport\.10)")
# Ziggo gives several categories in any order, and apps show one: the most telling first.
FIRST = ["Voetbal", "Football", "Film", "Kinderen", "Enfants", "Nieuws", "Infos", "Actualités", "Weer", "Météo", "Soap", "Documentaire"]
VAGUE = {"Sport", "Entertainment", "Reality", "Drama", "Divertissement", "Téléréalité", "Drame"}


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


def details(site, lang, x):
    """The programme, and whether its picture is a wide one (Telenet sometimes has only a poster)."""
    d = ask(ONE[site].format(urllib.parse.quote(x["id"], safe=":~,"), lang))
    if site == "nl":
        return d, True
    w, h = size(raw(PIC.format(HOST[site], x["id"], 64)))
    return d, bool(h) and w / h >= 1.3


def element(cid, x, d, site="nl", lang="nl", wide=True):
    s, n, sub = number(d.get("seasonNumber"), 99), number(d.get("episodeNumber"), 9999), clean(d.get("episodeName"))
    title = clean(d.get("title") or x["title"])
    if n:                                                   # "Aflevering 65" already says the number
        sub = re.sub(rf"^(?:Aflevering|Afl\.?|[ÉE]pisode|Ep\.?)\s*0*{n}(?!\d)[\s:.·-]*", "", sub, flags=re.I)
        if not s:
            sub = f"E{n}" + (f" · {sub}" if sub and sub.lower() != title.lower() else "")
    return programme(cid, {"start": x["startTime"], "stop": x["endTime"], "title": title, "sub": sub, "desc": d.get("longDescription") or d.get("shortDescription"), "genre": category(d.get("genres")),
                           "year": str(d.get("productionDate") or "")[:4], "season": s, "episode": n, "pic": PIC.format(HOST[site], x["id"], 640) if wide else None}, lang)


def main(out, previous=None):
    chans, langs = [], {}
    for site, name in (("nl", "netherlands.txt"), ("be", "belgium.txt")):
        for line in open(os.path.join(HERE, name), encoding="utf-8"):
            if line.strip() and not line.startswith("#"):
                src, cid, lang = [x.strip() for x in (line + "|nl").split("|")][:3]
                chans.append(([(site, s) for s in src.split("+")], cid))
                langs[cid] = lang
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
        asked = [(site, LIST[site].format(t)) for site in LIST for t in pieces]
        for (site, _), r in zip(asked, pool.map(ask, [u for _, u in asked])):
            holes += r is None
            for e in (r or {}).get("entries") or []:
                for x in e.get("events") or []:
                    if clean(x.get("title")) and x["endTime"] > max(x["startTime"], lo):
                        events[(site, e["channelId"])][x["startTime"]] = x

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
                    jobs.append((cid, x, use[0], pool.submit(details, use[0], langs[cid], x)))
        lost = 0
        for cid, x, site, j in jobs:
            d, wide = j.result()
            lost += d is None
            was = old.get(cid, {}).get(stamp(x["startTime"])) if d is None else None
            e = was if was is not None else element(cid, x, d or {}, site, langs[cid], wide)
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
    print(f"channels {len(count)}/{len(chans)}, programmes {len(es)} (asked {len(jobs)}, no answer {lost}, kept from the previous guide {kept}, lists missing {holes}/{len(asked)}), descriptions {sum(bool(e.findtext('desc')) for e in es)}, "
          f"categories {sum(bool(e.findtext('category')) for e in es)}, season and episode {sum(e.find('episode-num') is not None for e in es)}")
    print("no programmes:", ", ".join(c for _, c in chans if not count[c]) or "none")
    if holes > len(asked) / 2 or lost > max(len(jobs), 1) / 2 or len(count) < len(chans) / 2:
        sys.exit("Guide too small: the previous one stays in place.")

    tv = ET.Element("tv", {"generator-info-name": NAME})
    for _, cid in chans:
        if count[cid]:          # nothing for it today: the app must not offer it
            c = ET.SubElement(tv, "channel", id=cid)
            ET.SubElement(c, "display-name", lang=langs[cid]).text = cid.rsplit(".", 1)[0].replace(".", " ")
    order = {cid: n for n, (_, cid) in enumerate(chans)}
    for k in sorted(keep, key=lambda k: (order[k[0]], k[1])):
        tv.append(keep[k])
    finish(tv)
    with gzip.open(out, "wb", 9) as f:
        f.write(ET.tostring(tv, encoding="utf-8", xml_declaration=True))
    print(f"{out}: {os.path.getsize(out) // 1024} KB")


if __name__ == "__main__":
    main(*sys.argv[1:3])
