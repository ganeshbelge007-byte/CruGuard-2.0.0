# CruGuard

CruGuard is an early, conservative Paper anti-cheat starter plugin.

## Build
Run `gradle clean build` with JDK 21. The output is `build/libs/CruGuard-1.0.0.jar`.

## Install
1. Copy the JAR into the server's `plugins` folder.
2. Restart the Paper server.
3. Edit `plugins/CruGuard/config.yml` if needed.
4. Use `/cruguard reload` after editing the config.

## Permissions
- `cruguard.admin` — receive alerts and use `/cruguard reload` (default: op)
- `cruguard.bypass` — bypass checks (default: op)

## Important limitations
This is a first working baseline, not a commercial-grade anti-cheat. It currently has heuristic speed/hover and basic combat reach/click-rate checks. It does not yet reliably detect every Fly, KillAura, Scaffold, AimAssist, NoFall, or packet-level cheat. Test on a backup server and tune thresholds before enabling automatic bans on a public server. Movement-altering plugins, lag, knockback, potions, and unusual game modes can affect detections.

The project compiles against the Paper 1.21.4 API and uses Java 21 for broad 1.21+ compatibility. Newer Paper releases (including 26.x) must be tested on the exact server build; no single plugin build can guarantee compatibility with every future API change.
