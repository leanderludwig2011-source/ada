# Auto Obsidian Surround — Fabric / Minecraft Java 1.21.11

Dies ist ein **neues Quellprojekt** für einen clientseitigen Auto-Surround-Mod. Die fertige JAR wird per GitHub Actions gebaut.

## Bedienung
- **G**: Automatisches Surround **an/aus** (Minecraft Steuerung: Taste änderbar)
- Obsidian in einen Hotbar-Slot (1–9) legen.
- Der Mod versucht die vier Seiten der eigenen Fußposition mit Obsidian zu schützen.
- Er platziert optional ein Dach direkt über dem Kopf (Block y+2).
- Ein Dach ohne angrenzenden festen Block benötigt eventuell **zusätzliche Obsidian-Stützen an einer Seite**. Die Einstellung `buildRoofSupport=true` baut dafür, soweit möglich, eine Säule neben dem Spieler.
- **Nie ein Block direkt unter die Füße.** Bereits besetzte feste Positionen werden nicht zerstört.
- Die Funktion bleibt aktiv und ergänzt Lücken, bis du G erneut drückst.

## Anti-Cheat-Kompatibilität
Die Mod verwendet normale Vanilla-Interaktionen und führt **kein** AirPlace, Reach-Exploit, Packet-Spoofing oder universellen Anti-Cheat-Bypass aus. Sie prüft eine Stützfläche, Sichtlinie und tatsächliche Reichweite und wartet nach einer Platzierung auf eine Blockzustandsänderung. Server können Aktionen trotzdem ablehnen oder die Mod verbieten.

## GitHub: JAR bauen
1. Öffne https://github.com/new, erstelle ein Repository, z. B. `auto-obsidian-surround`.
2. Lade die **entpackten Inhalte dieser ZIP** ins Repository hoch: `build.gradle`, `settings.gradle`, `gradle.properties`, `src/...` und `.github/workflows/build.yml`.
3. Falls GitHub den versteckten Ordner `.github` nicht übernimmt: direkt auf GitHub `Add file → Create new file`, Dateiname `.github/workflows/build.yml` und Inhalt aus der ZIP einfügen.
4. `Commit changes`. Unter `Actions → AutoObsidianSurround Fabric JAR bauen` erfolgreichen Build öffnen.
5. Unter `Artifacts` das Archiv `AutoObsidianSurround-JAR` herunterladen, **entpacken** und nur die `.jar` in deinen Minecraft-Mods-Ordner kopieren.
6. Starte Fabric 1.21.11 mit passender Fabric API; alte Auto-Surround-JARs vorher entfernen.

Auf dem Mac mit Finder `Cmd + Shift + G` → `~/Library/Application Support/minecraft/mods`.

## Einstellungen
Nach dem ersten Start in `config/auto-obsidian-surround.properties` (Minecraft schließen, ändern, neu starten):

| Eigenschaft | Standard | Wirkung |
|---|---:|---|
| `placeDelayTicks` | 2 | Zusätzliche Wartezeit nach bestätigtem Block |
| `confirmTimeoutTicks` | 12 | Max. Wartezeit auf Blockbestätigung |
| `retryDelayTicks` | 5 | Pause nach Fehlschlag |
| `maxRetries` | 2 | Erneute Versuche pro Zielposition |
| `maxReach` | 4.25 | Maximale Interaktionsreichweite, nie über Vanilla-Attribut |
| `roofEnabled` | true | Dach bauen |
| `buildRoofSupport` | true | Seitliche Stütze für freies Dach bauen |
| `autoSwitch` | true | Obsidian aus Hotbar auswählen |
| `restoreSlot` | true | Ursprünglichen Slot beim Deaktivieren wiederherstellen |
| `rotateToFace` | true | Kamera auf Klickfläche ausrichten |
| `debugMessages` | true | Statusmeldungen in Aktionsleiste |

## Einschränkungen
- Ein Obsidian-Surround lässt sich nicht immer vollständig bauen, insbesondere ohne angrenzende Stützflächen, bei Spielern/Entities in Zielfeldern oder außerhalb der Sicht-/Interaktionsreichweite.
- Der Mod ersetzt keine echten serverseitigen Berechtigungen. Kein garantierter Anti-Cheat-Bypass.
- **Diese Version wurde als Quellcode erstellt und strukturell geprüft, aber hier nicht gegen Minecraft kompiliert oder im Spiel getestet.** Der Workflow muss erst erfolgreich durchlaufen.
