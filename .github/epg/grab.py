#!/usr/bin/env python3
"""Movistar Plus+ guide -> XMLTV, only for the channels in channels.txt. Fanart pictures only (1920x1080).

grab.py OUT.xml.gz [PREVIOUS.xml.gz]
Programmes already in PREVIOUS are reused, so each day only new ones are asked for.
If Movistar refuses or the guide looks too small, the script fails and writes nothing.
"""
import concurrent.futures as cf, datetime as dt, gzip, html, json, os, re, sys, time, urllib.parse, urllib.request
from zoneinfo import ZoneInfo
import xml.etree.ElementTree as ET

DAYS = 3
NAME = "Elite TV guide 3"      # change it when the content of a programme changes: the previous guide is then read again in full
WORKERS = 8
HERE = os.path.dirname(os.path.abspath(__file__))
API = "https://ottcache.dof6.com/movistarplus/webplayer/OTT/epg?from={}T00:00:00&span=1&channel={}&version=8&mdrm=true&tlsstream=true&demarcation=18"
WEB = "https://www.movistarplus.es/programacion-tv/{}/{}"
FILE = "https://www.movistarplus.es/ficha?tipo=E&id={}"
SMALL = "https://www.movistarplus.es/recorte/n/galeria/{}"
PIC = "https://estatico.emisiondof6.com/recorte/n/vegend/{}.jpg"
MADRID = ZoneInfo("Europe/Madrid")
HEAD = {
    "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
    "Accept": "application/json,*/*;q=0.8", "Accept-Language": "es-ES,es;q=0.9", "Referer": "https://www.movistarplus.es/programacion-tv",
}
BAD = re.compile("[^\t\n\r\u0020-\ud7ff\ue000-\ufffd\U00010000-\U0010ffff]")


def get(url, tries=3, text=False):
    for n in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=HEAD), timeout=30) as r:
                body = r.read().decode("utf-8", "replace")
                return body if text else json.loads(body)
        except Exception as e:
            if n == tries - 1:
                print(f"failed: {url.split('?')[0]} {url.split('channel=')[-1].split('&')[0]}: {e}", flush=True)
                return None
            time.sleep(2 * (n + 1))


def decode(s):
    """Characters the big guides wrote as codes: "&#039;", "\\u00f1", "\\n", "\\"", and accents read wrongly ("Ã±")."""
    s = s or ""
    for _ in range(2):                      # sometimes written twice: "&amp;#039;"
        s = re.sub(r"&(?:#\d{1,6}|#x[0-9a-fA-F]{1,5}|[a-zA-Z]{2,8});", lambda m: html.unescape(m[0]), s)
    s = re.sub(r"\\u([0-9a-fA-F]{4})", lambda m: chr(int(m[1], 16)), s).encode("utf-16", "surrogatepass").decode("utf-16", "ignore")      # an emoji is two codes
    s = re.sub(r"\s*(?:\\[nrt](?![a-z]{2}))+\s*|\s*(?:\\n)+\s*", " ", s)
    s = re.sub(r"\\([\"'/]|$)", r"\1", s).strip()
    return re.sub("[ÂÃ][\u0080-\u00bf]", lambda m: m[0].encode("latin-1").decode("utf-8"), s)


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


def words(s):
    return clean(html.unescape(re.sub(r"<[^>]+>", " ", s or "")))


def web_day(sid, day):
    """Channels that only the website has (Telemadrid, Iberalia...): one day of its programme page. None = no answer."""
    page = get(WEB.format(urllib.parse.quote(sid.lower(), safe="+"), day), 2, True)
    if page is None:
        return None
    out, when, last = [], day, -1
    for b in re.split(r'<div[^>]*\bid="ele-', page)[1:]:
        t = re.search(r'<li[^>]*class="[^"]*\btime\b[^"]*"[^>]*>(.*?)</li>', b, re.S)
        n = re.search(r'<li[^>]*class="[^"]*\btitle\b[^"]*"[^>]*>(.*?)</li>', b, re.S)
        g = re.search(r'<li[^>]*class="[^"]*\bgenre\b[^"]*"[^>]*>(.*?)</li>', b, re.S)
        a = re.search(r'href="([^"]*ficha\?[^"]*)"', b)
        m = re.fullmatch(r"(\d{1,2}):(\d\d)", words(t and t[1]))
        if not m or not n or not words(n[1]):
            continue
        mins = int(m[1]) * 60 + int(m[2])
        if mins < last:                     # past midnight
            when += dt.timedelta(1)
        last = mins
        start = dt.datetime(when.year, when.month, when.day, int(m[1]), int(m[2]), tzinfo=MADRID)
        out.append({"FechaHoraInicio": str(int(start.timestamp() * 1000)), "Titulo": words(n[1]), "GeneroComAntena": words(g and g[1]).capitalize(),
                    "Web": html.unescape(a[1]) if a else "", "Sid": sid.upper()})
    return out


def raw(url):
    """The beginning of a picture, or nothing."""
    try:
        with urllib.request.urlopen(urllib.request.Request(url, headers={**HEAD, "Accept": "image/*"}), timeout=20) as r:
            return r.read(200000) if r.headers.get("Content-Type", "").startswith("image/") else b""
    except Exception:
        return b""


def size(b):
    """Width and height of a JPEG, PNG or WebP."""
    if b[:8] == b"\x89PNG\r\n\x1a\n":
        return int.from_bytes(b[16:20], "big"), int.from_bytes(b[20:24], "big")
    if b[:4] == b"RIFF" and b[8:12] == b"WEBP":
        if b[12:16] == b"VP8 ":
            return int.from_bytes(b[26:28], "little") & 0x3FFF, int.from_bytes(b[28:30], "little") & 0x3FFF
        if b[12:16] == b"VP8L":
            v = int.from_bytes(b[21:25], "little")
            return (v & 0x3FFF) + 1, (v >> 14 & 0x3FFF) + 1
        if b[12:16] == b"VP8X":
            return int.from_bytes(b[24:27], "little") + 1, int.from_bytes(b[27:30], "little") + 1
    i = 2
    while b[:2] == b"\xff\xd8" and i + 9 < len(b):
        if b[i] != 0xFF:
            i += 1
        elif b[i + 1] == 0xFF:
            i += 1
        elif 0xC0 <= b[i + 1] <= 0xCF and b[i + 1] not in (0xC4, 0xC8, 0xCC):
            return int.from_bytes(b[i + 7:i + 9], "big"), int.from_bytes(b[i + 5:i + 7], "big")
        else:
            i += 2 + int.from_bytes(b[i + 2:i + 4], "big")
    return 0, 0


def episode_picture(page):
    """The episode's own landscape photo from its page, else the season's picture, else nothing."""
    page = page or ""
    # "F123" = a photo of its own; "MNEOXF123" = the channel's general picture for the series.
    for name in list(dict.fromkeys(re.findall(r"/recorte/n/galeria/(F\d+)\b", page)))[:5]:
        w, h = size(raw(SMALL.format(name)))
        if h and w / h >= 1.3 and raw(PIC.format(name)):
            return PIC.format(name), "episode"
    m = re.search(r"/recorte/n/fanartweb/(F\d+)\b", page)
    if m and raw(PIC.format(m[1])):
        return PIC.format(m[1]), "season"
    return "", ""


def is_series(p):
    if "Web" in p:
        return bool(re.search(r"\(T\d|\bEp\.\s?\d|\bEpisodio \d", p["Titulo"]))
    return bool(p.get("TituloEpisodio") and re.match(r"\(T\d", clean(p.get("Temporada"))) and p.get("Id"))


def web_detail(p):
    page = get(p["Web"], 2, True) if p["Web"] else None
    d = {}
    m = re.search(r'class="[^"]*\bshow-content\b.*?class="[^"]*\btext\b[^"]*"[^>]*>.*?<p[^>]*>(.*?)</p>', page or "", re.S)
    if m:
        d["Sinopsis"] = words(m[1])
    if is_series(p):
        pic, kind = episode_picture(page)
        if pic:
            return {**d, "Picture": pic, "Kind": kind}
    n = re.search(r"[?&]id=(\d+)", p["Web"])
    for name in ([f"M{p['Sid']}F{n[1]}", f"F{n[1]}"] if n else []):
        try:
            with urllib.request.urlopen(urllib.request.Request(PIC.format(name), headers={**HEAD, "Accept": "image/*"}), timeout=20) as r:
                if r.read(3) == b"\xff\xd8\xff" or r.headers.get("Content-Type", "").startswith("image/"):
                    d["Imagenes"] = [{"id": "watch2tgr-end", "uri": PIC.format(name)}]
                    break
        except Exception as e:
            d["Error"] = f"{name}: {e}"
    return d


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
    pic = d.get("Picture") or fanart(d, p)
    if pic:
        ET.SubElement(e, "icon", src=pic)
    if season and number.isdigit() and int(season[1]) and int(number):
        add("episode-num", f"{int(season[1]) - 1}.{int(number) - 1}.", system="xmltv_ns")
    return e


def number_line(e):
    """Season and episode at the start of the episode line, "T8 E3 · Name": apps often skip <episode-num>."""
    m = re.fullmatch(r"(\d+)\.(\d+)\.", e.findtext("episode-num") or "")
    sub = e.find("sub-title")
    old = (sub.text or "") if sub is not None else ""
    # A year as the season (sport: 2026) means nothing on screen.
    if not m or int(m[1]) >= 1000 or re.match(r"T\d+ E\d+\b", old):
        return
    ep = int(m[2]) + 1
    # "Ep.3 Name" and "Episodio 92" already say the number.
    name = re.sub(rf"^(?:Ep\.?|Episodio)\s?0*{ep}(?!\d)[\s:.·-]*", "", old, flags=re.I).strip()
    if sub is None:
        sub = ET.Element("sub-title", lang="es")
        e.insert(list(e).index(e.find("title")) + 1, sub)
    sub.text = f"T{int(m[1]) + 1} E{ep}" + (f" · {name}" if name else "")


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
        # Nothing from the main source for a channel: read the website instead.
        have = {k[0] for k in rows}
        jobs = [(cid, d, pool.submit(web_day, sid, today + dt.timedelta(d))) for sid, cid in chans if cid not in have and cid not in missed for d in range(DAYS)]
        web = {}
        for cid, _, j in jobs:
            got = j.result()
            if got is None:
                missed.add(cid)
            for p in got or []:
                web.setdefault(cid, {})[int(p["FechaHoraInicio"])] = p
        for cid, l in web.items():
            t = sorted(l)
            for a, b in zip(t, t[1:] + [t[-1] + 3600000]):
                l[a]["FechaHoraFin"] = str(min(b, a + 6 * 3600000))
                rows[(cid, stamp(a))] = l[a]
        print(f"from the website: {', '.join(web) or 'none'}", flush=True)
        keep, ask, pages = {}, {}, {}
        for k, p in rows.items():
            o = old.get(k[0], {}).get(k[1])
            if fresh and o is not None and o.findtext("desc") and ("Web" not in p or o.find("icon") is not None) and o.findtext("title") == clean(p.get("Titulo")) and o.get("stop") == stamp(p["FechaHoraFin"]):
                keep[k] = o
            elif p.get("Ficha"):
                ask[p["Ficha"]] = None
            elif "Web" in p:
                pages[(p["Sid"], p["Web"])] = p
        print(f"{len(rows)} programmes, {len(keep)} already known, {len(ask) + len(pages)} details to read", flush=True)
        for u, d in zip(list(ask), pool.map(lambda u: get(u, 2), list(ask))):
            ask[u] = d if isinstance(d, dict) else None
        for u, d in zip(list(pages), pool.map(web_detail, list(pages.values()))):
            ask[u] = d
        # Series: the picture of the episode, read once per episode.
        eps = {p["Id"]: None for k, p in rows.items() if k not in keep and "Web" not in p and is_series(p)}
        for i, x in zip(list(eps), pool.map(lambda i: episode_picture(get(FILE.format(i), 2, True)), list(eps))):
            eps[i] = x
        kinds = [x[1] for x in eps.values()] + [ask[u].get("Kind", "") for u in pages if is_series(pages[u])]
        print(f"episodes: {len(kinds)}, own photo {kinds.count('episode')}, season picture {kinds.count('season')}, unchanged {kinds.count('')}", flush=True)
        bad = [d["Error"] for d in map(ask.get, pages) if "Error" in d and "Imagenes" not in d and "Picture" not in d]
        print(f"website programmes without fanart: {len(bad)}", bad[:5], flush=True)
    for k, p in rows.items():
        if k not in keep:
            d = ask.get((p["Sid"], p["Web"]) if "Web" in p else p.get("Ficha"))
            pic = (eps.get(p.get("Id")) or ("",))[0]
            keep[k] = programme(k[0], p, {**(d or {}), "Picture": pic} if pic else d)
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
        number_line(keep[k])
        tv.append(keep[k])
    data = ET.tostring(tv, encoding="utf-8", xml_declaration=True)
    with gzip.open(out, "wb", 9) as f:
        f.write(data)
    print(f"{out}: {os.path.getsize(out) // 1024} KB")


if __name__ == "__main__":
    main(*sys.argv[1:3])
