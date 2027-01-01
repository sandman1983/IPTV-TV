#!/usr/bin/env python3
"""Portuguese guide -> XMLTV, only for the channels in portugal.txt.
Vodafone Portugal first (scene of the episode in 16:9, category, season and episode), then MEO, then epgshare for the few channels neither has.

portugal.py OUT.xml.gz [PREVIOUS.xml.gz]
A channel that does not answer keeps what the previous guide had for it. If most channels fail, the script fails and writes nothing.
"""
import collections, concurrent.futures as cf, datetime as dt, gzip, json, os, re, sys, time, urllib.parse, urllib.request
from zoneinfo import ZoneInfo
import xml.etree.ElementTree as ET
import extras
from france import clean, number, programme, size, stamp

DAYS, SPORT_DAYS = 3, 7
NAME = "Elite TV Portugal 1"
HERE = os.path.dirname(os.path.abspath(__file__))
LISBON = ZoneInfo("Europe/Lisbon")
AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
VF = "https://cdn.pt.vtv.vodafone.com/epg/{}/{:%Y/%m/%d}/{}"
MEO = "https://meogouser.apps.meo.pt/Services/GridTv/GridTv.svc/GetLiveChannelProgramsByDate?callLetter={}&date={}&userAgent=IPTV_OFR_GTV"
MEO_PIC = "https://cdn-er-images.online.meo.pt/eemstb/ImageHandler.ashx?"
SPORT = re.compile(r"^(?:Sport\.TV|DAZN|Canal\.11|BTV|Eurosport|Sporting)")
# Sport channels with nothing on: Vodafone sends its logo on white and "Estilo de vida". A dark sport picture instead.
IDLE = re.compile(r"^(?:Sem Emiss[ãa]o|Fora de Horas)\.?$", re.I)
IDLE_PIC = {"DAZN": "https://raw.githubusercontent.com/sandman1983/IPTV-TV/main/.github/epg/pictures/stadium.jpg",
            "": "https://static-cdn.tv.sfr.net/data/img/pl/5/7/2/15994275.jpg"}
# Vodafone gives several categories in any order, and apps show one: the most telling first.
FIRST = ["Futebol", "Filme", "Telenovela", "Infantil", "Notícias", "Documentário", "Série", "Desporto"]
VAGUE = {"Filmes e séries", "Entretenimento", "Sociedade e Economia", "Estilo de vida", "Ciência e Tecnologia"}
# "FBI: International T4 - Ep. 12", "A Serra - Ep. 254", "Renegados (2022)"
EPISODE = re.compile(r"^(.+?)(?:\s+T(\d{1,3}))?\s*-\s*Ep\.\s*(\d{1,5})\b\s*[-:]?\s*(.*)$")
YEAR = re.compile(r"^(.+?)\s*\(((?:19|20)\d\d)\)$")


def raw(url, site, tries=3):
    for n in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": AGENT, "Accept": "*/*", "Origin": site, "Referer": site + "/"}), timeout=60) as r:
                return r.read()
        except Exception as e:
            if getattr(e, "code", 0) == 404:
                return b""
            if n == tries - 1:
                print(f"failed: {url[:150]}: {e}", flush=True)
                return None
            time.sleep(2 * (n + 1))


def category(names, series=False):
    names = list(dict.fromkeys(names))
    if series and "Filmes e séries" in names:               # often only "Aventura", "Ação"
        names.append("Série")
    return next((x for x in FIRST if x in names), None) or next((x for x in names if x not in VAGUE), None) or next(iter(names), "")


def vodafone(sid, day):
    """One day of one channel, in four pieces. None = no answer."""
    out = []
    for part in ("00-06", "06-12", "12-18", "18-00"):
        b = raw(VF.format(sid, day, part), "https://www.vodafone.pt")
        if b is None:
            return None
        for x in ((json.loads(b).get("result") or {}).get("objects") or []) if b else []:
            m = {k: (v or {}).get("value") for k, v in (x.get("metas") or {}).items()}
            pics = {i.get("ratio"): i["url"] for i in x.get("images") or [] if i.get("url")}
            pic = pics.get("cc") or pics.get("bg")          # "ca" is a poster: stretched in 16:9
            s, e = number(m.get("season number"), 99), number(m.get("episode num"), 99999)
            out.append({"start": x.get("startDate") or 0, "stop": x.get("endDate") or 0, "title": x.get("name"), "sub": m.get("episode name"), "desc": x.get("description"),
                        "genre": category([g.get("value") for g in ((x.get("tags") or {}).get("genre") or {}).get("objects") or []], bool(s and e)), "year": m.get("year") or "",
                        "season": s, "episode": e, "pic": pic + "/width/640/height/360" if pic else ""})     # without a size: 120x90
    return out


def meo(sid, day):
    b = raw(MEO.format(urllib.parse.quote(sid), day), "https://www.meo.pt")
    if b is None:
        return None
    out = []
    for x in (json.loads(b).get("Result") or []) if b else []:
        at = [int(dt.datetime.fromisoformat(x[k]).replace(tzinfo=LISBON).timestamp()) for k in ("StartDate", "EndDate")]
        title = clean(x.get("Title"))
        e, y = EPISODE.match(title), YEAR.match(title)
        out.append({"start": at[0], "stop": at[1], "title": e[1] if e else y[1] if y else title, "sub": clean(e[4]) if e else "", "desc": x.get("Synopsis"), "genre": "", "year": y[2] if y else "",
                    "season": number(e[2], 99) if e else 0, "episode": number(e[3], 99999) if e else 0,
                    "pic": MEO_PIC + urllib.parse.urlencode({"chCallLetter": sid, "progTitle": title, "profile": "16_9", "profileFallback": "false", "noFallback": "true", "appSource": "PC_CHROME_PWA", "width": 640}),
                    "check": (sid, e[1] if e else title)})
    return out


def element(cid, p):
    if SPORT.match(cid) and IDLE.match(clean(p["title"])):
        p.update(genre="Desporto", pic=IDLE_PIC["DAZN" if cid.startswith("DAZN") else ""])
    sub = clean(p.get("sub"))
    if not p.get("episode") and (clean(p["title"]).lower().startswith(sub.lower()) or re.match(r"(?:seg|ter|qua|qui|sex|s[áa]b|dom)\.? \d+-\w{3}, \d", sub)):
        p["sub"] = ""               # the match again, or only the date
    if p.get("episode") and not p.get("season"):            # soaps have no season
        n = p["episode"]
        rest = re.sub(rf"^(?:Ep\.?|Epis[óo]dio)\s*0*{n}(?!\d)[\s:.·-]*", "", clean(p.get("sub")), flags=re.I)
        p["sub"] = f"E{n}" + (f" · {rest}" if rest and rest.lower() != clean(p["title"]).lower() else "")
    e = programme(cid, p, "pt")
    s = e.find("sub-title")
    if s is not None:
        s.text = re.sub(r"^S(\d+ E\d)", r"T\1", s.text)      # T = temporada
    return e


def main(out, previous=None):
    chans = []
    for line in open(os.path.join(HERE, "portugal.txt"), encoding="utf-8"):
        if line.strip() and not line.startswith("#"):
            src, cid, genre = ([x.strip() for x in line.split("|")] + [""])[:3]
            chans.append((src.split("+"), cid, genre))
    now = dt.datetime.now(dt.timezone.utc)
    today = now.astimezone(LISBON).date()
    lo = dt.datetime.combine(today, dt.time(), LISBON).timestamp()
    old = {}
    if previous and os.path.exists(previous):
        try:
            for e in ET.parse(gzip.open(previous)).getroot().iter("programme"):
                old.setdefault(e.get("channel"), {})[e.get("start")] = e
        except Exception as x:
            print("previous guide ignored:", x)

    got, failed = collections.defaultdict(dict), set()

    def read(pool, jobs):
        for key, day, job in [(f"{k}:{sid}", d, pool.submit(f, sid, d)) for k, f, sid, d in jobs]:
            r = job.result()
            if r is None:
                failed.add(key)
            for p in r or []:
                if clean(p["title"]) and p["stop"] > max(p["start"], lo):
                    got[key][p["start"]] = p

    with cf.ThreadPoolExecutor(8) as pool:
        days = lambda cid: [today + dt.timedelta(n) for n in range(SPORT_DAYS if SPORT.match(cid) else DAYS)]
        read(pool, [("vf", vodafone, s[3:], d) for src, cid, _ in chans for s in src if s.startswith("vf:") for d in days(cid)])
        # MEO only for the channels that Vodafone leaves empty.
        rest = [(src, cid) for src, cid, _ in chans if not got.get(src[0])]
        read(pool, [("meo", meo, s[4:], d) for src, cid in rest for s in src if s.startswith("meo:") for d in days(cid)])
        need = {s[6:]: cid for src, cid in rest for s in src if s.startswith("share:") and not any(got.get(x) for x in src)}
        body = extras.download(extras.SHARE.format("PT1")) if need else None
        for i, es in (extras.pick(body, set(need), now.replace(tzinfo=None) - dt.timedelta(hours=12))[1] if body else {}).items():
            got[f"share:{i}"] = es
        if need and not body:
            failed.update(f"share:{i}" for i in need)

        # MEO answers with an error when it has no picture: one question per show, not per episode.
        seen, known = {}, {i.get("src") for es in old.values() for e in es.values() for i in e.findall("icon")}
        for key, items in got.items():
            if key.startswith("meo:"):
                for p in items.values():
                    if p["check"] not in seen:
                        seen[p["check"]] = True if p["pic"] in known else pool.submit(lambda u: size(raw(u, "https://www.meo.pt", 2) or b"")[1] > 0, p["pic"])
        bad = {k for k, j in seen.items() if j is not True and not j.result()}
        print(f"MEO pictures: {len(seen) - len(bad)}/{len(seen)} shows")

    # Shows by name: RTP Internacional repeats RTP 1, so it takes its pictures.
    photo, kind = {}, {}
    for key, items in got.items():
        for p in items.values() if not key.startswith("share:") else []:
            if key.startswith("meo:") and p["check"] in bad:
                p["pic"] = ""
            if p["pic"]:
                photo.setdefault(clean(p["title"]).lower(), p["pic"])
            if p["genre"]:
                kind.setdefault(clean(p["title"]).lower(), p["genre"])

    keep, missed, count, by = {}, set(), collections.Counter(), collections.Counter()
    for src, cid, genre in chans:
        use = next((s for s in src if got.get(s)), None)
        if any(s in failed for s in src):
            missed.add(cid)
        if use:
            by[use.split(":")[0]] += 1
        for t, p in (got[use] if use else {}).items():
            if use.startswith("share:"):
                p.set("channel", cid)
                for c in p.findall("category"):             # epgshare says "News" for everything on some channels
                    c.text = kind.get(clean(p.findtext("title")).lower()) or (c.text if c.text != "News" else "")
                    if not c.text:
                        p.remove(c)
                pic = photo.get(clean(p.findtext("title")).lower())
                if pic:
                    for i in p.findall("icon"):
                        p.remove(i)
                    ET.SubElement(p, "icon", src=pic)
            else:
                p["genre"] = p["genre"] or genre
                p = element(cid, p)
            keep[(cid, p.get("start"))] = p
    cut = stamp(lo)
    for cid in missed:          # the previous guide fills the holes, never over a programme read today
        new = [(e.get("start"), e.get("stop")) for k, e in keep.items() if k[0] == cid]
        for st, e in old.get(cid, {}).items():
            if e.get("stop") > cut and not any(st < b and e.get("stop") > a for a, b in new):
                keep[(cid, st)] = e
    for k in keep:
        count[k[0]] += 1
    es = list(keep.values())
    print(f"channels {len(count)}/{len(chans)} {dict(by)}, programmes {len(es)}, pictures {sum(e.find('icon') is not None for e in es)}, descriptions {sum(bool(e.findtext('desc')) for e in es)}, "
          f"categories {sum(bool(e.findtext('category')) for e in es)}, season and episode {sum(e.find('episode-num') is not None for e in es)}")
    print("no programmes:", ", ".join(c for _, c, _ in chans if not count[c]) or "none")
    print("from epgshare:", ", ".join(c for s, c, _ in chans if not any(got.get(x) for x in s if not x.startswith("share:")) and count[c]) or "none")
    print("previous guide used for:", ", ".join(sorted(missed)) or "none")
    if len(missed) > len(chans) / 2 or len(count) < len(chans) / 2:
        sys.exit("Guide too small: the previous one stays in place.")

    tv = ET.Element("tv", {"generator-info-name": NAME})
    for _, cid, _ in chans:
        if count[cid]:          # nothing for it today: the app must not offer it
            c = ET.SubElement(tv, "channel", id=cid)
            ET.SubElement(c, "display-name", lang="pt").text = cid.rsplit(".", 1)[0].replace(".", " ")
    order = {cid: n for n, (_, cid, _) in enumerate(chans)}
    for k in sorted(keep, key=lambda k: (order[k[0]], k[1])):
        tv.append(keep[k])
    for e in tv.iter("programme"):         # "Histu00f3rias": RTP's accents
        for x in e:
            if x.text and re.search(r"u00[a-f][0-9a-f]", x.text):
                x.text = re.sub(r"\\?u00([a-f][0-9a-f])", lambda m: chr(int(m[1], 16)), x.text).replace("\u00a0", " ").strip()
    with gzip.open(out, "wb", 9) as f:
        f.write(ET.tostring(tv, encoding="utf-8", xml_declaration=True))
    print(f"{out}: {os.path.getsize(out) // 1024} KB")


if __name__ == "__main__":
    main(*sys.argv[1:3])
