# Tappara-vahti

Seuraa Tapparan Liiga-pelejä (liiga.fi) ja lähettää puhelimeen ilmoituksen, kun Tapparalle tehdään maali tai Tappara häviää (tappioviestissä eniten miinuksia kerännyt pelaaja ja maalivahdin torjunta-%).
Ilmoituksessa on valmis viesti: napauta **Lähetä WhatsAppiin**, valitse kaveri ja lähetä.

- Ajo: GitHub Actions, työnkulku *Tappara-vahti*, 15 min välein. Pelin aikana tarkistus 20 s välein.
- Puhelin: ntfy-sovellus (Play Kauppa), tilaa sama aihe kuin repon salaisuudessa `NTFY_TOPIC`
  (Settings → Secrets and variables → Actions).
- Asetukset ja viestipohjat: `asetukset.json` (muokattavissa suoraan GitHubissa puhelimella).
  Paikat viesteissä: {koti} {vieras} {k} {v} {tekija} {era} {aika} {vastustaja} {lisa} {tilastot} {miinukset} {maalivahti}
- Testi-ilmoitus: Actions → Tappara-vahti → Run workflow → tila `testi`.
