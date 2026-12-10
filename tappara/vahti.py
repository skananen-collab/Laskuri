#!/usr/bin/env python3
"""Tappara-vahti: seuraa joukkueen Liiga-pelejä ja lähettää ilmoituksen puhelimeen (ntfy).

Ajetaan GitHub Actionsissa 15 minuutin välein. Jos pelin alkuun on alle
"aloita_minuuttia_ennen" minuuttia tai peli on käynnissä, skripti jää seuraamaan
peliä ja lopettaa, kun peli on päättynyt.

  python3 tappara/vahti.py            normaali ajo
  python3 tappara/vahti.py --testi    lähettää testi-ilmoituksen
  python3 tappara/vahti.py --ohjelma  tulostaa tulevat pelit
"""
import json
import os
import sys
import time
import urllib.parse
import urllib.request
from datetime import datetime, timedelta, timezone
from zoneinfo import ZoneInfo

API = "https://liiga.fi/api/v2"
HKI = ZoneInfo("Europe/Helsinki")
TURNAUKSET = ["runkosarja", "playoffs", "playout", "qualifications"]
HERE = os.path.dirname(os.path.abspath(__file__))
CFG = json.load(open(os.path.join(HERE, "asetukset.json"), encoding="utf-8"))
JOUKKUE = CFG.get("joukkue", "tappara").lower()
TOPIC = os.environ.get("NTFY_TOPIC", "").strip()


def log(*a):
    print(datetime.now(HKI).strftime("%H:%M:%S"), *a, flush=True)


def hae(url):
    for yritys in range(3):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "tappara-vahti/1.0"})
            with urllib.request.urlopen(req, timeout=20) as r:
                return json.load(r)
        except Exception as e:  # verkko- tai palvelinvirhe: yritä uudelleen
            log("haku epäonnistui", url, e)
            time.sleep(5 * (yritys + 1))
    return None


def oma(team):
    return JOUKKUE in (team.get("teamId") or "").lower() or JOUKKUE == (team.get("teamName") or "").lower()


def paivan_pelit(pvm):
    pelit = []
    for t in TURNAUKSET:
        d = hae(f"{API}/games?tournament={t}&date={pvm}")
        if isinstance(d, dict):
            pelit += d.get("games") or []
    return [g for g in pelit if oma(g["homeTeam"]) or oma(g["awayTeam"])]


def alkaa(g):
    return datetime.fromisoformat(g["start"].replace("Z", "+00:00"))


def aika(sek):
    sek = int(sek or 0)
    era = min(sek // 1200 + 1, 4)
    jaljella = sek - (era - 1) * 1200
    return era, f"{jaljella // 60:02d}.{jaljella % 60:02d}"


def nimi(p):
    p = p or {}
    return (f"{p.get('firstName', '')} {p.get('lastName', '')}").strip() or "?"


def lisa(g):
    ft = (g.get("finishedType") or "").upper()
    if "WINNING_SHOT" in ft or "SHOOTOUT" in ft:
        return " (vl)"
    if "EXTENDED" in ft or "OVERTIME" in ft:
        return " (ja)"
    return ""


def laheta(otsikko, viesti, tagi="ice_hockey"):
    log("ILMOITUS:", otsikko, "|", viesti)
    if not TOPIC:
        log("NTFY_TOPIC puuttuu, ei lähetetä")
        return
    wa = "https://wa.me/?text=" + urllib.parse.quote(viesti)
    body = {
        "topic": TOPIC,
        "title": otsikko,
        "message": viesti,
        "tags": [tagi],
        "priority": 4,
        "click": wa,
        "actions": [
            {"action": "view", "label": "Lähetä WhatsAppiin", "url": wa, "clear": True},
            {"action": "copy", "label": "Kopioi", "value": viesti},
        ],
    }
    req = urllib.request.Request(
        "https://ntfy.sh/", data=json.dumps(body).encode("utf-8"),
        headers={"Content-Type": "application/json"}, method="POST")
    for yritys in range(3):
        try:
            with urllib.request.urlopen(req, timeout=20) as r:
                log("ntfy", r.status)
                return
        except Exception as e:
            log("ntfy-virhe", e)
            time.sleep(3)


def kentat(g, e=None):
    h, a = g["homeTeam"], g["awayTeam"]
    vast = a if oma(h) else h
    f = {"koti": h.get("teamName"), "vieras": a.get("teamName"), "vastustaja": vast.get("teamName"),
         "k": h.get("goals", 0), "v": a.get("goals", 0), "lisa": lisa(g), "tekija": "", "era": "", "aika": ""}
    if e:
        f["k"], f["v"] = e.get("homeTeamScore", f["k"]), e.get("awayTeamScore", f["v"])
        f["tekija"] = nimi(e.get("scorerPlayer"))
        f["era"], f["aika"] = aika(e.get("gameTime"))
        if f["era"] == 4:
            f["era"] = "jatko"
            f["aika"] = f["aika"]
    return f


def muotoile(avain, f):
    t = CFG["viestit"][avain]
    try:
        return t.format(**f).replace("jatko. erä", "jatkoaika")
    except Exception:
        return t


def maalit(g):
    """Palauttaa listan (avain, tapahtuma, onko_oma)."""
    out = []
    for puoli in ("homeTeam", "awayTeam"):
        team = g[puoli]
        for e in team.get("goalEvents") or []:
            out.append((f"{puoli}:{e.get('eventId')}", e, oma(team)))
    return out


def seuraa(g):
    season, gid = g["season"], g["id"]
    log(f"Seurataan: {g['homeTeam']['teamName']}–{g['awayTeam']['teamName']} alkaa {alkaa(g).astimezone(HKI):%d.%m. %H.%M}")
    nahty = {k for k, _, _ in maalit(g)} if g.get("started") else set()
    if nahty:
        log("peli jo käynnissä, aiemmat maalit ohitetaan:", len(nahty))
    vali = int(CFG.get("tarkistusvali_sekuntia", 20))
    raja = time.time() + 5.5 * 3600
    while time.time() < raja:
        d = hae(f"{API}/games/{season}/{gid}")
        uusi = (d or {}).get("game") if isinstance(d, dict) else None
        if uusi:
            g = uusi
            for k, e, onko_oma in maalit(g):
                if k in nahty:
                    continue
                nahty.add(k)
                f = kentat(g, e)
                if onko_oma and CFG.get("ilmoita_omat_maalit", True):
                    laheta(f"MAALI! {f['koti']}–{f['vieras']} {f['k']}–{f['v']}", muotoile("maali", f))
                elif not onko_oma and CFG.get("ilmoita_vastustajan_maalit"):
                    laheta(f"{f['vastustaja']} maali {f['k']}–{f['v']}", muotoile("vastustajan_maali", f), "x")
            if g.get("ended"):
                f = kentat(g)
                omat = f["k"] if oma(g["homeTeam"]) else f["v"]
                vast = f["v"] if oma(g["homeTeam"]) else f["k"]
                log("peli päättyi", f["k"], "-", f["v"], g.get("finishedType"))
                if omat < vast and CFG.get("ilmoita_tappio", True):
                    laheta(f"Tappio {f['koti']}–{f['vieras']} {f['k']}–{f['v']}{f['lisa']}", muotoile("tappio", f), "disappointed")
                elif omat > vast and CFG.get("ilmoita_voitto"):
                    laheta(f"Voitto {f['koti']}–{f['vieras']} {f['k']}–{f['v']}{f['lisa']}", muotoile("voitto", f), "tada")
                return
        time.sleep(vali)
    log("aikaraja täynnä, lopetetaan")


def ohjelma():
    d = hae(f"{API}/games?tournament=runkosarja&season={kausi()}") or []
    nyt = datetime.now(timezone.utc)
    for g in d:
        if (oma(g["homeTeam"]) or oma(g["awayTeam"])) and not g.get("ended") and alkaa(g) > nyt - timedelta(hours=4):
            t = alkaa(g).astimezone(HKI)
            print(f"{'ma ti ke to pe la su'.split()[t.weekday()]} {t:%d.%m. %H.%M}  {g['homeTeam']['teamName']}–{g['awayTeam']['teamName']}")


def kausi():
    n = datetime.now(HKI)
    return n.year + 1 if n.month >= 7 else n.year


def testi():
    d = hae(f"{API}/games?tournament=runkosarja&season={kausi()}") or []
    pelatut = [g for g in d if g.get("ended") and (oma(g["homeTeam"]) or oma(g["awayTeam"]))]
    g = pelatut[-1]
    omat = [e for k, e, o in maalit(g) if o]
    f = kentat(g, omat[-1] if omat else None)
    laheta("TESTI: " + f"MAALI! {f['koti']}–{f['vieras']} {f['k']}–{f['v']}", muotoile("maali", f))


def main():
    if "--testi" in sys.argv:
        return testi()
    if "--ohjelma" in sys.argv:
        return ohjelma()
    nyt = datetime.now(timezone.utc)
    ennen = timedelta(minutes=int(CFG.get("aloita_minuuttia_ennen", 60)))
    pvm = {nyt.astimezone(HKI).date(), (nyt - timedelta(hours=6)).astimezone(HKI).date()}
    pelit = []
    for p in sorted(pvm):
        pelit += paivan_pelit(p.isoformat())
    pelit = [g for g in pelit if not g.get("ended") and alkaa(g) - ennen <= nyt <= alkaa(g) + timedelta(hours=5)]
    if not pelit:
        log("Ei seurattavaa peliä nyt.")
        return
    g = pelit[0]
    odota = (alkaa(g) - nyt).total_seconds() - 120
    if odota > 0:
        log(f"Odotetaan pelin alkuun {int(odota // 60)} min")
        time.sleep(odota)
    seuraa(g)


if __name__ == "__main__":
    main()
