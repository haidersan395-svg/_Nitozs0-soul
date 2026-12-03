# Nitozs0Core
Author: _Nitozs0
Target: Paper 1.21.11 / Java 21

## Build
Run `mvn clean package` from this folder. The JAR is created in `target/`.

## Included source
- Soul death flow: death 1 and 2 -> spectator; third death -> permanent ban.
- `/soul reset <player>` and `/soul reset @a` (online players).
- Ritual items: Heavy Core + the dead player's player head on Soul Fire for the first revival; Netherite Block + head for the second.
- Team creation, invites, accept, kick, ban, color, mute, muteplayer, hide, leave.
- Villager offers are set to effectively unlimited uses.

## Important implementation notes
This is a starter source release, not a tested production build. Compile against the exact Paper 1.21.11 API in your environment and test on a backup server first. Ritual recognition currently requires both dropped items to land close to a Soul Fire block and a teammate/OP to be nearby. The player head must be a real player head with its owner profile set.

The team name is shown in display name and tab list, and via the player's custom name. Bukkit/Paper does not guarantee a true above-head player nametag from custom names; a conventional scoreboard-team nametag implementation is normally used for that. This project intentionally does not create scoreboard teams, per the requested no-scoreboard constraint.

Some advanced team moderation options (full team-chat channel routing, persistence of team membership, and per-viewer hide restoration across reconnects) are not yet production-complete.
