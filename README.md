# Hemman laskuri (iPhone)

Vuokratuolilaskelmat puhelimessa. Kaikki käsittely tapahtuu käyttäjän omassa selaimessa:

- Timma-raportit luetaan ja laskelmat tehdään puhelimessa. Mitään ei lähetetä palvelimelle.
- Sivu ei lataa mitään ulkopuolisilta palvelimilta (kirjastot ovat tässä säilössä, ei Google Fontteja tai CDN:ää). Sisältöturvakäytäntö estää muut yhteydet.
- Säilössä ei ole henkilötietoja. Vuokralaisten tiedot tuodaan erillisestä asetustiedostosta, ja ne tallentuvat vain puhelimen selaimeen.
- Viestit lähetetään puhelimen omalla Mail-sovelluksella.

Kirjastot: pdf.js 3.11.174 (Apache-2.0), jsPDF 2.5.1 (MIT), pdf-lib 1.17.1 (MIT).
