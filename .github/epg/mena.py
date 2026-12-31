#!/usr/bin/env python3
"""Arabic guide -> XMLTV, only for the channels in mena.txt.
Sources: SNRT (the Moroccan public channels), blue TV (2M), SFR (Chada TV), Shahid (MBC, Saudi Arabia...), Al Jazeera
and the Emirates guide of epgshare (Rotana, Abu Dhabi, LBC...: StarzPlay's channels start with "en:.", the others come from sat.tv).

mena.py OUT.xml.gz PREVIOUS.xml.gz PICTURES_OUT PICTURES_BEFORE
SNRT and sat.tv pictures are copied next to the guide: Android 11 does not know SNRT's certificate authority.
A channel that does not answer keeps what the previous guide had for it.
If most channels fail, the script fails and writes nothing.
"""
import collections, concurrent.futures as cf, datetime as dt, gzip, hashlib, html, io, json, os, re, shutil, sys, time, urllib.parse, urllib.request, zlib
from zoneinfo import ZoneInfo
import xml.etree.ElementTree as ET
import extras
import france
from france import clean, iso, number, programme, stamp
from grab import HEAD

DAYS = 3
NAME = "Elite TV Arabic 1"
HERE = os.path.dirname(os.path.abspath(__file__))
SNRT = "https://www.snrt.ma"
SHAHID = "https://api2.shahid.net/proxy/v2.1/shahid-epg-api/?csvChannelIds={}&from={}T00:00:00.000Z&to={}T23:59:59.999Z&country=SA&language=ar&Accept-Language=ar"
AE = "https://epgshare01.online/epgshare01/epg_ripper_AE1.xml.gz"
JAZEERA = "https://www.aljazeera.com/graphql?"
AJ = {"aja": ("Asia/Riyadh", "Al.Jazeera.HD.ae"), "aje": ("UTC", "Al.Jazeera.English.HD.ae")}     # clock of the page, same channel on sat.tv (pictures)
COPY = ("www.snrt.ma", "www.sat.tv")
RAW = "https://raw.githubusercontent.com/sandman1983/IPTV-TV/epg-mena/pics/"
ENGLISH = ("400917", "400924", "400921")         # MBC 2, MBC Max, MBC Action: titles in English (films and series from abroad), stories in Arabic
OFF = "نهاية الإرسال"                  # off air: without it the app has a hole ("No guide information")
RABAT = ZoneInfo("Africa/Casablanca")
# "Name موسم 3 حلقة 381": season and episode at the end of the title.
NUMBERS = re.compile(r"\s*[-:،]?\s*(?:ال)?موسم\s*(\d+)(?:\s*[-:،]?\s*(?:ال)?حلقة\s*(\d+))?\s*$")
YEAR = re.compile(r"^20\d\d\s+(?=\D)|\s*\|\s*20\d\d\s*$")        # "أسرتي| 2025"
# Shahid mixes countries and seasons of the year with the genres.
NOT_GENRE = {"أجنبي", "عربي", "تركي", "سوري", "مصري", "كويتي", "سعودي", "خليجي", "لبناني", "هندي", "كوري", "عراقي", "مغربي", "إماراتي", "أردني", "تونسي", "جزائري", "ياباني", "إيراني", "مدبلج"}


# SFR has no real programmes for these: one title and one picture all day long.
FIXED = {"956": ("Arryadia", "https://static-cdn.tv.sfr.net/data/img/pl/9/0/6/15645609.jpg"),
         "665": ("Medi 1 TV", "https://static-cdn.tv.sfr.net/data/img/pl/9/9/5/15187599.jpg"),
         "3380": ("Télé Maroc", "https://static-cdn.tv.sfr.net/data/img/pl/0/6/5/15185560.jpg")}

# In no guide at all: written here, in blocks of three hours.
ALONE = {"m24": ("M24", "La chaîne d'info en continu de la MAP", "Information", "https://static-cdn.tv.sfr.net/data/img/pl/3/7/1/15178173.jpg"),
         "aflam": ("Aflam 7", "La chaîne marocaine du cinéma", "Cinéma", "https://static-cdn.tv.sfr.net/data/img/pl/6/0/0/15178006.jpg")}

# A programme without a photo of its own (SNRT then sends its logo on white): a picture on its subject, else one of its channel.
OURS = "https://raw.githubusercontent.com/sandman1983/IPTV-TV/main/.github/epg/pictures/{}.jpg"
SFR_PIC = "https://static-cdn.tv.sfr.net/data/img/pl/{}.jpg"
SUBJECT = [(re.compile("قران|سوره |صلاه|الذكر الحكيم|الدعاء|الحزب|قراءه فرديه"), [OURS.format("coran")]),
           (re.compile("نشره|نشرات|اخبار"), [SFR_PIC.format("9/9/5/15187599")]),
           (re.compile("فيلم|افلام|مسلسل|سلسله|سينما"), [SFR_PIC.format("2/0/0/15178002"), SFR_PIC.format("0/0/5/15178500")])]
CHANNEL = {"Assadissa.mena": [OURS.format(f"islam-{n}") for n in (1, 2, 3)], "Al.Maghribia.mena": [OURS.format(f"maroc-{n}") for n in (1, 2, 3, 4)],
           "Tamazight.mena": [OURS.format(f"amazigh-{n}") for n in (1, 2, 3)], "Athaqafia.mena": [OURS.format(f"culture-{n}") for n in (1, 2, 3)],
           **dict.fromkeys(("Al.Aoula.mena", "Laayoune.mena", "MBC.5.mena"), [SFR_PIC.format("0/6/5/15185560")])}


def page(url, tries=2):
    for n in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": HEAD["User-Agent"], "Accept-Language": "ar"}), timeout=60) as r:
                return r.read().decode("utf-8", "replace")
        except Exception as e:
            if n == tries - 1:
                print(f"failed: {url[:120]}: {e}", flush=True)
                return None
            time.sleep(4)


def words(s):
    return clean(html.unescape(re.sub(r"<[^>]+>", " ", s or "")))


def snrt(s, tz=RABAT):
    """The whole page of one channel (about ten days). Times are Moroccan; after midnight they are still written under the day before."""
    out, day, last, extra = [], None, -1, 0
    for b in re.split(r'<div class="[^"]*\bgrille-line\b', s)[1:]:
        d, t = re.match(r"\s*(\d{8})", b), re.search(r"\b(\d\d)H(\d\d)\b", b)
        n = re.search(r'class="program-title-sm"[^>]*>(.*?)</h2>', b, re.S)
        if not d or not t or not n or not words(n[1]):
            continue
        at = int(t[1]) * 60 + int(t[2])
        if d[1] != day:
            day, extra = d[1], 0
        elif at < last:
            extra = 1
        last = at
        when = dt.datetime.strptime(day, "%Y%m%d") + dt.timedelta(days=extra, minutes=at)
        g, p, a = re.search(r'class="[^"]*genre-first[^"]*"[^>]*>(.*?)</', b, re.S), re.search(r'<img[^>]*src="([^"]+)"', b), re.search(r'href="(/[^"#]+)"', b)
        out.append({"start": int(when.replace(tzinfo=tz).timestamp()), "title": YEAR.sub("", words(n[1])) or words(n[1]), "genre": words(g and g[1]).replace("مباشر", "").strip(),
                    # The original picture (640x360) in place of the small copy.
                    "pic": urllib.parse.urljoin(SNRT, re.sub(r"/styles/[^/]+/public/", "/", html.unescape(p[1])).split("?")[0]) if p else "", "page": a[1] if a else ""})
    out = sorted({p["start"]: p for p in out}.values(), key=lambda p: p["start"])
    end = []
    for p, q in zip(out, out[1:] + [None]):
        p["stop"] = q["start"] if q else p["start"] + 3600
        if re.match(r"نهاية ال[إا]رسال", p["title"]):
            p["title"] = OFF                        # it lasts until the channel opens again
        elif p["stop"] - p["start"] > 5 * 3600:     # nothing written for hours: off air
            end.append({"start": p["start"] + 3600, "stop": p["stop"], "title": OFF})
            p["stop"] = p["start"] + 3600
    return out + end


def story(path):
    s = page(SNRT + path, 1) or ""
    m = re.search(r'<p class="syno[^"]*"[^>]*>(.*?)</p>', s, re.S)
    return words(m and m[1])


def shahid(items):
    out = []
    for x in items:
        if x.get("emptySlot") or not clean(x.get("title")) or not x.get("actualFrom") or not x.get("actualTo"):
            continue
        title, desc = clean(x["title"]), clean(x.get("description"))
        m = NUMBERS.search(title)
        if m and m.start():
            title, s, n = title[:m.start()].strip(), number(m[1], 99), number(m[2], 9999)
        else:
            s, n = number(x.get("seasonNumber"), 99), number(x.get("episodeNumber"), 9999)      # a news season is a year: no number then
        sub = ""
        if s and n and desc and len(desc) <= 40 and not re.search(r"[.!؟]$", desc):
            sub, desc = desc, ""                    # only the name of the episode
        kinds = [k for k in (clean(k) for k in x.get("genres") or []) if k and k not in NOT_GENRE and not re.search(r"\d", k)]
        film = x.get("productType") == "MOVIE"
        pic = (x.get("productPoster") or "").split("?")[0]
        out.append({"start": iso(x["actualFrom"]), "stop": iso(x["actualTo"]), "title": title, "sub": sub, "desc": desc, "season": s, "episode": n,
                    "genre": " · ".join((["فيلم"] if film else []) + kinds[:1]), "year": str(x.get("productionYear") or "") if film else "",
                    "pic": pic + "?height=720&width=1280&croppingPoint=mc" if pic else ""})
    return out


WORD = r"(?:[A-Z][^\s,.]*\.?|al|el|bin|ben|abu|de)"
NAMES = re.compile(rf"(?<=[.!?])\s+{WORD}(?:\s+{WORD}){{0,4}}(?:,\s*{WORD}(?:\s+{WORD}){{0,4}})*\s*\.?$")       # the cast, after the story
KIND = re.compile(r"^(?:Magazine|Drama|Comedy|Arts|Debate|Investigation|Entertainment|Documentary|Newscast|Interview|Religion|Culture|Music|Sport|Romance|Thriller|Action|Social|Lifestyle|Cooking)\s+(?=[A-Z])")


def emirates(cid, es):
    """epgshare's Emirates guide."""
    out, star = [], cid.startswith("en:.")
    for e in es:
        title, desc, cats = clean(e.findtext("title")), clean(e.findtext("desc")), [clean(c.text) for c in e.findall("category")]
        s, n = extras.numbers(e)
        if star:
            m = re.match(r"S(\d+)\s*,\s*E(\d+)\s*:\s*", desc)                 # "S1 , E16 : story"
            if m:
                s, n, desc = int(m[1]), int(m[2]), desc[m.end():]
            m = re.search(r"\bEp\s*(\d+)\.?$", desc)                         # "Title (S11)(2026) (11): Ep 29." is not a story
            if m:
                n, desc = int(m[1]), ""
            m = re.search(r"\(S(\d+)\)|\sS(\d+)$", title)
            if m:
                s = int(m[1] or m[2])
            title = re.sub(r"\s*\((?:S\d+|20\d\d)\)|\s+S\d+$", "", title).strip() or title
            cats = [c for c in cats if c != "Live"]
        else:
            if desc.startswith("No Des"):
                desc = ""
            desc = KIND.sub("", NAMES.sub("", desc))
        i = e.find("icon")
        pic = i.get("src", "") if i is not None else ""
        pic = "" if pic.endswith(".svg") else pic.replace("//sat.tv/", "//www.sat.tv/")          # without www the site does not answer
        a, b = (int(extras.when(e.get(k)).replace(tzinfo=dt.timezone.utc).timestamp()) for k in ("start", "stop"))
        if not cats and "Cinema" in cid and b - a >= 4200:
            cats = ["Movie"]
        out.append({"start": a, "stop": b, "title": title, "desc": desc, "season": s, "episode": n, "genre": " · ".join(cats[:2]), "pic": pic, "year": clean(e.findtext("date"))[:4]})
    return out


def jazeera(site, same):
    """The channel's own schedule; the picture of the programme that starts at the same time on sat.tv."""
    q = urllib.parse.urlencode({"wp-site": site, "operationName": "ArchipelagoSchedulePageQuery", "variables": '{"postName":"schedule","preview":""}', "extensions": "{}"})
    try:
        with urllib.request.urlopen(urllib.request.Request(JAZEERA + q, headers={"User-Agent": HEAD["User-Agent"], "wp-site": site}), timeout=60) as r:
            rows = json.loads(r.read())["data"]["post"]["schedule"]
    except Exception as e:
        print(f"failed: Al Jazeera {site}: {e}", flush=True)
        return None
    pics, out = {p["start"]: p["pic"] for p in same}, []
    for x in rows:
        t, d = re.match(r"(\d+):(\d+)", x.get("showTimeslot") or ""), re.match(r"(\d+):(\d+)", x.get("duration") or "")
        if not t or not d or not str(x.get("startDate") or "").isdigit():
            continue
        day = dt.datetime.fromtimestamp(int(x["startDate"]), dt.timezone.utc).replace(tzinfo=ZoneInfo(AJ[site][0]))
        a = int((day + dt.timedelta(hours=int(t[1]), minutes=int(t[2]))).timestamp())
        name, sub = (clean(x.get("showName")).split(" : ", 1) + [""])[:2]
        out.append({"start": a, "stop": a + int(d[1]) * 3600 + int(d[2]) * 60, "title": name, "sub": sub, "desc": clean(x.get("showDescription")), "pic": pics.get(a, "")})
    end = max((p["stop"] for p in out), default=0)
    return out + [p for p in same if p["start"] >= end]             # the days it does not give yet


class Pictures:
    """Copies, 640 pixels wide at most, named after their address; the ones of the day before are used again."""

    def __init__(self, new, before):
        self.new, self.before, self.done, self.stop, self.read, self.logos = new, before, {}, set(), 0, {}
        os.makedirs(new, exist_ok=True)

    def keep(self, name):
        a, b = os.path.join(self.before or "", name), os.path.join(self.new, name)
        if not os.path.exists(b) and self.before and os.path.exists(a):
            shutil.copy(a, b)
        return os.path.exists(b)

    def get(self, url):
        host = urllib.parse.urlsplit(url).netloc
        if host not in COPY:
            return url
        if url not in self.done:
            name = hashlib.sha1(url.encode()).hexdigest()[:16] + ".jpg"
            self.done[url] = RAW + name if self.keep(name) or self.fetch(url, host, name) else ""
        return self.done[url]

    def fetch(self, url, host, name):
        from PIL import Image
        if host in self.stop:
            return False
        try:
            time.sleep(0.4)
            with urllib.request.urlopen(urllib.request.Request(urllib.parse.quote(url, safe=":/?&=%"), headers={"User-Agent": HEAD["User-Agent"]}), timeout=40) as r:
                i = Image.open(io.BytesIO(r.read())).convert("RGB")
            i.thumbnail((640, 640))
            i.save(os.path.join(self.new, name), quality=84, optimize=True)
            self.read += 1
            return True
        except Exception as e:
            if getattr(e, "code", 0) in (403, 429):         # the site says no: nothing more is asked from it today
                self.stop.add(host)
                print(f"pictures: {host} refuses ({e})", flush=True)
            return False

    def logo(self, url):
        """A logo alone on a light background."""
        from PIL import Image
        if not url.startswith(RAW):
            return False
        if url not in self.logos:
            i = Image.open(os.path.join(self.new, url[len(RAW):])).convert("L").resize((64, 36))
            n, light = max(i.point(lambda v: v // 16).getcolors())
            self.logos[url] = light >= 13 and n > 0.8 * 64 * 36
        return self.logos[url]


def same(title):
    """One spelling for a title: SNRT writes "الكراسـي العلمية ( إ عادة)" and "الكراسي العلمية"."""
    t = re.sub("[\u0640\u064b-\u0652]", "", title)
    t = re.sub("[أإآ]", "ا", t).replace("ى", "ي").replace("ة", "ه")
    return " ".join(re.sub(r"[^\w\s]", " ", re.sub(r"[(*\-]\s*ا\s?عاده\s*[)*]?", " ", t)).split())


def illustrate(keep, copies):
    """Programmes without a photo: the photo of the same programme elsewhere in the guide, else a picture on the subject."""
    photo, titles = {}, collections.defaultdict(set)
    for cid in CHANNEL:
        for p in keep.get(cid) or []:
            if p["pic"] and copies.logo(p["pic"]):
                p["pic"] = ""
            if p["pic"]:
                photo.setdefault(same(p["title"]), p["pic"])
                titles[p["pic"]].add(same(p["title"]))
    there, found, given = {}, 0, collections.Counter()
    for cid, some in CHANNEL.items():
        for p in keep.get(cid) or []:
            if p["pic"]:
                continue
            t = same(p["title"])
            if t in photo and len(titles[photo[t]]) == 1:       # SNRT also gives one photo to several programmes: not that one
                p["pic"], found = photo[t], found + 1
                continue
            for pics in [x for rx, x in SUBJECT if rx.search(t)] + [some]:
                pic = pics[zlib.crc32(f"12{t}".encode()) % len(pics)]
                if pic not in there:
                    there[pic] = bool(france.size(france.raw(pic))[1])
                if there[pic]:
                    p["pic"] = pic
                    given[pic.rsplit("/", 1)[1]] += 1
                    break
    print(f"without a photo: {found} found elsewhere, {sum(given.values())} illustrated {dict(given)}, missing {[u for u, x in there.items() if not x]}")


def english(items, rows):
    """The English title of each programme, found by its start."""
    names = {iso(x["actualFrom"]): clean(x.get("title")) for x in rows if x.get("actualFrom") and not x.get("emptySlot")}
    n = 0
    for p in items:
        t = re.sub(r"\s*[-:]?\s*Season\s*\d+(?:\s*[-:]?\s*Episode\s*\d+)?\s*$", "", names.get(p["start"], ""), flags=re.I).strip()
        if t:
            p["title"] = t
            n += 1
    return n


def tidy(items):
    """In order, without overlaps; the time left empty (adverts) between two programmes go to the one before."""
    out = []
    for p in sorted(items, key=lambda p: p["start"]):
        if out:
            q = out[-1]
            if p["start"] < q["stop"] or p["start"] - q["stop"] <= 75 * 60:
                q["stop"] = p["start"]
            if q["stop"] <= q["start"]:
                out.pop()
        out.append(p)
    return out


def clock_2m(items):
    """Morocco went back to GMT for good on 20 September 2026 and blue TV still has 2M one hour early.
    The midday news (12:45) tells: found an hour before, everything moves; once blue TV is right, nothing does."""
    if any(p["title"] == "Al Akhbar" and 11 * 3600 + 1800 <= p["start"] % 86400 <= 12 * 3600 + 300 for p in items):
        print("2M: one hour early at the source, corrected")
        for p in items:
            p["start"] += 3600
            p["stop"] += 3600
    for p in items:
        if (p.get("desc") or "").startswith("Bringing the best in television"):
            p["desc"] = ""
    return items


def relay(items, main_channel):
    """Laayoune shows Al Aoula when it has no programme of its own."""
    out = []
    for p in items:
        if p["title"] != OFF:
            out.append(p)
            continue
        out += [{**q, "start": max(p["start"], q["start"]), "stop": min(p["stop"], q["stop"])} for q in main_channel
                if min(p["stop"], q["stop"]) - max(p["start"], q["start"]) >= 300]
    return out


def main(out, previous=None, pics_out="/tmp/pics", pics_before=None):
    chans = []
    for line in open(os.path.join(HERE, "mena.txt"), encoding="utf-8"):
        if line.strip() and not line.startswith("#"):
            src, cid = (x.strip() for x in line.split("|", 1))
            chans.append((src.split("+"), cid))
    now = dt.datetime.now(dt.timezone.utc)
    today = now.date()
    days = [today + dt.timedelta(d) for d in range(DAYS)]
    lo = dt.datetime.combine(today, dt.time(), dt.timezone.utc).timestamp()
    hi = lo + DAYS * 86400
    old = {}
    if previous and os.path.exists(previous):
        try:
            for e in ET.parse(gzip.open(previous)).getroot().iter("programme"):
                old.setdefault(e.get("channel"), []).append(e)
        except Exception as x:
            print("previous guide ignored:", x)
    want = collections.defaultdict(list)
    for src, _ in chans:
        for s in src:
            kind, sid = s.split(":", 1)
            want[kind].append(sid)
    got, failed = {}, set()

    for sid in want["snrt"]:
        s = page(f"{SNRT}/ar/node/{sid}")
        got[f"snrt:{sid}"] = snrt(s or "")
        if s is None:
            failed.add(f"snrt:{sid}")
        time.sleep(1)
    for sid in want["blue"]:
        r = [france.blue(sid, d) for d in days]
        got[f"blue:{sid}"] = list({p["start"]: p for x in r for p in x or []}.values())
        if sid == "3":
            clock_2m(got["blue:3"])
        if None in r:
            failed.add(f"blue:{sid}")
    if got.get("snrt:4069") and got.get("snrt:1208"):
        got["snrt:4069"] = relay(got["snrt:4069"], got["snrt:1208"])
    for d in days:
        r = (france.get(france.SFR.format(f"{d:%Y%m%d}")) or {}).get("epg")
        for sid in want["sfr"]:
            got.setdefault(f"sfr:{sid}", []).extend(france.sfr((r or {}).get(sid) or []))
            if not r:
                failed.add(f"sfr:{sid}")
    for sid in want["fixed"]:
        name, text, genre, pic = ALONE[sid]
        pic = pic if france.size(france.raw(pic))[1] else ""
        got[f"fixed:{sid}"] = [{"start": int(lo) + h * 3600, "stop": int(lo) + (h + 3) * 3600, "title": name, "desc": text, "genre": genre, "pic": pic} for h in range(0, DAYS * 24, 3)]
    for sid, (name, pic) in FIXED.items():
        there = france.size(france.raw(pic))[1]     # if SFR removes it, its picture of the day stays
        for p in got.get(f"sfr:{sid}") or []:
            text = p["title"] or ""
            p.update(title=name, sub="", genre="" if "indéterminé" in (p["genre"] or "") else p["genre"], desc=p["desc"] or (text if text != name else ""), pic=pic if there else p["pic"])
    for d in days:
        for n in range(0, len(want["shahid"]), 8):
            some = want["shahid"][n:n + 8]
            s = page(SHAHID.format(",".join(some), d, d))
            for c in json.loads(s).get("items") or [] if s else []:
                key = f"shahid:{c.get('channelId')}"
                have = {p["start"] for p in got.setdefault(key, [])}
                got[key] += [p for p in shahid(c.get("items") or []) if p["start"] not in have]
            if s is None:
                failed.update(f"shahid:{x}" for x in some)
            time.sleep(1)

    some, n = [x for x in want["shahid"] if x in ENGLISH], 0
    for d in days if some else []:
        s = page(SHAHID.replace("language=ar&Accept-Language=ar", "language=en&Accept-Language=en").format(",".join(some), d, d))
        for c in json.loads(s).get("items") or [] if s else []:
            n += english(got.get(f"shahid:{c.get('channelId')}") or [], c.get("items") or [])
        time.sleep(1)
    print(f"English titles: {n}")

    need = set(want["ae"]) | {AJ[x][1] for x in want["aj"]}
    body = extras.download(AE) if need else None
    guide = extras.pick(body, need, now.replace(tzinfo=None) - dt.timedelta(days=1))[1] if body else {}
    for c in need:
        got[f"ae:{c}"] = emirates(c, list(guide.get(c, {}).values()))
        if not body:
            failed.add(f"ae:{c}")
    for site in want["aj"]:
        x = jazeera(site, got[f"ae:{AJ[site][1]}"])
        got[f"aj:{site}"] = x or []
        if x is None:
            failed.add(f"aj:{site}")

    # The same programme without a picture elsewhere in the guide: it takes the one it has there.
    pics = {}
    for key, items in got.items():
        for p in items:
            if p.get("pic") and key.startswith("shahid"):
                pics.setdefault(p["title"], p["pic"])
    keep, missed = {}, []
    for src, cid in chans:
        use = next((s for s in src if any(p["stop"] > now.timestamp() for p in got.get(s) or [])), None)     # old programmes do not count
        items = [p for p in tidy([p for p in got.get(use) or [] if clean(p.get("title")) and p["stop"] > p["start"]]) if p["stop"] > lo and p["start"] < hi]
        for p in items:
            p["pic"] = p.get("pic") or (pics.get(p["title"], "") if use.startswith("shahid") else "")
        keep[cid] = items
        if any(s in failed for s in src):
            missed.append(cid)

    # SNRT: the story is on the page of each programme, read once and then taken from the previous guide.
    known = {}
    for src, cid in chans:
        if src[0].startswith("snrt"):
            for e in old.get(cid, []):
                if e.findtext("desc"):
                    known[e.findtext("title")] = e.findtext("desc")
    ask = sorted({p["page"] for items in keep.values() for p in items if p.get("page") and p["title"] not in known})
    with cf.ThreadPoolExecutor(3) as pool:
        told = dict(zip(ask, pool.map(story, ask)))
    for items in keep.values():
        for p in items:
            if "page" in p:
                p["desc"] = known.get(p["title"]) or told.get(p["page"], "")
    print(f"SNRT stories read: {sum(map(bool, told.values()))}/{len(ask)}")

    copies = Pictures(pics_out, pics_before)
    for items in keep.values():
        for p in items:
            p["pic"] = copies.get(p.get("pic") or "")
    print(f"pictures copied: {sum(map(bool, copies.done.values()))}/{len(copies.done)}, {copies.read} read today")
    illustrate(keep, copies)

    tv, body, empty = ET.Element("tv", {"generator-info-name": NAME}), [], []
    for src, cid in chans:
        lang = "ar" if src[0].startswith(("snrt", "shahid", "aj:aja")) else "en" if src[0].startswith(("ae", "aj")) else "fr"
        es = [programme(cid, p, lang) for p in keep[cid]]
        if cid in missed:               # the previous guide fills the holes, never over a programme read today
            spans = [(e.get("start"), e.get("stop")) for e in es]
            more = [e for e in old.get(cid, []) if e.get("stop") > stamp(lo) and not any(e.get("start") < b and e.get("stop") > a for a, b in spans)]
            for e in more:
                i = e.find("icon")
                if i is not None and i.get("src", "").startswith(RAW) and not copies.keep(i.get("src")[len(RAW):]):
                    e.remove(i)
            es += more
        if not es:                      # nothing for it today: the app must not offer it
            empty.append(cid)
            continue
        c = ET.SubElement(tv, "channel", id=cid)
        ET.SubElement(c, "display-name", lang="ar").text = cid.rsplit(".", 1)[0].replace(".", " ")
        es.sort(key=lambda e: e.get("start"))
        body += es
        print(f"{cid}: {len(es)} programmes, {sum(e.find('icon') is not None for e in es)} pictures, {sum(bool(e.findtext('desc')) for e in es)} stories, until {es[-1].get('stop')[4:12]}")
    print(f"channels {len(chans) - len(empty)}/{len(chans)}, programmes {len(body)}, pictures {sum(e.find('icon') is not None for e in body)}, stories {sum(bool(e.findtext('desc')) for e in body)}, "
          f"season and episode {sum(e.find('episode-num') is not None for e in body)}")
    print("no programmes:", ", ".join(empty) or "none")
    print("previous guide used for:", ", ".join(missed) or "none")
    if len(missed) > len(chans) / 2 or len(empty) > len(chans) / 2:
        sys.exit("Guide too small: the previous one stays in place.")
    tv.extend(body)
    with gzip.open(out, "wb", 9) as f:
        f.write(ET.tostring(tv, encoding="utf-8", xml_declaration=True))
    print(f"{out}: {os.path.getsize(out) // 1024} KB")


if __name__ == "__main__":
    main(*sys.argv[1:5])
