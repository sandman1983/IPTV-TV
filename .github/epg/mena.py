#!/usr/bin/env python3
"""Arabic guide -> XMLTV, only for the channels in mena.txt.
Sources: SNRT (the Moroccan public channels), blue TV (2M), SFR (Chada TV) and Shahid (MBC, Saudi Arabia...).

mena.py OUT.xml.gz [PREVIOUS.xml.gz]
A channel that does not answer keeps what the previous guide had for it.
If most channels fail, the script fails and writes nothing.
"""
import collections, concurrent.futures as cf, datetime as dt, gzip, html, json, os, re, sys, time, urllib.parse, urllib.request
from zoneinfo import ZoneInfo
import xml.etree.ElementTree as ET
import france
from france import clean, iso, number, programme, stamp
from grab import HEAD

DAYS = 3
NAME = "Elite TV Arabic 1"
HERE = os.path.dirname(os.path.abspath(__file__))
SNRT = "https://www.snrt.ma"
SHAHID = "https://api2.shahid.net/proxy/v2.1/shahid-epg-api/?csvChannelIds={}&from={}T00:00:00.000Z&to={}T23:59:59.999Z&country=SA&language=ar&Accept-Language=ar"
OFF = "نهاية الإرسال"                  # off air: without it the app has a hole ("No guide information")
RABAT = ZoneInfo("Africa/Casablanca")
# "Name موسم 3 حلقة 381": season and episode at the end of the title.
NUMBERS = re.compile(r"\s*[-:،]?\s*(?:ال)?موسم\s*(\d+)(?:\s*[-:،]?\s*(?:ال)?حلقة\s*(\d+))?\s*$")
YEAR = re.compile(r"^20\d\d\s+(?=\D)|\s*\|\s*20\d\d\s*$")        # "أسرتي| 2025"
# Shahid mixes countries and seasons of the year with the genres.
NOT_GENRE = {"أجنبي", "عربي", "تركي", "سوري", "مصري", "كويتي", "سعودي", "خليجي", "لبناني", "هندي", "كوري", "عراقي", "مغربي", "إماراتي", "أردني", "تونسي", "جزائري", "ياباني", "إيراني", "مدبلج"}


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


def main(out, previous=None):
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

    # The same programme without a picture elsewhere in the guide: it takes the one it has there.
    pics = {}
    for key, items in got.items():
        for p in items:
            if p.get("pic") and key.startswith("shahid"):
                pics.setdefault(p["title"], p["pic"])
    keep, missed = {}, []
    for src, cid in chans:
        use = next((s for s in src if got.get(s)), None)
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

    tv, body, empty = ET.Element("tv", {"generator-info-name": NAME}), [], []
    for src, cid in chans:
        lang = "ar" if src[0].startswith(("snrt", "shahid")) else "fr"
        es = [programme(cid, p, lang) for p in keep[cid]]
        if cid in missed:               # the previous guide fills the holes, never over a programme read today
            spans = [(e.get("start"), e.get("stop")) for e in es]
            es += [e for e in old.get(cid, []) if e.get("stop") > stamp(lo) and not any(e.get("start") < b and e.get("stop") > a for a, b in spans)]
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
    main(*sys.argv[1:3])
