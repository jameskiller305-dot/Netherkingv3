# v4 checks

Run against hand-written stand-ins for the Bukkit classes (no Paper API was available), so they test the
block placement and command logic, not the real server:
- Castle: no unsupported or floating blocks (spiral stair slabs excluded: they are structural); 12 chests,
  all in the storeroom, all filled; every bed and chest reachable on foot; main rooms reachable from the gate.
- Castle at several ground levels, Overworld and simulated Nethers: same castle each time, bedrock untouched;
  a vanilla-height Nether is refused with nothing changed.
- Vault: 4 buttons and 8 lamps present after generating and regenerating; each button opens/closes the door;
  `door repair` restores missing ones.

Still to check on a real server:
- [ ] `gradle build` succeeds.
- [ ] `/build netherkingcastle`: walk every room; beds, chairs, chains and lanterns look right in game.
- [ ] A non-op player can open the vault with a button.
- [ ] `/netherking door repair <id>` on a vault built before v4.

# Test checklist (not yet run)
Run on a throwaway Paper 1.21.11 world. Tick each when verified.

- [ ] Plugin enables with no console errors; `/build` and `/netherking` tab-complete.
- [ ] `/build netherkingcastle` then `/build confirm`: progress messages, completes with no errors.
- [ ] Walk the castle: great hall, throne dais, gateway, tower stairs (round towers), bridges, market tents, trees.
- [ ] Compare the castle from the market side with the reference screenshot (silhouette, spires, skulls, beams).
- [ ] Orange beacon beams render and no beacon GUI error occurs; lava ponds do not spread.
- [ ] Portal at south plaza teleports to the Nether and back.
- [ ] `/build netherkingvault`: completes, entrance coordinates are reported.
- [ ] Walk the stairs and antechamber; press a button; door rises; press again; door lowers.
- [ ] Stand in the doorway while closing: you are moved, not trapped.
- [ ] Restart mid-open (`/netherking door open`, stop server): door state is consistent on start.
- [ ] Chests and barrels in all seven chambers contain items; chest pairs open as double chests.
- [ ] Entering the Nether plays the cinematic once; re-entering inside the cooldown does not.
- [ ] Two players enter at once: each gets their own cinematic; effects clear afterwards.
- [ ] `/netherking give`: shard shows custom name, glow, aura, boss bar and action bar.
- [ ] Right-click: 20 s charge, beam, impact, corruption spread, effects on other players only.
- [ ] Second use inside 30 min is refused; cooldown survives death, relog and restart.
- [ ] Dropping the shard and another player picking it up does not bypass the original cooldown.
- [ ] Corruption skips chests, bedrock, player-built blocks and protected regions.
- [ ] Server TPS stays acceptable during castle build and during the ultimate.

## v2 cross-platform checklist (test with a Java client AND a Bedrock client through Geyser)

| Feature | Java | Bedrock | How |
| --- | --- | --- | --- |
| Castle appearance / interior | [ ] | [ ] | `/build netherkingcastle` then `/build confirm` in the overworld, walk the hall, nave, wings |
| Nether God model | [ ] | [ ] | give a shard, hold it, use the ability |
| God emergence from the ground | [ ] | [ ] | stand 40 blocks away in front of the spot, look at the cracking ground |
| Both raised hands | [ ] | [ ] | after ~12 s of the charge |
| Crimson beam + impact | [ ] | [ ] | at the end of the charge |
| Vault appearance | [ ] | [ ] | `/build netherkingvault` |
| Spinning vault door | [ ] | [ ] | press the door button; both clients see the disc rise and spin |
| Shard appearance | [ ] | [ ] | needs the resource pack (Java) / Bedrock pack + Geyser mapping (Bedrock) |
| Portal cinematic (every entry, no duplicates) | [ ] | [ ] | enter the Nether by portal, by `/execute in minecraft:the_nether run tp`, repeat 3 times |
| Nether King voice | [ ] | [ ] | needs the packs; titles always show the words |

## v3 checklist (NOT YET RUN: the build environment had no Paper API, so nothing here has been compiled or executed)

Build first: `gradle build` (needs network for paper-api 1.21.11) and fix any compile error the API reports.

Java client AND Bedrock client (Geyser) at the same time, 2+ players, one casting:
- [ ] God emerges in lunges: skull, torso, right hand thrust + fingers spread, lower body, smoke shroud
- [ ] Orb visibly compresses/rotates; energy band runs shoulder -> palm; aura shells pulse; lightning arcs
- [ ] Beam has bright core, red body, dark ribbons; impact flash; both clients see all layers
- [ ] Corruption wave crosses the area in ~5 s with a glowing crest and racing pulses
- [ ] Mountains rise on a rolling schedule, jagged, with glowing cracks and smoke; players in the footprint are lifted, not buried
- [ ] Meteors are 3D rocks with trails on both clients; explosions show shockwave, smoke, debris
- [ ] Meteor damage vs `/netherking meteor tntcart` at the same distance (should be in the same range)
- [ ] Caster takes no meteor damage; each impact damages once; no TPS drop with 4+ viewers (watch `/tps`, lower `wrath.fx-budget-per-tick` / `meteors.max-concurrent` if needed)
- [ ] `/stop` or plugin disable mid-sequence: no leftover fake blocks, vignette, player time, chunk tickets
- [ ] Cooldown 30 min, 20 s charge, castle/vault/door/portal/build commands unchanged
