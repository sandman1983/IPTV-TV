#!/usr/bin/env python3
"""Small guides with only the channels used, taken as they are from the big public guides (each downloaded once).

extras.py OUT_FOLDER [PREVIOUS_FOLDER]      uk.txt -> uk.xml.gz, football.txt -> football.xml.gz, extras.txt -> extras.xml.gz
Season and episode are written in front of the episode name; the rest of the text is not touched.
A big guide that does not answer: its channels keep what the previous file had for them.
"""
import collections, copy, datetime as dt, gzip, io, json, os, re, sys, time, urllib.request
import xml.etree.ElementTree as ET
import france
from finish import finish
from grab import HEAD, clean, decode

LISTS = ("uk", "football", "extras")
HERE = os.path.dirname(os.path.abspath(__file__))
SHARE = "https://epgshare01.online/epgshare01/epg_ripper_{}.xml.gz"
# In this order: an ID found in two guides comes from the first one.
SOURCES = [("dobleM", "https://raw.githubusercontent.com/davidmuma/EPG_dobleM/master/guiafanart.xml.gz")] + \
          [(x, SHARE.format(x)) for x in ("UK1", "FR1", "BE2", "CH1", "DE1", "NL1", "BEIN1", "HK1")]


# Read straight from blue TV (Switzerland), better than any copy: episode, category and a picture for every programme.
BLUE = {"BBC.One.ch": "37", "BBC.Two.ch": "39", "BBC.Three./.CBBC.ch": "85", "BBC.World.News.ch": "40", "CBeebies.ch": "86", "Fox.News.ch": "1509"}
WIDE = {"100": "Film", "200": "Series", "300": "Entertainment", "400": "Documentary", "500": "Sport", "600": "Children", "700": "News", "800": "Shopping"}
FINE = {"100.101": "Film · Sci-Fi", "100.102": "Film · Crime", "100.103": "Film · Adventure", "100.104": "Film · Fantasy", "100.105": "Film · Thriller", "100.106": "Film · Western",
        "100.107": "Film · Horror", "100.109": "Film · Comedy", "100.110": "Film · Romance", "100.111": "Film · Drama", "100.112": "Film · Musical", "100.113": "Film · Action",
        "100.114": "Film · History", "100.123": "Film · Biography", "100.127": "Film · Animation", "200.201": "Thriller series", "200.202": "Crime series", "200.204": "Comedy series",
        "200.206": "Soap", "200.209": "Soap", "200.218": "Medical series", "200.219": "Fantasy series", "200.222": "Sci-Fi series", "200.225": "Drama series",
        "300.307": "Music", "300.309": "Game Show", "300.314": "Concert", "300.316": "Reality", "300.317": "Talk Show", "300.318": "Comedy", "400.402": "Society", "400.403": "Culture",
        "400.404": "Science", "400.407": "Motoring", "400.409": "Nature", "400.410": "Travel", "400.412": "History", "400.415": "Crime documentary", "400.417": "Cooking",
        "400.418": "Health", "400.419": "Home & Garden", "400.422": "Religion", "500.501": "Football", "500.502": "Motor Sports", "500.505": "Tennis", "500.508": "Darts",
        "500.513": "Horse Racing", "500.514": "Snooker", "500.522": "Golf", "500.523": "Cycling", "500.533": "Rugby", "600.608": "Cartoon", "700.702": "Magazine",
        "700.703": "Current Affairs", "700.704": "Debate", "700.707": "Weather"}


def blue(want):
    """Programmes of the BLUE channels; one without an answer comes from epgshare's Swiss guide."""
    progs, today = {}, dt.datetime.now(dt.timezone.utc).date()
    for i, sid in BLUE.items():
        days = [france.blue(sid, today + dt.timedelta(d)) for d in range(4)] if i in want else []
        if not days or None in days or not any(days):
            continue
        progs[i] = {}
        for p in (p for d in days for p in d if p.get("title") and p["stop"] > p["start"]):
            if france.OFF.match(p["title"]):
                p["title"] = "Close"
            p["genre"] = FINE.get(p["code"]) or WIDE.get(p["code"].split(".")[0], "")
            progs[i][france.stamp(p["start"])] = france.programme(i, p, "en")
    return progs


# DAZN Germany read from Sky Germany's guide: both teams of every match, episode names and descriptions. No pictures: those stay epgshare's.
SKY = {"DAZN.1.de": "132", "DAZN.2.de": "122"}
SKY_URL = "https://awk.epgsky.com/hawk/linear/schedule/{:%Y%m%d}/{}"
# German names that hide the club, or name its neighbour ("Espanyol Barcelona", "Real Betis Sevilla"): as the Football screen knows them.
CLUBS = {"AC Florenz": "Fiorentina", "AS Rom": "AS Roma", "Lazio Rom": "Lazio", "SSC Neapel": "SSC Napoli", "AC Mailand": "AC Milan", "Inter Mailand": "Inter", "Juventus Turin": "Juventus",
         "FC Turin": "Torino", "CFC Genua": "Genoa", "FC Genua": "Genoa", "FC Venedig": "Venezia", "Real Betis Sevilla": "Real Betis", "Espanyol Barcelona": "Espanyol",
         "OGC Nizza": "OGC Nice", "Racing Straßburg": "RC Strasbourg", "RC Straßburg": "RC Strasbourg"}


def sky_text(t, desc):
    """Sky's "Live LaLiga 26/27: A - B" -> title, episode, description, is it a match. "Live" goes: it is missing on many live matches."""
    t, desc = re.sub(r"^Live ", "", clean(decode(t))), clean(decode(desc))
    if desc.rstrip(".") == t.rstrip("."):
        desc = ""
    m = re.match(r"(Originals: .+?|.+?)\s*: (.+)$", t)
    if not m:
        return t, "", desc, False
    head, rest = m[1], m[2].replace(" : ", " · ").replace(" I ", " · ")
    teams = rest.split(" - ")
    if len(teams) == 2 and not desc and not re.search(r"Darts|Features|Highlight|Top Goals|Magazin", head, re.I) and not re.search(r"Session|Episode|Folge", rest):
        if "TBC" in teams:
            return head, "", "", True
        return " - ".join(CLUBS.get(x.strip(), x.strip()) for x in teams), head, "", True
    return head, rest, desc, False


def sky(progs):
    """Replaces the SKY channels, if Sky answers for every day."""
    today, done = dt.datetime.now(dt.timezone.utc).date(), []
    for i, sid in SKY.items():
        found = {}
        try:
            for d in range(-1, 6):
                u = urllib.request.Request(SKY_URL.format(today + dt.timedelta(d), sid), headers={"User-Agent": HEAD["User-Agent"], "X-SkyOTT-Territory": "DE"})
                with urllib.request.urlopen(u, timeout=60) as r:
                    l = [e for c in json.loads(r.read())["schedule"] if str(c["sid"]) == sid for e in c["events"]]
                if not l and d < 3:
                    raise ValueError(f"nothing for day {d}")
                found.update({e["st"]: e for e in l})
            old = {when(k): e for k, e in progs.get(i, {}).items()}
            byname, new = {}, {}
            for e in old.values():
                byname.setdefault(clean(e.findtext("title")).lower(), e)
            for st, e in sorted(found.items()):
                title, sub, desc, match = sky_text(e.get("t") or "", e.get("sy") or "")
                if not title or not e.get("d"):
                    continue
                p = {"start": st, "stop": st + e["d"], "title": title}
                if not france.OFF.match(title):
                    t = dt.datetime.fromtimestamp(st, dt.timezone.utc).replace(tzinfo=None)
                    was = next((old[t + dt.timedelta(minutes=n)] for n in (0, 5, -5, 10, -10) if t + dt.timedelta(minutes=n) in old), None)
                    was = was if was is not None else byname.get((sub if match else title).lower())
                    icon = was.find("icon") if was is not None else None
                    p.update(sub=sub, desc=desc, pic=icon.get("src") if icon is not None else "",
                             genre="Fußball" if match else "Darts" if "Darts" in title else was.findtext("category") or "" if was is not None else "")
                new[france.stamp(st)] = france.programme(i, p, "de")
            progs[i] = new
            done.append(i)
        except Exception as x:
            print(f"Sky Germany: {i}: {x}: epgshare stays")
    return done


def download(url):
    for n in range(3):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": HEAD["User-Agent"], "Accept": "*/*"}), timeout=180) as r:
                return r.read()
        except Exception as e:
            print(f"failed: {url}: {e}", flush=True)
            time.sleep(5 * (n + 1))
    return None


def when(s):
    """XMLTV time -> UTC, for comparing."""
    s = (s or "").strip()
    t = dt.datetime.strptime(s[:14].ljust(14, "0"), "%Y%m%d%H%M%S")
    z = s[14:].strip()
    if len(z) == 5 and z[0] in "+-":
        t -= dt.timedelta(hours=int(z[1:3]), minutes=int(z[3:5])) * (1 if z[0] == "+" else -1)
    return t


def pick(body, want, since):
    """Channels and programmes of one guide, only for the wanted IDs."""
    f = gzip.open(io.BytesIO(body)) if body[:2] == b"\x1f\x8b" else io.BytesIO(body)
    chans, progs, names, root = {}, collections.defaultdict(dict), set(), None
    for ev, e in ET.iterparse(f, events=("start", "end")):
        if root is None:
            root = e
        elif ev == "end" and e.tag == "channel":
            i = e.get("id") or ""
            names.add(i)
            if i in want and i not in chans:
                chans[i] = copy.deepcopy(e)
            root.clear()
        elif ev == "end" and e.tag == "programme":
            i = e.get("channel") or ""
            try:
                if i in want and when(e.get("stop") or e.get("start")) >= since:
                    progs[i][e.get("start")] = copy.deepcopy(e)
            except ValueError:
                pass
            root.clear()
    return chans, progs, names


def numbers(e):
    """Season and episode of a programme (0 = unknown), from xmltv_ns "12.1." or "S13 E2"."""
    s = n = 0
    for x in e.findall("episode-num"):
        v = (x.text or "").strip()
        if x.get("system") == "xmltv_ns":
            m = re.match(r"\s*(\d*)[^.]*\.\s*(\d*)", v)
            a, b = (int(m[1]) + 1 if m and m[1] else 0), (int(m[2]) + 1 if m and m[2] else 0)
        else:
            m = re.match(r"(?:S(\d+))?\s*(?:E(\d+))?", v)
            a, b = int(m[1] or 0), int(m[2] or 0)
        s, n = s or a, n or b
    return (0 if s >= 1000 else s), n          # a year as the season means nothing on screen


# epgshare UK gives a wide category, then the right one ("Entertainment", "Comedy"): apps show only the first.
FIXED = {"Under 5": "Children", "Gradening": "Gardening", "Lifestyles": "Lifestyle", "Historical": "History", "Feature": "Documentary",
         "Motors": "Motoring", "Rock&Pop": "Rock & Pop", "Racing": "Horse Racing"}


ABBR = r"(?:Mr|Mrs|Ms|Dr|St|Prof|Sgt|Capt|Lt|vs)"
CUT = re.compile(r"\s*\((?:S(?P<s>\d*), ?E|S(?P<s2>\d+), ?ep ?(?P<e2>\d*) ?of|(?:Episode|Part)? ?(?P<e3>\d*) ?of|(?P<d>\d{1,2})|)\.?$")


def set_sub(e, text):
    sub = e.find("sub-title")
    if sub is None and text:
        sub = ET.Element("sub-title")
        at = [n for n, x in enumerate(e) if x.tag == "title"]
        e.insert(at[0] + 1 if at else 0, sub)
    if text:
        sub.text = text
    elif sub is not None:
        e.remove(sub)


def caps(s):
    """Part of the long words that start with a capital: a name has most of them, a sentence few."""
    w = [x for x in re.findall(r"[^\W\d_][\w'’]*", s) if len(x) > 3]
    return sum(x[0].isupper() for x in w) / len(w) if w else 1.0


def split_name(e, sub, text):
    """Sky writes "Name: story", epgshare cuts it at the first dot, wherever it is."""
    title = e.find("title")
    # "Name A; Name B; story of A" + "; story of B"
    parts = [x.strip() for x in sub.split(";") if x.strip()]
    if len(parts) > 1 and caps(parts[0]) >= 0.7 and len(parts[-1].split()) >= 5 and caps(parts[-1]) < 0.7:
        glue = "" if text[:1] == ";" else "... " if text[:2] == ".." else ". "
        parts = [x.strip() for x in (sub + glue + text.lstrip(". ")).split(";")]
        parts = [x for x in parts if x.strip(" .")]
        n = 0
        while n < (len(parts) + 1) // 2 and len(parts[n]) <= 45 and caps(parts[n]) >= 0.7:
            n += 1
        sub, text = " / ".join(parts[:n]), " ".join(x + ("" if x[-1] in "!?." else ".") for x in parts[n:])
    # "And the Whimper Is" + "..: Frasier and Roz ..."
    elif re.match(r"\.{2,3}\s*", text):
        m = re.match(r"\.{2,3}\s*", text)
        rest = text[m.end():]
        cut = re.match(r"(.{0,60}?)(?:: |\. |(?<=!) )(?=\S)", rest)
        if sub:
            if cut and rest[len(cut[1]):len(cut[1]) + 1] == ":":
                sub, rest = f"{sub}... {cut[1]}".strip(), rest[cut.end():]
            else:
                sub += "..."
        elif cut and title is not None and re.search(r"(?:\.{2,3}|…)$", (title.text or "").strip()):
            title.text = re.sub(r"\s*(?:\.{2,3}|…)$", "", title.text.strip()) + " " + cut[1]
            rest = rest[cut.end():]
        text = rest
    if text.strip(" .") == "":
        text = ""
    # A whole sentence is not a name.
    if (len(sub.split()) >= 8 and caps(sub) < 0.5) or (len(sub.split()) >= 13 and caps(sub) < 0.7):
        if not text or not (e.get("channel") or "").startswith("Virgin.") and not text.startswith(sub[:25]):
            text = (sub + ("" if sub[-1] in ".!?" else ".") + " " + text).strip()
        sub = ""
    return sub, text


def repair(e):
    """epgshare UK cuts Sky's text badly. Gives back (season, episode) when the end of the description had them."""
    d = e.find("desc")
    if d is None:
        d = ET.SubElement(e, "desc", lang="en")
    text, sub, title = (d.text or "").strip(), (e.findtext("sub-title") or "").strip(), (e.findtext("title") or "").strip()
    s = n = 0
    # "... (S1, E." : the number went to episode-num, glued to the season ("(S1, E06)" -> 106).
    m = CUT.search(text)
    if m:
        x = e.find("episode-num")
        v = (x.text or "").strip() if x is not None else ""
        v = str(int(v.split(".")[0]) + 1) if re.match(r"\d+\.", v) else v if v.isdigit() else ""
        end = ""
        if m["s"] is not None:
            if x is not None and x.get("system") != "xmltv_ns":
                s, n = int(m["s"] or 0), int(v or 0)
            elif m["s"] and v.startswith(m["s"]) and len(v) > len(m["s"]):
                s, n = int(m["s"]), int(v[len(m["s"]):])
            elif not m["s"] and len(v) > 2:
                s, n = int(v[:-2]), int(v[-2:])
        elif m["s2"]:
            s, n = (int(m["s2"]), int(m["e2"])) if m["e2"] else (0, 0)
        elif m["e3"]:
            n = int(m["e3"])
        elif m["d"] and v and 1 <= int(v) <= 12:
            end = f" ({int(m['d'])}/{int(v)})"          # a date: "(13.12)"
        text = text[:m.start()].rstrip() + end
        for x in e.findall("episode-num"):
            e.remove(x)                                 # what it says is wrong
    sub, text = split_name(e, sub, text)
    title = (e.findtext("title") or "").strip()
    # "Mr" + "Bean hits the road! ..." : cut at the dot of "Mr."
    if re.search(rf"(?:^|\s){ABBR}$", sub) or (re.search(r"(?:^|\s)[A-Z]$", sub) and re.match(r"[A-Z]\.", text)):
        whole = sub + ("." if re.match(r"[A-Z]\.", text) else ". ") + text
        m = re.match(r"(.{4,60}?): (?=\S)", whole) or re.match(r"(.{4,38}?[^.\s]{3})\. (?=[A-Z])", whole[len(sub) + 1:])
        if m and m.re.pattern.startswith("(.{4,60}"):
            sub, text = m[1], whole[m.end():]
        elif m and sum(w[0].isupper() for w in re.findall(r"\w{4,}", m[1])) >= 0.7 * len(re.findall(r"\w{4,}", m[1])):
            sub, text = sub + "." + m[1], whole[len(sub) + 1 + m.end():]
        else:
            sub, text = "", whole
        if sub.lower() == title.lower():
            sub = ""
    # No episode name, but the description starts with it: "The One With the Home Study: Monica ..."
    if not sub:
        m = re.match(r"(.{4,75}?): (?=\S)", text)
        words = [w for w in re.findall(r"[^\W\d_][\w'’]*", m[1]) if len(w) > 3] if m else []
        if words and not re.search(r"[.!?;,]\s", m[1].replace("Mr. ", "").replace("Dr. ", "").replace(", ", " ")) and sum(w[0].isupper() for w in words) >= 0.7 * len(words) \
                and (n or numbers(e)[1]) and not re.match(r"(?:New|Brand New|Last|Also|Live|Repeat)\b[^:]{0,12}:", text, re.I):
            sub, text = m[1], text[m.end():]
    if text:
        d.text = text
    else:
        e.remove(d)
    set_sub(e, sub)
    return s, n


SPEC = re.compile(r"\s*(?:^|\n)\s*·\s*(?:País|Dirección|Director|Reparto|Música|Producción|Productora|Productor|Presenta|Presentador|Guion|Guión|Guionista|Fotografía|"
                  r"Invitados?|Título original|Año|Duración|Montaje|Doblaje|Voces|Creador|Creadores)[^:\n]{0,20}:[^\n]*", re.I)


def doblem(e):
    """dobleM puts the episode in the title and "genre | year | age | stars" as the episode name: same layout as the Spanish guide made here."""
    for tag in ("title", "sub-title", "desc"):
        for x in e.findall(tag)[1:]:
            e.remove(x)                         # the same text, for a second language
    title, sub, d = e.find("title"), (e.findtext("sub-title") or "").strip(), e.find("desc")
    name, episode = (title.text or "").strip() if title is not None else "", ""
    m = re.match(r"(.+?)(?: T(\d{1,4}))?(?: E(\d{1,5}))?(?: · (.+))?$", name, re.S)
    if m and (m[2] or m[3]):
        s = int(m[2]) if m[2] and int(m[2]) < 1000 else 0          # T2026: a year, not a season
        name = re.sub(r"\s*-?\s*S\d+E\d+$", "", m[1]).strip()
        tag = " ".join(x for x in (f"T{s}" if s else "", f"E{int(m[3])}" if m[3] else "") if x)
        extra = (m[4] or "").strip()
        if extra.lower() == name.lower():
            extra = ""
        episode = " · ".join(x for x in (tag, extra) if x)
        title.text = name
    info = [x.strip() for x in sub.split("|")]
    kinds = [x.strip() for x in info[0].split(",") if len(x.strip()) > 2 and x.strip() != "Otros"]
    wide = kinds[0] if kinds else ""
    fine = next((x for x in kinds[1:] if not re.match(r"Programa|Deportes?$|Promocional", x)), "")
    if wide in ("Cine", "Series", "Documental"):
        kind = f"{wide} · {fine}" if fine else wide
    else:
        kind = fine or {"Programas": "Programa", "Series De Animación Extranjeras": "Series · Animación", "Series Dramáticas Extranjeras": "Series · Drama", "Series Infantiles Extranjeras": "Series · Infantil"}.get(wide, wide)
    if kind:
        for x in e.findall("category"):
            e.remove(x)
        at = list(e).index(d) + 1 if d is not None else len(e)
        c = ET.Element("category", lang="es")
        c.text = kind
        e.insert(at, c)
        year = next((x for x in info[1:] if re.fullmatch(r"(?:19|20)\d\d", x)), "")
        if year and e.find("date") is None:
            y = ET.Element("date")
            y.text = year
            e.insert(at, y)
    set_sub(e, episode)
    if d is not None and d.text:
        x = SPEC.sub("", re.sub(r"\s*<br ?/?>\.?", " ", d.text))
        x = re.sub(r"^\s*·\s*", "", x).strip()
        # "investigacio?n": an accent lost on the way
        d.text = re.sub(r"(?<=\w)([aeiou])\?(?=[a-zñ])", lambda m: "áéíóú"["aeiou".index(m[1])], x)


DAY = re.compile(r"(?:seg|ter|qua|qui|sex|s[áa]b|dom)\.? \d{1,2}-[a-zç]{3}, \d{1,2}:\d\d", re.I)
TEAMS = re.compile(r"\S (?:x|v|vs\.?|–|@) \S")


def football(e):
    """dobleM's Portuguese and German sport channels. The teams always stay in the title: the Football screen looks for them there."""
    for tag in ("title", "sub-title", "desc"):
        for x in e.findall(tag)[1:]:
            e.remove(x)
    title, sub, d = e.find("title"), (e.findtext("sub-title") or "").strip(), e.find("desc")
    whole, episode = (title.text or "").strip() if title is not None else "", ""
    m = re.match(r"(.+?) (?:T(\d{1,4}))?(?: ?E(\d{1,5}))?(?: · (.+))?$", whole, re.S)
    if m and (m[2] or m[3]):
        name, more, n = m[1].strip(), (m[4] or "").strip(), int(m[3] or 0)
        x = re.fullmatch(r"(?:Episódio|Ep\.?) ?(\d+)", more, re.I)
        if x:
            n, more = n or int(x[1]), ""
        if DAY.fullmatch(more) or more.lower() in name.lower():
            more = ""                                   # the date, or the same name again
        elif more.lower().startswith(name.lower()):
            name, more = more, ""
        elif re.search(r"\S x \S", more) and not TEAMS.search(name):
            name, more = more, name                     # "Liga · A x B": the match is the title
        tag = (f"T{int(m[2])} " if m[2] and int(m[2]) < 1000 else "") + f"E{n}" if n else ""      # "T1" alone says nothing
        title.text, episode = name, " · ".join(x for x in (tag, more) if x)
    elif " · " in whole:
        a, b = whole.split(" · ", 1)
        if b.strip().lower() in a.lower():
            title.text = a.strip()
    kinds = [x.strip() for x in sub.split("|")[0].split(",") if len(x.strip()) > 2]
    if kinds:
        for x in e.findall("category"):
            e.remove(x)
        c = ET.Element("category")
        c.text = kinds[0]
        e.insert(list(e).index(d) + 1 if d is not None else len(e), c)
        if title is not None and title.text.endswith(": " + kinds[0]):
            title.text = title.text[:-len(kinds[0]) - 2]        # "A x B: Futebol": the category says it
    set_sub(e, episode)
    if d is not None and d.text:
        d.text = re.sub(r"^\s*·\s*", "", SPEC.sub("", d.text)).strip()


def tidy(e, name):
    """What the big guide has but apps do not show: the episode numbers and, for the UK, the precise category."""
    if name in ("dobleM", "blue TV"):
        return                                  # already have them
    s, n = repair(e) if name == "UK1" else (0, 0)
    if not n:
        s, n = numbers(e)
    tag = (f"S{s} " if s else "") + f"E{n}" if n else ""      # a season alone is often wrong
    sub = e.find("sub-title")
    old = ((sub.text if sub is not None else "") or "").strip()
    if tag and not re.match(r"(?:S\d+ )?E\d+\b", old):
        name_ = re.sub(rf"^(?:(?:Ep\.?|[ÉE]pisode|Aflevering|Folge)\s?0*{n}(?!\d))[\s:.·-]*", "", old, flags=re.I).strip()
        if name_.lower() == (e.findtext("title") or "").strip().lower():
            name_ = ""
        set_sub(e, tag + (f" · {name_}" if name_ else ""))
    if name == "UK1":
        c = e.findall("category")
        if len(c) > 1:
            wide, right = (c[0].text or "").strip(), (c[1].text or "").strip()
            right = FIXED.get(right, right)
            c[0].text = f"Film · {right}" if wide == "Movie" else f"Children · {right}" if wide == "Children" and right not in ("Children", "Cartoon") else right or wide
            for x in c[1:]:
                e.remove(x)
        elif c and c[0].text == "Movie":
            c[0].text = "Film"


def main(out, previous=None):
    lists = {k: list(dict.fromkeys(l.rstrip("\r\n") for l in open(os.path.join(HERE, k + ".txt"), encoding="utf-8") if l.strip() and not l.startswith("#"))) for k in LISTS}
    ids = list(dict.fromkeys(i for l in lists.values() for i in l))
    since = dt.datetime.now(dt.timezone.utc).replace(tzinfo=None) - dt.timedelta(hours=26)      # yesterday stays: for the replay
    chans, progs, src, down, names = {}, {}, {}, [], {}
    for i, l in blue(set(ids)).items():
        progs[i], src[i] = l, "blue TV"
    print(f"blue TV: kept {len(progs)}", flush=True)
    for name, url in SOURCES:
        body, got = download(url), None
        if body:
            try:
                got = pick(body, set(ids) - set(progs), since)
            except Exception as e:
                print(f"{name}: unreadable: {e}")
        if got is None:
            down.append(name)
            continue
        c, p, names[name] = got
        for i, l in p.items():
            if l:
                for e in l.values():
                    for x in e:
                        if x.text and re.search(r"[&\\ÂÃ]", x.text):
                            x.text = decode(x.text)
                    if name == "dobleM":
                        (doblem if i in lists["extras"] else football)(e)
                    else:
                        tidy(e, name)
                progs[i], src[i] = l, name
                if i in c:
                    chans[i] = c[i]
        print(f"{name}: {len(body) / 1e6:.1f} MB, {len(names[name])} channels, kept {len(p)}", flush=True)
    for k, l in lists.items() if down and previous else ():
        old = os.path.join(previous, k + ".xml.gz")
        if not os.path.exists(old):
            continue
        root = ET.parse(gzip.open(old)).getroot()
        need, wasc = set(l) - set(progs), {e.get("id"): e for e in root.iter("channel")}
        for e in root.iter("programme"):
            i = e.get("channel")
            if i in need and when(e.get("stop") or e.get("start")) >= since:
                progs.setdefault(i, {})[e.get("start")], src[i] = e, "previous"
                if i in wasc:
                    chans[i] = wasc[i]
    print("Sky Germany:", ", ".join(sky(progs)) or "none")
    print("not answering:", ", ".join(down) or "none")
    print(f"channels {len(progs)}/{len(ids)}, programmes {sum(map(len, progs.values()))}")
    print("no programmes:")
    for i in ids:
        if i not in progs:
            print("  -", i, "| listed in", ", ".join(n for n, s in names.items() if i in s) or "no guide")
    if len(progs) < len(ids) * 0.4:
        sys.exit("Guide too small: the previous one stays in place.")
    for k, l in lists.items():
        tv = ET.Element("tv", {"generator-info-name": "Elite TV " + k})
        l = [i for i in l if i in progs]
        for i in l:
            c = chans.get(i)
            if c is None:
                c = ET.Element("channel", id=i)
                ET.SubElement(c, "display-name").text = i
            c.tail = "\n"
            tv.append(c)
        for i in l:
            for st in sorted(progs[i], key=when):
                progs[i][st].tail = "\n"
                tv.append(progs[i][st])
        if k != "extras":
            finish(tv)
        f = os.path.join(out, k + ".xml.gz")
        with gzip.open(f, "wb", 9) as z:
            z.write(ET.tostring(tv, encoding="utf-8", xml_declaration=True))
        print(f"{k}.xml.gz: {len(l)} channels, {sum(len(progs[i]) for i in l)} programmes, {os.path.getsize(f) / 1e6:.2f} MB")


if __name__ == "__main__":
    main(*sys.argv[1:3])
