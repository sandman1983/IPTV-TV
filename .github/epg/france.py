#!/usr/bin/env python3
"""French guide -> XMLTV, only for the channels in france.txt. Sources: blue TV, SFR and, for Belgium, Telenet.

france.py OUT.xml.gz [PREVIOUS.xml.gz]
A channel that does not answer keeps what the previous guide had for it.
If most channels fail, the script fails and writes nothing.
"""
import collections, concurrent.futures as cf, datetime as dt, gzip, json, os, re, sys, time, urllib.request
import xml.etree.ElementTree as ET
from finish import finish
from grab import HEAD, clean, raw, size

DAYS = 3
NAME = "Elite TV France 2"     # change it when the content of a programme changes: the previous guide is then read again in full
WORKERS = 8
HERE = os.path.dirname(os.path.abspath(__file__))
BLUE = "https://services.sg101.prd.sctv.ch/catalog/tv/channels/list/(ids={};start={}0000;end={}0000;level=normal)"
BLUE_PIC = "https://services.sg101.prd.sctv.ch/content/images/{}_w1920.webp"
SFR = "https://static-cdn.tv.sfr.net/data/epg/gen8/guide_web_{}.json"
TELENET = "https://staticqbr-prod-be.gnp.cloud.telenet.tv/eng/web/epg-service-lite/be/fr/events/segments/{}{:02}0000"
TELENET_ONE = "https://spark-prod-be.gnp.cloud.telenet.tv/eng/web/linear-service/v2/replayEvent/{}?returnLinearContent=true&language=fr"
TELENET_PIC = "https://staticqbr-prod-be.gnp.cloud.telenet.tv/image-service/intent/{}/episodeStill"
AGENT = {"User-Agent": HEAD["User-Agent"], "Accept": "application/json,*/*;q=0.8", "Accept-Language": "fr"}
OFF = re.compile(r"(?:Sendepause|Geen uitzending)\b", re.I)      # off air, in another language

# blue TV only gives numbers for its genres.
GENRES = {
    "100": "Film", "100.101": "Film de science-fiction", "100.102": "Film policier", "100.103": "Film d'aventures", "100.104": "Film fantastique",
    "100.105": "Thriller", "100.106": "Western", "100.107": "Film d'horreur", "100.108": "Film érotique", "100.109": "Comédie",
    "100.110": "Comédie romantique", "100.111": "Drame", "100.112": "Film musical", "100.113": "Film d'action", "100.114": "Film historique",
    "100.123": "Film biographique", "100.127": "Film d'animation",
    "200": "Série", "200.201": "Série à suspense", "200.202": "Série policière", "200.203": "Série d'aventures", "200.204": "Série humoristique",
    "200.206": "Feuilleton", "200.209": "Feuilleton", "200.216": "Série d'action", "200.218": "Série médicale", "200.219": "Série fantastique",
    "200.222": "Série de science-fiction", "200.225": "Série dramatique",
    "300": "Divertissement", "300.307": "Musique", "300.309": "Jeu", "300.314": "Concert", "300.315": "Opéra", "300.316": "Téléréalité",
    "300.317": "Talk-show", "300.318": "Humour",
    "400": "Documentaire", "400.401": "Découverte", "400.402": "Société", "400.403": "Culture", "400.404": "Sciences", "400.405": "Paranormal",
    "400.407": "Automobile", "400.408": "Technologie", "400.409": "Nature", "400.410": "Voyage", "400.412": "Histoire", "400.415": "Faits divers",
    "400.416": "Téléréalité", "400.417": "Cuisine", "400.418": "Santé et bien-être", "400.419": "Maison et jardin", "400.421": "Mode", "400.422": "Religion",
    "500": "Sport", "500.501": "Football", "500.502": "Sports mécaniques", "500.503": "Hockey sur glace", "500.504": "Ski", "500.505": "Tennis",
    "500.508": "Fléchettes", "500.511": "Catch", "500.513": "Hippisme", "500.514": "Snooker", "500.522": "Golf", "500.523": "Cyclisme",
    "500.524": "Sports nautiques", "500.525": "Sports d'hiver", "500.529": "Jeux Olympiques", "500.533": "Rugby", "500.534": "E-sport", "500.539": "MMA",
    "600": "Jeunesse", "600.601": "Film jeunesse", "600.608": "Dessin animé",
    "700": "Informations", "700.702": "Magazine", "700.703": "Actualité", "700.704": "Débat", "700.707": "Météo", "700.709": "Reportage",
    "800": "Téléachat",
}


def get(url, tries=3):
    for n in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=AGENT), timeout=60) as r:
                return json.loads(r.read())
        except Exception as e:
            if n == tries - 1:
                print(f"failed: {url[:150]}: {e}", flush=True)
                return None
            time.sleep(2 * (n + 1))


def number(v, most):
    return int(v) if str(v or "").isdigit() and 0 < int(v) <= most else 0


def iso(s):
    return int(dt.datetime.fromisoformat(s.replace("Z", "+00:00")).timestamp())


def stamp(t):
    return dt.datetime.fromtimestamp(t, dt.timezone.utc).strftime("%Y%m%d%H%M%S +0000")


def blue(sid, day):
    """One day of one channel. None = no answer."""
    d = get(BLUE.format(sid, f"{day:%Y%m%d}", f"{day + dt.timedelta(1):%Y%m%d}"))
    if d is None:
        return None
    out = []
    for c in (d.get("Nodes") or {}).get("Items") or []:
        for x in ((c.get("Content") or {}).get("Nodes") or {}).get("Items") or []:
            c2, when = x.get("Content") or {}, (x.get("Availabilities") or [{}])[0]
            if x.get("Kind") != "Broadcast" or str(x.get("Channel", sid)) != sid or not when.get("AvailabilityStart") or not when.get("AvailabilityEnd"):
                continue
            t, s = c2.get("Description") or {}, c2.get("Series") or {}
            genre = next((r.get("TargetIdentifier", "") for r in x.get("Relations") or [] if r.get("Role") == "Genre"), "")
            pics = {}
            for i in (c2.get("Nodes") or {}).get("Items") or []:
                if i.get("Kind") == "Image" and i.get("ContentPath") and i.get("Role") in ("Landscape", "Stage", "Lane"):
                    pics.setdefault((bool(i.get("HasTitle")), ("Landscape", "Stage", "Lane").index(i["Role"])), i["ContentPath"].lstrip("/"))
            out.append({"start": iso(when["AvailabilityStart"]), "stop": iso(when["AvailabilityEnd"]), "title": t.get("Title"), "sub": t.get("Subtitle"),
                        "desc": t.get("Summary") or t.get("ShortSummary"), "year": str(t.get("ReleaseDate") or "")[:4],
                        "code": genre, "genre": GENRES.get(genre) or GENRES.get(genre.split(".")[0], ""), "season": number(s.get("Season"), 999), "episode": number(s.get("Episode"), 99999),
                        "pic": BLUE_PIC.format(pics[min(pics)]) if pics else ""})
    return out


def sfr(items):
    out = []
    for x in items:
        if not x.get("startDate") or not x.get("endDate"):
            continue
        # A wide picture, without the title written on it when there is one.
        wide = sorted((i for i in x.get("images") or [] if i.get("type") == "landscape" and i.get("url")), key=lambda i: bool(i.get("withTitle")))
        out.append({"start": x["startDate"] // 1000, "stop": x["endDate"] // 1000, "title": x.get("title"), "sub": x.get("subTitle"),
                    "desc": x.get("longSynopsis") or x.get("description"), "genre": x.get("genre"),
                    "season": number(x.get("seasonNumber"), 999), "episode": number(x.get("episodeNumber"), 99999),
                    "pic": wide[0]["url"].replace("http://", "https://") if wide else ""})
    return out


def telenet(p):
    """The details of one programme."""
    d = get(TELENET_ONE.format(p["id"]), 2)
    if d:
        s, e = number(d.get("seasonNumber"), 99), number(d.get("episodeNumber"), 999)
        p.update(sub=d.get("episodeName") or p["sub"], desc=d.get("longDescription") or d.get("shortDescription"), genre=(d.get("genres") or [""])[0],
                 year=str(d.get("productionDate") or ""), season=s if e else 0, episode=e if s else 0)
    w, h = size(raw(TELENET_PIC.format(p["id"])))
    if h and w / h >= 1.3:
        p["pic"] = TELENET_PIC.format(p["id"])


def programme(cid, p, lang="fr"):
    e = ET.Element("programme", start=stamp(p["start"]), stop=stamp(p["stop"]), channel=cid)

    def add(tag, text, **a):
        if text:
            ET.SubElement(e, tag, a).text = text
    title, sub, s, n = clean(p["title"]), clean(p.get("sub")).strip('"'), p.get("season"), p.get("episode")
    if sub.lower() == title.lower():
        sub = ""
    add("title", title, lang=lang)
    if s and n:
        # "S1 E3 · Name" (S = saison; the Spanish guide has T = temporada): apps often skip <episode-num>. "Épisode 3" already says the number.
        sub = re.sub(rf"^(?:(?:Ep\.?|[ÉE]pisode)\s?0*{n}(?!\d)|0*{n}(?=[.:]\s))[\s:.·-]*", "", sub, flags=re.I).strip()
        sub = f"S{s} E{n}" + (f" · {sub}" if sub else "")
    add("sub-title", sub, lang=lang)
    add("desc", clean(p.get("desc")), lang=lang)
    if re.fullmatch(r"(?:19|20)\d\d", p.get("year") or ""):
        add("date", p["year"])
    add("category", clean(p.get("genre")), lang=lang)
    if p.get("pic"):
        ET.SubElement(e, "icon", src=p["pic"])
    if s and n:
        add("episode-num", f"{s - 1}.{n - 1}.", system="xmltv_ns")
    return e


def main(out, previous=None):
    chans = []
    for line in open(os.path.join(HERE, "france.txt"), encoding="utf-8"):
        if line.strip() and not line.startswith("#"):
            src, cid = (x.strip() for x in line.split("|", 1))
            chans.append((src.split("+"), cid))
    today = dt.datetime.now(dt.timezone.utc).date()
    days = [today + dt.timedelta(d) for d in range(DAYS)]
    old, fresh = {}, False
    if previous and os.path.exists(previous):
        try:
            root = ET.parse(gzip.open(previous)).getroot()
            fresh = root.get("generator-info-name") == NAME
            for e in root.iter("programme"):
                old.setdefault(e.get("channel"), {})[e.get("start")] = e
        except Exception as x:
            print("previous guide ignored:", x)

    want = collections.defaultdict(set)
    for src, _ in chans:
        for s in src:
            kind, sid = s.split(":", 1)
            want[kind].add(sid)
    got, failed = collections.defaultdict(dict), set()      # source -> start -> programme; sources with a day missing

    def put(key, items):
        for p in items:
            if clean(p.get("title")) and p["stop"] > p["start"]:
                # Off air stays in the guide: without it the app has a hole ("No guide information").
                if OFF.match(clean(p["title"])):
                    p["title"] = "Fin des programmes"
                got[key][p["start"]] = p

    with cf.ThreadPoolExecutor(WORKERS) as pool:
        for key, j in [(f"blue:{sid}", pool.submit(blue, sid, d)) for sid in sorted(want["blue"]) for d in days]:
            r = j.result()
            put(key, r or [])
            if r is None:
                failed.add(key)
        for d in days:
            r = (get(SFR.format(f"{d:%Y%m%d}")) or {}).get("epg")
            for sid in want["sfr"]:
                put(f"sfr:{sid}", sfr((r or {}).get(sid) or []))
                if not r:
                    failed.add(f"sfr:{sid}")
        for r in list(pool.map(get, [TELENET.format(f"{d:%Y%m%d}", h) for d in days for h in (0, 6, 12, 18)])):
            for c in (r or {}).get("entries") or []:
                if c.get("channelId") in want["telenet"]:
                    put(f"telenet:{c['channelId']}", [{"id": x["id"], "start": x["startTime"], "stop": x["endTime"], "title": x.get("title"), "sub": x.get("seriesName")}
                                                      for x in c.get("events") or [] if x.get("id")])
            if not r:
                failed.update(f"telenet:{sid}" for sid in want["telenet"])

        keep, ask, missed = {}, [], set()
        for src, cid in chans:
            use = next((s for s in src if got.get(s)), None)
            if any(s in failed for s in src):
                missed.add(cid)
            for t, p in (got[use] if use else {}).items():
                k, o = (cid, stamp(t)), old.get(cid, {}).get(stamp(t))
                if "id" in p and fresh and o is not None and o.findtext("desc") and o.find("icon") is not None and o.findtext("title") == clean(p["title"]) and o.get("stop") == stamp(p["stop"]):
                    keep[k] = o             # Telenet needs two more requests per programme: only for new ones
                    continue
                if "id" in p:
                    ask.append(p)
                keep[k] = p
        print(f"{len(keep)} programmes, {len(ask)} details to read", flush=True)
        list(pool.map(telenet, ask))
    keep = {k: programme(k[0], p) if isinstance(p, dict) else p for k, p in keep.items()}

    # A source that did not answer: the previous guide fills the holes, never over a programme read today.
    cut = stamp(dt.datetime.combine(today, dt.time(), dt.timezone.utc).timestamp())
    for cid in missed:
        new = [(e.get("start"), e.get("stop")) for k, e in keep.items() if k[0] == cid]
        for st, e in old.get(cid, {}).items():
            if e.get("stop") > cut and not any(st < b and e.get("stop") > a for a, b in new):
                keep[(cid, st)] = e

    count = collections.Counter(k[0] for k in keep)
    es = list(keep.values())
    print(f"channels {len(count)}/{len(chans)}, programmes {len(es)}, pictures {sum(e.find('icon') is not None for e in es)}, descriptions {sum(bool(e.findtext('desc')) for e in es)}, "
          f"categories {sum(bool(e.findtext('category')) for e in es)}, season and episode {sum(e.find('episode-num') is not None for e in es)}")
    print("no programmes:", ", ".join(c for _, c in chans if not count[c]) or "none")
    print("previous guide used for:", ", ".join(sorted(missed)) or "none")
    if len(missed) > len(chans) / 2 or len(count) < len(chans) * 0.5:
        sys.exit("Guide too small: the previous one stays in place.")

    tv = ET.Element("tv", {"generator-info-name": NAME})
    for _, cid in chans:
        if not count[cid]:          # nothing for it today: the app must not offer it
            continue
        c = ET.SubElement(tv, "channel", id=cid)
        ET.SubElement(c, "display-name", lang="fr").text = cid.rsplit(".", 1)[0].replace(".", " ")
    order = {cid: n for n, (_, cid) in enumerate(chans)}
    for k in sorted(keep, key=lambda k: (order[k[0]], k[1])):
        tv.append(keep[k])
    finish(tv)
    with gzip.open(out, "wb", 9) as f:
        f.write(ET.tostring(tv, encoding="utf-8", xml_declaration=True))
    print(f"{out}: {os.path.getsize(out) // 1024} KB")


if __name__ == "__main__":
    main(*sys.argv[1:3])
