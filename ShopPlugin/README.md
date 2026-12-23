# ShopPlugin (Paper 26.1.2+, Java 25)

## Bauen
A) Am PC: JDK 25 und Maven installieren, in diesem Ordner `mvn package` ausführen.
   Die Datei liegt dann in target/ShopPlugin-1.0.jar
B) Online: Ordner in ein GitHub-Repository hochladen (auch den Ordner .github),
   unter "Actions" den Build öffnen und unten "ShopPlugin" herunterladen.

Die .jar in den Ordner plugins/ legen und den Server neu starten.

## Befehle
/shop  /sell  /ah  /order  /money  /pay <Spieler> <Betrag>

## Admin (OP)
/shop add <pvp|bloecke|nether|end> <kaufpreis> <verkaufspreis>   (Item in der Hand; vorhandenes wird überschrieben)
/shop edit <kategorie>    (Shift+Rechtsklick entfernt ein Item)
/shop reload              (nach Änderungen in shop.yml / config.yml)
/eco give|take|set <Spieler> <Betrag>
