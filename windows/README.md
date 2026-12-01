# Hemman vuokratuolilaskuri Windowsille

Yksi ikkuna (WebView2), jossa laskuri, sähköpostilähetys (SMTP) ja asetukset. Ei henkilötietoja koodissa:
asetukset luetaan tiedostosta `%APPDATA%\HemmaLaskuri\asetukset.json` tai ensimmäisellä käynnistyksellä
ohjelman vierestä `hemma-asetukset.json`. Salasana tallennetaan Windowsin DPAPI:lla.

Rakennus (.NET SDK 8, toimii myös Linuxilla):

    python3 src/build_page.py
    dotnet build app -c Release

Tulos: `app/bin/Release/net48/HemmaLaskuri.exe` (yksi tiedosto; .NET Framework 4.8 ja WebView2 ovat valmiina Windows 10/11:ssä).
Asennuspaketti = exe + `asennus/`-kansion tiedostot.
