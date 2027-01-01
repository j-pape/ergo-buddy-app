# Opgewekte energie

Na een workout en in de historie toont de app hoeveel energie je hebt opgewekt (in Wh) met een vergelijking ("Genoeg om 4 koppen thee te zetten."). Er zijn bewust geen doelen, badges, mijlpalen of reeksen.

## Berekening (`core/energy/Energy.kt`)
- Uit de 1 Hz-reeks: vermogen x seconden, elk punt geldt tot het volgende, maximaal 5 seconden (dezelfde regel als de afstand, `SampleHold`). Een punt zonder vermogen telt niet mee.
- Zonder bruikbare reeks: het gemiddelde vermogen van elk blok x de duur, anders het gemiddelde van de sessie x de duur. Zonder vermogen: geen energie, en dan toont de app niets.
- Wat echt geleverd is telt mee, ook in een rustig geroeide rust; stilstaan telt als 0. De calorieën van de ergometer worden nooit gebruikt.
- Wh blijft onafgerond opgeslagen. Weergave: onder 1000 hele Wh, daarboven kWh met een decimaal en een komma.
- `Energy.VERSION` gaat omhoog als de regel verandert; sessies met een lagere versie worden opnieuw berekend.

## Vergelijkingen (`core/energy/Comparisons.kt`)
De tabel staat op een plek; de zinnen staan in `strings_energy.xml`. Een hoeveelheid van 0,9 tot en met 50 is geschikt, 2 tot en met 20 heeft de voorkeur. De laatste vijf getoonde worden overgeslagen; blijft er niets over, dan de geschikte die het langst niet is getoond. Onder ongeveer 7 Wh is er geen vergelijking. De vergelijking van een periodetotaal volgt alleen uit de periode en verandert pas als hij niet meer past.

## Opslag
Room 7: `energyWh`, `energyVersion` (0 = nog niet berekend) en `comparisonId` op de sessie. Alles blijft op het toestel: niets in de synchronisatie, het contract of de export. Bestaande en geïmporteerde sessies worden op de achtergrond aangevuld (`SessionRepository.backfillEnergy`), oudste eerst, in kleine groepen.
