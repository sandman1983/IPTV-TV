#!/usr/bin/env python3
"""Movistar Plus+ guide -> XMLTV, only for the channels in channels.txt. Fanart pictures only (1920x1080).

grab.py OUT.xml.gz [PREVIOUS.xml.gz]
Programmes already in PREVIOUS are reused, so each day only new ones are asked for.
If Movistar refuses or the guide looks too small, the script fails and writes nothing.
"""
import concurrent.futures as cf, datetime as dt, gzip, json, os, re, sys, time, urllib.parse, urllib.request
import xml.etree.ElementTree as ET

DAYS = 3
NAME = "Elite TV guide 2"      # change it when the content of a programme changes: the previous guide is then read again in full
WORKERS = 6
HERE = os.path.dirname(os.path.abspath(__file__))
API = "https://ottcache.dof6.com/movistarplus/webplayer/OTT/epg?from={}T00:00:00&span=1&channel={}&version=8&mdrm=true&tlsstream=true&demarcation=18"
HEAD = {
    "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
    "Accept": "application/json,*/*;q=0.8", "Accept-Language": "es-ES,es;q=0.9", "Referer": "https://www.movistarplus.es/programacion-tv",
}
BAD = re.compile("[^\t\n\r\u0020-\ud7ff\ue000-\ufffd\U00010000-\U0010ffff]")


def get(url, tries=3):
    for n in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=HEAD), timeout=30) as r:
                return json.loads(r.read().decode("utf-8"))
        except Exception as e:
            if n == tries - 1:
                print(f"failed: {url.split('?')[0]} {url.split('channel=')[-1].split('&')[0]}: {e}", flush=True)
                return None
            time.sleep(2 * (n + 1))


def clean(s):
    return BAD.sub("", re.sub(r"\s+", " ", str(s or ""))).strip()


def fanart(*sources):
    for s in sources:
        for i in (s or {}).get("Imagenes") or []:
            if i.get("id") == "watch2tgr-end" and i.get("uri"):
                return i["uri"]
    return ""


def stamp(ms):
    return dt.datetime.fromtimestamp(int(ms) / 1000, dt.timezone.utc).strftime("%Y%m%d%H%M%S +0000")


def programme(cid, p, d):
    e = ET.Element("programme", start=stamp(p["FechaHoraInicio"]), stop=stamp(p["FechaHoraFin"]), channel=cid)

    def add(tag, text, **a):
        if text:
            ET.SubElement(e, tag, a).text = text
    d = d or {}
    title = clean(p.get("Titulo") or d.get("Titulo"))
    season = re.fullmatch(r"\(T(\d+)\)", clean(p.get("Temporada")))
    number = clean(d.get("NumeroEpisodio"))
    sub = clean(d.get("TituloEpisodio") or p.get("TituloEpisodio")).strip('"')
    add("title", title, lang="es")
    add("sub-title", "" if sub.lower() == title.lower() else sub, lang="es")
    # "Sinopsis" is the story only; "Descripcion" often talks about the cast, the director and the production.
    add("desc", clean(d.get("Sinopsis") or d.get("Descripcion") or p.get("Resena")), lang="es")
    if re.fullmatch(r"\d{4}", clean(d.get("Anno"))):
        add("date", clean(d.get("Anno")))
    add("category", clean(p.get("GeneroComAntena")), lang="es")
    pic = fanart(d, p)
    if pic:
        ET.SubElement(e, "icon", src=pic)
    if season and number.isdigit() and int(season[1]) and int(number):
        add("episode-num", f"{int(season[1]) - 1}.{int(number) - 1}.", system="xmltv_ns")
    return e


def main(out, previous=None):
    chans = []
    for line in open(os.path.join(HERE, "channels.txt"), encoding="utf-8"):
        if line.strip() and not line.startswith("#"):
            sid, cid = (x.strip() for x in line.split("|", 1))
            chans.append((sid, cid))
    today = dt.datetime.now(dt.timezone.utc).date()
    old, fresh = {}, False
    if previous and os.path.exists(previous):
        try:
            root = ET.parse(gzip.open(previous)).getroot()
            fresh = root.get("generator-info-name") == NAME
            for e in root.iter("programme"):
                old.setdefault(e.get("channel"), {})[e.get("start")] = e
        except Exception as x:
            print("previous guide ignored:", x)

    with cf.ThreadPoolExecutor(WORKERS) as pool:
        jobs = [(sid, cid, pool.submit(get, API.format(today + dt.timedelta(d), urllib.parse.quote(sid, safe="")))) for sid, cid in chans for d in range(DAYS)]
        rows, missed = {}, set()
        for sid, cid, j in jobs:
            got = j.result()
            if got is None:
                missed.add(cid)
                continue
            for p in got if isinstance(got, list) else [got]:
                # Never keep a programme that belongs to another channel.
                if isinstance(p, dict) and str(p.get("FechaHoraInicio", "")).isdigit() and str(p.get("FechaHoraFin", "")).isdigit() \
                        and (p.get("Canal") or {}).get("CodCadenaTv", sid).upper() == sid.upper():
                    rows[(cid, stamp(p["FechaHoraInicio"]))] = p
        keep, ask = {}, {}
        for k, p in rows.items():
            o = old.get(k[0], {}).get(k[1])
            if fresh and o is not None and o.findtext("desc") and o.findtext("title") == clean(p.get("Titulo")) and o.get("stop") == stamp(p["FechaHoraFin"]):
                keep[k] = o
            elif p.get("Ficha"):
                ask[p["Ficha"]] = None
        print(f"{len(rows)} programmes, {len(keep)} already known, {len(ask)} details to read", flush=True)
        for u, d in zip(list(ask), pool.map(lambda u: get(u, 2), list(ask))):
            ask[u] = d if isinstance(d, dict) else None
    for k, p in rows.items():
        if k not in keep:
            keep[k] = programme(k[0], p, ask.get(p.get("Ficha")))
    # A channel that did not answer keeps what the previous guide had for it.
    cut = (today - dt.timedelta(1)).strftime("%Y%m%d")
    for cid in missed:
        for st, e in old.get(cid, {}).items():
            if st >= cut:
                keep.setdefault((cid, st), e)

    filled = {k[0] for k in keep}
    pics = sum(e.find("icon") is not None for e in keep.values())
    descs = sum(bool(e.findtext("desc")) for e in keep.values())
    print(f"channels {len(filled)}/{len(chans)}, programmes {len(keep)}, fanart {pics}, descriptions {descs}")
    print("no programmes:", ", ".join(c for _, c in chans if c not in filled) or "none")
    if len(missed) > len(chans) / 2 or len(filled) < len(chans) * 0.5:
        sys.exit("Guide too small: the previous one stays in place.")

    tv = ET.Element("tv", {"generator-info-name": NAME})
    for sid, cid in chans:
        c = ET.SubElement(tv, "channel", id=cid)
        ET.SubElement(c, "display-name", lang="es").text = cid.rsplit(".", 1)[0]
    order = {cid: n for n, (_, cid) in enumerate(chans)}
    for k in sorted(keep, key=lambda k: (order.get(k[0], 999), k[1])):
        tv.append(keep[k])
    data = ET.tostring(tv, encoding="utf-8", xml_declaration=True)
    with gzip.open(out, "wb", 9) as f:
        f.write(data)
    print(f"{out}: {os.path.getsize(out) // 1024} KB")


if __name__ == "__main__":
    main(*sys.argv[1:3])
