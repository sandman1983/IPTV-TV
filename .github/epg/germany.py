#!/usr/bin/env python3
"""German guide -> XMLTV, only for the channels in germany.txt.
blue TV first (16:9 pictures, season and episode), then epgshare DE1 and MagentaTV (no pictures at all) for the channels it does not have.
A programme without blue TV's picture takes the one blue TV has for the same title on another channel.

germany.py OUT.xml.gz [PREVIOUS.xml.gz]
A channel that does not answer keeps what the previous guide had. If most channels fail, the script fails and writes nothing.
"""
import collections, concurrent.futures as cf, datetime as dt, gzip, html, json, os, re, sys, urllib.parse, urllib.request, uuid
import xml.etree.ElementTree as ET
from finish import finish
from grab import decode
from france import OFF, blue, clean, get, number, programme, stamp

DAYS = 3
NAME = "Elite TV Germany 1"
HERE = os.path.dirname(os.path.abspath(__file__))
SHARE = "https://epgshare01.online/epgshare01/epg_ripper_DE1.xml.gz"
MAGENTA = "https://feed.entertainment.tv.theplatform.eu/f/mdeprod/mdeprod-all-channel-schedules?"
GERMANY = "http://data.entertainment.tv.theplatform.eu/entertainment/data/Location/245991976396"
FILMS = "1900"                          # blue TV's Sky Cinema: only for its pictures
SOON = re.compile(r"Programm wird noch angek|Sendepause|Sendeschluss", re.I)
# blue TV only gives numbers for its genres.
GENRES = {
    "100": "Spielfilm", "100.101": "Science-Fiction-Film", "100.102": "Kriminalfilm", "100.103": "Abenteuerfilm", "100.104": "Fantasyfilm", "100.105": "Thriller", "100.106": "Western",
    "100.107": "Horrorfilm", "100.109": "Komödie", "100.110": "Liebeskomödie", "100.111": "Drama", "100.112": "Musikfilm", "100.113": "Actionfilm", "100.114": "Kriegsfilm", "100.123": "Biografie",
    "100.127": "Animationsfilm",
    "200": "Serie", "200.201": "Dramaserie", "200.202": "Krimiserie", "200.203": "Abenteuerserie", "200.204": "Comedyserie", "200.206": "Telenovela", "200.209": "Telenovela", "200.216": "Actionserie",
    "200.218": "Arztserie", "200.219": "Mysteryserie", "200.222": "Science-Fiction-Serie", "200.225": "Dramaserie",
    "300": "Unterhaltung", "300.307": "Musik", "300.309": "Quiz", "300.314": "Konzert", "300.315": "Oper", "300.316": "Doku-Soap", "300.317": "Talkshow", "300.318": "Comedy",
    "400": "Dokumentation", "400.402": "Gesellschaft", "400.403": "Kultur", "400.404": "Wissen", "400.407": "Auto", "400.408": "Technik", "400.409": "Natur", "400.410": "Reise",
    "400.412": "Geschichte", "400.415": "True Crime", "400.416": "Doku-Soap", "400.417": "Kochen", "400.418": "Gesundheit", "400.419": "Haus & Garten", "400.421": "Mode", "400.422": "Religion",
    "500": "Sport", "500.501": "Fußball", "500.502": "Motorsport", "500.503": "Eishockey", "500.504": "Ski", "500.505": "Tennis", "500.508": "Darts", "500.511": "Wrestling", "500.522": "Golf",
    "500.523": "Radsport", "500.527": "Basketball", "500.533": "Rugby",
    "600": "Kinder", "600.601": "Kinderfilm", "600.608": "Zeichentrick",
    "700": "Nachrichten", "700.702": "Magazin", "700.704": "Diskussion", "700.707": "Wetter", "700.709": "Reportage",
    "800": "Teleshopping",
}


def names(t):
    return re.sub(r"[^\w]+", " ", clean(t).lower().replace("ß", "ss")).strip()


def plain(t, most=1490):
    """epgshare writes line breaks as the two characters "\\n". The app cuts a description at 1500: a longer one ends here on a whole sentence."""
    t = clean(decode(t))
    if len(t) <= most:
        return t
    ends = [m.end() for m in re.finditer(r"(?<!\d)[.!?…][\"“”»)]*(?= )", t[:most + 1])]
    return t[:ends[-1]] if ends and ends[-1] > most // 2 else t[:most].rsplit(" ", 1)[0] + "…"


def magenta(sid, day):
    """One day of one channel. None = no answer."""
    d = get(MAGENTA + urllib.parse.urlencode({"byId": sid, "byListingTime": f"{day}T00:00:00.000Z~{day + dt.timedelta(1)}T00:00:00.000Z", "byLocationId": GERMANY, "cid": str(uuid.uuid4())}))
    if d is None:
        return None
    out = []
    for e in d.get("entries") or []:
        for x in e.get("listings") or []:
            p = x.get("program") or {}
            g = {s: [t.get("title") for t in p.get("tags") or [] if t.get("scheme") == s] for s in ("genre-primary", "category")}
            out.append({"start": x["startTime"] // 1000, "stop": x["endTime"] // 1000, "title": p.get("title"), "sub": p.get("secondaryTitle"), "desc": p.get("description"),
                        "genre": (g["genre-primary"] or [re.sub(r"^\d+-", "", c) for c in g["category"]] or [""])[0], "year": str(p.get("year") or ""),
                        "season": number(p.get("tvSeasonNumber"), 999), "episode": number(p.get("tvSeasonEpisodeNumber"), 99999), "pic": ""})
    return out


def share(ids, until):
    """epgshare's file, only these channels. None = no answer."""
    for n in range(3):
        try:
            with urllib.request.urlopen(urllib.request.Request(SHARE, headers={"User-Agent": "Mozilla/5.0"}), timeout=120) as r:
                root = ET.fromstring(gzip.decompress(r.read()))
            break
        except Exception as x:
            print("epgshare:", x)
    else:
        return None
    when, out = lambda s: int(dt.datetime.strptime(s, "%Y%m%d%H%M%S %z").timestamp()), collections.defaultdict(list)
    for p in root.iter("programme"):
        if p.get("channel") not in ids or when(p.get("start")) >= until:
            continue
        text = lambda t: html.unescape(p.findtext(t) or "")
        m = re.fullmatch(r"(\d+)\.(\d+)\..*", next((re.sub(r"\s", "", e.text or "") for e in p.findall("episode-num") if e.get("system") == "xmltv_ns"), ""))
        out[p.get("channel")].append({"start": when(p.get("start")), "stop": when(p.get("stop")), "title": text("title"), "sub": text("sub-title"), "desc": text("desc"), "genre": text("category"),
                                      "year": text("date")[:4], "season": int(m[1]) + 1 if m else 0, "episode": int(m[2]) + 1 if m else 0, "pic": p.find("icon").get("src") if p.find("icon") is not None else ""})
    return out


def main(out, previous=None):
    chans = []
    for line in open(os.path.join(HERE, "germany.txt"), encoding="utf-8"):
        if line.strip() and not line.startswith("#"):
            src, cid = (x.strip() for x in line.split("|", 1))
            chans.append((src.split("+"), cid))
    today = dt.datetime.now(dt.timezone.utc).date()
    days = [today + dt.timedelta(d) for d in range(DAYS)]
    lo = int(dt.datetime.combine(today, dt.time(), dt.timezone.utc).timestamp())
    old = {}
    if previous and os.path.exists(previous):
        try:
            for e in ET.parse(gzip.open(previous)).getroot().iter("programme"):
                old.setdefault(e.get("channel"), {})[e.get("start")] = e
        except Exception as x:
            print("previous guide ignored:", x)

    want = {s for src, _ in chans for s in src}
    got, failed = collections.defaultdict(dict), set()
    with cf.ThreadPoolExecutor(8) as pool:
        read = {"blue": blue, "magenta": magenta}
        jobs = [(s, pool.submit(read[s.split(":")[0]], s.split(":")[1], d)) for s in sorted(want | {f"blue:{FILMS}"}) if s.split(":")[0] in read for d in days]
        for s, j in jobs:
            r = j.result()
            if r is None:
                failed.add(s)
            for p in r or []:
                if "code" in p:
                    p["genre"] = GENRES.get(p["code"]) or GENRES.get(p["code"].split(".")[0], "")
                got[s][p["start"]] = p
    r = share({s[6:] for s in want if s.startswith("share:")}, lo + DAYS * 86400)
    for s in want:
        if s.startswith("share:"):
            if r is None:
                failed.add(s)
            for p in (r or {}).get(s[6:], []):
                got[s][p["start"]] = p

    pics = {}
    for s, l in got.items():
        if s.startswith("blue:"):
            for p in l.values():
                if p["pic"] and len(names(p["title"])) > 3:
                    pics.setdefault((names(p["title"]), names(p.get("sub"))), p["pic"])
                    pics.setdefault((names(p["title"]), None), p["pic"])

    keep, lent = {}, collections.Counter()
    for src, cid in chans:
        use = next((s for s in src if got.get(s)), None)
        for t, p in (got[use] if use else {}).items():
            if not clean(p.get("title")) or p["stop"] <= max(p["start"], lo):
                continue
            if use.startswith("share:"):
                for m in src:
                    q = next((got[m][t + d] for d in (0, 60, -60, 120, -120, 300, -300) if t + d in got[m]), None) if m.startswith("magenta:") else None
                    if q:
                        p["desc"] = p["desc"] or q["desc"]
                        p["sub"] = p["sub"] or q["sub"]
                        if not p["episode"]:
                            p["season"], p["episode"] = q["season"], q["episode"]
            if not use.startswith("blue:"):
                n = names(p["title"])
                pic = pics.get((n, names(p.get("sub")))) or pics.get((n, None))
                if pic:
                    p["pic"] = pic
                    lent[cid] += 1
            if SOON.match(clean(p["title"])) or OFF.match(clean(p["title"])):
                p = {"start": p["start"], "stop": p["stop"], "title": "Sendepause" if "pause" in p["title"] or "schluss" in p["title"] else clean(p["title"]), "pic": ""}
            p.update(title=plain(p["title"]), sub=plain(p.get("sub")), desc=plain(p.get("desc")), genre=plain(p.get("genre")))
            keep[(cid, stamp(t))] = programme(cid, p, "de")
        if any(s in failed for s in src):           # the previous guide fills the holes, never over a programme read today
            new = [(e.get("start"), e.get("stop")) for k, e in keep.items() if k[0] == cid]
            for st, e in old.get(cid, {}).items():
                if e.get("stop") > stamp(lo) and not any(st < b and e.get("stop") > a for a, b in new):
                    keep[(cid, st)] = e

    count, es = collections.Counter(k[0] for k in keep), list(keep.values())
    print(f"channels {len(count)}/{len(chans)}, programmes {len(es)}, pictures {sum(e.find('icon') is not None for e in es)}, descriptions {sum(bool(e.findtext('desc')) for e in es)}, "
          f"categories {sum(bool(e.findtext('category')) for e in es)}, season and episode {sum(e.find('episode-num') is not None for e in es)}")
    print("no programmes:", ", ".join(c for _, c in chans if not count[c]) or "none")
    print("no answer:", ", ".join(sorted(failed)) or "none")
    print("pictures taken from blue TV:", dict(lent))
    if len(count) < len(chans) / 2 or sum(any(s in failed for s in src) for src, _ in chans) > len(chans) / 2:
        sys.exit("Guide too small: the previous one stays in place.")

    tv = ET.Element("tv", {"generator-info-name": NAME})
    for _, cid in chans:
        if count[cid]:
            c = ET.SubElement(tv, "channel", id=cid)
            ET.SubElement(c, "display-name", lang="de").text = cid.rsplit(".", 1)[0].replace(".", " ")
    order = {cid: n for n, (_, cid) in enumerate(chans)}
    for k in sorted(keep, key=lambda k: (order[k[0]], k[1])):
        tv.append(keep[k])
    finish(tv)
    with gzip.open(out, "wb", 9) as f:
        f.write(ET.tostring(tv, encoding="utf-8", xml_declaration=True))
    print(f"{out}: {os.path.getsize(out) // 1024} KB")


if __name__ == "__main__":
    main(*sys.argv[1:3])
